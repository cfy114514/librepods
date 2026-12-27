#include "BluetoothMonitor.h"
#include "batteryprovider.hpp"
#include "logger.h"
#include <QRegularExpression>
#include <algorithm>

namespace {
const QString bluez = QStringLiteral("org.bluez");
const QString deviceInterface = QStringLiteral("org.bluez.Device1");
const QString providerManager = QStringLiteral("org.bluez.BatteryProviderManager1");
const QString batteryInterface = QStringLiteral("org.bluez.Battery1");
const QString objectManager = QStringLiteral("org.freedesktop.DBus.ObjectManager");
const QString audioSinkUuid = QStringLiteral("0000110b-0000-1000-8000-00805f9b34fb");
const QString accessoryUuid = QStringLiteral("74ec2172-0bad-4d01-8f77-997b2be0722a");

int batteryPercentage(const QVariant &value)
{
    // Battery1.Percentage is a byte. In particular, missing is not zero.
    return value.typeId() == QMetaType::UChar && value.toInt() <= 100 ? value.toInt() : -1;
}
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
                        this, SLOT(onPropertiesChanged(QString, QVariantMap, QStringList, QDBusMessage))))
        LOG_WARN("Failed to subscribe to BlueZ device changes");
    if (!m_dbus.connect(bluez, "/", objectManager, "InterfacesAdded",
                        this, SLOT(onInterfacesAdded(QDBusObjectPath, BluezInterfaces))))
        LOG_WARN("Failed to subscribe to BlueZ interfaces");
    if (!m_dbus.connect(bluez, "/", objectManager, "InterfacesRemoved",
                        this, SLOT(onInterfacesRemoved(QDBusObjectPath, QStringList))))
        LOG_WARN("Failed to subscribe to BlueZ device removal");

    auto *owner = new QDBusServiceWatcher(bluez, m_dbus, QDBusServiceWatcher::WatchForOwnerChange, this);
    connect(owner, &QDBusServiceWatcher::serviceOwnerChanged, this,
            [this](const QString &, const QString &previous, const QString &current) {
        if (!previous.isEmpty()) {
            // BlueZ can disappear without sending any Device1 removals.
            // Nothing in flight still refers to the new service's objects.
            ++m_serviceGeneration;
            m_pending.clear();
            m_refreshing = m_refreshRequested = m_announceConnected = false;
            m_batteryAddress.clear();
            m_batteryLevel = -1;
            if (m_provider)
                m_provider->serviceLost();
            applyDevices({}, false);
        }
        if (!current.isEmpty() && !m_refreshing)
            refresh();
    });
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
    connect(watcher, &QDBusPendingCallWatcher::finished, this,
            [this, generation = m_serviceGeneration](QDBusPendingCallWatcher *call) {
        QDBusPendingReply<ManagedObjectList> reply = *call;
        call->deleteLater();
        if (generation != m_serviceGeneration)
            return;
        m_refreshing = false;
        if (m_refreshRequested) {
            m_refreshRequested = false;
            refresh();
            return;
        }
        const bool announce = m_announceConnected;
        m_announceConnected = false;
        if (reply.isError()) {
            // Keep the live channel but retire actions built from stale pairing state.
            updateConnectionChoices(false);
            LOG_WARN("Failed to get BlueZ devices: " << reply.error().name());
            return;
        }
        applyDevices(reply.value(), announce);
    });
}

