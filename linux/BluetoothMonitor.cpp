#include "BluetoothMonitor.h"
#include "batteryprovider.hpp"
#include "logger.h"
#include <utility>

namespace {
const QString bluez = QStringLiteral("org.bluez");
const QString deviceInterface = QStringLiteral("org.bluez.Device1");
const QString providerManager = QStringLiteral("org.bluez.BatteryProviderManager1");
const QString batteryInterface = QStringLiteral("org.bluez.Battery1");
const QString objectManager = QStringLiteral("org.freedesktop.DBus.ObjectManager");
const QString audioSinkUuid = QStringLiteral("0000110b-0000-1000-8000-00805f9b34fb");
const QString accessoryUuid = QStringLiteral("74ec2172-0bad-4d01-8f77-997b2be0722a");
}

BluetoothMonitor::BluetoothMonitor(QObject *parent, const QDBusConnection &bus)
    : QObject(parent), m_dbus(bus)
{
    // Qt 6.4 resolves the InterfacesAdded slot by the alias written in its
    // signature. Registering the underlying map for D-Bus alone is insufficient.
    qRegisterMetaType<BluezInterfaces>("BluezInterfaces");
    qDBusRegisterMetaType<BluezInterfaces>();
    qDBusRegisterMetaType<ManagedObjectList>();
    if (!m_dbus.isConnected()) {
        LOG_WARN("Failed to connect to system D-Bus");
        return;
    }

    if (!m_dbus.connect(bluez, "", "org.freedesktop.DBus.Properties", "PropertiesChanged",
                        this, SLOT(onPropertiesChanged(QString, QVariantMap, QStringList))))
        LOG_WARN("Failed to subscribe to BlueZ device changes");
    if (!m_dbus.connect(bluez, "/", objectManager, "InterfacesAdded",
                        this, SLOT(onInterfacesAdded(QDBusObjectPath, BluezInterfaces))))
        LOG_WARN("Failed to subscribe to BlueZ interfaces");
    if (!m_dbus.connect(bluez, "/", objectManager, "InterfacesRemoved",
                        this, SLOT(onInterfacesRemoved(QDBusObjectPath, QStringList))))
        LOG_WARN("Failed to subscribe to BlueZ device removal");
}

void BluetoothMonitor::checkAlreadyConnectedDevices()
{
    refresh(true);
}

void BluetoothMonitor::refresh(bool announceConnected)
{
    // BlueZ may report Connected before the accessory UUIDs are available.
    // Coalesce changes and discard snapshots that a newer event invalidated.
    m_announceConnected |= announceConnected;
    if (m_refreshing) {
        m_refreshRequested = true;
        return;
    }
    m_refreshing = true;
    const auto query = QDBusMessage::createMethodCall(bluez, "/", objectManager, "GetManagedObjects");
    auto *watcher = new QDBusPendingCallWatcher(m_dbus.asyncCall(query), this);
    connect(watcher, &QDBusPendingCallWatcher::finished, this, [this](QDBusPendingCallWatcher *call) {
        QDBusPendingReply<ManagedObjectList> reply = *call;
        call->deleteLater();
        m_refreshing = false;
        if (m_refreshRequested) {
            m_refreshRequested = false;
            refresh();
            return;
        }
        const bool announce = m_announceConnected;
        m_announceConnected = false;
        if (reply.isError()) {
            LOG_WARN("Failed to get BlueZ devices: " << reply.error().message());
            return;
        }
        applyDevices(reply.value(), announce);
    });
}

void BluetoothMonitor::applyDevices(const ManagedObjectList &objects, bool announceConnected)
{
    QMap<QString, Device> devices;
    for (auto it = objects.cbegin(); it != objects.cend(); ++it) {
        const auto properties = it.value().value(deviceInterface);
        const auto address = properties.value("Address").toString().toUpper();
        const auto uuids = properties.value("UUIDs").toStringList();
        const auto known = m_devices.value(address);
        const bool sameDevice = !address.isEmpty() && known.path == it.key().path();
        if (address.isEmpty() || (!uuids.contains(accessoryUuid, Qt::CaseInsensitive) && !sameDevice))
            continue;
        const bool connected = properties.value("Connected", sameDevice && known.connected).toBool();
        if (devices.contains(address) && !connected)
            continue;
        const auto path = it.key().path();
        const QDBusObjectPath adapter(path.left(path.lastIndexOf('/')));
        devices.insert(address, {path, properties.value("Name", known.name).toString(), connected,
                                 uuids.contains(audioSinkUuid, Qt::CaseInsensitive),
                                 objects.value(adapter).contains(providerManager),
                                 it.value().contains(batteryInterface),
                                 it.value().value(batteryInterface).value("Source").toString()});
    }

    const auto previous = m_devices;
    m_devices = devices;
    m_waitingForBatterySnapshot = false;
    updateBatteryProvider();
    for (auto it = previous.cbegin(); it != previous.cend(); ++it) {
        if (it->connected && !devices.value(it.key()).connected)
            emit deviceDisconnected(it.key(), it->name);
    }
    for (auto it = devices.cbegin(); it != devices.cend(); ++it) {
        if (it->connected && (announceConnected || !previous.value(it.key()).connected))
            emit deviceConnected(it.key(), it->name);
    }
}

