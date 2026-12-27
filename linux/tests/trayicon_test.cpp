#include "trayiconmanager.h"
#include "deviceinfo.hpp"
#include "accessorycontrols.hpp"
#include <QApplication>
#include <QMenu>
#include <QPointer>
#include <QtTest>

Q_LOGGING_CATEGORY(librepods, "librepods")

namespace {
void observe(TrayIconManager &manager, DeviceInfo &device)
{
    QObject::connect(device.getBattery(), &Battery::controlReportReceived, &manager,
                     [&](const Battery::Readings &updates) {
        manager.rememberControlReport(device.bluetoothAddress(), updates);
    });
    QObject::connect(&device, &DeviceInfo::trayBatteryChanged, &manager,
                     [&](const QString &text, int level, bool charging) {
        manager.updateBatteryStatus(text, level, charging, device.bluetoothAddress());
    });
}

QByteArray report(const QByteArray &hex)
{
    return AirPodsPackets::Parse::BATTERY_STATUS + QByteArray::fromHex(hex);
}

QRect paintedArea(const QImage &image)
{
    QRect area;
    for (int y = 0; y < image.height(); ++y) {
        for (int x = 0; x < image.width(); ++x) {
            if (image.pixelColor(x, y).alpha() > 0)
                area |= QRect(x, y, 1, 1);
        }
    }
    return area;
}

void saveSample(const QImage &image, const QString &label)
{
    const auto path = qEnvironmentVariable("LIBREPODS_TEST_IMAGE_DIR");
    if (!path.isEmpty())
        QVERIFY(image.save(QDir(path).filePath(label + ".png")));
}

QColor foreground(QSystemTrayIcon *tray)
{
    const auto image = tray->icon().pixmap(64).toImage();
    for (int y = 0; y < image.height(); ++y)
        for (int x = 0; x < image.width(); ++x)
            if (image.pixelColor(x, y).alpha() == 255)
                return image.pixelColor(x, y);
    return {};
}

void changeTheme(const QColor &color)
{
    auto palette = QApplication::palette();
    palette.setColor(QPalette::WindowText, color);
    QApplication::setPalette(palette);
    QCoreApplication::processEvents();
}
}

class TrayIconTest : public QObject
{
    Q_OBJECT
    const QPalette initialPalette = QApplication::palette();
private slots:
    void cleanup() { QApplication::setPalette(initialPalette); }

    void selectedPairOwnsTheIconAndOtherReadingsAreQualified()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        const auto initial = tray->icon().pixmap(32).toImage();
        ConnectedAccessories devices{{"a", {"Office", 0}}, {"b", {"Train", 100}}};
        manager.setConnectedAccessories(devices);
        manager.selectAccessory("b");
        manager.updateBatteryStatus("Left: 67%, Right: 85%", 67, true, "b");
        manager.rememberControlReport("b", {{Battery::Component::Left, {67, Battery::BatteryStatus::Charging}},
                                             {Battery::Component::Right, {85, Battery::BatteryStatus::Discharging}}});
        const auto key = tray->icon().cacheKey();
        const auto expected = "Train · Active\nLeft: 67%, Right: 85% · Charging\nOffice\nSystem: 0%";
        QCOMPARE(tray->toolTip(), expected);
        // Late packets and anonymous nearby reports cannot replace the active reading.
        manager.updateBatteryStatus("Headset: 91%", 91, false, "a");
        manager.updateBatteryStatus("Case: 33%", 33);
        QCOMPARE(tray->toolTip(), expected);
        devices["a"].systemBattery = 9;
        manager.setConnectedAccessories(devices);
        QVERIFY(tray->toolTip().endsWith("Office\nSystem: 9%"));
        QCOMPARE(tray->icon().cacheKey(), key);

