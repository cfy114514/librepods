#include "panelbattery.hpp"
#include <QtDBus/QtDBus>
#include <QtTest>

Q_LOGGING_CATEGORY(librepods, "librepods")

class UnrelatedObject : public QObject
{
    Q_OBJECT
    Q_CLASSINFO("D-Bus Interface", "me.kavishdevar.librepods.Battery")
    Q_PROPERTY(QString Connected READ connected)
public:
    QString connected() const { return "true"; }
};

class PanelTest : public QObject
{
    Q_OBJECT
    QDBusConnection client = QDBusConnection::sessionBus();
    QDBusConnection server = QDBusConnection::connectToBus(QDBusConnection::SessionBus, "panel-test");
    QList<QVariantMap> events;

    QDBusPendingReply<QVariantMap> read(bool properties = false)
    {
        auto call = QDBusMessage::createMethodCall(Panel::service, Panel::path,
            properties ? Panel::propertiesInterface : Panel::interface,
            properties ? "GetAll" : "GetBatteryInfo");
        if (properties)
            call << Panel::interface;
        return client.asyncCall(call, 2000);
    }

private slots:
    void initTestCase()
    {
        QVERIFY(qEnvironmentVariableIsSet("LIBREPODS_PRIVATE_TEST_BUS"));
        QVERIFY(client.isConnected() && server.isConnected());
        QVERIFY(client.connect(Panel::service, Panel::path, Panel::propertiesInterface, "PropertiesChanged",
                               this, SLOT(changed(QString,QVariantMap,QStringList))));
    }

    void changed(const QString &interface, const QVariantMap &delta, const QStringList &invalidated)
    {
        QCOMPARE(interface, Panel::interface);
        QVERIFY(invalidated.isEmpty());
        events.append(delta);
    }

    void cleanup()
    {
        QVERIFY(!client.interface()->isServiceRegistered(Panel::service).value());
        QVERIFY(!server.objectRegisteredAt(Panel::path));
        events.clear();
    }

    void sharingIsExplicitReadOnlyAndNeverExposesDeviceIdentifiers()
    {
        Battery battery;
        bool connected = true;
        PanelBattery panel(battery, [&] { return connected; }, nullptr, server);
        const auto packet = AirPodsPackets::Parse::BATTERY_STATUS +
            QByteArray::fromHex("03040100010102014802010801640201");
        QVERIFY(battery.parsePacket(packet));
        QVERIFY(!panel.active());
        QVERIFY(!client.interface()->isServiceRegistered(Panel::service).value());
        QVERIFY(panel.setEnabled(true));
        QVERIFY(panel.setEnabled(true));
        auto props = read(true);
        QTRY_VERIFY(props.isFinished());
        QVERIFY2(props.isValid(), qPrintable(props.error().message()));
        QCOMPARE(props.value().size(), 14);
        QVERIFY(!props.value().contains("DeviceName"));
        QVERIFY(props.value().value("LeftAvailable").toBool());
        QCOMPARE(props.value().value("LeftLevel").toInt(), 0);
        QVERIFY(props.value().value("LeftCharging").toBool());
        QCOMPARE(props.value().value("HeadsetLevel").toInt(), -1);
        auto info = read();
        QTRY_VERIFY(info.isFinished());
        QVERIFY2(info.isValid(), qPrintable(info.error().message()));
        QCOMPARE(info.value(), Panel::batteryInfo(props.value()));
        QCOMPARE(info.value().size(), 14);
        QVERIFY(info.value().value("connected").toBool());
        QVERIFY(!info.value().value("nearby").toBool());
        QCOMPARE(info.value().value("right_level").toInt(), 72);
        QCOMPARE(info.value().value("case_level").toInt(), 100);
        QVERIFY(!info.value().value("headset_available").toBool());

        auto change = QDBusMessage::createMethodCall(Panel::service, Panel::path, Panel::propertiesInterface, "Set");
        change << Panel::interface << QString("LeftLevel") << QVariant::fromValue(QDBusVariant(66));
        QDBusPendingReply<> write = client.asyncCall(change, 2000);
        QTRY_VERIFY(write.isFinished());
        QVERIFY(write.isError());
        QCOMPARE(panel.leftLevel(), 0);
        auto toggle = QDBusMessage::createMethodCall(Panel::service, Panel::path, Panel::interface, "setEnabled");
        toggle << false;
        auto disabled = client.asyncCall(toggle, 2000);
        QTRY_VERIFY(disabled.isFinished());
        QVERIFY(disabled.isError());
        QVERIFY(panel.active());
        for (int i = 0; i < 500; ++i) {
            QVERIFY(battery.parsePacket(packet));
            panel.refresh();
        }
        QVERIFY(battery.parsePacket(AirPodsPackets::Parse::BATTERY_STATUS + QByteArray::fromHex("010201490201")));
        QTRY_COMPARE(events.size(), 1);
        QCOMPARE(events.first(), (QVariantMap{{"RightLevel", 73}}));
        connected = false;
        panel.refresh(); // A stale control report must never turn into a nearby one.
        QTRY_COMPARE(events.size(), 2);
        QVERIFY(!panel.connected() && !panel.nearby() && !panel.leftAvailable() && !panel.caseAvailable());
        QCOMPARE(panel.rightLevel(), -1);
        QVERIFY(!panel.leftCharging());
        QVERIFY(panel.setEnabled(false));
        QVERIFY(panel.setEnabled(false));
        QVERIFY(!server.objectRegisteredAt(Panel::path));
        QVERIFY(!client.interface()->isServiceRegistered(Panel::service).value());
        connected = true;
        QVERIFY(battery.parsePacket(packet));
        QCOMPARE(panel.leftLevel(), -1);
        QVERIFY(panel.setEnabled(true));
        QCOMPARE(panel.rightLevel(), 72);
        QVERIFY(panel.connected());
    }

