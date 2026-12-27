#pragma once

#include <QObject>
#include <QByteArray>
#include <QSettings>
#include <QTimer>
#include <optional>
#include "battery.hpp"
#include "enums.h"
#include "eardetection.hpp"

using namespace AirpodsTrayApp::Enums;

class DeviceInfo : public QObject
{
    Q_OBJECT
    Q_PROPERTY(QString batteryStatus READ batteryStatus WRITE setBatteryStatus NOTIFY batteryStatusChanged)
    Q_PROPERTY(int noiseControlMode READ noiseControlModeInt WRITE setNoiseControlModeInt NOTIFY noiseControlModeChangedInt)
    Q_PROPERTY(bool conversationalAwareness READ conversationalAwareness WRITE setConversationalAwareness NOTIFY conversationalAwarenessChanged)
    Q_PROPERTY(bool hearingAidEnabled READ hearingAidEnabled WRITE setHearingAidEnabled NOTIFY hearingAidEnabledChanged)
    Q_PROPERTY(int adaptiveNoiseLevel READ adaptiveNoiseLevel NOTIFY adaptiveNoiseLevelChanged)
    Q_PROPERTY(bool hasAdaptiveLevel READ hasAdaptiveLevel NOTIFY adaptiveNoiseLevelChanged)
    Q_PROPERTY(bool adaptiveLevelPending READ adaptiveLevelPending NOTIFY adaptiveNoiseLevelChanged)
    Q_PROPERTY(QString deviceName READ deviceName WRITE setDeviceName NOTIFY deviceNameChanged)
    Q_PROPERTY(Battery *battery READ getBattery CONSTANT)
    Q_PROPERTY(bool oneBudANCMode READ oneBudANCMode WRITE setOneBudANCMode NOTIFY oneBudANCModeChanged)
    Q_PROPERTY(AirPodsModel model READ model WRITE setModel NOTIFY modelChanged)
    Q_PROPERTY(bool supportsNoiseControl READ supportsNoiseControl NOTIFY modelChanged)
    Q_PROPERTY(bool offAllowed READ offAllowed NOTIFY offAllowedChanged)
    Q_PROPERTY(bool supportsAdaptiveAudio READ supportsAdaptiveAudio NOTIFY modelChanged)
    Q_PROPERTY(bool supportsHearingAid READ supportsHearingAid NOTIFY modelChanged)
    Q_PROPERTY(bool supportsOneBudAnc READ supportsOneBudAnc NOTIFY modelChanged)
    Q_PROPERTY(int reportedNoiseModeIndex READ reportedNoiseModeIndex NOTIFY reportedNoiseModeChanged)
    Q_PROPERTY(bool adaptiveModeActive READ adaptiveModeActive NOTIFY reportedNoiseModeChanged)
    Q_PROPERTY(QString podIcon READ podIcon NOTIFY modelChanged)
    Q_PROPERTY(QString caseIcon READ caseIcon NOTIFY modelChanged)
    Q_PROPERTY(bool leftPodInEar READ isLeftPodInEar NOTIFY primaryChanged)
    Q_PROPERTY(bool rightPodInEar READ isRightPodInEar NOTIFY primaryChanged)
    Q_PROPERTY(QString bluetoothAddress READ bluetoothAddress WRITE setBluetoothAddress NOTIFY bluetoothAddressChanged)
    Q_PROPERTY(bool hasPairingKeys READ hasPairingKeys NOTIFY pairingKeysChanged)

public:
    explicit DeviceInfo(QObject *parent = nullptr) : QObject(parent), m_battery(new Battery(this)), m_earDetection(new EarDetection(this)) {
        connect(getEarDetection(), &EarDetection::statusChanged, this, &DeviceInfo::primaryChanged);
        connect(m_battery, &Battery::primaryChanged, this, &DeviceInfo::primaryChanged);
        connect(m_battery, &Battery::batteryStatusChanged, this, &DeviceInfo::updateBatteryStatus);
        m_levelTimeout.setSingleShot(true);
        m_levelTimeout.setInterval(3500);
        connect(&m_levelTimeout, &QTimer::timeout, this, &DeviceInfo::cancelLevelRequest);
    }

    QString batteryStatus() const { return m_batteryStatus; }
    void setBatteryStatus(const QString &status)
    {
        if (m_batteryStatus != status)
        {
            m_batteryStatus = status;
            emit batteryStatusChanged(status);
        }
    }

