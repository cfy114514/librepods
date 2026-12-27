#include "fakebluez.hpp"
#include "accessorycontrols.hpp"
#include "logger.h"
#include <QtTest>

Q_LOGGING_CATEGORY(librepods, "librepods")

using namespace FakeBluezData;

class FakeBatteryManager : public QObject, protected QDBusContext
{
    Q_OBJECT
    Q_CLASSINFO("D-Bus Interface", "org.bluez.BatteryProviderManager1")
public:
    QStringList registered;
    QStringList unregistered;
    bool deny = false;
    QList<int> levels;

public slots:
    void RegisterBatteryProvider(const QDBusObjectPath &path)
    {
        registered.append(path.path());
        if (deny)
            sendErrorReply("org.bluez.Error.NotPermitted", "Test refusal");
    }
    void UnregisterBatteryProvider(const QDBusObjectPath &path)
    {
        unregistered.append(path.path());
    }
    void recordChange(const QString &interface, const QVariantMap &changed, const QStringList &)
    {
        if (interface == "org.bluez.BatteryProvider1" && changed.contains("Percentage"))
            levels.append(changed["Percentage"].toInt());
    }
};

class BluetoothMonitorTest : public QObject
{
    Q_OBJECT
private slots:
    void cleanup()
    {
        QDBusConnection::disconnectFromBus("test-bluez");
    }

    void discoversAndControlsOnlyKnownAccessories()
    {
        // This test runs under dbus-run-session and never touches the system bus.
        auto bus = QDBusConnection::connectToBus(QDBusConnection::SessionBus, "test-bluez");
        QVERIFY(bus.isConnected());
        BluetoothMonitor monitor(nullptr, QDBusConnection::sessionBus());
        QSignalSpy connected(&monitor, &BluetoothMonitor::deviceConnected);
        QSignalSpy disconnected(&monitor, &BluetoothMonitor::deviceDisconnected);

        FakeBluez bluez;
        const auto path = QDBusObjectPath(devicePath);
        auto &props = bluez.devices[path][deviceInterface];
        props = {{"Address", address}, {"Name", "Test Max"}, {"Connected", true}};
        FakeDevice device(props);
        QVERIFY(bus.registerObject("/", &bluez, QDBusConnection::ExportAllSlots | QDBusConnection::ExportAllSignals));
        QVERIFY(bus.registerObject(devicePath, &device, QDBusConnection::ExportAllSlots));
        QVERIFY(bus.registerService("org.bluez"));

        monitor.checkAlreadyConnectedDevices();
        QTRY_COMPARE(bluez.queries, 1);
        QVERIFY(!monitor.requestConnection({}, true));
        QVERIFY(!monitor.requestConnection(address, false));
        QCOMPARE(connected.size(), 0);

        // BlueZ can publish UUIDs later than Connected.
        const QString sinkUuid = "0000110b-0000-1000-8000-00805f9b34fb";
        props["UUIDs"] = QStringList{uuid, sinkUuid};
        auto changed = QDBusMessage::createSignal(devicePath, "org.freedesktop.DBus.Properties", "PropertiesChanged");
        changed << deviceInterface << QVariantMap{{"UUIDs", QStringList{uuid}}} << QStringList{};
        QVERIFY(bus.send(changed));
        QTRY_COMPARE(connected.size(), 1);
        QCOMPARE(connected.first().at(0).toString(), address);
        QCOMPARE(connected.first().at(1).toString(), "Test Max");
        monitor.requestAudioProfile({});
        monitor.requestAudioProfile(address);
        QTRY_COMPARE(device.profiles, QStringList{sinkUuid});
        QVERIFY(!monitor.requestConnection("11:22:33:44:55:66", false));
        QVERIFY(monitor.requestConnection(address, false));
        QVERIFY(!monitor.requestConnection(address, false));
        QTRY_COMPARE(disconnected.size(), 1);
        QCOMPARE(device.disconnects, 1);
        QVERIFY(monitor.requestConnection(address, true));
        QVERIFY(!monitor.requestConnection(address, true));
        QTRY_COMPARE(connected.size(), 2);
        QCOMPARE(device.connects, 1);

        bluez.devices.clear();
        emit bluez.InterfacesRemoved(path, {deviceInterface});
        QTRY_COMPARE(disconnected.size(), 2);
        QVERIFY(!monitor.requestConnection(address, true));

        // BlueZ can recreate the device already connected, with no subsequent
        // PropertiesChanged. Its InterfacesAdded signal must work on Qt 6.4.
        bluez.devices[path][deviceInterface] = {
            {"Address", address}, {"Connected", true}, {"UUIDs", QStringList{uuid}}
        };
        emit bluez.InterfacesAdded(path, bluez.devices.value(path));
        QTRY_COMPARE(connected.size(), 3);
        QCOMPARE(connected.last().at(0).toString(), address);
    }

