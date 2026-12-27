#pragma once

#include "battery.hpp"
#include "panelprotocol.hpp"
#include <QDBusConnection>
#include <QDBusMessage>

// This object is the entire session-bus API. Do not export the tray app,
// DeviceInfo, writable settings or the stored battery history.
class PanelBattery final : public QObject
{
    Q_OBJECT
    Q_CLASSINFO("D-Bus Interface", "me.kavishdevar.librepods.Battery")
    Q_PROPERTY(bool Connected READ connected)
    Q_PROPERTY(bool Nearby READ nearby)
    Q_PROPERTY(int LeftLevel READ leftLevel)
    Q_PROPERTY(int RightLevel READ rightLevel)
    Q_PROPERTY(int CaseLevel READ caseLevel)
    Q_PROPERTY(int HeadsetLevel READ headsetLevel)
    Q_PROPERTY(bool LeftAvailable READ leftAvailable)
    Q_PROPERTY(bool RightAvailable READ rightAvailable)
    Q_PROPERTY(bool CaseAvailable READ caseAvailable)
    Q_PROPERTY(bool HeadsetAvailable READ headsetAvailable)
    Q_PROPERTY(bool LeftCharging READ leftCharging)
    Q_PROPERTY(bool RightCharging READ rightCharging)
    Q_PROPERTY(bool CaseCharging READ caseCharging)
    Q_PROPERTY(bool HeadsetCharging READ headsetCharging)

public:
    explicit PanelBattery(Battery &battery, std::function<bool()> live, QObject *parent = nullptr,
                          const QDBusConnection &bus = QDBusConnection::sessionBus())
        : QObject(parent), m_battery(battery), m_live(std::move(live)), m_bus(bus)
    {
        connect(&battery, &Battery::batteryStatusChanged, this, &PanelBattery::refresh);
    }

    ~PanelBattery() override { setEnabled(false); }

    bool active() const { return m_active; }

    bool setEnabled(bool enabled)
    {
        if (m_active == enabled)
            return true;
        if (!enabled) {
            m_active = false;
            m_properties.clear();
            m_bus.unregisterObject(Panel::path);
            m_bus.unregisterService(Panel::service);
            return true;
        }

        if (!m_bus.isConnected())
            return false;
        m_properties = snapshot();
        if (!m_bus.registerObject(Panel::path, this, QDBusConnection::ExportScriptableProperties |
                                                    QDBusConnection::ExportScriptableSlots)) {
            m_properties.clear();
            return false;
        }
        if (!m_bus.registerService(Panel::service)) {
            m_bus.unregisterObject(Panel::path);
            m_properties.clear();
            return false;
        }
        m_active = true;
        return true;
    }

    void refresh()
    {
        if (!active())
            return;
        const auto next = snapshot();
        if (next == m_properties)
            return;
        QVariantMap changes;
        for (auto it = next.cbegin(); it != next.cend(); ++it)
            if (it.value() != m_properties.value(it.key()))
                changes.insert(it.key(), it.value());
        m_properties = next;
        auto message = QDBusMessage::createSignal(Panel::path, Panel::propertiesInterface, "PropertiesChanged");
        message << Panel::interface << changes << QStringList{};
        m_bus.send(message);
    }

    bool connected() const { return m_properties.value("Connected").toBool(); }
    bool nearby() const { return m_properties.value("Nearby").toBool(); }
    int leftLevel() const { return m_properties.value("LeftLevel", -1).toInt(); }
    int rightLevel() const { return m_properties.value("RightLevel", -1).toInt(); }
    int caseLevel() const { return m_properties.value("CaseLevel", -1).toInt(); }
    int headsetLevel() const { return m_properties.value("HeadsetLevel", -1).toInt(); }
    bool leftAvailable() const { return leftLevel() >= 0; }
    bool rightAvailable() const { return rightLevel() >= 0; }
    bool caseAvailable() const { return caseLevel() >= 0; }
    bool headsetAvailable() const { return headsetLevel() >= 0; }
    bool leftCharging() const { return m_properties.value("LeftCharging").toBool(); }
    bool rightCharging() const { return m_properties.value("RightCharging").toBool(); }
    bool caseCharging() const { return m_properties.value("CaseCharging").toBool(); }
    bool headsetCharging() const { return m_properties.value("HeadsetCharging").toBool(); }

public slots:
    Q_SCRIPTABLE QVariantMap GetBatteryInfo() const { return Panel::batteryInfo(m_properties); }

private:
    QVariantMap snapshot() const
    {
        const bool connected = m_live();
        bool nearby = false;
        QVariantMap values{{"Connected", connected}};
        auto add = [&](const QString &name, Battery::Component part) {
            // A control link can close before its readings have been cleared.
            // Only unexpired broadcasts are eligible while disconnected.
            const auto reading = connected || m_battery.hasAdvertisement(part)
                ? m_battery.reading(part) : Battery::DisplayReading{};
            const bool available = reading.level >= 0;
            values.insert(name + "Level", reading.level);
            values.insert(name + "Charging", reading.charging);
            values.insert(name + "Available", available);
            nearby |= !connected && available;
        };
        add("Left", Battery::Component::Left);
        add("Right", Battery::Component::Right);
        add("Case", Battery::Component::Case);
        add("Headset", Battery::Component::Headset);
        values.insert("Nearby", nearby);
        return values;
    }

    Battery &m_battery;
    std::function<bool()> m_live;
    QDBusConnection m_bus;
    QVariantMap m_properties;
    bool m_active = false;
};