    void nearbyPartsExpireIndependentlyAndHeadsetsReplaceBuds()
    {
        qint64 now = 1000;
        Battery battery(nullptr, [&] { return now; });
        PanelBattery panel(battery, [] { return false; }, nullptr, server);
        QVERIFY(panel.setEnabled(true));
        QByteArray payload(16, char(0xff));
        payload[1] = char(0x80);
        payload[2] = 52;
        payload[3] = 98;
        QVERIFY(battery.parseEncryptedPacket(payload, true, true, false));
        QVERIFY(panel.nearby() && !panel.connected() && panel.leftAvailable());
        QCOMPARE(panel.leftLevel(), 0);
        QVERIFY(panel.leftCharging());
        QCOMPARE(panel.rightLevel(), 52);
        QCOMPARE(panel.caseLevel(), 98);
        now += 20'000;
        payload[1] = payload[3] = char(0xff);
        QVERIFY(battery.parseEncryptedPacket(payload, true, false, false));
        now += 10'000;
        battery.expireAdvertisements();
        QVERIFY(panel.nearby() && !panel.leftAvailable() && !panel.caseAvailable());
        QCOMPARE(panel.rightLevel(), 52);
        payload[1] = 12;
        QVERIFY(battery.parseEncryptedPacket(payload, false, false, true));
        QVERIFY(panel.headsetAvailable() && !panel.rightAvailable());
        QCOMPARE(panel.headsetLevel(), 12);
        now += 30'000;
        battery.expireAdvertisements();
        QVERIFY(!panel.nearby() && !panel.headsetAvailable());
        QTRY_COMPARE(events.size(), 4);
    }