    void systemReadingsFollowOnlyConnectedAccessoriesWithoutSharing()
    {
        auto bus = QDBusConnection::connectToBus(QDBusConnection::SessionBus, "test-bluez");
        QVERIFY(bus.isConnected());
        BluetoothMonitor monitor(nullptr, QDBusConnection::sessionBus());
        QSignalSpy changed(&monitor, &BluetoothMonitor::connectedAccessoriesChanged);
        QSignalSpy connected(&monitor, &BluetoothMonitor::deviceConnected);
        QSignalSpy disconnected(&monitor, &BluetoothMonitor::deviceDisconnected);
        const QDBusObjectPath first(devicePath);
        const QDBusObjectPath second("/org/bluez/hci0/dev_11_22_33_44_55_66");
        const QDBusObjectPath other("/org/bluez/hci1/dev_12_34_56_78_90_AB");
        const QString secondId("11:22:33:44:55:66");
        const QString native("org.bluez.Battery1");
        FakeBluez bluez;
        bluez.devices[first][deviceInterface] = {{"Address", address.toLower()}, {"Name", "Headphones"},
            {"Alias", "Office"}, {"Connected", true}, {"UUIDs", QStringList{uuid}}};
        bluez.devices[first][native] = {{"Percentage", QVariant::fromValue<uchar>(0)}};
        bluez.devices[second][deviceInterface] = {{"Address", secondId}, {"Name", "Home"},
            {"Connected", true}, {"UUIDs", QStringList{uuid}}};
        bluez.devices[second][native] = {{"Source", "LibrePods"}, {"Percentage", QVariant::fromValue<uchar>(98)}};
        bluez.devices[other][deviceInterface] = {{"Address", "12:34:56:78:90:AB"},
            {"Connected", true}, {"Name", "Mouse"}};
        bluez.devices[other][native] = {{"Percentage", QVariant::fromValue<uchar>(100)}};
        QVERIFY(bus.registerObject("/", &bluez, QDBusConnection::ExportAllSlots | QDBusConnection::ExportAllSignals));
        QVERIFY(bus.registerService("org.bluez"));
        monitor.checkAlreadyConnectedDevices();
        QTRY_COMPARE(connected.size(), 2);
        const auto &devices = monitor.connectedAccessories();
        QCOMPARE(changed.size(), 1);
        QCOMPARE(devices.size(), 2);
        QCOMPARE(devices.value(address).name, "Office");
        QCOMPARE(devices.value(address).systemBattery, 0);
        QCOMPARE(devices.value(secondId).name, "Home");
        QCOMPARE(devices.value(secondId).systemBattery, -1); // Not a second source for our own value.

        auto send = [&](const QDBusObjectPath &path, const QString &interface,
                        const QVariantMap &values, const QStringList &removed = {}) {
            auto &properties = bluez.devices[path][interface];
            properties.insert(values);
            for (const auto &key : removed)
                properties.remove(key);
            auto event = QDBusMessage::createSignal(path.path(), "org.freedesktop.DBus.Properties", "PropertiesChanged");
            event << interface << values << removed;
            return bus.send(event);
        };
        QVERIFY(send(other, native, {{"Percentage", QVariant::fromValue<uchar>(4)}}));
        QVERIFY(send(second, native, {{"Percentage", QVariant::fromValue<uchar>(6)}}));
        QVERIFY(send(first, native, {{"Percentage", QVariant::fromValue<uchar>(0)}}));
        QVERIFY(send(first, native, {{"Percentage", QVariant::fromValue<uchar>(100)}}));
        QTRY_COMPARE(devices.value(address).systemBattery, 100);
        QCOMPARE(changed.size(), 2);
        QCOMPARE(devices.value(secondId).systemBattery, -1);
        // Percentage bursts never need a GetManagedObjects round trip.
        QCOMPARE(bluez.queries, 1);
        for (const auto &invalid : {QVariant::fromValue<uchar>(255), QVariant(-1), QVariant("86"), QVariant(true)}) {
            QVERIFY(send(first, native, {{"Percentage", invalid}}));
            QTRY_COMPARE(devices.value(address).systemBattery, -1);
            QVERIFY(send(first, native, {{"Percentage", QVariant::fromValue<uchar>(36)}}));
            QTRY_COMPARE(devices.value(address).systemBattery, 36);
        }
        QVERIFY(send(first, native, {}, {"Percentage"}));
        QTRY_COMPARE(devices.value(address).systemBattery, -1);
        QCOMPARE(bluez.queries, 1);
        QVERIFY(send(second, native, {{"Source", "BAS"}, {"Percentage", QVariant::fromValue<uchar>(82)}}));
        QTRY_COMPARE(devices.value(secondId).systemBattery, 82);
        QVERIFY(send(second, deviceInterface, {{"Name", "Train"}}));
        QTRY_COMPARE(devices.value(secondId).name, "Train");
        QCOMPARE(connected.size(), 2);
        bluez.devices[second].remove(native);
        emit bluez.InterfacesRemoved(second, {native});
        QTRY_COMPARE(devices.value(secondId).systemBattery, -1);
        bluez.devices[second][native] = {{"Percentage", QVariant::fromValue<uchar>(72)}};
        emit bluez.InterfacesAdded(second, {{native, bluez.devices[second][native]}});
        QTRY_COMPARE(devices.value(secondId).systemBattery, 72);
        QVERIFY(send(second, deviceInterface, {{"Connected", false}}));
        QTRY_COMPARE(disconnected.size(), 1);
        QCOMPARE(devices.size(), 1);
        QVERIFY(devices.contains(address));
        QVERIFY(send(second, native, {{"Percentage", QVariant::fromValue<uchar>(12)}}));
        QVERIFY(send(first, native, {{"Percentage", QVariant::fromValue<uchar>(41)}}));
        QTRY_COMPARE(devices.value(address).systemBattery, 41);
        QCOMPARE(devices.size(), 1);
        QCOMPARE(connected.size(), 2);
    }

