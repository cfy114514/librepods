#include "batteryhistory.hpp"
#include <QtTest>

Q_LOGGING_CATEGORY(librepods, "librepods")

namespace {
const QString owner = QStringLiteral("02:00:00:00:00:01");
const QString other = QStringLiteral("02:00:00:00:00:02");
const QString key = QStringLiteral("battery/lastReport");
constexpr qint64 base = 1'800'000'000'000;
constexpr qint64 week = 7 * 24 * 60 * 60 * 1000;

QByteArray report(const QByteArray &hex)
{
    return AirPodsPackets::Parse::BATTERY_STATUS + QByteArray::fromHex(hex);
}

struct Fixture
{
    QTemporaryDir temp;
    QSettings settings{temp.filePath("history.ini"), QSettings::IniFormat};
    DeviceInfo device;
    qint64 now = base;
    BatteryHistory history{settings, device, nullptr, [this] { return now; }};
    Battery &battery = *device.getBattery();

    Fixture() { device.prepareConnection(owner); }

    QVariantMap reading(int index = 0) const { return history.readings().value(index).toMap(); }
};
}

class BatteryHistoryTest : public QObject
{
    Q_OBJECT
private slots:
    void offByDefaultAndDisablingForgetsTheSnapshot()
    {
        Fixture f;
        QVERIFY(f.temp.isValid());
        QVERIFY(!f.history.enabled());
        QVERIFY(f.battery.parsePacket(report("010401410101")));
        QVERIFY(f.history.readings().isEmpty());
        QVERIFY(f.settings.allKeys().isEmpty());
        f.history.setEnabled(true);
        QVERIFY(f.history.readings().isEmpty());
        QVERIFY(f.battery.parsePacket(report("010401410101")));
        QCOMPARE(f.reading().value("level").toInt(), 65);
        QVERIFY(f.settings.contains(key));
        f.history.setEnabled(false);
        QVERIFY(f.history.readings().isEmpty());
        QVERIFY(!f.settings.contains(key));
        QVERIFY(f.battery.isLeftPodCharging());
        f.history.setEnabled(true);
        QVERIFY(f.history.readings().isEmpty());
    }

    void repeatedReadingsOnlyRefreshTheirOwnPartOncePerMinute()
    {
        Fixture f;
        f.history.setEnabled(true);
        QSignalSpy writes(&f.history, &BatteryHistory::readingsChanged);
        QSignalSpy live(&f.battery, &Battery::batteryStatusChanged);
        QVERIFY(f.battery.parsePacket(report("03040100010102016302010801330201")));
        QCOMPARE(f.history.readings().size(), 3);
        QCOMPARE(f.reading().value("label").toString(), "Left earbud");
        QCOMPARE(f.reading().value("level").toInt(), 0);
        QCOMPARE(f.reading(1).value("level").toInt(), 99);
        QCOMPARE(f.reading(2).value("level").toInt(), 51);
        const auto initial = f.settings.value(key);
        const auto right = report("010201630201");
        for (int i = 0; i < 2'000; ++i) {
            f.now += 29;
            QVERIFY(f.battery.parsePacket(right));
        }
        QCOMPARE(writes.size(), 1);
        QCOMPARE(live.size(), 1);
        QCOMPARE(f.settings.value(key), initial);
        f.now = base + 60'000;
        QVERIFY(f.battery.parsePacket(right));
        QCOMPARE(writes.size(), 2);
        QCOMPARE(live.size(), 1);
        QCOMPARE(f.reading().value("reportedAt").toDateTime().toMSecsSinceEpoch(), base);
        QCOMPARE(f.reading(1).value("reportedAt").toDateTime().toMSecsSinceEpoch(), f.now);
        QCOMPARE(f.reading(2).value("reportedAt").toDateTime().toMSecsSinceEpoch(), base);
        QVERIFY(f.battery.parsePacket(report("010201600201")));
        QCOMPARE(f.reading(1).value("level").toInt(), 96);
        QCOMPARE(writes.size(), 3);
        QCOMPARE(live.size(), 2);
    }

