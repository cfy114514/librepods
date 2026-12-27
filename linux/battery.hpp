#pragma once

#include <QByteArray>
#include <QDeadlineTimer>
#include <QMap>
#include <QString>
#include <QObject>
#include <QSet>
#include <QStringList>
#include <QTimer>
#include <functional>
#include <utility>

#include "airpods_packets.h"
#include "logger.h"

class Battery : public QObject
{
    Q_OBJECT

    Q_PROPERTY(quint8 leftPodLevel READ getLeftPodLevel NOTIFY batteryStatusChanged)
    Q_PROPERTY(bool leftPodCharging READ isLeftPodCharging NOTIFY batteryStatusChanged)
    Q_PROPERTY(bool leftPodAvailable READ isLeftPodAvailable NOTIFY batteryStatusChanged)
    Q_PROPERTY(quint8 rightPodLevel READ getRightPodLevel NOTIFY batteryStatusChanged)
    Q_PROPERTY(bool rightPodCharging READ isRightPodCharging NOTIFY batteryStatusChanged)
    Q_PROPERTY(bool rightPodAvailable READ isRightPodAvailable NOTIFY batteryStatusChanged)
    Q_PROPERTY(quint8 headsetLevel READ getHeadsetLevel NOTIFY batteryStatusChanged)
    Q_PROPERTY(bool headsetCharging READ isHeadsetCharging NOTIFY batteryStatusChanged)
    Q_PROPERTY(bool headsetAvailable READ isHeadsetAvailable NOTIFY batteryStatusChanged)
    Q_PROPERTY(quint8 caseLevel READ getCaseLevel NOTIFY batteryStatusChanged)
    Q_PROPERTY(bool caseCharging READ isCaseCharging NOTIFY batteryStatusChanged)
    Q_PROPERTY(bool caseAvailable READ isCaseAvailable NOTIFY batteryStatusChanged)

public:
    using Clock = std::function<qint64()>;

    explicit Battery(QObject *parent = nullptr,
                     Clock now = [] { return QDeadlineTimer::current(Qt::PreciseTimer).deadline(); })
        : QObject(parent), m_now(std::move(now))
    {
        m_expiry.setSingleShot(true);
        m_expiry.setTimerType(Qt::PreciseTimer);
        connect(&m_expiry, &QTimer::timeout, this, &Battery::expireAdvertisements);
    }

    void reset()
    {
        m_validUntil.clear();
        publish({}, Component::Unknown);
    }

    void expireAdvertisements() { publish(states, primaryPod); }

    // Enum for AirPods components
    enum class Component
    {
        Unknown = 0x00,
        Headset = 0x01, // AirPods Max
        Right = 0x02,
        Left = 0x04,
        Case = 0x08,
    };
    Q_ENUM(Component)

    enum class BatteryStatus
    {
        Unknown = 0x00,
        Charging = 0x01,
        Discharging = 0x02,
        Disconnected = 0x04,
        OptimizedCharging = 0x05,
    };
    Q_ENUM(BatteryStatus)

    // Struct to hold battery level and status
    struct BatteryState
    {
        quint8 level = 0; // Battery level (0-100), 0 if unknown
        BatteryStatus status = BatteryStatus::Disconnected;

        bool operator==(const BatteryState &other) const
        {
            return level == other.level && status == other.status;
        }
    };

    struct DisplayReading
    {
        int level = -1;
        bool charging = false;
    };

    using Readings = QMap<Component, BatteryState>;
    const Readings &currentReadings() const { return states; }