    void explicitRequestsRequireCurrentPairingAndExactlyTheChosenTarget()
    {
        auto bus = QDBusConnection::connectToBus(QDBusConnection::SessionBus, "test-bluez");
        QVERIFY(bus.isConnected());
        BluetoothMonitor monitor(nullptr, QDBusConnection::sessionBus());
        QSignalSpy failed(&monitor, &BluetoothMonitor::connectionFailed);
        FakeBluez bluez;
        const QDBusObjectPath first(devicePath);
        const QDBusObjectPath second("/org/bluez/hci0/dev_11_22_33_44_55_66");
        const QString secondId("11:22:33:44:55:66");
        auto pair = [](const QString &mac) {
            return QVariantMap{{"Address", mac}, {"Alias", "Train"}, {"Connected", false}, {"Blocked", false},
                               {"Paired", true}, {"UUIDs", QStringList{uuid.toUpper()}}};
        };
        auto &firstProps = bluez.devices[first][deviceInterface];
        firstProps = pair(address);
        auto &secondProps = bluez.devices[second][deviceInterface];
        secondProps = pair(secondId);
        secondProps["Paired"] = false;
        FakeDevice desk(firstProps), other(secondProps);
        QVERIFY(bus.registerObject("/", &bluez, QDBusConnection::ExportAllSlots | QDBusConnection::ExportAllSignals));
        QVERIFY(bus.registerObject(first.path(), &desk, QDBusConnection::ExportAllSlots));
        QVERIFY(bus.registerObject(second.path(), &other, QDBusConnection::ExportAllSlots));
        QVERIFY(bus.registerService("org.bluez"));
        auto notify = [&bus](const QDBusObjectPath &path, const QString &key) {
            auto change = QDBusMessage::createSignal(path.path(), "org.freedesktop.DBus.Properties", "PropertiesChanged");
            change << deviceInterface << QVariantMap{} << QStringList{key};
            return bus.send(change);
        };
        monitor.checkAlreadyConnectedDevices();
        QTRY_COMPARE(monitor.connectionNames(), QStringList{"Train"});
        QVERIFY(monitor.offersConnect());
        QVERIFY(!monitor.requestOnlyChoice(false));
        const auto original = monitor.connectionRevision();
        bluez.delayQuery = true;
        monitor.checkAlreadyConnectedDevices();
        QTRY_COMPARE(bluez.delayed.type(), QDBusMessage::MethodCallMessage);
        QVERIFY(!monitor.requestOnlyChoice(true));
        bluez.delayQuery = false;
        QVERIFY(bus.send(bluez.delayed.createErrorReply("org.bluez.Error.Failed", "No snapshot")));
        QTRY_VERIFY_WITH_TIMEOUT(monitor.connectionNames().isEmpty(), 650);
        QVERIFY(!monitor.requestOnlyChoice(true));
        monitor.checkAlreadyConnectedDevices();
        QTRY_COMPARE(monitor.connectionNames().size(), 1);
        QVERIFY(!monitor.requestChoice(true, 0, original));
        firstProps["Blocked"] = true;
        QVERIFY(notify(first, "Blocked"));
        QTRY_VERIFY(monitor.connectionNames().isEmpty());
        QVERIFY(!monitor.requestOnlyChoice(true));
        firstProps["Blocked"] = false;
        secondProps["Paired"] = true;
        QVERIFY(notify(second, "Paired"));
        QTRY_COMPARE(monitor.connectionNames(), (QStringList{"Train #1", "Train #2"}));
        QVERIFY(!monitor.requestOnlyChoice(true));
        QVERIFY(!monitor.requestChoice(true, 0, original));
        const auto current = monitor.connectionRevision();
        QVERIFY(!monitor.requestChoice(true, -1, current));
        QVERIFY(!monitor.requestChoice(true, 2, current));
        QVERIFY(!monitor.requestChoice(false, 0, current));
        QCOMPARE(other.connects + desk.connects, 0);
        // The first sorted label belongs to the second D-Bus object.
        QVERIFY(monitor.requestChoice(true, 0, current));
        QVERIFY(monitor.connectionPending() && monitor.offersConnect());
        QVERIFY(!monitor.requestChoice(true, 0, current));
        QVERIFY(!monitor.requestChoice(true, 1, current));
        QVERIFY(monitor.connectionNames().isEmpty());
        QTRY_COMPARE(monitor.connectedAccessories().keys(), QStringList{secondId});
        QVERIFY(!monitor.connectionPending());
        QCOMPARE(other.connects, 1);
        QCOMPARE(desk.connects, 0);
        QVERIFY(!monitor.offersConnect());
        QVERIFY(!monitor.requestOnlyChoice(true));
        QVERIFY(monitor.requestOnlyChoice(false));
        QVERIFY(monitor.connectionPending() && !monitor.offersConnect());
        QVERIFY(!monitor.requestOnlyChoice(false));
        QTRY_COMPARE(monitor.connectionNames().size(), 2);
        QCOMPARE(other.disconnects, 1);
        QCOMPARE(desk.disconnects, 0);
        // Do not trust a service cached from before a re-pair or service refresh.
        secondProps.remove("UUIDs");
        QVERIFY(notify(second, "UUIDs"));
        QTRY_COMPARE(monitor.connectionNames().size(), 1);
        desk.busy = true;
        QVERIFY(monitor.requestOnlyChoice(true));
        QTRY_COMPARE(failed.size(), 1);
        QVERIFY(failed.first().first().toBool());
        QTRY_COMPARE(monitor.connectionNames().size(), 1);
        QVERIFY(!monitor.connectionPending());
        QVERIFY(monitor.connectedAccessories().isEmpty());
        desk.busy = false;
        QVERIFY(monitor.requestOnlyChoice(true));
        QTRY_COMPARE(monitor.connectedAccessories().keys(), QStringList{address});
        QCOMPARE(desk.connects, 2);
        secondProps = pair(secondId);
        secondProps["Connected"] = true;
        QVERIFY(notify(second, "Connected"));
        QTRY_COMPARE(monitor.connectionNames().size(), 2);
        QVERIFY(!monitor.requestOnlyChoice(false));
        QVERIFY(monitor.requestChoice(false, 1, monitor.connectionRevision()));
        QTRY_COMPARE(monitor.connectedAccessories().keys(), QStringList{secondId});
        QCOMPARE(desk.disconnects, 1);
        QCOMPARE(other.disconnects, 1);
        QVERIFY(bus.unregisterService("org.bluez"));
        QTRY_VERIFY(monitor.connectionNames().isEmpty());
        QVERIFY(!monitor.requestOnlyChoice(true));
        QVERIFY(!monitor.requestOnlyChoice(false));
    }

