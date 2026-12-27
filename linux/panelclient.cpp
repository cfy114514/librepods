#include "panelclient.hpp"
#include "panelprotocol.hpp"
#include <QCoreApplication>
#include <QDBusConnection>
#include <QDBusConnectionInterface>
#include <QDBusReply>
#include <QDBusServiceWatcher>
#include <QJsonDocument>
#include <QTextStream>
#include <cstdio>

namespace Panel {
namespace {
enum class Format { Text, Json, Waybar };

// A different process may own the well-known name. Require the complete
// property types and keep only the documented values for later deltas.
QVariantMap checkedProperties(const QVariantMap &values)
{
    QVariantMap result;
    auto take = [&](const QString &key, int type) {
        const auto value = values.value(key);
        if (value.typeId() != type)
            return false;
        result.insert(key, value);
        return true;
    };
    if (!take("Connected", QMetaType::Bool) || !take("Nearby", QMetaType::Bool))
        return {};
    for (const auto &part : parts)
        if (!take(part + "Level", QMetaType::Int) || !take(part + "Available", QMetaType::Bool) ||
            !take(part + "Charging", QMetaType::Bool))
            return {};
    return result;
}

QByteArray json(const QVariantMap &values)
{
    return QJsonDocument::fromVariant(values).toJson(QJsonDocument::Compact);
}

QByteArray formatStatus(const QVariantMap &properties, Format format)
{
    const auto info = batteryInfo(properties);
    if (format == Format::Json)
        return json(info);

    const bool connected = info.value("connected").toBool();
    const bool nearby = info.value("nearby").toBool();
    const QString state = connected ? "Connected" : (nearby ? "Nearby" : "Disconnected");
    QStringList labels;
    QStringList details{state};
    int percentage = -1;
    for (const auto &part : parts) {
        const auto key = part.toLower();
        const auto level = info.value(key + "_level").toInt();
        if (level < 0)
            continue;
        const bool charging = info.value(key + "_charging").toBool();
        const auto value = QString::number(level) + "%";
        labels << part.left(1) + " " + value + (charging ? "+" : "");
        details << part + " " + value + (charging ? " (charging)" : "");
        if (part == "Headset" || percentage < 0 || (part != "Case" && level < percentage))
            percentage = level;
    }
    if (format == Format::Text)
        return details.join("  ").toUtf8();

    QVariantMap bar{{"text", labels.isEmpty() && connected ? state : labels.join("  ")},
                    {"tooltip", details.join('\n')}, {"class", state.toLower()}};
    if (percentage >= 0)
        bar.insert("percentage", percentage);
    return json(bar);
}

class StatusClient final : public QObject
{
    Q_OBJECT
public:
    StatusClient(Format format, QDBusConnection bus) : m_format(format), m_bus(bus) {}

    int run(bool watch)
    {
        if (!m_bus.isConnected()) {
            QTextStream(stderr) << "Desktop session bus unavailable.\n";
            return 1;
        }
        QDBusServiceWatcher owner(service, m_bus, QDBusServiceWatcher::WatchForOwnerChange);
        if (watch) {
            if (!m_bus.connect(service, path, propertiesInterface, "PropertiesChanged", this,
                               SLOT(changed(QString,QVariantMap,QStringList,QDBusMessage)))) {
                QTextStream(stderr) << "Cannot subscribe to battery changes.\n";
                return 1;
            }
            connect(&owner, &QDBusServiceWatcher::serviceOwnerChanged, this,
                    [this](const QString &, const QString &, const QString &next) {
                m_owner = next;
                reload();
            });
        }
        m_owner = m_bus.interface()->serviceOwner(service).value();
        if (!reload(watch) && !watch) {
            QTextStream(stderr) << "Battery sharing unavailable. Enable desktop panel sharing in LibrePods settings.\n";
            return 1;
        }
        if (m_outputFailed)
            return 1;
        return watch ? QCoreApplication::exec() : 0;
    }

private slots:
    void changed(const QString &name, const QVariantMap &updates, const QStringList &invalidated,
                 const QDBusMessage &message)
    {
        if (name != interface || message.service() != m_owner)
            return;
        if (m_properties.isEmpty() || !invalidated.isEmpty()) {
            reload();
            return;
        }
        for (auto it = updates.cbegin(); it != updates.cend(); ++it)
            if (m_properties.contains(it.key()))
                m_properties.insert(it.key(), it.value());
        m_properties = checkedProperties(m_properties);
        publish();
    }

private:
    bool reload(bool clearOnLoss = true)
    {
        m_properties.clear();
        if (!m_owner.isEmpty()) {
            // Read from this specific owner only. A status query must never
            // start another app or keep stale values when sharing stops.
            auto call = QDBusMessage::createMethodCall(m_owner, path, propertiesInterface, "GetAll");
            call.setAutoStartService(false);
            call << interface;
            const QDBusReply<QVariantMap> reply = m_bus.call(call, QDBus::Block, 1500);
            if (reply.isValid())
                m_properties = checkedProperties(reply.value());
        }
        if (clearOnLoss || !m_properties.isEmpty())
            publish();
        return !m_properties.isEmpty();
    }

    void publish()
    {
        auto line = formatStatus(m_properties, m_format);
        if (m_last == line)
            return;
        m_last = line;
        line.append('\n');
        if (std::fwrite(line.constData(), 1, size_t(line.size()), stdout) != size_t(line.size()) ||
            std::fflush(stdout) != 0) {
            m_outputFailed = true;
            QCoreApplication::exit(1);
        }
    }

    Format m_format;
    QDBusConnection m_bus;
    QString m_owner;
    QVariantMap m_properties;
    QByteArray m_last;
    bool m_outputFailed = false;
};
}

int runStatus(const QStringList &arguments)
{
    bool watch = false;
    Format format = Format::Text;
    for (const auto &argument : arguments) {
        if (argument == "--watch" && !watch)
            watch = true;
        else if (argument == "--json" && format == Format::Text)
            format = Format::Json;
        else if (argument == "--waybar" && format == Format::Text)
            format = Format::Waybar;
        else {
            QTextStream(stderr) << "Usage: librepods-ctl status [--json | --waybar] [--watch]\n";
            return 1;
        }
    }
    return StatusClient(format, QDBusConnection::sessionBus()).run(watch);
}
}

#include "panelclient.moc"