    void clientWatchesChangesClearsOnDisableAndResumesWithoutPolling()
    {
        const auto cli = QCoreApplication::applicationDirPath() + "/librepods-ctl";
        Battery battery;
        bool connected = true;
        PanelBattery panel(battery, [&] { return connected; }, nullptr, server);
        QProcess watcher;
        watcher.start(cli, {"status", "--json", "--watch"});
        QVERIFY(watcher.waitForStarted());
        auto next = [&] { return QJsonDocument::fromJson(watcher.readLine()).object().toVariantMap(); };
        QTRY_VERIFY(watcher.canReadLine());
        const auto offline = next();
        QCOMPARE(offline.size(), 14);
        QCOMPARE(offline, Panel::batteryInfo({}));
        const auto earbuds = AirPodsPackets::Parse::BATTERY_STATUS +
            QByteArray::fromHex("03040100010102014802010801640201");
        QVERIFY(battery.parsePacket(earbuds));
        QVERIFY(panel.setEnabled(true));
        QTRY_VERIFY(watcher.canReadLine());
        QCOMPARE(next(), panel.GetBatteryInfo());
        for (int i = 0; i < 80; ++i)
            QVERIFY(battery.parsePacket(earbuds));
        QVERIFY(battery.parsePacket(AirPodsPackets::Parse::BATTERY_STATUS + QByteArray::fromHex("010201220501")));
        QTRY_VERIFY(watcher.canReadLine());
        const auto partial = next();
        QCOMPARE(partial, panel.GetBatteryInfo());
        QCOMPARE(partial.value("left_level").toInt(), 0);
        QCOMPARE(partial.value("right_level").toInt(), 34);
        QVERIFY(partial.value("right_charging").toBool());
        QVERIFY(panel.setEnabled(false));
        QTRY_VERIFY(watcher.canReadLine());
        QCOMPARE(next(), offline);
        battery.reset();
        connected = false;
        QByteArray broadcast(16, char(0xff));
        broadcast[1] = 64;
        QVERIFY(battery.parseEncryptedPacket(broadcast, false, false, true));
        // A restart acquires a different unique bus name. Continue receiving
        // both the initial snapshot and subsequent changes from that owner.
        const auto newBus = QDBusConnection::connectToBus(QDBusConnection::SessionBus, "panel-replacement");
        QVERIFY(newBus.isConnected());
        QVERIFY(newBus.baseService() != server.baseService());
        PanelBattery replacement(battery, [&] { return connected; }, nullptr, newBus);
        QVERIFY(replacement.setEnabled(true));
        QTRY_VERIFY(watcher.canReadLine());
        const auto live = next();
        QCOMPARE(live, replacement.GetBatteryInfo());
        QVERIFY(live.value("nearby").toBool());
        QVERIFY(!live.value("connected").toBool());
        QCOMPARE(live.value("headset_level").toInt(), 64);
        QVERIFY(!live.value("left_available").toBool());
        battery.reset();
        QTRY_VERIFY(watcher.canReadLine());
        QCOMPARE(next(), offline);
        watcher.terminate();
        QVERIFY(watcher.waitForFinished(2000));
        QVERIFY(!watcher.canReadLine());
    }

    void waybarShowsTheLowerEarbudAndKeepsZeroDistinctFromMissing()
    {
        QFile example(QFINDTESTDATA("../examples/waybar.jsonc"));
        QVERIFY(example.open(QIODevice::ReadOnly));
        const auto config = QJsonDocument::fromJson(example.readAll()).object().value("custom/librepods").toObject();
        QCOMPARE(config.value("return-type").toString(), "json");
        QCOMPARE(config.value("on-click").toString(), "librepods-ctl show");
        QVERIFY(!config.contains("interval"));
        QVERIFY(config.value("hide-empty-text").toBool());
        QVERIFY(!config.value("exec-on-event").toBool(true));
        auto args = QProcess::splitCommand(config.value("exec").toString());
        QCOMPARE(args.value(0), "librepods-ctl");
        args.removeFirst();
        const auto cli = QCoreApplication::applicationDirPath() + "/librepods-ctl";
        Battery battery;
        PanelBattery panel(battery, [] { return true; }, nullptr, server);
        QVERIFY(panel.setEnabled(true));
        QProcess watcher;
        watcher.start(cli, args);
        QVERIFY(watcher.waitForStarted());
        auto next = [&] { return QJsonDocument::fromJson(watcher.readLine()).object(); };
        QTRY_VERIFY(watcher.canReadLine());
        const auto waiting = next();
        QCOMPARE(waiting.value("class").toString(), "connected");
        QVERIFY(!waiting.contains("percentage"));
        QVERIFY(battery.parsePacket(AirPodsPackets::Parse::BATTERY_STATUS + QByteArray::fromHex("0108010a0201")));
        QTRY_VERIFY(watcher.canReadLine());
        QCOMPARE(next().value("percentage").toInt(-1), 10);
        QVERIFY(battery.parsePacket(AirPodsPackets::Parse::BATTERY_STATUS + QByteArray::fromHex("0204014401010201230201")));
        QTRY_VERIFY(watcher.canReadLine());
        const auto both = next();
        QCOMPARE(both.value("text").toString(), "L 68%+  R 35%  C 10%");
        QCOMPARE(both.value("percentage").toInt(-1), 35);
        QVERIFY(both.value("tooltip").toString().contains("Left 68% (charging)"));
        QVERIFY(battery.parsePacket(AirPodsPackets::Parse::BATTERY_STATUS + QByteArray::fromHex("010101000201")));
        QTRY_VERIFY(watcher.canReadLine());
        const auto headset = next();
        QCOMPARE(headset.value("text").toString(), "H 0%");
        QCOMPARE(headset.value("percentage").toInt(-1), 0);
        QVERIFY(panel.setEnabled(false));
        QTRY_VERIFY(watcher.canReadLine());
        const auto hidden = next();
        QCOMPARE(hidden.value("class").toString(), "disconnected");
        QVERIFY(hidden.value("text").toString().isEmpty());
        QVERIFY(!hidden.contains("percentage"));
        watcher.terminate();
        QVERIFY(watcher.waitForFinished(2000));
    }