    void malformedMissingAndDisconnectedPartsDoNotInventAReading()
    {
        Fixture f;
        f.history.setEnabled(true);
        QVERIFY(!f.battery.parsePacket(report("0204012801010201ff0201")));
        QVERIFY(f.history.readings().isEmpty());
        QVERIFY(f.battery.parsePacket(report("010401280101")));
        f.now += 61'000;
        QVERIFY(f.battery.parsePacket(report("020401ff04010201ff0001")));
        QVERIFY(f.device.batteryStatus().isEmpty());
        QCOMPARE(f.history.readings().size(), 1);
        QCOMPARE(f.reading().value("level").toInt(), 40);
        QCOMPARE(f.reading().value("reportedAt").toDateTime().toMSecsSinceEpoch(), base);
        QByteArray data(16, char(0xff));
        data[1] = char(0x80);
        data[3] = 90;
        QVERIFY(f.battery.parseEncryptedPacket(data, false, false, false));
        QCOMPARE(f.history.readings().size(), 2);
        QCOMPARE(f.reading(1).value("label").toString(), "Right earbud");
        QCOMPARE(f.reading(1).value("level").toInt(), 0);
        QVERIFY(!f.reading(1).contains("charging"));
        f.battery.reset();
        QCOMPARE(f.history.readings().size(), 2);
    }

    void reconnectKeepsReportsButChangingTheDeviceErasesThem()
    {
        Fixture f;
        f.history.setEnabled(true);
        QVERIFY(f.battery.parsePacket(report("010401410101")));
        f.device.resetConnection();
        QCOMPARE(f.history.readings().size(), 1);
        f.device.prepareConnection(owner);
        QCOMPARE(f.history.readings().size(), 1);
        f.device.prepareConnection(other);
        QVERIFY(f.history.readings().isEmpty());
        QVERIFY(!f.settings.contains(key));
        QVERIFY(f.battery.parsePacket(report("010101640201")));
        QCOMPARE(f.history.readings().size(), 1);
        QCOMPARE(f.reading().value("label").toString(), "Headphones");
        QCOMPARE(f.reading().value("level").toInt(), 100);
        f.device.prepareConnection(owner);
        QVERIFY(f.history.readings().isEmpty());
    }

    void headsetAndEarbudsNeverShareASnapshot()
    {
        Fixture f;
        f.history.setEnabled(true);
        QVERIFY(f.battery.parsePacket(report("0204014201010801090201")));
        QCOMPARE(f.history.readings().size(), 2);
        QVERIFY(f.battery.parsePacket(report("010101000201")));
        QCOMPARE(f.history.readings().size(), 1);
        QCOMPARE(f.reading().value("label").toString(), "Headphones");
        QCOMPARE(f.reading().value("level").toInt(), 0);
        QVERIFY(f.battery.parsePacket(report("010801410201")));
        QCOMPARE(f.history.readings().size(), 1);
        QCOMPARE(f.reading().value("label").toString(), "Charging case");
    }

    void restoringFromDiskNeverPublishesAStoredReadingAsLive()
    {
        QTemporaryDir temp;
        QVERIFY(temp.isValid());
        const auto path = temp.filePath("desktop.ini");
        {
            QSettings settings(path, QSettings::IniFormat);
            DeviceInfo device;
            device.prepareConnection(owner);
            device.saveToSettings(settings);
            BatteryHistory history(settings, device, nullptr, [] { return base; });
            history.setEnabled(true);
            QVERIFY(device.getBattery()->parsePacket(report("010101000101")));
            settings.sync();
            QCOMPARE(settings.status(), QSettings::NoError);
        }
        QSettings settings(path, QSettings::IniFormat);
        DeviceInfo device;
        device.loadFromSettings(settings);
        QSignalSpy tray(&device, &DeviceInfo::trayBatteryChanged);
        QSignalSpy live(&device, &DeviceInfo::batteryStatusChanged);
        BatteryHistory history(settings, device, nullptr, [] { return base + 1000; });
        QVERIFY(history.enabled());
        QCOMPARE(history.readings().size(), 1);
        const auto entry = history.readings().first().toMap();
        QCOMPARE(entry.value("level").toInt(), 0);
        QCOMPARE(entry.value("reportedAt").toDateTime().toMSecsSinceEpoch(), base);
        QVERIFY(!settings.value(key).toByteArray().contains("charging"));
        QVERIFY(device.bluetoothAddress().isEmpty());
        QCOMPARE(device.getBattery()->accessoryLevel(), -1);
        QCOMPARE(device.getBattery()->displayLevel(), -1);
        QVERIFY(device.batteryStatus().isEmpty());
        QVERIFY(live.isEmpty());
        QVERIFY(tray.isEmpty());
    }