    void repeatedDiscoveryKeepsTheOwnerAndLosingItOpensTheRemainingPair()
    {
        auto bus = QDBusConnection::connectToBus(QDBusConnection::SessionBus, "test-bluez");
        QVERIFY(bus.isConnected());
        BluetoothMonitor monitor(nullptr, QDBusConnection::sessionBus());
        AccessoryControls controls;
        connect(&monitor, &BluetoothMonitor::connectedAccessoriesChanged, &controls, [&] {
            controls.update(monitor.connectedAccessories(), address);
        });
        QSignalSpy opened(&controls, &AccessoryControls::openRequested);
        QSignalSpy lost(&controls, &AccessoryControls::targetLost);
        QSignalSpy announced(&monitor, &BluetoothMonitor::deviceConnected);
        const QDBusObjectPath first(devicePath);
        const QDBusObjectPath second("/org/bluez/hci0/dev_11_22_33_44_55_66");
        const QString secondId("11:22:33:44:55:66");
        FakeBluez bluez;
        auto properties = [](const QString &mac) {
            return QVariantMap{{"Address", mac}, {"Connected", true}, {"Alias", "Buds"},
                               {"UUIDs", QStringList{uuid}}};
        };
        bluez.devices[first][deviceInterface] = properties(address);
        bluez.devices[QDBusObjectPath("/org/bluez/hci0/invalid")][deviceInterface] = properties("12345");
        bluez.devices[QDBusObjectPath("/org/bluez/hci0/extra")][deviceInterface] = properties(secondId + "\n");
        bluez.devices[QDBusObjectPath("/org/bluez/hci0/null")][deviceInterface] = properties("00:00:00:00:00:00");
        QVERIFY(bus.registerObject("/", &bluez, QDBusConnection::ExportAllSlots | QDBusConnection::ExportAllSignals));
        QVERIFY(bus.registerService("org.bluez"));
        monitor.checkAlreadyConnectedDevices();
        QTRY_COMPARE(opened.size(), 1);
        QCOMPARE(controls.target(), address);
        QCOMPARE(controls.names(), QStringList{"Buds"});
        QVERIFY(controls.manageAudioProfile());
        controls.ready(address);
        bluez.devices[second][deviceInterface] = properties(secondId);
        emit bluez.InterfacesAdded(second, bluez.devices[second]);
        QTRY_COMPARE(announced.size(), 2);
        QCOMPARE(controls.target(), address);
        QCOMPARE(controls.currentIndex(), 1);
        monitor.checkAlreadyConnectedDevices(); // Same announcement as wake from suspend.
        QTRY_COMPARE(announced.size(), 4);
        QCOMPARE(opened.size(), 1);
        bluez.devices.remove(first);
        emit bluez.InterfacesRemoved(first, {deviceInterface});
        QTRY_COMPARE(lost.size(), 1);
        QCOMPARE(lost.first().first().toString(), address);
        QCOMPARE(opened.size(), 2);
        QCOMPARE(controls.target(), secondId);
        QVERIFY(!controls.manageAudioProfile());
        QVERIFY(bus.unregisterService("org.bluez"));
        QTRY_COMPARE(lost.size(), 2);
        QVERIFY(controls.names().isEmpty());
        QVERIFY(!controls.canRetry());
    }