    // Apply a report atomically. Partial reports update only the components present.
    bool parsePacket(const QByteArray &packet)
    {
        if (packet.size() < 7 || !packet.startsWith(AirPodsPackets::Parse::BATTERY_STATUS))
            return false;

        const auto count = quint8(packet[6]);
        if (!count || count > 3 || packet.size() != 7 + 5 * count)
            return false;

        auto next = states;
        QSet<Component> seen;
        Readings readings;
        Component first = Component::Unknown;
        for (int offset = 7; offset < packet.size(); offset += 5) {
            const auto component = Component(quint8(packet[offset]));
            const auto level = quint8(packet[offset + 2]);
            const auto status = BatteryStatus(quint8(packet[offset + 3]));
            if (packet[offset + 1] != 1 || packet[offset + 4] != 1 || seen.contains(component))
                return false;
            if (component != Component::Left && component != Component::Right &&
                component != Component::Case && !(component == Component::Headset && count == 1))
                return false;

            switch (status) {
            case BatteryStatus::Charging:
            case BatteryStatus::OptimizedCharging:
            case BatteryStatus::Discharging:
                if (level > 100) return false;
                readings[component] = {level, status};
                break;
            case BatteryStatus::Unknown:
            case BatteryStatus::Disconnected:
                next.remove(component);
                break;
            default:
                return false;
            }

            seen.insert(component);
            if (component != Component::Case && first == Component::Unknown)
                first = component;
        }

        if (first == Component::Headset) {
            next.remove(Component::Left);
            next.remove(Component::Right);
            next.remove(Component::Case);
        } else {
            next.remove(Component::Headset);
            if (first == Component::Unknown && primaryPod != Component::Headset)
                first = primaryPod;
        }
        // A fresh control report supersedes the broadcast lifetime even when
        // its percentage and charging state have not changed.
        for (const auto component : std::as_const(seen))
            m_validUntil.remove(component);
        next.insert(readings);
        publish(next, first);
        if (!readings.isEmpty())
            emit readingsReceived(readings);
        // Only explicit removals clear a remembered part. Omitted parts keep
        // their own deadline. BLE broadcasts never refresh this cache.
        for (auto part : std::as_const(seen))
            if (!readings.contains(part))
                readings.insert(part, {});
        emit controlReportReceived(readings);
        return true;
    }

    bool parseEncryptedPacket(const QByteArray &packet, bool isLeftPodPrimary, bool podInCase, bool isHeadset)
    {
        if (packet.size() != 16)
            return false;

        // Seven low bits encode a percentage. Values above 100 are unavailable,
        // including 0x7f on platforms where plain char is unsigned.
        Readings readings;
        const auto primary = isLeftPodPrimary ? Component::Left : Component::Right;
        const auto secondary = isLeftPodPrimary ? Component::Right : Component::Left;
        for (int i = 1; i <= 3; ++i) {
            const auto raw = quint8(packet[i]);
            const auto level = quint8(raw & 0x7f);
            if (level > 100) continue;
            const auto status = (raw & 0x80) ? BatteryStatus::Charging : BatteryStatus::Discharging;
            if (isHeadset) {
                readings[Component::Headset] = {level, status};
                break;
            }
            if (i == 3 && !podInCase) continue;
            const auto component = i == 1 ? primary : (i == 2 ? secondary : Component::Case);
            readings[component] = {level, status};
        }
        if (readings.isEmpty())
            return false;

        auto next = states;
        if (isHeadset || primaryPod == Component::Headset)
            next.clear();
        next.insert(readings);
        const auto deadline = m_now() + broadcastLifetimeMs;
        for (auto it = readings.cbegin(); it != readings.cend(); ++it)
            m_validUntil.insert(it.key(), deadline);
        publish(next, isHeadset ? Component::Headset : primary);
        emit readingsReceived(readings);
        return true;
    }

    DisplayReading accessoryReading() const
    {
        const auto headset = reading(Component::Headset);
        if (headset.level >= 0) return headset;
        const auto left = reading(Component::Left);
        const auto right = reading(Component::Right);
        if (left.level < 0) return right;
        if (right.level < 0) return left;
        if (left.level != right.level) return left.level < right.level ? left : right;
        // A shared minimum is only charging when both buds are charging.
        return {left.level, left.charging && right.charging};
    }

    DisplayReading displayReading() const
    {
        const auto accessory = accessoryReading();
        return accessory.level < 0 ? reading(Component::Case) : accessory;
    }

    int accessoryLevel() const { return accessoryReading().level; }
    int displayLevel() const { return displayReading().level; }

    // Get the raw state for a component
    BatteryState getState(Component comp) const
    {
        return states.value(comp, {});
    }