    void oneShotStatusAndInvalidArguments()
    {
        const auto cli = QCoreApplication::applicationDirPath() + "/librepods-ctl";
        QProcess command;
        auto run = [&](QStringList options, int expected) {
            command.start(cli, QStringList{"status"} + options);
            QVERIFY(command.waitForStarted());
            QTRY_COMPARE(command.state(), QProcess::NotRunning);
            QCOMPARE(command.exitCode(), expected);
        };
        run({}, 1);
        QVERIFY(command.readAllStandardOutput().isEmpty());
        QVERIFY(command.readAllStandardError().contains("sharing unavailable"));
        Battery battery;
        PanelBattery panel(battery, [] { return true; }, nullptr, server);
        QVERIFY(battery.parsePacket(AirPodsPackets::Parse::BATTERY_STATUS + QByteArray::fromHex("010101170501")));
        QVERIFY(panel.setEnabled(true));
        run({}, 0);
        QVERIFY(command.readAllStandardOutput().contains("Headset 23% (charging)"));
        run({"--json"}, 0);
        QCOMPARE(QJsonDocument::fromJson(command.readAllStandardOutput()).object().toVariantMap(), panel.GetBatteryInfo());
        run({"--json", "--waybar"}, 1);
        run({"--watch", "--watch"}, 1);
        run({"--json", "--json"}, 1);
        run({"--unknown"}, 1);
        QVERIFY(command.readAllStandardError().contains("Usage"));
    }

    void foreignServiceCannotPublishPartialStatusOrMarkup()
    {
        const QVariantMap invalid{{"Connected", true}, {"Nearby", true}, {"Name", "headphones"},
            {"LeftAvailable", true}, {"LeftLevel", "50"}, {"LeftCharging", true},
            {"RightAvailable", true}, {"RightLevel", 101}, {"RightCharging", true},
            {"CaseAvailable", "true"}, {"CaseLevel", 39}, {"HeadsetLevel", -1}};
        QCOMPARE(Panel::batteryInfo(invalid), Panel::batteryInfo({{"Connected", true}}));
        UnrelatedObject unrelated;
        QVERIFY(server.registerObject(Panel::path, &unrelated, QDBusConnection::ExportScriptableProperties));
        QVERIFY(server.registerService(Panel::service));
        QProcess command;
        command.start(QCoreApplication::applicationDirPath() + "/librepods-ctl", {"status", "--json"});
        QVERIFY(command.waitForStarted());
        QTRY_COMPARE(command.state(), QProcess::NotRunning);
        QVERIFY(server.unregisterService(Panel::service));
        server.unregisterObject(Panel::path);
        QCOMPARE(command.exitCode(), 1);
        QVERIFY(command.readAllStandardOutput().isEmpty());
    }

    void registrationNeverDisplacesAnotherOwner()
    {
        Battery battery;
        PanelBattery panel(battery, [] { return true; }, nullptr, server);
        QVERIFY(client.registerService(Panel::service));
        QVERIFY(!panel.setEnabled(true));
        QVERIFY(!server.objectRegisteredAt(Panel::path));
        QVERIFY(!panel.active());
        QCOMPARE(client.interface()->serviceOwner(Panel::service).value(), client.baseService());
        QVERIFY(client.unregisterService(Panel::service));
        QObject existing;
        QVERIFY(server.registerObject(Panel::path, &existing));
        QVERIFY(!panel.setEnabled(true));
        QCOMPARE(server.objectRegisteredAt(Panel::path), &existing);
        server.unregisterObject(Panel::path);
        QVERIFY(panel.setEnabled(true));
    }
};

QTEST_GUILESS_MAIN(PanelTest)
#include "panel_test.moc"