void BluetoothMonitor::applyDevices(const ManagedObjectList &objects, bool announceConnected)
{
    static const QRegularExpression validAddress(QStringLiteral("^(?:[0-9A-F]{2}:){5}[0-9A-F]{2}\\z"));
    QMap<QString, Device> devices;
    for (auto it = objects.cbegin(); it != objects.cend(); ++it) {
        const auto properties = it.value().value(deviceInterface);
        const auto address = properties.value("Address").toString().toUpper();
        if (address == "00:00:00:00:00:00" || !validAddress.match(address).hasMatch())
            continue;
        const auto uuids = properties.value("UUIDs").toStringList();
        const auto known = m_devices.value(address);
        const bool sameDevice = known.path == it.key().path();
        if (!uuids.contains(accessoryUuid, Qt::CaseInsensitive) && !sameDevice)
            continue;
        const bool connected = properties.value("Connected", sameDevice && known.connected).toBool();
        // Discovery can leave a cached UUID after unpairing. A menu action
        // requires explicit, current BlueZ state, including a paired device.
        const bool eligible = uuids.contains(accessoryUuid, Qt::CaseInsensitive)
            && properties.value("Connected").typeId() == QMetaType::Bool
            && properties.value("Paired").typeId() == QMetaType::Bool && properties.value("Paired").toBool()
            && properties.value("Blocked").typeId() == QMetaType::Bool && !properties.value("Blocked").toBool();
        const auto existing = devices.constFind(address);
        if (existing != devices.cend() &&
            (existing->connected != connected ? existing->connected : existing->eligible || !eligible))
            continue;
        const auto path = it.key().path();
        const QDBusObjectPath adapter(path.left(path.lastIndexOf('/')));
        const auto battery = it.value().value(batteryInterface);
        auto name = properties.value("Alias").toString().trimmed();
        if (name.isEmpty())
            name = properties.value("Name").toString();
        devices.insert(address, {path, name, connected,
                                 uuids.contains(audioSinkUuid, Qt::CaseInsensitive),
                                 objects.value(adapter).contains(providerManager),
                                 it.value().contains(batteryInterface),
                                 battery.value("Source").toString(),
                                 batteryPercentage(battery.value("Percentage")), eligible});
    }

    const auto previous = m_devices;
    m_devices = devices;
    m_waitingForBatterySnapshot = false;
    updateBatteryProvider();
    updateConnectedAccessories();
    updateConnectionChoices();
    for (auto it = previous.cbegin(); it != previous.cend(); ++it) {
        if (it->connected && !devices.value(it.key()).connected)
            emit deviceDisconnected(it.key(), it->name);
    }
    for (auto it = devices.cbegin(); it != devices.cend(); ++it) {
        if (it->connected && (announceConnected || !previous.value(it.key()).connected))
            emit deviceConnected(it.key(), it->name);
    }
}

void BluetoothMonitor::updateConnectionChoices(bool snapshotValid)
{
    // PropertiesChanged can precede the method reply. Keep showing the
    // direction that was requested until BlueZ returns a fresh snapshot.
    const bool pending = !m_pending.isEmpty();
    const bool offerConnect = pending ? m_offersConnect : m_connected.isEmpty();
    ConnectedAccessories candidates;
    QStringList paths;
    if (snapshotValid && !pending) {
        for (auto it = m_devices.cbegin(); it != m_devices.cend(); ++it) {
            if (it->eligible && it->connected != offerConnect) {
                candidates.insert(it.key(), {it->name});
                paths.append(it->path);
            }
        }
    }
    // Use the same suffixes as the control picker for connected pairs,
    // even if one of them does not support a connection action.
    auto labels = accessoryLabels(offerConnect ? candidates : m_connected);
    labels.removeIf([&](auto it) { return !candidates.contains(it.key()); });
    if (offerConnect == m_offersConnect && pending == m_connectionPending &&
        m_connectionLabels == labels && m_connectionPaths == paths)
        return;
    m_connectionPending = pending;
    m_offersConnect = offerConnect;
    m_connectionLabels = labels;
    m_connectionPaths = paths;
    ++m_connectionRevision;
    LOG_DEBUG("Bluetooth action count" << m_connectionLabels.size());
    emit connectionChoicesChanged();
}

bool BluetoothMonitor::requestOnlyChoice(bool connecting)
{
    return m_connectionLabels.size() == 1 && (connecting || m_connected.size() == 1)
        && requestChoice(connecting, 0, m_connectionRevision);
}

