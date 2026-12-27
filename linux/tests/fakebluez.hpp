#pragma once

#include "BluetoothMonitor.h"

namespace FakeBluezData {
inline const QString devicePath = "/org/bluez/hci1/dev_AA_BB_CC_DD_EE_FF";
inline const QString address = "AA:BB:CC:DD:EE:FF";
inline const QString uuid = "74ec2172-0bad-4d01-8f77-997b2be0722a";
inline const QString deviceInterface = "org.bluez.Device1";
}

class FakeBluez : public QObject, protected QDBusContext
{
    Q_OBJECT
    Q_CLASSINFO("D-Bus Interface", "org.freedesktop.DBus.ObjectManager")
public:
    int queries = 0;
    bool delayQuery = false;
    QDBusMessage delayed;
    ManagedObjectList devices;
public slots:
    ManagedObjectList GetManagedObjects()
    {
        ++queries;
        if (delayQuery) {
            setDelayedReply(true);
            delayed = message();
        }
        return devices;
    }
signals:
    void InterfacesAdded(const QDBusObjectPath &path, const BluezInterfaces &interfaces);
    void InterfacesRemoved(const QDBusObjectPath &path, const QStringList &interfaces);
};

class FakeDevice : public QObject, protected QDBusContext
{
    Q_OBJECT
    Q_CLASSINFO("D-Bus Interface", "org.bluez.Device1")
public:
    explicit FakeDevice(QVariantMap &properties) : props(properties) {}
    QVariantMap &props;
    int connects = 0;
    int disconnects = 0;
    bool busy = false;
    QStringList profiles;
public slots:
    void ConnectProfile(const QString &uuid) { profiles.append(uuid); }
    void Connect()
    {
        ++connects;
        if (busy) {
            sendErrorReply("org.bluez.Error.InProgress", "Busy");
            return;
        }
        props["Connected"] = true;
    }
    void Disconnect()
    {
        ++disconnects;
        props["Connected"] = false;
    }
};
