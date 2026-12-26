#include "BluetoothMonitor.h"
#include "logger.h"
#include <QtTest>

Q_LOGGING_CATEGORY(librepods, "librepods")

namespace {
const QString devicePath = "/org/bluez/hci1/dev_AA_BB_CC_DD_EE_FF";
const QString address = "AA:BB:CC:DD:EE:FF";
const QString uuid = "74ec2172-0bad-4d01-8f77-997b2be0722a";
const QString deviceInterface = "org.bluez.Device1";
}

class FakeBluez : public QObject
{
    Q_OBJECT
    Q_CLASSINFO("D-Bus Interface", "org.freedesktop.DBus.ObjectManager")
public:
    int queries = 0;
    ManagedObjectList devices;
public slots:
    ManagedObjectList GetManagedObjects()
    {
        ++queries;
        return devices;
    }
signals:
    void InterfacesAdded(const QDBusObjectPath &path, const BluezInterfaces &interfaces);
    void InterfacesRemoved(const QDBusObjectPath &path, const QStringList &interfaces);
};

class FakeDevice : public QObject
{
    Q_OBJECT
    Q_CLASSINFO("D-Bus Interface", "org.bluez.Device1")
public:
    explicit FakeDevice(QVariantMap &properties) : props(properties) {}
    QVariantMap &props;
    int connects = 0;
    int disconnects = 0;
    QStringList profiles;
public slots:
    void ConnectProfile(const QString &uuid) { profiles.append(uuid); }
    void Connect()
    {
        ++connects;
        props["Connected"] = true;
    }
    void Disconnect()
    {
        ++disconnects;
        props["Connected"] = false;
    }
};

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