bool BluetoothMonitor::requestChoice(bool connecting, int index, quint64 revision)
{
    if (m_refreshing || !m_pending.isEmpty() || revision != m_connectionRevision ||
        connecting != m_offersConnect || index < 0 || index >= m_connectionLabels.size())
        return false;
    return startRequest(m_connectionLabels.keys().at(index), connecting, true);
}

bool BluetoothMonitor::requestConnection(const QString &address, bool connected)
{
    return startRequest(address, connected, false);
}

bool BluetoothMonitor::startRequest(const QString &address, bool connected, bool manual)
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
    connect(watcher, &QDBusPendingCallWatcher::finished, this,
            [this, address, manual, connected, generation = m_serviceGeneration](QDBusPendingCallWatcher *call) {
        QDBusPendingReply<> reply = *call;
        call->deleteLater();
        if (generation != m_serviceGeneration)
            return;
        m_pending.remove(address);
        if (reply.isError()) {
            LOG_WARN("Bluetooth connection request failed: " << reply.error().name());
            if (manual)
                emit connectionFailed(connected);
        }
        refresh();
    });
    updateConnectionChoices();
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

QMap<QString, BluetoothMonitor::Device>::iterator BluetoothMonitor::deviceAt(const QString &path)
{
    return std::find_if(m_devices.begin(), m_devices.end(), [&](const Device &device) {
        return device.path == path;
    });
}

void BluetoothMonitor::updateConnectedAccessories()
{
    ConnectedAccessories next;
    for (auto it = m_devices.cbegin(); it != m_devices.cend(); ++it) {
        if (!it->connected)
            continue;
        const bool ownReport = it->batterySource == BluezBattery::sourceName();
        next.insert(it.key(), {it->name, ownReport ? -1 : it->batteryLevel});
    }
    if (next != m_connected) {
        m_connected = next;
        emit connectedAccessoriesChanged();
    }
}

void BluetoothMonitor::onPropertiesChanged(const QString &interface, const QVariantMap &changedProps,
                                           const QStringList &invalidatedProps, const QDBusMessage &message)
{
    auto changed = [&](const QString &key) {
        return changedProps.contains(key) || invalidatedProps.contains(key);
    };
    if (interface == batteryInterface && (changed("Percentage") || changed("Source"))) {
        const auto device = deviceAt(message.path());
        if (device == m_devices.end()) {
            if (m_refreshing)
                refresh();
            return;
        }
        // A new source can affect provider ownership. Don't let an older
        // pending snapshot overwrite an incremental update, either.
        if (m_refreshing || changed("Source") || !device->hasBattery) {
            refresh();
            return;
        }
        const auto level = batteryPercentage(changedProps.value("Percentage"));
        if (device->batteryLevel != level) {
            device->batteryLevel = level;
            updateConnectedAccessories();
        }
    }
    if (interface == deviceInterface &&
        (changed("Connected") || changed("UUIDs") || changedProps.value("ServicesResolved").toBool() ||
         ((changed("Name") || changed("Alias") || changed("Paired") || changed("Blocked")) &&
          (m_refreshing || deviceAt(message.path()) != m_devices.end()))))
        refresh();
}

void BluetoothMonitor::onInterfacesAdded(const QDBusObjectPath &path, const BluezInterfaces &interfaces)
{
    const auto uuids = interfaces.value(deviceInterface).value("UUIDs").toStringList();
    if (uuids.contains(accessoryUuid, Qt::CaseInsensitive) || interfaces.contains(providerManager) ||
        (interfaces.contains(batteryInterface) && (m_refreshing || deviceAt(path.path()) != m_devices.end())))
        refresh();
}

void BluetoothMonitor::onInterfacesRemoved(const QDBusObjectPath &path, const QStringList &interfaces)
{
    if (interfaces.contains(providerManager) ||
        ((interfaces.contains(deviceInterface) || interfaces.contains(batteryInterface)) &&
         (m_refreshing || deviceAt(path.path()) != m_devices.end())))
        refresh();
}
