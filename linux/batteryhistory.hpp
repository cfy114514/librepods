#pragma once

#include "deviceinfo.hpp"
#include <QDateTime>
#include <QJsonDocument>
#include <QJsonObject>
#include <QSettings>
#include <QTimer>
#include <functional>
#include <utility>

// A display-only snapshot. Never restore these values into Battery, the tray or BlueZ.
class BatteryHistory final : public QObject
{
    Q_OBJECT
    Q_PROPERTY(bool enabled READ enabled WRITE setEnabled NOTIFY enabledChanged)
    Q_PROPERTY(QVariantList readings READ readings NOTIFY readingsChanged)

public:
    using Clock = std::function<qint64()>;

    explicit BatteryHistory(QSettings &settings, DeviceInfo &device, QObject *parent = nullptr,
                            Clock now = QDateTime::currentMSecsSinceEpoch)
        : QObject(parent), m_settings(settings), m_now(std::move(now)),
          m_owner(device.lastAddress()), m_enabled(settings.value(preference).toString() == "true")
    {
        m_expiry.setSingleShot(true);
        connect(&m_expiry, &QTimer::timeout, this, &BatteryHistory::refresh);
        connect(device.getBattery(), &Battery::readingsReceived, this, &BatteryHistory::receive);
        connect(&device, &DeviceInfo::lastAddressChanged, this, [this](const QString &address) {
            m_owner = address;
            clear();
        });
        restore();
    }

    bool enabled() const { return m_enabled; }

    void setEnabled(bool enabled)
    {
        if (m_enabled == enabled)
            return;
        m_enabled = enabled;
        m_settings.setValue(preference, enabled);
        if (!enabled)
            clear();
        emit enabledChanged();
    }

    QVariantList readings() const
    {
        const auto now = m_now();
        QVariantList result;
        for (const auto part : parts) {
            const auto sample = m_samples.value(part);
            if (!sample.valid(now))
                continue;
            result.append(QVariantMap{
                {"label", label(part)},
                {"level", sample.level},
                {"reportedAt", QDateTime::fromMSecsSinceEpoch(sample.at)}
            });
        }
        return result;
    }

    // Recheck wall time on wake and reopen, including clock corrections.
    void refresh()
    {
        const auto now = m_now();
        if (prune(now))
            save();
        schedule(now);
    }

signals:
    void enabledChanged();
    void readingsChanged();

private:
    using Part = Battery::Component;
    inline static constexpr Part parts[] = {Part::Headset, Part::Left, Part::Right, Part::Case};
    static constexpr qint64 lifetime = 7LL * 24 * 60 * 60 * 1000;
    inline static const QString preference = QStringLiteral("battery/rememberLevels");
    inline static const QString snapshot = QStringLiteral("battery/lastReport");

    struct Sample
    {
        int level = -1;
        qint64 at = 0;

        bool valid(qint64 now) const
        {
            return level >= 0 && level <= 100 && at > 0 && at <= now && now - at < lifetime;
        }
    };

    static QString label(Part part)
    {
        switch (part) {
        case Part::Left: return tr("Left earbud");
        case Part::Right: return tr("Right earbud");
        case Part::Case: return tr("Charging case");
        case Part::Headset: return tr("Headphones");
        default: return {};
        }
    }

    void receive(const Battery::Readings &report)
    {
        if (!m_enabled || m_owner.isEmpty())
            return;
        const auto now = m_now();
        bool changed = prune(now);
        if (!m_samples.isEmpty() && report.contains(Part::Headset) != m_samples.contains(Part::Headset)) {
            m_samples.clear();
            changed = true;
        }
        for (auto it = report.cbegin(); it != report.cend(); ++it) {
            const Sample sample{it.value().level, now};
            const auto last = m_samples.value(it.key());
            // The UI shows minutes. Identical reports during that minute
            // need neither another settings write nor a view update.
            if (!sample.valid(now) || (last.level == sample.level && last.at / 60'000 == now / 60'000))
                continue;
            m_samples.insert(it.key(), sample);
            changed = true;
        }
        if (changed) {
            save();
            schedule(now);
        }
    }

    void restore()
    {
        if (!m_settings.contains(snapshot))
            return;
        const auto data = QJsonDocument::fromJson(m_settings.value(snapshot).toByteArray()).object();
        if (!m_enabled || m_owner.isEmpty() || data.value("address").toString() != m_owner) {
            clear();
            return;
        }
        const auto now = m_now();
        for (const auto part : parts) {
            const auto entry = data.value(QString::number(int(part))).toObject();
            const Sample sample{entry.value("level").toInt(-1), entry.value("at").toInteger()};
            if (sample.valid(now))
                m_samples.insert(part, sample);
        }
        if (m_samples.size() > 1 && m_samples.contains(Part::Headset))
            m_samples.clear();
        if (m_samples.isEmpty() || data.size() != m_samples.size() + 1)
            save();
        schedule(now);
    }

    bool prune(qint64 now)
    {
        return m_samples.removeIf([now](auto it) { return !it.value().valid(now); }) != 0;
    }

    void schedule(qint64 now)
    {
        m_expiry.stop();
        if (m_samples.isEmpty())
            return;
        qint64 earliest = now;
        for (const auto &sample : std::as_const(m_samples))
            earliest = qMin(earliest, sample.at);
        m_expiry.start(int(lifetime - (now - earliest)));
    }

    void clear()
    {
        m_expiry.stop();
        if (m_samples.isEmpty()) {
            m_settings.remove(snapshot);
            return;
        }
        m_samples.clear();
        save();
    }

    void save()
    {
        if (m_samples.isEmpty()) {
            m_settings.remove(snapshot);
        } else {
            QJsonObject data{{"address", m_owner}};
            for (auto it = m_samples.cbegin(); it != m_samples.cend(); ++it) {
                data.insert(QString::number(int(it.key())), QJsonObject{
                    {"level", it.value().level}, {"at", it.value().at}
                });
            }
            m_settings.setValue(snapshot, QJsonDocument(data).toJson(QJsonDocument::Compact));
        }
        emit readingsChanged();
    }

    QSettings &m_settings;
    const Clock m_now;
    QString m_owner;
    bool m_enabled;
    QMap<Part, Sample> m_samples;
    QTimer m_expiry;
};