    void onlyFreshReportsFromThisDeviceCanBeRestored()
    {
        Fixture f;
        f.history.setEnabled(true);
        QVERIFY(f.battery.parsePacket(report("010101560201")));
        const auto stored = f.settings.value(key);
        DeviceInfo another;
        another.prepareConnection(other);
        BatteryHistory mismatched(f.settings, another, nullptr, [] { return base; });
        QVERIFY(mismatched.readings().isEmpty());
        QVERIFY(!f.settings.contains(key));
        for (qint64 when : {base - 1, base + week, base + week + 100}) {
            f.settings.setValue(key, stored);
            BatteryHistory stale(f.settings, f.device, nullptr, [=] { return when; });
            QVERIFY(stale.readings().isEmpty());
            QVERIFY(!f.settings.contains(key));
        }
        for (const auto &value : {"", "trueX", "0", "false"}) {
            f.settings.setValue("battery/rememberLevels", value);
            f.settings.setValue(key, stored);
            BatteryHistory disabled(f.settings, f.device, nullptr, [] { return base; });
            QVERIFY(!disabled.enabled());
            QVERIFY(disabled.readings().isEmpty());
            QVERIFY(!f.settings.contains(key));
        }
    }

    void invalidStorageIsDiscarded()
    {
        Fixture f;
        f.history.setEnabled(true);
        for (const auto &part : {"null", "{}", "{\"level\":-1}", "{\"level\":false}",
                                 "{\"level\":1,\"at\":-1}", "{\"level\":101,\"at\":1800000000000}",
                                 "{\"level\":33.5,\"at\":1800000000000}",
                                 "{\"level\":\"42\",\"at\":1800000000000}"}) {
            const auto data = QStringLiteral("{\"address\":\"%1\",\"4\":%2}").arg(owner, part);
            f.settings.setValue(key, data.toUtf8());
            BatteryHistory history(f.settings, f.device, nullptr, [] { return base; });
            QVERIFY(history.readings().isEmpty());
            QVERIFY(!f.settings.contains(key));
        }
    }

    void eachComponentExpiresAtItsOwnWeekBoundary()
    {
        Fixture f;
        f.history.setEnabled(true);
        QVERIFY(f.battery.parsePacket(report("0204012801010201320201")));
        f.now += 90'000;
        QVERIFY(f.battery.parsePacket(report("010201320201")));
        f.device.resetConnection();
        QSignalSpy changes(&f.history, &BatteryHistory::readingsChanged);
        f.now = base + week - 1;
        f.history.refresh();
        QCOMPARE(f.history.readings().size(), 2);
        QCOMPARE(changes.size(), 0);
        f.now++;
        f.history.refresh();
        QCOMPARE(changes.size(), 1);
        QCOMPARE(f.history.readings().size(), 1);
        QCOMPARE(f.reading().value("label").toString(), "Right earbud");
        f.now += 90'000;
        f.history.refresh();
        QCOMPARE(changes.size(), 2);
        QVERIFY(f.history.readings().isEmpty());
        QVERIFY(!f.settings.contains(key));
    }

    void clockReversalDoesNotResurrectAFutureReading()
    {
        Fixture f;
        f.history.setEnabled(true);
        QVERIFY(f.battery.parsePacket(report("010401280101")));
        f.now--;
        QVERIFY(f.history.readings().isEmpty());
        f.history.refresh();
        f.now += 1000;
        QVERIFY(f.history.readings().isEmpty());
        QVERIFY(!f.settings.contains(key));
    }

    void aMissingOwnerCannotWriteAPersistentReading()
    {
        Fixture f;
        f.device.prepareConnection({});
        f.history.setEnabled(true);
        QVERIFY(f.battery.parsePacket(report("010401280101")));
        QVERIFY(f.history.readings().isEmpty());
        QVERIFY(!f.settings.contains(key));
    }

    void expiryAlsoRemovesIdleHistoryWithoutReopeningTheWindow()
    {
        Fixture f;
        f.history.setEnabled(true);
        QVERIFY(f.battery.parsePacket(report("010401280101")));
        qint64 clock = base + week - 2;
        BatteryHistory restored(f.settings, f.device, nullptr, [&] { return clock; });
        QCOMPARE(restored.readings().size(), 1);
        QSignalSpy changes(&restored, &BatteryHistory::readingsChanged);
        clock += 2;
        QTRY_COMPARE(changes.size(), 1);
        QVERIFY(restored.readings().isEmpty());
        QVERIFY(!f.settings.contains(key));
    }
};

QTEST_GUILESS_MAIN(BatteryHistoryTest)
#include "batteryhistory_test.moc"