    // Get a formatted status string including charging state
    QString getComponentStatus(Component comp) const
    {
        BatteryState state = getState(comp);
        if (state.status == BatteryStatus::Disconnected)
        {
            return "Unknown";
        }

        QString statusStr;
        switch (state.status)
        {
        case BatteryStatus::OptimizedCharging:
        case BatteryStatus::Charging:
            statusStr = "Charging";
            break;
        case BatteryStatus::Discharging:
            statusStr = "Discharging";
            break;
        case BatteryStatus::Disconnected:
            statusStr = "Disconnected";
            break;
        default:
            statusStr = "Invalid";
            break;
        }
        return QString("%1% (%2)").arg(state.level).arg(statusStr);
    }

    Component getPrimaryPod() const { return primaryPod; }
    Component getSecondaryPod() const
    {
        if (primaryPod == Component::Left) return Component::Right;
        if (primaryPod == Component::Right) return Component::Left;
        return Component::Unknown;
    }

    quint8 getLeftPodLevel() const { return states.value(Component::Left).level; }
    bool isLeftPodCharging() const { return isStatus(Component::Left, BatteryStatus::Charging); }
    bool isLeftPodAvailable() const { return !isStatus(Component::Left, BatteryStatus::Disconnected); }
    quint8 getRightPodLevel() const { return states.value(Component::Right).level; }
    bool isRightPodCharging() const { return isStatus(Component::Right, BatteryStatus::Charging); }
    bool isRightPodAvailable() const { return !isStatus(Component::Right, BatteryStatus::Disconnected); }
    quint8 getCaseLevel() const { return states.value(Component::Case).level; }
    bool isCaseCharging() const { return isStatus(Component::Case, BatteryStatus::Charging); }
    bool isCaseAvailable() const { return !isStatus(Component::Case, BatteryStatus::Disconnected); }
    quint8 getHeadsetLevel() const { return states.value(Component::Headset).level; }
    bool isHeadsetCharging() const { return isStatus(Component::Headset, BatteryStatus::Charging); }
    bool isHeadsetAvailable() const { return !isStatus(Component::Headset, BatteryStatus::Disconnected); }

signals:
    // Only the valid components of this packet, even when levels repeat.
    void readingsReceived(const Readings &readings);
    void controlReportReceived(const Readings &updates);
    void batteryStatusChanged();
    void primaryChanged();

public:
    bool hasAdvertisement(Component component) const { return m_validUntil.value(component, -1) > m_now(); }

    DisplayReading reading(Component component) const
    {
        const auto state = getState(component);
        if (state.status == BatteryStatus::Disconnected || state.status == BatteryStatus::Unknown) return {};
        return {state.level, state.status == BatteryStatus::Charging || state.status == BatteryStatus::OptimizedCharging};
    }

private:
    void publish(Readings next, Component primary)
    {
        if (!m_validUntil.isEmpty()) {
            const auto now = m_now();
            auto earliest = now + broadcastLifetimeMs;
            for (auto it = m_validUntil.begin(); it != m_validUntil.end();) {
                if (it.value() <= now || !next.contains(it.key())) {
                    next.remove(it.key());
                    it = m_validUntil.erase(it);
                } else {
                    earliest = qMin(earliest, it.value());
                    ++it;
                }
            }
            // All new deadlines are later than an already armed timer. Let
            // that wake-up recheck the latest readings instead of polling.
            if (!m_validUntil.isEmpty() && !m_expiry.isActive())
                m_expiry.start(int(earliest - now));
            if (next.isEmpty())
                primary = Component::Unknown;
        }
        if (m_validUntil.isEmpty())
            m_expiry.stop();

        const bool changed = states != next;
        if (changed) states = next;
        setPrimary(primary);
        if (changed) emit batteryStatusChanged();
    }

    bool isStatus(Component component, BatteryStatus status) const
    {
        const auto current = states.value(component).status;
        return current == status ||
               (current == BatteryStatus::OptimizedCharging && status == BatteryStatus::Charging);
    }

    void setPrimary(Component primary)
    {
        if (primaryPod == primary)
            return;
        primaryPod = primary;
        emit primaryChanged();
    }

    // Three discovery windows (4s scanning, 6s idle) without a fresh report.
    static constexpr int broadcastLifetimeMs = 30'000;
    const Clock m_now;
    QMap<Component, qint64> m_validUntil;
    QTimer m_expiry;
    Readings states;
    Component primaryPod = Component::Unknown;
};
