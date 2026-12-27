#ifndef BLUETOOTHMONITOR_H
#define BLUETOOTHMONITOR_H

#include <QObject>
#include <QtDBus/QtDBus>
#include "connectedaccessory.hpp"

class BatteryProvider;
using BluezInterfaces = QMap<QString, QVariantMap>;
using ManagedObjectList = QMap<QDBusObjectPath, BluezInterfaces>;
Q_DECLARE_METATYPE(ManagedObjectList)

class BluetoothMonitor : public QObject
{
    Q_OBJECT
public:
    explicit BluetoothMonitor(QObject *parent = nullptr,
                              const QDBusConnection &bus = QDBusConnection::systemBus());

    void checkAlreadyConnectedDevices();
    bool requestConnection(const QString &address, bool connected);
    // The tray chooses from a specific menu revision. Shortcuts may only
    // act when the request identifies a single, unambiguous pair.
    bool requestChoice(bool connect, int index, quint64 revision);
    bool requestOnlyChoice(bool connect);
    bool offersConnect() const { return m_offersConnect; }
    bool connectionPending() const { return m_connectionPending; }
    QStringList connectionNames() const { return m_connectionLabels.values(); }
    quint64 connectionRevision() const { return m_connectionRevision; }
    void requestAudioProfile(const QString &address);
    void setBatteryLevel(const QString &address, int level);
    const ConnectedAccessories &connectedAccessories() const { return m_connected; }

signals:
    void connectionChoicesChanged();
    void connectionFailed(bool connecting);
    void connectedAccessoriesChanged();
    void deviceConnected(const QString &macAddress, const QString &deviceName);
    void deviceDisconnected(const QString &macAddress, const QString &deviceName);

private slots:
    void onPropertiesChanged(const QString &interface, const QVariantMap &changedProps,
                             const QStringList &invalidatedProps, const QDBusMessage &message);
    void onInterfacesAdded(const QDBusObjectPath &path, const BluezInterfaces &interfaces);
    void onInterfacesRemoved(const QDBusObjectPath &path, const QStringList &interfaces);

private:
    struct Device {
        QString path;
        QString name;
        bool connected = false;
        bool audioSink = false;
        bool supportsProvider = false;
        bool hasBattery = false;
        QString batterySource;
        int batteryLevel = -1;
        bool eligible = false;
    };

    QMap<QString, Device>::iterator deviceAt(const QString &path);
    void updateConnectedAccessories();
    void updateConnectionChoices(bool snapshotValid = true);
    bool startRequest(const QString &address, bool connected, bool manual);
    void updateBatteryProvider();
    void refresh(bool announceConnected = false);
    void applyDevices(const ManagedObjectList &objects, bool announceConnected);

    QDBusConnection m_dbus;
    QMap<QString, Device> m_devices;
    ConnectedAccessories m_connected;
    QMap<QString, QString> m_connectionLabels;
    QStringList m_connectionPaths;
    quint64 m_connectionRevision = 0;
    bool m_offersConnect = true;
    bool m_connectionPending = false;
    BatteryProvider *m_provider = nullptr;
    QString m_batteryAddress;
    int m_batteryLevel = -1;
    bool m_waitingForBatterySnapshot = false;
    QSet<QString> m_pending;
    quint64 m_serviceGeneration = 0;
    bool m_refreshing = false;
    bool m_refreshRequested = false;
    bool m_announceConnected = false;
};

#endif // BLUETOOTHMONITOR_H