bool BluetoothMonitor::requestConnection(const QString &address, bool connected)
{
    // Only operate on an accessory BlueZ identified by its service UUID.
    const auto device = m_devices.constFind(address);
    if (device == m_devices.cend() || m_pending.contains(address))
        return false;
    if (device->connected == connected) {
        if (connected)
            emit deviceConnected(address, device->name);
        return false;
    }

    const auto command = QDBusMessage::createMethodCall(bluez, device->path, deviceInterface,
                                                         connected ? "Connect" : "Disconnect");
    m_pending.insert(address);
    auto *watcher = new QDBusPendingCallWatcher(m_dbus.asyncCall(command), this);
    connect(watcher, &QDBusPendingCallWatcher::finished, this, [this, address](QDBusPendingCallWatcher *call) {
        QDBusPendingReply<> reply = *call;
        call->deleteLater();
        m_pending.remove(address);
        if (reply.isError())
            LOG_WARN("Bluetooth connection request failed: " << reply.error().message());
        refresh();
    });
    return true;
}

void BluetoothMonitor::requestAudioProfile(const QString &address)
{
    const auto device = m_devices.constFind(address);
    if (device == m_devices.cend() || !device->connected || !device->audioSink)
        return;
    auto command = QDBusMessage::createMethodCall(bluez, device->path, deviceInterface, "ConnectProfile");
    command << audioSinkUuid;
    auto *watcher = new QDBusPendingCallWatcher(m_dbus.asyncCall(command), this);
    connect(watcher, &QDBusPendingCallWatcher::finished, this, [](QDBusPendingCallWatcher *call) {
        QDBusPendingReply<> reply = *call;
        call->deleteLater();
        if (reply.isError())
            LOG_WARN("Unable to connect the AirPods audio profile: " << reply.error().message());
    });
}

void BluetoothMonitor::setBatteryLevel(const QString &address, int level)
{
    const bool newTarget = !address.isEmpty() && address != m_batteryAddress;
    m_batteryAddress = address;
    m_batteryLevel = level;
    if (newTarget) {
        // Native battery reporting might have appeared while sharing was off.
        if (m_provider)
            m_provider->clear();
        m_waitingForBatterySnapshot = true;
        refresh();
        return;
    }
    if (address.isEmpty() || !m_waitingForBatterySnapshot)
        updateBatteryProvider();
}

void BluetoothMonitor::updateBatteryProvider()
{
    const auto device = m_devices.value(m_batteryAddress);
    // Respect native Battery1 providers, including sources with no Source property.
    if (!device.connected || !device.supportsProvider || m_batteryLevel < 0 ||
        (device.hasBattery && (!m_provider || !m_provider->owns(device.path, device.batterySource)))) {
        if (m_provider)
            m_provider->clear();
        return;
    }
    if (!m_provider)
        m_provider = new BatteryProvider(m_dbus, this);
    m_provider->publish(device.path, m_batteryLevel);
}

void BluetoothMonitor::onPropertiesChanged(const QString &interface, const QVariantMap &changedProps,
                                           const QStringList &invalidatedProps)
{
    if (interface == batteryInterface && !m_batteryAddress.isEmpty() &&
        (changedProps.contains("Source") || invalidatedProps.contains("Source")))
        refresh();
    if (interface == deviceInterface &&
        (changedProps.contains("Connected") || changedProps.contains("UUIDs") ||
         changedProps.value("ServicesResolved").toBool() ||
         invalidatedProps.contains("Connected") || invalidatedProps.contains("UUIDs")))
        refresh();
}

void BluetoothMonitor::onInterfacesAdded(const QDBusObjectPath &, const BluezInterfaces &interfaces)
{
    const auto uuids = interfaces.value(deviceInterface).value("UUIDs").toStringList();
    if (uuids.contains(accessoryUuid, Qt::CaseInsensitive) || interfaces.contains(providerManager) ||
        (!m_batteryAddress.isEmpty() && interfaces.contains(batteryInterface)))
        refresh();
}

void BluetoothMonitor::onInterfacesRemoved(const QDBusObjectPath &path, const QStringList &interfaces)
{
    if (interfaces.contains(deviceInterface)) {
        for (const auto &device : std::as_const(m_devices)) {
            if (device.path == path.path()) {
                refresh();
                return;
            }
        }
    }
    if (interfaces.contains(providerManager) ||
        (!m_batteryAddress.isEmpty() && interfaces.contains(batteryInterface)))
        refresh();
}