    NoiseControlMode noiseControlMode() const { return m_noiseControlMode; }
    // The displayed default and any local UI write are not accessory reports.
    std::optional<NoiseControlMode> reportedNoiseMode() const { return m_reportedNoiseMode; }
    int reportedNoiseModeIndex() const { return m_reportedNoiseMode ? int(*m_reportedNoiseMode) : -1; }
    void receiveNoiseControlMode(NoiseControlMode mode)
    {
        const bool changed = m_reportedNoiseMode != mode;
        m_reportedNoiseMode = mode;
        if (!adaptiveModeActive())
            cancelLevelRequest();
        setNoiseControlMode(mode);
        if (changed)
            emit reportedNoiseModeChanged();
    }

    void setNoiseControlMode(NoiseControlMode mode)
    {
        if (m_noiseControlMode != mode)
        {
            m_noiseControlMode = mode;
            emit noiseControlModeChanged(mode);
            emit noiseControlModeChangedInt(static_cast<int>(mode));
        }
    }
    int noiseControlModeInt() const { return static_cast<int>(noiseControlMode()); }
    void setNoiseControlModeInt(int mode) { setNoiseControlMode(static_cast<NoiseControlMode>(mode)); }

    bool conversationalAwareness() const { return m_conversationalAwareness; }
    void setConversationalAwareness(bool enabled)
    {
        if (m_conversationalAwareness != enabled)
        {
            m_conversationalAwareness = enabled;
            emit conversationalAwarenessChanged(enabled);
        }
    }

    bool hearingAidEnabled() const { return m_hearingAidEnabled; }
    void setHearingAidEnabled(bool enabled)
    {
        if (m_hearingAidEnabled != enabled)
        {
            m_hearingAidEnabled = enabled;
            emit hearingAidEnabledChanged(enabled);
        }
    }

    // The midpoint is only a starting position for the slider. It must never
    // suppress the user's first request or count as an accessory report.
    int adaptiveNoiseLevel() const { return m_requestedLevel.value_or(m_reportedLevel.value_or(50)); }
    bool hasAdaptiveLevel() const { return m_reportedLevel.has_value(); }
    bool adaptiveLevelPending() const { return m_requestedLevel.has_value(); }

    bool canRequestAdaptiveLevel(int level) const
    {
        return level >= 0 && level <= 100 && adaptiveModeActive() && supportsAdaptiveAudio() &&
               (m_requestedLevel ? *m_requestedLevel != level : m_reportedLevel != level);
    }

    void adaptiveLevelQueued(int level)
    {
        if (!canRequestAdaptiveLevel(level))
            return;
        m_requestedLevel = level;
        m_levelTimeout.start();
        emit adaptiveNoiseLevelChanged();
    }

    void receiveAdaptiveLevel(int level)
    {
        if (level < 0 || level > 100 || (m_reportedLevel == level && m_requestedLevel != level))
            return;
        m_reportedLevel = level;
        // An echo of an earlier write must not move the thumb back over a
        // newer request. Keep the latest report for the timeout fallback.
        if (m_requestedLevel == level) {
            m_requestedLevel.reset();
            m_levelTimeout.stop();
        }
        emit adaptiveNoiseLevelChanged();
    }

    QString deviceName() const { return m_deviceName; }
    void setDeviceName(const QString &name)
    {
        if (m_deviceName != name)
        {
            m_deviceName = name;
            emit deviceNameChanged(name);
        }
    }

    Battery *getBattery() const { return m_battery; }

    bool oneBudANCMode() const { return m_oneBudANCMode; }
    void setOneBudANCMode(bool enabled)
    {
        if (m_oneBudANCMode != enabled)
        {
            m_oneBudANCMode = enabled;
            emit oneBudANCModeChanged(enabled);
        }
    }

    AirPodsModel model() const { return m_model; }
    void setModel(AirPodsModel model)
    {
        if (m_model != model)
        {
            m_model = model;
            emit modelChanged();
        }
    }

    // The model number is more specific than some BLE family identifiers.
    void applyAdvertisedModel(AirPodsModel advertised)
    {
        if (model() == AirPodsModel::Unknown && advertised != AirPodsModel::Unknown)
            setModel(advertised);
    }

    QByteArray magicAccIRK() const { return m_magicAccIRK; }
    QByteArray magicAccEncKey() const { return m_magicAccEncKey; }
    bool hasPairingKeys() const { return m_magicAccIRK.size() == 16 && m_magicAccEncKey.size() == 16; }

