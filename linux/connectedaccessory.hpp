#pragma once

#include <QMap>
#include <QString>

// Only currently connected, recognized accessories. The key is the Bluetooth
// address for matching reports, never a display label.
struct ConnectedAccessory
{
    QString name;
    int systemBattery = -1;

    bool operator==(const ConnectedAccessory &other) const
    {
        return name == other.name && systemBattery == other.systemBattery;
    }
};

using ConnectedAccessories = QMap<QString, ConnectedAccessory>;
