#include <QProcess>
#include <QSettings>
#include <QTemporaryDir>
#include <QtTest>
#include "fakebluez.hpp"
#include "panelprotocol.hpp"

using namespace FakeBluezData;

class WindowTest : public QObject
{
    Q_OBJECT

    static bool waitForWindow(QProcess &app, const QByteArray &message)
    {
        QDeadlineTimer timeout(10'000);
        QByteArray output;
        while (!timeout.hasExpired() && app.state() != QProcess::NotRunning) {
            output += app.readAll();
            if (output.contains(message))
                return true;
            app.waitForReadyRead(timeout.remainingTime());
        }
        output += app.readAll();
        qWarning().noquote() << output;
        return false;
    }

private slots:
    void launch_data()
    {
        QTest::addColumn<QStringList>("arguments");
        QTest::addColumn<bool>("tray");
        QTest::addColumn<bool>("visible");
        QTest::newRow("default") << QStringList{} << true << true;
        QTest::newRow("tray-only") << QStringList{"--hide"} << true << false;
        QTest::newRow("window-only") << QStringList{"--no-tray-icon"} << false << true;
        QTest::newRow("panel") << QStringList{"--no-tray-icon", "--hide"} << false << false;
        QTest::newRow("minimized") << QStringList{"--start-minimized", "--no-tray-icon"} << false << false;
    }

    void launch()
    {
        QFETCH(QStringList, arguments);
        QFETCH(bool, tray);
        QFETCH(bool, visible);
        QVERIFY(qEnvironmentVariableIsSet("LIBREPODS_PRIVATE_TEST_BUS"));
        QTemporaryDir tmp;
        QVERIFY(tmp.isValid());
        const QString bin = QCoreApplication::applicationDirPath();
        auto env = QProcessEnvironment::systemEnvironment();
        for (const auto *name : {"HOME", "XDG_RUNTIME_DIR", "XDG_CONFIG_HOME", "XDG_DATA_HOME", "XDG_CACHE_HOME"})
            env.insert(name, tmp.path());
        env.insert("QT_QPA_PLATFORM", "offscreen");
        env.insert("QT_QUICK_BACKEND", "software");
        env.insert("QT_QUICK_CONTROLS_STYLE", "Basic");
        env.insert("PULSE_SERVER", "unix:" + tmp.filePath("no-audio"));
        env.insert("DBUS_SYSTEM_BUS_ADDRESS", env.value("DBUS_SESSION_BUS_ADDRESS"));
        env.remove("PHONE_MAC_ADDRESS");
        QSettings settings(tmp.filePath("AirPodsTrayApp/AirPodsTrayApp.conf"), QSettings::IniFormat);
        settings.setValue("window/startHidden", true);
        settings.setValue("tray/useThemeColor", true);
        if (!tray)
            settings.setValue("battery/shareWithPanels", true);
        settings.sync();
        QCOMPARE(settings.status(), QSettings::NoError);

        QProcess desktop;
        desktop.setProcessEnvironment(env);
        desktop.setProcessChannelMode(QProcess::MergedChannels);
        arguments.prepend("--debug");
        desktop.start(bin + "/librepods", arguments);
        QVERIFY(desktop.waitForStarted());
        const auto expected = QByteArray("Tray enabled ") + (tray ? "true" : "false")
            + " Window visible " + (visible ? "true" : "false");
        QVERIFY(waitForWindow(desktop, expected));

        QProcess command;
        command.setProcessEnvironment(env);
        command.start(bin + "/librepods-ctl", {"status", "--json"});
        QVERIFY(command.waitForFinished(5'000));
        QCOMPARE(command.exitCode(), tray ? 1 : 0);
        const auto output = command.readAllStandardOutput();
        if (tray)
            QVERIFY(output.isEmpty()); // No opt-in by default.
        else
            QCOMPARE(QJsonDocument::fromJson(output).object().toVariantMap(), Panel::batteryInfo({}));
        for (const auto &name : {"connect", "disconnect"}) {
            command.start(bin + "/librepods-ctl", {name});
            QVERIFY(command.waitForFinished(5'000));
            QCOMPARE(command.exitCode(), 1);
            QVERIFY(command.readAllStandardError().contains("not queued"));
        }

        if (visible) {
            // Both window and tray builds use the same nonblocking request.
            // No host Bluetooth devices or audio transports are involved.
            qDBusRegisterMetaType<BluezInterfaces>();
            qDBusRegisterMetaType<ManagedObjectList>();
            auto bus = QDBusConnection::sessionBus();
            FakeBluez bluez;
            auto &props = bluez.devices[QDBusObjectPath(devicePath)][deviceInterface];
            props = {{"Address", address}, {"Name", "Test Buds"}, {"UUIDs", QStringList{uuid}},
                     {"Connected", false}, {"Paired", true}, {"Blocked", false}};
            FakeDevice pair(props);
            pair.busy = true;
            QVERIFY(bus.registerObject("/", &bluez, QDBusConnection::ExportAllSlots | QDBusConnection::ExportAllSignals));
            QVERIFY(bus.registerObject(devicePath, &pair, QDBusConnection::ExportAllSlots));
            QVERIFY(bus.registerService("org.bluez"));
            QTRY_VERIFY(bluez.queries > 0);
            QVERIFY(waitForWindow(desktop, "Bluetooth action count 1"));
            command.start(bin + "/librepods-ctl", {"connect"});
            // A blocking BlueZ call would deadlock here until the test resumes.
            QVERIFY(command.waitForFinished(5'000));
            QCOMPARE(command.exitCode(), 0);
            QCOMPARE(pair.connects, 0);
            command.start(bin + "/librepods-ctl", {"connect"});
            QVERIFY(command.waitForFinished(5'000));
            QCOMPARE(command.exitCode(), 1);
            QTRY_COMPARE(pair.connects, 1);
            QTRY_VERIFY(bluez.queries >= 2);
            QVERIFY(waitForWindow(desktop, "Bluetooth action count 1"));
            QCOMPARE(pair.disconnects, 0);
            QVERIFY(pair.profiles.isEmpty());
            QVERIFY(bus.unregisterService("org.bluez"));
            QVERIFY(waitForWindow(desktop, "Bluetooth action count 0"));
        }

        // The desktop is running but no accessory has reported its mode. A
        // shortcut cannot claim success based on the default control selection.
        command.start(bin + "/librepods-ctl", {"noise:cycle", "transparency", "anc"});
        QVERIFY(command.waitForFinished(5'000));
        QCOMPARE(command.exitStatus(), QProcess::NormalExit);
        QCOMPARE(command.exitCode(), 1);
        QVERIFY(command.readAllStandardError().contains("mode report"));
        QVERIFY(desktop.state() == QProcess::Running);

        command.start(bin + "/librepods-ctl", {"show"});
        QVERIFY(command.waitForFinished(5'000));
        QCOMPARE(command.exitStatus(), QProcess::NormalExit);
        QCOMPARE(command.exitCode(), 0);
        if (!visible)
            QVERIFY(waitForWindow(desktop, "Window visible true"));

        // A second invocation must reach the same controller and exit.
        command.start(bin + "/librepods", QStringList{});
        QVERIFY(command.waitForFinished(5'000));
        QCOMPARE(command.exitStatus(), QProcess::NormalExit);
        QCOMPARE(command.exitCode(), 0);
        QCOMPARE(desktop.state(), QProcess::Running);
        desktop.terminate();
        QVERIFY(desktop.waitForFinished(5'000));
        QTRY_VERIFY(!QDBusConnection::sessionBus().interface()->isServiceRegistered(Panel::service).value());
        settings.sync();
        QVERIFY(settings.value("window/startHidden").toBool());
        QVERIFY(settings.value("tray/useThemeColor").toBool());
    }
};

QTEST_GUILESS_MAIN(WindowTest)
#include "window_test.moc"
