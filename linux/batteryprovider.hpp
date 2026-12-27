#pragma once

#include "BluetoothMonitor.h"
#include "logger.h"

// BlueZ reads these properties through ObjectManager when registering a
// provider, then listens for PropertiesChanged on the individual battery.
class BluezBattery : public QObject
{
    Q_OBJECT
    Q_CLASSINFO("D-Bus Interface", "org.bluez.BatteryProvider1")
    Q_PROPERTY(QDBusObjectPath Device READ device)
    Q_PROPERTY(uchar Percentage READ percentage)
    Q_PROPERTY(QString Source READ source)

public:
    QString path;
    uchar level = 0;
    QDBusObjectPath device() const { return QDBusObjectPath(path); }
    uchar percentage() const { return level; }
    static QString sourceName() { return QStringLiteral("LibrePods"); }
    QString source() const { return sourceName(); }
};

class BatteryProvider final : public QObject
{
    Q_OBJECT
    Q_CLASSINFO("D-Bus Interface", "org.freedesktop.DBus.ObjectManager")

public:
    BatteryProvider(const QDBusConnection &bus, QObject *parent)
        : QObject(parent), m_bus(bus) {}

    ~BatteryProvider() override { clear(); }

    bool owns(const QString &path, const QString &source) const
    {
        return !m_battery.path.isEmpty() && path == m_battery.path && source == m_battery.source();
    }

    void serviceLost()
    {
        // Don't send UnregisterBatteryProvider to a replacement daemon.
        m_failedDevice.clear();
        if (!m_battery.path.isEmpty())
            unexport();
    }

    void clear()
    {
        m_failedDevice.clear();
        if (m_battery.path.isEmpty())
            return;
        m_bus.asyncCall(command("UnregisterBatteryProvider"));
        unexport();
    }

    void publish(const QString &device, int percentage)
    {
        if (device.isEmpty() || percentage < 0 || percentage > 100) {
            clear();
            return;
        }
        if (m_battery.path == device) {
            if (m_battery.level != percentage) {
                m_battery.level = uchar(percentage);
                if (m_registered)
                    notifyLevel();
            }
            return;
        }
        if (device == m_failedDevice)
            return;

        clear();
        m_battery.path = device;
        m_battery.level = uchar(percentage);
        // A late response for an old device must not mutate its replacement.
        m_root = QStringLiteral("/me/kavishdevar/librepods/battery/session%1").arg(++m_generation);
        if (!m_bus.registerObject(m_root, this, QDBusConnection::ExportAllSlots)) {
            m_failedDevice = device;
            m_battery.path.clear();
            return;
        }
        if (!m_bus.registerObject(batteryPath(), &m_battery, QDBusConnection::ExportAllProperties)) {
            m_failedDevice = device;
            unexport();
            return;
        }

        // BlueZ may call GetManagedObjects before returning. Never block the event loop.
        const auto call = m_bus.asyncCall(command("RegisterBatteryProvider"));
        auto *watcher = new QDBusPendingCallWatcher(call, this);
        connect(watcher, &QDBusPendingCallWatcher::finished, this,
                [this, root = m_root, percentage](QDBusPendingCallWatcher *reply) {
            reply->deleteLater();
            if (m_root != root || m_battery.path.isEmpty())
                return;
            if (reply->isError()) {
                LOG_WARN("BlueZ battery registration failed: " << reply->error().name());
                m_failedDevice = m_battery.path;
                unexport();
                return;
            }
            m_registered = true;
            if (m_battery.level != percentage)
                notifyLevel();
        });
    }

public slots:
    ManagedObjectList GetManagedObjects() const
    {
        if (m_battery.path.isEmpty())
            return {};
        const QVariantMap properties{
            {"Device", QVariant::fromValue(m_battery.device())},
            {"Percentage", QVariant::fromValue(m_battery.percentage())},
            {"Source", m_battery.source()}
        };
        return {{QDBusObjectPath(batteryPath()), {{"org.bluez.BatteryProvider1", properties}}}};
    }

private:
    QString batteryPath() const { return m_root + "/airpods"; }

    QDBusMessage command(const QString &method) const
    {
        const auto adapter = m_battery.path.left(m_battery.path.lastIndexOf('/'));
        auto message = QDBusMessage::createMethodCall("org.bluez", adapter,
                                                       "org.bluez.BatteryProviderManager1", method);
        message.setAutoStartService(false);
        message << QVariant::fromValue(QDBusObjectPath(m_root));
        return message;
    }

    void notifyLevel()
    {
        auto signal = QDBusMessage::createSignal(batteryPath(), "org.freedesktop.DBus.Properties",
                                                 "PropertiesChanged");
        signal << QStringLiteral("org.bluez.BatteryProvider1")
               << QVariantMap{{"Percentage", QVariant::fromValue(m_battery.percentage())}}
               << QStringList{};
        m_bus.send(signal);
    }

    void unexport()
    {
        m_bus.unregisterObject(m_root, QDBusConnection::UnregisterTree);
        m_battery.path.clear();
        m_registered = false;
    }

    QDBusConnection m_bus;
    BluezBattery m_battery;
    QString m_root;
    QString m_failedDevice;
    quint64 m_generation = 0;
    bool m_registered = false;
};