    void daemonRestartDropsStaleReportsAndRechecksAlreadyConnectedDevices()
    {
        auto bus = QDBusConnection::connectToBus(QDBusConnection::SessionBus, "test-bluez");
        QVERIFY(bus.isConnected());
        auto client = QDBusConnection::sessionBus();
        BluetoothMonitor monitor(nullptr, client);
        QSignalSpy connected(&monitor, &BluetoothMonitor::deviceConnected);
        QSignalSpy disconnected(&monitor, &BluetoothMonitor::deviceDisconnected);
        FakeBluez bluez;
        FakeBatteryManager manager;
        const QDBusObjectPath adapter("/org/bluez/hci1");
        const QDBusObjectPath path(devicePath);
        bluez.devices[adapter]["org.bluez.BatteryProviderManager1"] = {};
        bluez.devices[path][deviceInterface] = {
            {"Address", address}, {"Name", "Before"}, {"Connected", true}, {"UUIDs", QStringList{uuid}}
        };
        QVERIFY(bus.registerObject("/", &bluez, QDBusConnection::ExportAllSlots | QDBusConnection::ExportAllSignals));
        QVERIFY(bus.registerObject(adapter.path(), &manager, QDBusConnection::ExportAllSlots));
        QVERIFY(bus.registerService("org.bluez"));
        monitor.checkAlreadyConnectedDevices();
        QTRY_COMPARE(connected.size(), 1);
        monitor.setBatteryLevel(address, 62);
        QTRY_COMPARE(manager.registered.size(), 1);
        const auto root = manager.registered.constFirst();
        QVERIFY(client.objectRegisteredAt(root));
        const auto previous = bluez.devices;

        // No Device1 disconnect is emitted when the daemon dies. Keep a
        // request in flight to check that its reply cannot resurrect the pair.
        bluez.delayQuery = true;
        monitor.checkAlreadyConnectedDevices();
        QTRY_COMPARE(bluez.delayed.type(), QDBusMessage::MethodCallMessage);
        QVERIFY(bus.unregisterService("org.bluez"));
        QTRY_COMPARE_WITH_TIMEOUT(disconnected.size(), 1, 1200);
        QVERIFY(monitor.connectedAccessories().isEmpty());
        QVERIFY(!client.objectRegisteredAt(root));
        QVERIFY(!monitor.requestConnection(address, true));

        bluez.delayQuery = false;
        bluez.devices[path][deviceInterface]["Name"] = "After";
        bluez.devices[path]["org.bluez.Battery1"] = {{"Percentage", QVariant::fromValue<uchar>(37)}};
        QVERIFY(bus.registerService("org.bluez"));
        QTRY_COMPARE(connected.size(), 2);
        QCOMPARE(monitor.connectedAccessories().value(address).name, "After");
        QCOMPARE(monitor.connectedAccessories().value(address).systemBattery, 37);

        QVERIFY(bus.send(bluez.delayed.createReply(QVariant::fromValue(previous))));
        auto change = QDBusMessage::createSignal(devicePath, "org.freedesktop.DBus.Properties", "PropertiesChanged");
        change << QString("org.bluez.Battery1") << QVariantMap{{"Percentage", QVariant::fromValue<uchar>(38)}}
               << QStringList{};
        QVERIFY(bus.send(change));
        QTRY_COMPARE(monitor.connectedAccessories().value(address).systemBattery, 38);
        QCOMPARE(monitor.connectedAccessories().value(address).name, "After");
        QCOMPARE(connected.size(), 2);
        QCOMPARE(manager.registered.size(), 1);
    }