    void setPairingKeys(const QByteArray &irk, const QByteArray &key)
    {
        if (m_magicAccIRK == irk && m_magicAccEncKey == key)
            return;
        m_magicAccIRK = irk;
        m_magicAccEncKey = key;
        emit pairingKeysChanged();
    }

    QString modelNumber() const { return m_modelNumber; }
    void setModelNumber(const QString &modelNumber) { m_modelNumber = modelNumber; }

    QString manufacturer() const { return m_manufacturer; }
    void setManufacturer(const QString &manufacturer) { m_manufacturer = manufacturer; }

    QString bluetoothAddress() const { return m_bluetoothAddress; }
    void setBluetoothAddress(const QString &address)
    {
        if (m_bluetoothAddress != address)
        {
            m_bluetoothAddress = address;
            emit bluetoothAddressChanged(address);
        }
    }

    QString podIcon() const { return getModelIcon(model()).first; }
    QString caseIcon() const { return getModelIcon(model()).second; }
    bool isLeftPodInEar() const
    {
        if (getBattery()->getPrimaryPod() == Battery::Component::Left) return getEarDetection()->isPrimaryInEar();
        else return getEarDetection()->isSecondaryInEar();
    }
    bool isRightPodInEar() const
    {
        if (getBattery()->getPrimaryPod() == Battery::Component::Right) return getEarDetection()->isPrimaryInEar();
        else return getEarDetection()->isSecondaryInEar();
    }

    // Keep unrecognized future models controllable. Known capabilities follow
    // the same model matrix as android/core's AirPodsSpecs.
    bool supportsNoiseControl() const
    {
        return m_model != AirPodsModel::AirPods1 && m_model != AirPodsModel::AirPods2 &&
               m_model != AirPodsModel::AirPods3 && m_model != AirPodsModel::AirPods4;
    }

    bool supportsAdaptiveAudio() const
    {
        return supportsNoiseControl() && m_model != AirPodsModel::AirPodsPro &&
               m_model != AirPodsModel::AirPodsMaxLightning && m_model != AirPodsModel::AirPodsMaxUSBC;
    }

    bool supportsHearingAid() const
    {
        return m_model == AirPodsModel::AirPodsPro2Lightning || m_model == AirPodsModel::AirPodsPro2USBC ||
               m_model == AirPodsModel::AirPodsPro3 || m_model == AirPodsModel::Unknown;
    }

    bool supportsOneBudAnc() const { return supportsNoiseControl() && !isModelHeadset(m_model); }

    bool adaptiveModeActive() const { return m_reportedNoiseMode == NoiseControlMode::Adaptive; }

    bool offAllowed() const { return m_offAllowed; }
    void setOffAllowed(bool allowed)
    {
        if (allowed == m_offAllowed)
            return;
        m_offAllowed = allowed;
        emit offAllowedChanged();
    }

    bool canSelectNoiseMode(NoiseControlMode mode) const
    {
        return supportsNoiseControl() && mode <= NoiseControlMode::MaxValue &&
               (mode != NoiseControlMode::Adaptive || supportsAdaptiveAudio()) &&
               (mode != NoiseControlMode::Off || offAllowed());
    }

    EarDetection *getEarDetection() const { return m_earDetection; }

    // The control socket can close while BlueZ still has the audio link.
    // Keep its address until BlueZ disconnects so retries can be cancelled.
    void clearReports()
    {
        clearNoiseReports();
        m_battery->reset();
        setNoiseControlMode(NoiseControlMode::Off);
        getEarDetection()->reset();
        setConversationalAwareness(false);
        setHearingAidEnabled(false);
        setOneBudANCMode(false);
    }

    void resetConnection()
    {
        clearReports();
        setBluetoothAddress({});
    }

    void prepareConnection(const QString &address)
    {
        // A retry with the same address still has a new control socket.
        clearNoiseReports();
        // Disconnects keep the paired model and keys for its BLE broadcasts.
        // Never apply a previous accessory's readings or keys to a new one.
        if (address != m_lastAddress) {
            resetConnection();
            setDeviceName({});
            setModelNumber({});
            setManufacturer({});
            setModel(AirPodsModel::Unknown);
            setPairingKeys({}, {});
        }
        setLastAddress(address);
        setBluetoothAddress(address);
    }

    QString lastAddress() const { return m_lastAddress; }