        manager.selectAccessory("a");
        QCOMPARE(tray->icon().pixmap(32).toImage(), initial);
        QVERIFY(!tray->toolTip().contains("Charging"));
        QVERIFY(tray->toolTip().contains("Train\nSystem: 100%"));
        manager.updateBatteryStatus("Headset: 15%", 15, false, "a");
        const auto activeIcon = tray->icon().cacheKey();
        devices["b"].systemBattery = -1;
        manager.setConnectedAccessories(devices);
        QVERIFY(tray->toolTip().startsWith("Office · Active\nHeadset: 15%"));
        QVERIFY(tray->toolTip().endsWith("Train\nLast reported: Left: 67%, Right: 85%"));
        QVERIFY(!tray->toolTip().contains("Charging"));
        devices.remove("b");
        manager.setConnectedAccessories(devices);
        QCOMPARE(tray->toolTip(), "Battery Status: Headset: 15%");
        QCOMPARE(tray->icon().cacheKey(), activeIcon);
        devices.insert("b", {"Home", -1});
        manager.setConnectedAccessories(devices);
        QVERIFY(tray->toolTip().endsWith("Home\nNo battery report"));
        devices.remove("a");
        manager.setConnectedAccessories(devices);
        QCOMPARE(tray->icon().pixmap(32).toImage(), initial);
        QVERIFY(!tray->toolTip().contains("15%"));
        manager.updateBatteryStatus("Headset: 16%", 16, false, "a");
        QVERIFY(!tray->toolTip().contains("16%"));
        manager.setConnectedAccessories({});
        QVERIFY(tray->toolTip().isEmpty());
        manager.updateBatteryStatus("Case: 28%", 28); // Nearby, no connected pair.
        QVERIFY(tray->toolTip().endsWith("Case: 28%"));
        manager.resetTrayIcon();
        QVERIFY(tray->toolTip().isEmpty());
    }

    void onlyRecentReportsFromTheSameConnectionCanBeRemembered()
    {
        qint64 now = 1;
        TrayIconManager manager(nullptr, [&] { return now; });
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        const ConnectedAccessories devices{{"a", {"Desk"}}, {"b", {"Home"}}};
        manager.updateBatteryStatus("Case: 34%", 34);
        manager.setConnectedAccessories(devices);
        QVERIFY(!tray->toolTip().contains("34%"));
        manager.selectAccessory("a");
        manager.updateBatteryStatus("Left: 82%", 82, true, "a");
        manager.rememberControlReport("a", {{Battery::Component::Left, {82, Battery::BatteryStatus::Charging}}});
        now += 299999;
        manager.selectAccessory("b");
        manager.updateBatteryStatus("Left: 14%", 14, false, "b");
        manager.rememberControlReport("b", {{Battery::Component::Left, {14, Battery::BatteryStatus::Discharging}}});
        QVERIFY(tray->toolTip().contains("Last reported: Left: 82%"));
        const auto icon = tray->icon().cacheKey();
        ++now;
        // Let the real single-shot timer remove the expired entry.
        QTRY_VERIFY_WITH_TIMEOUT(!tray->toolTip().contains("82%"), 1200);
        QVERIFY(tray->toolTip().contains("Desk\nNo battery report"));
        QCOMPARE(tray->icon().cacheKey(), icon);
        manager.selectAccessory("a");
        QVERIFY(tray->toolTip().contains("Last reported: Left: 14%"));
        manager.clearRecentReports();
        QVERIFY(!tray->toolTip().contains("14%"));
    }

    void recentReadingsAgePerComponent_data()
    {
        QTest::addColumn<QByteArray>("update");
        QTest::addColumn<QString>("remaining");
        QTest::newRow("same left level") << QByteArray("010401430201") << QString("Left: 67%");
        QTest::newRow("changed right level") << QByteArray("010201000201") << QString("Right: 0%");
        QTest::newRow("case only") << QByteArray("010801240501") << QString("Case: 36%");
    }

    void recentReadingsAgePerComponent()
    {
        QFETCH(QByteArray, update);
        QFETCH(QString, remaining);
        qint64 now = 1;
        TrayIconManager manager(nullptr, [&] { return now; });
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        const ConnectedAccessories devices{{"a", {"Desk"}}, {"b", {"Home"}}};
        DeviceInfo device;
        observe(manager, device);
        manager.setConnectedAccessories(devices);
        manager.selectAccessory("a");
        device.prepareConnection("a");
        QVERIFY(device.getBattery()->parsePacket(report("03040143020102015502010801230101")));
        now += 299'000;
        QVERIFY(device.getBattery()->parsePacket(report(update)));
        now += 1'001;
        manager.selectAccessory("b");
        manager.updateBatteryStatus("Left: 14%", 14, false, "b");
        const auto icon = tray->icon().cacheKey();
        QCOMPARE(tray->toolTip(), "Home · Active\nLeft: 14%\nDesk\nLast reported: " + remaining);
        now += 298'999;
        manager.setConnectedAccessories(devices);
        QVERIFY(tray->toolTip().endsWith("Desk\nNo battery report"));
        QCOMPARE(tray->icon().cacheKey(), icon);
    }

    void onlyAddressedControlReportsCanPopulateTheCache()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        DeviceInfo device;
        observe(manager, device);
        manager.setConnectedAccessories({{"a", {"Desk"}}, {"b", {"Home"}}});
        manager.selectAccessory("a");
        device.prepareConnection("a");
        auto *battery = device.getBattery();
        // A BLE callback already in flight may arrive during the handshake.
        QByteArray broadcast(16, char(0xff));
        broadcast[1] = char(81);
        QVERIFY(battery->parseEncryptedPacket(broadcast, true, false, false));
        manager.rememberControlReport({}, {{Battery::Component::Left, {74, Battery::BatteryStatus::Charging}}});
        manager.rememberControlReport("b", {{Battery::Component::Left, {79, Battery::BatteryStatus::Charging}}});
        manager.selectAccessory("b");
        QCOMPARE(tray->toolTip(), "Home\nNo battery report\nDesk\nNo battery report");
        manager.selectAccessory("a");
        QVERIFY(battery->parsePacket(report("02040143020108012f0101")));
        QVERIFY(!battery->parsePacket(report("010401ff0201")));
        QVERIFY(battery->parsePacket(report("010401ff0401")));
        manager.selectAccessory("b");
        QVERIFY(tray->toolTip().endsWith("Desk\nLast reported: Case: 47%"));
        manager.selectAccessory("a");
        QVERIFY(battery->parsePacket(report("010101160201")));
        manager.selectAccessory("b");
        QVERIFY(tray->toolTip().endsWith("Desk\nLast reported: Headset: 22%"));
        manager.selectAccessory("a");
        QVERIFY(battery->parsePacket(report("010801640201")));
        manager.selectAccessory("b");
        QVERIFY(tray->toolTip().endsWith("Desk\nLast reported: Case: 100%"));
        manager.selectAccessory("a");
        QVERIFY(battery->parsePacket(report("010801ff0001")));
        manager.selectAccessory("b");
        QVERIFY(tray->toolTip().endsWith("Desk\nNo battery report"));
    }

    void duplicateAndUntrustedNamesRemainDistinctPlainText()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        manager.setConnectedAccessories({{"a", {"My pods"}}, {"b", {"My pods"}},
                                         {"c", {"<b>Hi</b>\n\tNew line\u202e"}},
                                         {"d", {"AA-BB-CC-DD-EE-FF"}}, {"e", {QString(2000, 'X')}}});
        manager.selectAccessory("b");
        manager.updateBatteryStatus("Left: 10%", 10, false, "b");
        const auto text = tray->toolTip();
        QVERIFY(text.startsWith("My pods #2 · Active"));
        QVERIFY(text.contains("My pods #1\n"));
        QVERIFY(!text.contains("<b>"));
        QVERIFY(!text.contains(QChar(0x202e)));
        QVERIFY(!text.contains("AA-BB"));
        QVERIFY(text.contains("Headphones\n"));
        QVERIFY(text.size() < 300);
        QCOMPARE(text.count('\n'), 9);
    }

    void connectionMenuNamesEveryTargetAndKeepsItsRevision()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray && tray->contextMenu());
        auto current = [tray]() -> QAction * {
            for (auto *action : tray->contextMenu()->actions())
                if (action->objectName() == "bluetoothAction")
                    return action;
            return nullptr;
        };
        QSignalSpy requests(&manager, &TrayIconManager::connectionRequested);
        QVERIFY(!current());
        manager.setConnectionMenu(true, {"A&B"}, 1);
        QPointer<QAction> single = current();
        QVERIFY(single && !single->menu());
        QCOMPARE(single->text(), "Connect A&&B");
        single->trigger();
        QCOMPARE(requests.size(), 1);
        QVERIFY(requests.last()[0].toBool());
        QCOMPARE(requests.last()[1].toInt(), 0);
        QCOMPARE(requests.last()[2].toULongLong(), 1);
        manager.setConnectionMenu(false, {"A&B #1", "A&B #2"}, 2);
        QVERIFY(current() && current()->menu());
        QVERIFY(!single || !single->isEnabled());
        QPointer<QMenu> submenu = current()->menu();
        QCOMPARE(submenu->title(), "Disconnect headphones");
        QCOMPARE(submenu->actions().size(), 2);
        QCOMPARE(submenu->actions().at(1)->text(), "A&&B #2");
        // Submitting a command can immediately remove the triggering menu.
        connect(&manager, &TrayIconManager::connectionRequested, &manager, [&] {
            manager.setConnectionMenu(false, {}, 3);
        });
        submenu->actions().at(1)->trigger();
        QVERIFY(!current());
        QCOMPARE(requests.size(), 2);
        QVERIFY(!requests.last()[0].toBool());
        QCOMPARE(requests.last()[1].toInt(), 1);
        QCOMPARE(requests.last()[2].toULongLong(), 2);
        QTRY_VERIFY(single.isNull() && submenu.isNull());
        manager.setConnectionMenu(true, {}, 3, true);
        QVERIFY(current() && !current()->isEnabled());
        QCOMPARE(current()->text(), "Connecting headphones…");
        manager.setConnectionMenu(false, {}, 4, true);
        QVERIFY(current() && !current()->isEnabled());
        QCOMPARE(current()->text(), "Disconnecting headphones…");
        manager.setConnectionMenu(false, {"Home"}, 4);
        QVERIFY(current() && !current()->menu());
        QCOMPARE(current()->text(), "Disconnect Home");
    }

    void controlsMenuChoosesExactlyOneConnectedPeerAndCanRetry()
    {
        AccessoryControls controls;
        TrayIconManager manager;
        manager.attachControlMenu(controls);
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray && tray->contextMenu());
        auto *menu = tray->contextMenu()->findChild<QMenu *>("controlTargets");
        auto *retry = tray->contextMenu()->findChild<QAction *>("retryControls");
        QVERIFY(menu && retry && !retry->isVisible() && !menu->menuAction()->isVisible());
        QSignalSpy opened(&controls, &AccessoryControls::openRequested);
        ConnectedAccessories peers{{"a", {"A&B"}}, {"b", {"A&B"}}, {"c", {"A&B #1"}}};
        controls.update(peers, "b");
        QVERIFY(menu->menuAction()->isVisible());
        const auto actions = menu->actions();
        QCOMPARE(actions.size(), 3);
        QCOMPARE(actions[0]->text(), "A&&B #2");
        QCOMPARE(actions[1]->text(), "A&&B #3");
        QCOMPARE(actions[2]->text(), "A&&B #1");
        QVERIFY(!actions[1]->isEnabled() && actions[1]->isChecked());
        actions[0]->trigger();
        QCOMPARE(opened.size(), 2);
        QCOMPARE(controls.target(), "a");
        QVERIFY(!actions[0]->isEnabled() && actions[0]->isChecked());
        QVERIFY(actions[1]->isEnabled() && !actions[1]->isChecked());
        controls.failed("a");
        QVERIFY(retry->isVisible());
        retry->trigger();
        QCOMPARE(opened.size(), 3);
        QVERIFY(!retry->isVisible());
        peers.remove("a");
        peers.remove("b");
        controls.update(peers, "a");
        QVERIFY(!menu->menuAction()->isVisible());
        QCOMPARE(controls.target(), "c");
        controls.failed("c");
        QVERIFY(retry->isVisible());
        controls.update({}, {});
        QVERIFY(menu->actions().isEmpty() && !retry->isVisible());
    }

    void forbiddenOffActionKeepsTheReportedCheckAndCannotSend()
    {
        using AirpodsTrayApp::Enums::NoiseControlMode;
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray && tray->contextMenu());
        QMap<int, QAction *> modes;
        for (auto *action : tray->contextMenu()->actions())
            if (action->data().isValid())
                modes.insert(action->data().toInt(), action);
        QCOMPARE(modes.keys(), QList<int>({0, 1, 2, 3}));
        auto *off = modes[0];
        manager.updateNoiseControlState(NoiseControlMode::Off);
        manager.updateAvailableControls(true, true, false, false);
        QVERIFY(off->isVisible() && off->isChecked() && !off->isEnabled());
        QVERIFY(modes[1]->isEnabled() && modes[2]->isEnabled());
        QVERIFY(!modes[3]->isVisible() && !modes[3]->isEnabled());
        QSignalSpy requests(&manager, &TrayIconManager::noiseControlChanged);
        off->trigger();
        QCOMPARE(requests.count(), 0);
        manager.updateAvailableControls(true, true, true, true);
        QVERIFY(off->isEnabled() && off->isChecked());
        QVERIFY(modes[3]->isVisible() && modes[3]->isEnabled());
        manager.updateAvailableControls(false, true, true, true);
        for (auto *action : modes)
            QVERIFY(!action->isEnabled());
    }

    void switchingDevicesClearsTheNoiseSelection()
    {
        using AirpodsTrayApp::Enums::NoiseControlMode;
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray && tray->contextMenu());
        const auto actions = tray->contextMenu()->actions();
        auto checkedModes = [&actions] {
            QList<int> result;
            for (const auto *action : actions)
                if (action->isChecked() && action->data().isValid())
                    result.append(action->data().toInt());
            return result;
        };

        manager.updateNoiseControlState(NoiseControlMode::Adaptive);
        QCOMPARE(checkedModes(), QList<int>({3}));
        manager.updateNoiseControlState(std::nullopt);
        QVERIFY(checkedModes().isEmpty());
        manager.updateNoiseControlState(NoiseControlMode::Off);
        QCOMPARE(checkedModes(), QList<int>({0}));
    }

    void themeIsOptInAndRedrawsWithoutAnotherBatteryPacket()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        QSignalSpy changes(&manager, &TrayIconManager::trayUsesThemeColorChanged);
        QVERIFY(!manager.trayUsesThemeColor());
        manager.updateBatteryStatus("Max 100%", 100);
        const auto key = tray->icon().cacheKey();
        changeTheme(Qt::black);
        QCOMPARE(tray->icon().cacheKey(), key);
        QCOMPARE(foreground(tray), QColor(Qt::white));
        manager.setTrayUsesThemeColor(true);
        manager.setTrayUsesThemeColor(true);
        QCOMPARE(changes.count(), 1);
        QCOMPARE(foreground(tray), QColor(Qt::black));
        saveSample(tray->icon().pixmap(64).toImage(), "theme-100");
        changeTheme(Qt::darkBlue);
        QCOMPARE(foreground(tray), QColor(Qt::darkBlue));
        manager.setTrayUsesThemeColor(false);
        QCOMPARE(changes.count(), 2);
        QCOMPARE(foreground(tray), QColor(Qt::white));
        QVERIFY(tray->toolTip().endsWith("Max 100%"));
    }

    void themeChangeCannotResurrectADisconnectedAccessory()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        const auto initial = tray->icon().pixmap(32).toImage();
        manager.updateBatteryStatus("Max 42%", 42);
        manager.resetTrayIcon();
        manager.setTrayUsesThemeColor(true);
        changeTheme(Qt::darkGreen);
        QCOMPARE(tray->icon().pixmap(32).toImage(), initial);
        QVERIFY(tray->toolTip().isEmpty());
        manager.updateBatteryStatus("Left 42%", 42);
        QCOMPARE(foreground(tray), QColor(Qt::darkGreen));
    }

    void activationAndContextClicksStaySeparate()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        QSignalSpy opens(&manager, &TrayIconManager::trayClicked);
        tray->activated(QSystemTrayIcon::Context);
        QCOMPARE(opens.count(), 0);
        tray->activated(QSystemTrayIcon::Trigger);
        QCOMPARE(opens.count(), 1);
    }

    void everyPercentageFitsWithRoomForAntialiasing()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        int clipped = 0;
        int small = 0;
        for (int value = 0; value <= 100; ++value) {
            // Do not reparse numbers from the localized tooltip to choose what to paint.
            manager.updateBatteryStatus("Case 31% · Headphones 90%", value);
            const QImage image = tray->icon().pixmap(64).toImage();
            if (value == 0 || value == 8 || value == 42 || value == 99 || value == 100)
                saveSample(image, QString("white-%1").arg(value, 3, 10, QChar('0')));
            const QRect area = paintedArea(image);
            QVERIFY(!area.isEmpty());
            if (!image.rect().adjusted(1, 1, -1, -1).contains(area))
                ++clipped;
            if (image.width() < 64 || area.height() < 18)
                ++small;
        }
        QCOMPARE(clipped, 0);
        QCOMPARE(small, 0);
    }

    void everyChargingPercentageFitsAndRemainsVisibleWhenScaled()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        for (int value = 0; value <= 100; ++value) {
            manager.updateBatteryStatus("Headphones", value, true);
            const auto image = tray->icon().pixmap(64).toImage();
            QVERIFY(image.rect().adjusted(1, 1, -1, -1).contains(paintedArea(image)));
            for (int size : {16, 22, 24, 32}) {
                const auto scaled = tray->icon().pixmap(size).toImage();
                const auto bolt = scaled.copy(0, 0, size, size / 4);
                const auto digits = scaled.copy(0, size / 3, size, size * 2 / 3);
                QVERIFY(!paintedArea(bolt).isEmpty());
                QVERIFY(paintedArea(digits).height() >= size / 4);
            }
            if (value == 100)
                saveSample(image, "charging-100");
        }
    }

    void identicalLevelsOnlyRefreshTheTooltip()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        manager.updateBatteryStatus("Left 0%", 0);
        const auto key = tray->icon().cacheKey();
        manager.updateBatteryStatus("Right 0%", 0);
        QVERIFY(tray->toolTip().endsWith("Right 0%"));
        QCOMPARE(tray->icon().cacheKey(), key);
        manager.updateBatteryStatus("Right 1%", 1);
        QVERIFY(tray->icon().cacheKey() != key);
    }

    void chargeChangesAtTheSameLevelRemainVisibleWithOrWithoutThemeColors()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        manager.updateBatteryStatus("Left 42%", 42);
        const auto plain = tray->icon().pixmap(64).toImage();
        manager.updateBatteryStatus("Left 42%", 42, true);
        const auto charged = tray->icon().pixmap(64).toImage();
        QVERIFY(paintedArea(charged).top() < paintedArea(plain).top());
        QCOMPARE(foreground(tray), QColor(Qt::white));
        QVERIFY(tray->toolTip().contains("Charging"));
        const auto key = tray->icon().cacheKey();
        manager.updateBatteryStatus("Left 42%", 42, true);
        QCOMPARE(tray->icon().cacheKey(), key);
        manager.setTrayUsesThemeColor(true);
        auto palette = QApplication::palette();
        palette.setColor(QPalette::WindowText, Qt::black);
        palette.setColor(QPalette::Window, Qt::white);
        QApplication::setPalette(palette);
        QCoreApplication::processEvents();
        const auto darkInk = foreground(tray);
        QVERIFY(darkInk.green() > darkInk.red());
        QVERIFY(darkInk.lightness() < 128);
        saveSample(tray->icon().pixmap(64).toImage(), "charging-light");
        palette.setColor(QPalette::WindowText, Qt::white);
        palette.setColor(QPalette::Window, Qt::black);
        QApplication::setPalette(palette);
        QCoreApplication::processEvents();
        const auto lightInk = foreground(tray);
        QVERIFY(lightInk.green() > lightInk.red());
        QVERIFY(lightInk.lightness() > 128);
        saveSample(tray->icon().pixmap(64).toImage(), "charging-dark");
        manager.updateBatteryStatus("Left 42%", 42, false);
        QCOMPARE(tray->icon().pixmap(64).toImage(), plain);
        QVERIFY(!tray->toolTip().contains("Charging"));
    }

    void invalidReadingsRestoreTheFallbackAndClearTheTooltip()
    {
        TrayIconManager manager;
        auto *tray = manager.findChild<QSystemTrayIcon *>();
        QVERIFY(tray);
        const auto initial = tray->icon().pixmap(32).toImage();
        QVERIFY(!initial.isNull());
        for (int level : {-1, 101, 127, 255}) {
            manager.updateBatteryStatus("Max", 100);
            manager.updateBatteryStatus("Unknown", level);
            QVERIFY(tray->toolTip().isEmpty());
            QCOMPARE(tray->icon().pixmap(32).toImage(), initial);
        }
    }

    void contextMenuCannotOutliveItsManager()
    {
        QPointer<QMenu> menu;
        {
            TrayIconManager manager;
            auto *tray = manager.findChild<QSystemTrayIcon *>();
            QVERIFY(tray);
            menu = tray->contextMenu();
            QVERIFY(menu);
        }
        QVERIFY(menu.isNull());
    }
};

QTEST_MAIN(TrayIconTest)
#include "trayicon_test.moc"
