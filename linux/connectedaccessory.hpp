#pragma once

#include <QCoreApplication>
#include <QMap>
#include <QRegularExpression>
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

inline QString accessoryDisplayName(QString name)
{
    // BlueZ may fall back to the Bluetooth address for an unnamed accessory.
    // Keep the panel tooltip plain text and one line per name.
    static const QRegularExpression address(
        QStringLiteral("(?:[0-9a-fA-F]{2}[:_-]){5}[0-9a-fA-F]{2}|^[0-9a-fA-F]{12}$"));
    static const QRegularExpression controls(QStringLiteral("[\\p{Cc}\\p{Cf}]"));
    name.replace(controls, " ");
    name = name.simplified();
    if (name.isEmpty() || name.contains(address))
        return QCoreApplication::translate("TrayIconManager", "Headphones");
    name.replace('<', QChar(0x2039)).replace('>', QChar(0x203a));
    if (name.size() > 48) {
        name.truncate(name.at(47).isHighSurrogate() ? 47 : 48);
        name.append(QChar(0x2026));
    }
    return name;
}

// Build names in stable address order before bringing the active pair to
// the top of a tooltip. The window and menu must use the same numbers.
inline QMap<QString, QString> accessoryLabels(const ConnectedAccessories &devices)
{
    QMap<QString, QString> labels;
    QMap<QString, int> counts;
    for (auto it = devices.cbegin(); it != devices.cend(); ++it) {
        const auto name = accessoryDisplayName(it->name);
        labels.insert(it.key(), name);
        ++counts[name];
    }
    QMap<QString, int> index;
    for (auto it = labels.begin(); it != labels.end(); ++it) {
        const auto name = it.value();
        if (counts.value(name) > 1) {
            // A real alias can already end in “ #1”.
            do {
                it.value() = name + QStringLiteral(" #%1").arg(++index[name]);
            } while (counts.contains(it.value()));
        }
    }
    return labels;
}