    void batteryProviderRespectsNativeReadingsAndPermissionErrors()
    {
        auto bus = QDBusConnection::connectToBus(QDBusConnection::SessionBus, "test-bluez");
        QVERIFY(bus.isConnected());
        auto client = QDBusConnection::sessionBus();
        BluetoothMonitor monitor(nullptr, client);
        QSignalSpy connected(&monitor, &BluetoothMonitor::deviceConnected);
        const QDBusObjectPath adapter("/org/bluez/hci1");
        const QDBusObjectPath path(devicePath);
        const QString native = "org.bluez.Battery1";
        FakeBluez bluez;
        FakeBatteryManager manager;
        bluez.devices[path][deviceInterface] = {
            {"Address", address}, {"Connected", true}, {"UUIDs", QStringList{uuid}}
        };
        QVERIFY(bus.registerObject("/", &bluez, QDBusConnection::ExportAllSlots | QDBusConnection::ExportAllSignals));
        QVERIFY(bus.registerObject(adapter.path(), &manager, QDBusConnection::ExportAllSlots));
        QVERIFY(bus.registerService("org.bluez"));
        monitor.checkAlreadyConnectedDevices();
        QTRY_COMPARE(connected.size(), 1);
        monitor.setBatteryLevel(address, 57); // Adapter does not offer the API.
        QTRY_VERIFY(bluez.queries >= 2);
        QVERIFY(manager.registered.isEmpty());
        bluez.devices[adapter]["org.bluez.BatteryProviderManager1"] = {};
        bluez.devices[path][native] = {{"Percentage", 78}}; // An existing source wins, even unnamed.
        monitor.checkAlreadyConnectedDevices();
        QTRY_COMPARE(connected.size(), 2);
        QVERIFY(manager.registered.isEmpty());

        bluez.devices[path].remove(native);
        monitor.setBatteryLevel(address, -1);
        monitor.checkAlreadyConnectedDevices();
        QTRY_COMPARE(connected.size(), 3);
        monitor.setBatteryLevel(address, 127);
        monitor.setBatteryLevel("11:22:33:44:55:66", 48);
        monitor.setBatteryLevel(address, 0);
        QTRY_COMPARE(manager.registered.size(), 1);

        const QString root = manager.registered.first();
        const auto request = QDBusMessage::createMethodCall(client.baseService(), root,
                "org.freedesktop.DBus.ObjectManager", "GetManagedObjects");
        QDBusPendingReply<ManagedObjectList> response = bus.asyncCall(request);
        QTRY_VERIFY(response.isFinished());
        QVERIFY2(!response.isError(), qPrintable(response.error().message()));
        const auto objects = response.value();
        QCOMPARE(objects.size(), 1);
        const auto props = objects.first().value("org.bluez.BatteryProvider1");
        QCOMPARE(props.value("Device").value<QDBusObjectPath>().path(), devicePath);
        QCOMPARE(props.value("Source").toString(), "LibrePods");
        QCOMPARE(props.value("Percentage").typeId(), QMetaType::UChar);
        QCOMPARE(props.value("Percentage").toInt(), 0);
        QVERIFY(bus.connect(client.baseService(), objects.firstKey().path(),
                            "org.freedesktop.DBus.Properties", "PropertiesChanged",
                            &manager, SLOT(recordChange(QString, QVariantMap, QStringList))));
        monitor.setBatteryLevel(address, 51);
        monitor.setBatteryLevel(address, 51);
        QTRY_COMPARE(manager.levels, QList<int>{51});

        // BlueZ exposes our own Battery1, then a native provider takes over.
        bluez.devices[path][native] = {{"Source", "LibrePods"}, {"Percentage", 51}};
        monitor.checkAlreadyConnectedDevices();
        QTRY_COMPARE(connected.size(), 4);
        QVERIFY(manager.unregistered.isEmpty());
        bluez.devices[path][native] = {{"Source", "BAS"}, {"Percentage", 82}};
        emit bluez.InterfacesAdded(path, {{native, bluez.devices[path][native]}});
        QTRY_COMPARE(manager.unregistered, QStringList{root});
        QVERIFY(!client.objectRegisteredAt(root));

        manager.deny = true;
        bluez.devices[path].remove(native);
        emit bluez.InterfacesRemoved(path, {native});
        QTRY_COMPARE(manager.registered.size(), 2);
        QTRY_VERIFY(!client.objectRegisteredAt(manager.registered.last()));
        monitor.setBatteryLevel(address, 40);
        monitor.checkAlreadyConnectedDevices();
        QTRY_COMPARE(connected.size(), 5);
        QCOMPARE(manager.registered.size(), 2);

        manager.deny = false;
        monitor.setBatteryLevel({}, -1);
        monitor.setBatteryLevel(address, 40);
        QTRY_COMPARE(manager.registered.size(), 3);
        monitor.setBatteryLevel({}, -1);
        QTRY_COMPARE(manager.unregistered.size(), 2);
        QCOMPARE(manager.unregistered.last(), manager.registered.last());
    }
};

QTEST_GUILESS_MAIN(BluetoothMonitorTest)
#include "bluetoothmonitor_test.moc"