    void saveToSettings(QSettings &settings)
    {
        settings.beginGroup("DeviceInfo");
        settings.setValue("deviceName", deviceName());
        settings.setValue("address", m_lastAddress);
        settings.setValue("model", static_cast<int>(model()));
        settings.setValue("magicAccIRK", magicAccIRK());
        settings.setValue("magicAccEncKey", magicAccEncKey());
        settings.setValue("hearingAidEnabled", hearingAidEnabled());
        settings.endGroup();
    }
    void loadFromSettings(const QSettings &settings)
    {
        setLastAddress(settings.value("DeviceInfo/address").toString());
        setDeviceName(settings.value("DeviceInfo/deviceName", "").toString());
        setModel(static_cast<AirPodsModel>(settings.value("DeviceInfo/model", (int)(AirPodsModel::Unknown)).toInt()));
        setPairingKeys(settings.value("DeviceInfo/magicAccIRK").toByteArray(),
                       settings.value("DeviceInfo/magicAccEncKey").toByteArray());
        setHearingAidEnabled(settings.value("DeviceInfo/hearingAidEnabled", false).toBool());
    }

    static QString batterySummary(const Battery::Readings &readings)
    {
        using Part = Battery::Component;
        QStringList parts;
        if (readings.contains(Part::Headset))
            parts << tr("Headset: %1%").arg(readings.value(Part::Headset).level);
        if (readings.contains(Part::Left))
            parts << tr("Left: %1%").arg(readings.value(Part::Left).level);
        if (readings.contains(Part::Right))
            parts << tr("Right: %1%").arg(readings.value(Part::Right).level);
        if (readings.contains(Part::Case))
            parts << tr("Case: %1%").arg(readings.value(Part::Case).level);
        return parts.join(", ");
    }

    void updateBatteryStatus()
    {
        setBatteryStatus(batterySummary(m_battery->currentReadings()));
        const auto displayed = m_battery->displayReading();
        emit trayBatteryChanged(m_batteryStatus, displayed.level, displayed.charging);
    }

signals:
    void trayBatteryChanged(const QString &status, int level, bool charging);
    void batteryStatusChanged(const QString &status);
    void noiseControlModeChanged(NoiseControlMode mode);
    void noiseControlModeChangedInt(int mode);
    void reportedNoiseModeChanged();
    void offAllowedChanged();
    void conversationalAwarenessChanged(bool enabled);
    void hearingAidEnabledChanged(bool enabled);
    void adaptiveNoiseLevelChanged();
    void deviceNameChanged(const QString &name);
    void primaryChanged();
    void oneBudANCModeChanged(bool enabled);
    void modelChanged();
    void pairingKeysChanged();
    void bluetoothAddressChanged(const QString &address);
    void lastAddressChanged(const QString &address);

private:
    void cancelLevelRequest()
    {
        if (!m_requestedLevel)
            return;
        m_levelTimeout.stop();
        m_requestedLevel.reset();
        emit adaptiveNoiseLevelChanged();
    }

    void clearNoiseReports()
    {
        if (m_reportedNoiseMode) {
            m_reportedNoiseMode.reset();
            emit reportedNoiseModeChanged();
        }
        // Only an explicit restriction on the current socket removes Off.
        setOffAllowed(true);
        if (m_requestedLevel || m_reportedLevel) {
            m_levelTimeout.stop();
            m_requestedLevel.reset();
            m_reportedLevel.reset();
            emit adaptiveNoiseLevelChanged();
        }
    }

    void setLastAddress(const QString &address)
    {
        if (address != m_lastAddress) {
            m_lastAddress = address;
            emit lastAddressChanged(address);
        }
    }

    QString m_batteryStatus;
    NoiseControlMode m_noiseControlMode = NoiseControlMode::Transparency;
    std::optional<NoiseControlMode> m_reportedNoiseMode;
    bool m_offAllowed = true;
    bool m_conversationalAwareness = false;
    bool m_hearingAidEnabled = false;
    std::optional<int> m_reportedLevel;
    std::optional<int> m_requestedLevel;
    QTimer m_levelTimeout;
    QString m_deviceName;
    Battery *m_battery;
    QByteArray m_magicAccIRK;
    QByteArray m_magicAccEncKey;
    bool m_oneBudANCMode = false;
    AirPodsModel m_model = AirPodsModel::Unknown;
    QString m_modelNumber;
    QString m_manufacturer;
    QString m_bluetoothAddress;
    QString m_lastAddress;
    EarDetection *m_earDetection;
};
