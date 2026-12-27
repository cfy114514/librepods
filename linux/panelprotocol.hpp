#pragma once

#include <QStringList>
#include <QVariantMap>

namespace Panel {
inline const QString service = QStringLiteral("me.kavishdevar.librepods");
inline const QString path = QStringLiteral("/battery");
inline const QString interface = QStringLiteral("me.kavishdevar.librepods.Battery");
inline const QString propertiesInterface = QStringLiteral("org.freedesktop.DBus.Properties");
inline const QStringList parts = {"Left", "Right", "Case", "Headset"};

// Only these fields can reach a status bar. In particular, do not forward
// arbitrary D-Bus fields as panel text or markup.
inline QVariantMap batteryInfo(const QVariantMap &properties)
{
    auto flag = [&](const QString &key) {
        const auto value = properties.value(key);
        return value.typeId() == QMetaType::Bool && value.toBool();
    };
    const bool connected = flag("Connected");
    const bool nearby = !connected && flag("Nearby");
    QVariantMap info{{"connected", connected}, {"nearby", nearby}};
    for (const auto &part : parts) {
        const auto prefix = part.toLower();
        const auto level = properties.value(part + "Level");
        const bool valid = (connected || nearby) && flag(part + "Available") &&
            level.typeId() == QMetaType::Int && level.toInt() >= 0 && level.toInt() <= 100;
        info.insert(prefix + "_available", valid);
        info.insert(prefix + "_level", valid ? level.toInt() : -1);
        info.insert(prefix + "_charging", valid && flag(part + "Charging"));
    }
    return info;
}
}
