#include <QSettings>
#include "localcontrol.hpp"
#include <QApplication>
#include <QCommandLineParser>
#include <QWindow>
#include <QQmlApplicationEngine>
#include <QQmlContext>
#include <QBluetoothSocket>
#include <QQuickStyle>
#include <QLoggingCategory>
#include <QTimer>
#include <QProcessEnvironment>
#include <QRegularExpression>
#include "translations.hpp"
#include <QDir>
#include <QStandardPaths>
#include "bluetoothattempt.hpp"
#include "accessorycontrols.hpp"

#include "airpods_packets.h"
#include "logger.h"
#include "media/mediacontroller.h"
#include "trayiconmanager.h"
#include "enums.h"
#include "battery.hpp"
#include "batteryhistory.hpp"
#include "panelbattery.hpp"
#include "BluetoothMonitor.h"
#include "autostartmanager.hpp"
#include "deviceinfo.hpp"
#include "ble/blemanager.h"
#include "ble/bleutils.h"
#include "QRCodeImageProvider.hpp"
#include "systemsleepmonitor.hpp"

using namespace AirpodsTrayApp::Enums;

Q_LOGGING_CATEGORY(librepods, "librepods")

class AirPodsTrayApp : public QObject {
    Q_OBJECT
    Q_PROPERTY(bool airpodsConnected READ areAirpodsConnected NOTIFY airPodsStatusChanged)
    Q_PROPERTY(int earDetectionBehavior READ earDetectionBehavior WRITE setEarDetectionBehavior NOTIFY earDetectionBehaviorChanged)
    Q_PROPERTY(bool crossDeviceEnabled READ crossDeviceEnabled WRITE setCrossDeviceEnabled NOTIFY crossDeviceEnabledChanged)
    Q_PROPERTY(AutoStartManager *autoStartManager READ autoStartManager CONSTANT)
    Q_PROPERTY(bool trayEnabled READ trayEnabled CONSTANT)
    Q_PROPERTY(bool notificationsEnabled READ notificationsEnabled WRITE setNotificationsEnabled NOTIFY notificationsEnabledChanged)
    Q_PROPERTY(bool trayUsesThemeColor READ trayUsesThemeColor WRITE setTrayUsesThemeColor NOTIFY trayUsesThemeColorChanged)
    Q_PROPERTY(int retryAttempts READ retryAttempts WRITE setRetryAttempts NOTIFY retryAttemptsChanged)
    Q_PROPERTY(bool hideOnStart READ hideOnStart CONSTANT)
    Q_PROPERTY(bool shareBattery READ shareBattery WRITE setShareBattery NOTIFY shareBatteryChanged)
    Q_PROPERTY(bool sharePanelBattery READ sharePanelBattery WRITE setSharePanelBattery NOTIFY panelSharingChanged)
    Q_PROPERTY(bool panelBatteryActive READ panelBatteryActive NOTIFY panelSharingChanged)
    Q_PROPERTY(bool startHidden READ startHidden WRITE setStartHidden NOTIFY startHiddenChanged)
    Q_PROPERTY(int preferredCodec READ preferredCodec WRITE setPreferredCodec NOTIFY preferredCodecChanged)
    Q_PROPERTY(DeviceInfo *deviceInfo READ deviceInfo CONSTANT)
    Q_PROPERTY(AccessoryControls *accessoryControls READ accessoryControls CONSTANT)
    Q_PROPERTY(BatteryHistory *batteryHistory READ batteryHistory CONSTANT)
    Q_PROPERTY(QString phoneMacStatus READ phoneMacStatus NOTIFY phoneMacStatusChanged)
    Q_PROPERTY(bool hearingAidEnabled READ hearingAidEnabled WRITE setHearingAidEnabled NOTIFY hearingAidEnabledChanged)

public:
    AirPodsTrayApp(const QCommandLineParser &options, QQmlApplicationEngine *parent)
        : QObject(parent), parent(parent), m_settings(new QSettings("AirPodsTrayApp", "AirPodsTrayApp", this))
        , m_autoStartManager(new AutoStartManager(this))
        , m_deviceInfo(new DeviceInfo(this)), m_bleManager(new BleManager(this))
        , m_systemSleepMonitor(new SystemSleepMonitor(this))
    {
        QLoggingCategory::setFilterRules(QString("librepods.debug=%1").arg(options.isSet("debug") ? "true" : "false"));
        LOG_INFO("Initializing LibrePods");

        if (!options.isSet("no-tray-icon"))
            setupTray();

        // Initialize MediaController and connect signals
        mediaController = new MediaController(this);
        mediaController->setPreferredCodec(m_settings->value("audio/preferredCodec", "auto").toString());
        connect(mediaController, &MediaController::mediaStateChanged, this, &AirPodsTrayApp::handleMediaStateChange);
        mediaController->followMediaChanges();

        monitor = new BluetoothMonitor(this);
        if (trayManager) {
            connect(monitor, &BluetoothMonitor::connectionChoicesChanged, trayManager, [this] {
                trayManager->setConnectionMenu(monitor->offersConnect(), monitor->connectionNames(),
                                               monitor->connectionRevision(), monitor->connectionPending());
            });
            connect(trayManager, &TrayIconManager::connectionRequested, this,
                    [this](bool connecting, int index, quint64 revision) {
                if (!monitor->requestChoice(connecting, index, revision))
                    trayManager->reportConnectionFailure(connecting);
            });
            connect(monitor, &BluetoothMonitor::connectionFailed, trayManager, &TrayIconManager::reportConnectionFailure);
        }
        connect(&m_controls, &AccessoryControls::targetLost, this, &AirPodsTrayApp::onDeviceDisconnected);
        connect(&m_controls, &AccessoryControls::openRequested, this, [this](const QString &address) {
            openAccessory(address);
        });
        connect(monitor, &BluetoothMonitor::connectedAccessoriesChanged, this, [this]() {
            const auto &devices = monitor->connectedAccessories();
            if (trayManager)
                trayManager->setConnectedAccessories(devices);
            const bool waiting = m_controls.needsChoice();
            m_controls.update(devices, m_deviceInfo->lastAddress());
            if (m_controls.needsChoice() != waiting) {
                if (m_controls.needsChoice())
                    m_deviceInfo->clearReports();
                updateBleScan();
            }
        });
        connect(this, &AirPodsTrayApp::shareBatteryChanged, this, &AirPodsTrayApp::updateSystemBattery);
        connect(this, &AirPodsTrayApp::airPodsStatusChanged, this, &AirPodsTrayApp::updateSystemBattery);
        connect(m_deviceInfo, &DeviceInfo::batteryStatusChanged, this, &AirPodsTrayApp::updateSystemBattery);
        connect(m_deviceInfo, &DeviceInfo::bluetoothAddressChanged, this, &AirPodsTrayApp::updateSystemBattery);
        connect(mediaController, &MediaController::a2dpTransportMissing, this, [this]() {
            if (areAirpodsConnected() && m_controls.manageAudioProfile())
                monitor->requestAudioProfile(m_deviceInfo->bluetoothAddress());
        });

        connect(m_bleManager, &BleManager::deviceFound, this, &AirPodsTrayApp::bleDeviceFound);
        connect(m_systemSleepMonitor, &SystemSleepMonitor::systemGoingToSleep, this, &AirPodsTrayApp::onSystemGoingToSleep);
        connect(m_systemSleepMonitor, &SystemSleepMonitor::systemWakingUp, this, &AirPodsTrayApp::onSystemWakingUp);

        // Load settings
        // An explicit --hide also works for panels that reopen us over the local socket.
        m_hideOnStart = options.isSet("hide") || (trayEnabled() && startHidden() && QSystemTrayIcon::isSystemTrayAvailable());
        CrossDevice.isEnabled = loadCrossDeviceEnabled();
        setEarDetectionBehavior(loadEarDetectionSettings());
        setRetryAttempts(loadRetryAttempts());

        m_deviceInfo->loadFromSettings(*m_settings);
        m_batteryHistory = new BatteryHistory(*m_settings, *m_deviceInfo, this);
        m_panel = new PanelBattery(*m_deviceInfo->getBattery(), [this] { return areAirpodsConnected(); }, this);
        connect(this, &AirPodsTrayApp::airPodsStatusChanged, m_panel, &PanelBattery::refresh);
        m_panel->setEnabled(sharePanelBattery());
        connectToPhone();
        monitor->checkAlreadyConnectedDevices();
        updateBleScan();
        LOG_INFO("AirPodsTrayApp initialized");
    }

    ~AirPodsTrayApp() {
        m_panel->setEnabled(false);
        saveCrossDeviceEnabled();
        saveEarDetectionSettings();

        closeAccessorySocket();
        closePhoneSocket();
    }

    bool areAirpodsConnected() const { return socket && socket->isOpen() && socket->state() == QBluetoothSocket::SocketState::ConnectedState; }
    int earDetectionBehavior() const { return mediaController->getEarDetectionBehavior(); }
    bool crossDeviceEnabled() const { return CrossDevice.isEnabled; }
    AutoStartManager *autoStartManager() const { return m_autoStartManager; }
    bool trayEnabled() const { return trayManager != nullptr; }
    bool notificationsEnabled() const { return trayManager && trayManager->notificationsEnabled(); }
    void setNotificationsEnabled(bool enabled) { if (trayManager) trayManager->setNotificationsEnabled(enabled); }
    bool trayUsesThemeColor() const { return trayManager && trayManager->trayUsesThemeColor(); }
    void setTrayUsesThemeColor(bool enabled) { if (trayManager) trayManager->setTrayUsesThemeColor(enabled); }
    int retryAttempts() const { return m_retryAttempts; }
    bool hideOnStart() const { return m_hideOnStart; }
    bool shareBattery() const { return m_settings->value("battery/shareWithBlueZ", false).toBool(); }
    bool sharePanelBattery() const { return m_settings->value("battery/shareWithPanels", false).toBool(); }
    bool panelBatteryActive() const { return m_panel->active(); }
    void setSharePanelBattery(bool enabled)
    {
        if (enabled == sharePanelBattery())
            return;
        m_settings->setValue("battery/shareWithPanels", enabled);
        m_panel->setEnabled(enabled);
        emit panelSharingChanged();
    }
    void setShareBattery(bool enabled)
    {
        if (shareBattery() == enabled) return;
        m_settings->setValue("battery/shareWithBlueZ", enabled);
        emit shareBatteryChanged();
    }

    bool startHidden() const { return m_settings->value("window/startHidden", false).toBool(); }
    void setStartHidden(bool hidden)
    {
        if (startHidden() == hidden) return;
        m_settings->setValue("window/startHidden", hidden);
        emit startHiddenChanged();
    }

    int preferredCodec() const
    {
        return qMax(0, int(m_codecs.indexOf(m_settings->value("audio/preferredCodec", "auto").toString())));
    }
    void setPreferredCodec(int index)
    {
        if (index < 0 || index >= m_codecs.size() || index == preferredCodec()) return;
        m_settings->setValue("audio/preferredCodec", m_codecs[index]);
        mediaController->setPreferredCodec(m_codecs[index]);
        mediaController->activateA2dpProfile();
        emit preferredCodecChanged();
    }
    DeviceInfo *deviceInfo() const { return m_deviceInfo; }
    AccessoryControls *accessoryControls() { return &m_controls; }
    BatteryHistory *batteryHistory() const { return m_batteryHistory; }
    QString phoneMacStatus() const { return m_phoneMacStatus; }
    bool hearingAidEnabled() const { return m_deviceInfo->hearingAidEnabled(); }

private:
    bool isConnectedLocally = false;

    QQmlApplicationEngine *parent = nullptr;

    struct {
        bool isAvailable = true;
        bool isEnabled = true; // Ability to disable the feature
    } CrossDevice;

    void setupTray()
    {
        trayManager = new TrayIconManager(this);
        trayManager->attachControlMenu(m_controls);
        trayManager->setNotificationsEnabled(loadNotificationsEnabled());
        trayManager->setTrayUsesThemeColor(m_settings->value("tray/useThemeColor", false).toBool());
        connect(trayManager, &TrayIconManager::trayClicked, this, &AirPodsTrayApp::onTrayIconActivated);
        connect(trayManager, &TrayIconManager::openApp, this, &AirPodsTrayApp::onOpenApp);
        connect(trayManager, &TrayIconManager::openSettings, this, &AirPodsTrayApp::onOpenSettings);
        const auto syncNoiseSelection = [this]() {
            trayManager->updateNoiseControlState(m_deviceInfo->reportedNoiseMode());
        };
        connect(trayManager, &TrayIconManager::noiseControlChanged, this, [this, syncNoiseSelection](NoiseControlMode mode) {
            setNoiseControlMode(mode);
            // QAction toggles before the device responds. Keep showing its last report.
            syncNoiseSelection();
        });
        const auto updateControls = [this]() {
            trayManager->updateAvailableControls(areAirpodsConnected(), m_deviceInfo->supportsNoiseControl(),
                                                 m_deviceInfo->supportsAdaptiveAudio(), m_deviceInfo->offAllowed());
        };
        connect(m_deviceInfo, &DeviceInfo::modelChanged, this, updateControls);
        connect(m_deviceInfo, &DeviceInfo::offAllowedChanged, this, updateControls);
        connect(this, &AirPodsTrayApp::airPodsStatusChanged, this, updateControls);
        updateControls();
        connect(trayManager, &TrayIconManager::conversationalAwarenessToggled, this, &AirPodsTrayApp::setConversationalAwareness);
        connect(m_deviceInfo, &DeviceInfo::bluetoothAddressChanged, trayManager, &TrayIconManager::selectAccessory);
        connect(m_deviceInfo->getBattery(), &Battery::controlReportReceived, trayManager,
                [this](const Battery::Readings &updates) {
            if (areAirpodsConnected())
                trayManager->rememberControlReport(m_deviceInfo->bluetoothAddress(), updates);
        });
        connect(m_deviceInfo, &DeviceInfo::trayBatteryChanged, trayManager,
                [this](const QString &status, int level, bool charging) {
            const auto source = areAirpodsConnected() ? m_deviceInfo->bluetoothAddress() : QString{};
            trayManager->updateBatteryStatus(status, level, charging, source);
        });
        connect(m_deviceInfo, &DeviceInfo::reportedNoiseModeChanged, this, syncNoiseSelection);
        syncNoiseSelection();
        connect(m_deviceInfo, &DeviceInfo::conversationalAwarenessChanged, trayManager, &TrayIconManager::updateConversationalAwareness);
        connect(trayManager, &TrayIconManager::notificationsEnabledChanged, this, &AirPodsTrayApp::saveNotificationsEnabled);
        connect(trayManager, &TrayIconManager::notificationsEnabledChanged, this, &AirPodsTrayApp::notificationsEnabledChanged);
        connect(trayManager, &TrayIconManager::trayUsesThemeColorChanged, this, [this](bool enabled) {
            m_settings->setValue("tray/useThemeColor", enabled);
            emit trayUsesThemeColorChanged(enabled);
        });
    }

    void updateSystemBattery()
    {
        if (!shareBattery() || !areAirpodsConnected()) {
            monitor->setBatteryLevel({}, -1);
            return;
        }
        monitor->setBatteryLevel(m_deviceInfo->bluetoothAddress(), m_deviceInfo->getBattery()->accessoryLevel());
    }

    void updateConversationalAwareness(bool enabled)
    {
        if (!enabled)
            mediaController->restoreConversationVolume();
        m_deviceInfo->setConversationalAwareness(enabled);
    }

    void notifyAndroidDevice()
    {
        if (!CrossDevice.isEnabled) {
            return;
        }

        if (phoneSocket && phoneSocket->isOpen())
        {
            phoneSocket->write(AirPodsPackets::Phone::NOTIFICATION);
            LOG_DEBUG("Sent notification packet to Android: " << AirPodsPackets::Phone::NOTIFICATION.size() << " bytes");
        }
        else
        {
            LOG_WARN("Phone socket is not open, cannot send notification packet");
        }
    }

public slots:
    bool setNoiseControlMode(NoiseControlMode mode)
    {
        if (!areAirpodsConnected() || !m_deviceInfo->canSelectNoiseMode(mode))
            return false;
        if (m_deviceInfo->reportedNoiseMode() == mode)
        {
            LOG_INFO("Noise control mode is already set to: " << static_cast<int>(mode));
            return true;
        }
        LOG_INFO("Setting noise control mode to: " << mode);
        QByteArray packet = AirPodsPackets::NoiseControl::getPacketForMode(mode);
        return writePacketToSocket(packet, "Noise control mode packet written: ");
    }
    bool setNoiseControlModeInt(int mode)
    {
        if (mode < 0 || mode > static_cast<int>(NoiseControlMode::Adaptive))
        {
            LOG_ERROR("Invalid noise control mode: " << mode);
            return false;
        }
        return setNoiseControlMode(static_cast<NoiseControlMode>(mode));
    }

    bool requestBluetoothConnection(bool connecting) { return monitor->requestOnlyChoice(connecting); }

    bool applyNoiseCommand(const QByteArray &command)
    {
        const int fixed = LocalControl::noiseMode(command);
        if (fixed >= 0)
            return setNoiseControlModeInt(fixed);
        const auto current = m_deviceInfo->reportedNoiseMode();
        if (!current || !areAirpodsConnected() || !m_deviceInfo->supportsNoiseControl())
            return false;
        const int next = LocalControl::nextNoiseMode(
            command, static_cast<int>(*current), m_deviceInfo->supportsAdaptiveAudio(), m_deviceInfo->offAllowed());
        return next >= 0 && setNoiseControlModeInt(next);
    }

    void setConversationalAwareness(bool enabled)
    {
        if (!m_deviceInfo->supportsAdaptiveAudio())
            return;
        LOG_INFO("Setting conversational awareness to: " << (enabled ? "enabled" : "disabled"));
        QByteArray packet = enabled ? AirPodsPackets::ConversationalAwareness::ENABLED
                                    : AirPodsPackets::ConversationalAwareness::DISABLED;

        if (writePacketToSocket(packet, "Conversational awareness packet written: "))
            updateConversationalAwareness(enabled);
    }

    void setOneBudANCMode(bool enabled)
    {
        if (!m_deviceInfo->supportsOneBudAnc())
            return;
        if (m_deviceInfo->oneBudANCMode() == enabled)
        {
            LOG_INFO("One Bud ANC mode is already " << (enabled ? "enabled" : "disabled"));
            return;
        }

        LOG_INFO("Setting One Bud ANC mode to: " << (enabled ? "enabled" : "disabled"));
        QByteArray packet = enabled ? AirPodsPackets::OneBudANCMode::ENABLED
                                    : AirPodsPackets::OneBudANCMode::DISABLED;

        if (writePacketToSocket(packet, "One Bud ANC mode packet written: "))
        {
            m_deviceInfo->setOneBudANCMode(enabled);
        }
        else
        {
            LOG_ERROR("Failed to send One Bud ANC mode command");
        }
    }

    void setRetryAttempts(int attempts)
    {
        attempts = qBound(1, attempts, 10);
        if (m_retryAttempts != attempts)
        {
            LOG_DEBUG("Setting retry attempts to: " << attempts);
            m_retryAttempts = attempts;
            emit retryAttemptsChanged(attempts);
            saveRetryAttempts(attempts);
        }
    }

    void initiateMagicPairing()
    {
        if (!socket || !socket->isOpen())
        {
            LOG_ERROR("Socket nicht offen, Magic Pairing kann nicht gestartet werden");
            return;
        }

        writePacketToSocket(AirPodsPackets::MagicPairing::REQUEST_MAGIC_CLOUD_KEYS, "Magic Pairing packet written: ");
    }

    void setAdaptiveNoiseLevel(int level)
    {
        if (!m_deviceInfo->canRequestAdaptiveLevel(level))
            return;
        const auto packet = AirPodsPackets::AdaptiveNoise::getPacket(level);
        if (writePacketToSocket(packet, "Adaptive noise level packet written: "))
            m_deviceInfo->adaptiveLevelQueued(level);
    }

    void renameAirPods(const QString &newName)
    {
        if (newName.isEmpty())
        {
            LOG_WARN("Cannot set empty name");
            return;
        }
        if (newName.size() > 32)
        {
            LOG_WARN("Name is too long, must be 32 characters or less");
            return;
        }
        if (newName == m_deviceInfo->deviceName())
        {
            LOG_INFO("Device name unchanged");
            return;
        }

        QByteArray packet = AirPodsPackets::Rename::getPacket(newName);
        if (writePacketToSocket(packet, "Rename packet written: "))
        {
            LOG_INFO("Sent rename command");
            m_deviceInfo->setDeviceName(newName);
        }
        else
        {
            LOG_ERROR("Failed to send rename command");
        }
    }

    void setEarDetectionBehavior(int behavior)
    {
        if (behavior == earDetectionBehavior())
        {
            LOG_INFO("Ear detection behavior is already set to: " << behavior);
            return;
        }

        mediaController->setEarDetectionBehavior(static_cast<MediaController::EarDetectionBehavior>(behavior));
        saveEarDetectionSettings();
        emit earDetectionBehaviorChanged(behavior);
    }

    void setCrossDeviceEnabled(bool enabled)
    {
        if (CrossDevice.isEnabled == enabled)
        {
            LOG_INFO("Cross-device feature is already " << (enabled ? "enabled" : "disabled"));
            return;
        }

        CrossDevice.isEnabled = enabled;
        saveCrossDeviceEnabled();
        if (enabled)
            connectToPhone();
        else
            closePhoneSocket();
        emit crossDeviceEnabledChanged(enabled);
    }

    void setPhoneMac(const QString &mac)
    {
        if (mac.isEmpty()) {
            LOG_WARN("Empty MAC provided, ignoring");
            m_phoneMacStatus = QStringLiteral("No MAC provided (ignoring)");
            emit phoneMacStatusChanged();
            return;
        }

        // Basic MAC address validation (accepts formats like AA:BB:CC:DD:EE:FF, AABBCCDDEEFF, AA-BB-CC-DD-EE-FF)
        QRegularExpression re("^([0-9A-Fa-f]{2}([-:]?)){5}[0-9A-Fa-f]{2}$");
        if (!re.match(mac).hasMatch()) {
            LOG_ERROR("Invalid MAC address format");
            m_phoneMacStatus = QStringLiteral("Invalid MAC: ") + mac;
            emit phoneMacStatusChanged();
            return;
        }

        // Set environment variable for the running process
        qputenv("PHONE_MAC_ADDRESS", mac.toUtf8());
        LOG_INFO("Phone address updated");

        m_phoneMacStatus = QStringLiteral("Updated MAC: ") + mac;
        emit phoneMacStatusChanged();

        // Update QML context property so UI placeholders reflect the new value
        if (parent) {
            parent->rootContext()->setContextProperty("PHONE_MAC_ADDRESS", mac);
        }

        closePhoneSocket();
        connectToPhone();
    }

    void updatePhoneMacStatus(const QString &status)
    {
        m_phoneMacStatus = status;
        emit phoneMacStatusChanged();
    }

    void setHearingAidEnabled(bool enabled)
    {
        if (!m_deviceInfo->supportsHearingAid())
            return;
        LOG_INFO("Setting hearing aid to: " << (enabled ? "enabled" : "disabled"));
        QByteArray packet = enabled ? AirPodsPackets::HearingAid::ENABLED
                                    : AirPodsPackets::HearingAid::DISABLED;

        if (writePacketToSocket(packet, "Hearing aid packet written: "))
            m_deviceInfo->setHearingAidEnabled(enabled);
    }

    bool writePacketToSocket(const QByteArray &packet, const QString &logMessage)
    {
        if (!areAirpodsConnected() || !m_attempt || !m_attempt->write(*socket, packet))
        {
            LOG_ERROR("Bluetooth command was not fully queued");
            return false;
        }
        LOG_DEBUG(logMessage << packet.size() << " bytes");
        return true;
    }

    bool loadCrossDeviceEnabled() { return m_settings->value("crossdevice/enabled", false).toBool(); }
    void saveCrossDeviceEnabled() { m_settings->setValue("crossdevice/enabled", CrossDevice.isEnabled); }

    int loadEarDetectionSettings() { return m_settings->value("earDetection/setting", MediaController::EarDetectionBehavior::PauseWhenOneRemoved).toInt(); }
    void saveEarDetectionSettings() { m_settings->setValue("earDetection/setting", mediaController->getEarDetectionBehavior()); }

    bool loadNotificationsEnabled() const { return m_settings->value("notifications/enabled", true).toBool(); }
    void saveNotificationsEnabled(bool enabled) { m_settings->setValue("notifications/enabled", enabled); }

    int loadRetryAttempts() const { return m_settings->value("bluetooth/retryAttempts", 3).toInt(); }
    void saveRetryAttempts(int attempts) { m_settings->setValue("bluetooth/retryAttempts", attempts); }

    void updateBleScan()
    {
        if (areAirpodsConnected() || m_controls.needsChoice() || !m_deviceInfo->hasPairingKeys())
            m_bleManager->stopScan();
        else
            m_bleManager->startScan();
    }

    void onSystemGoingToSleep()
    {
        mediaController->restoreConversationVolume();
        if (trayManager)
            trayManager->clearRecentReports();
        if (m_bleManager->isScanning())
        {
            LOG_INFO("Stopping BLE scan before going to sleep");
            m_bleManager->stopScan();
        }
        if (!areAirpodsConnected())
            m_deviceInfo->clearReports();
    }
    void onSystemWakingUp()
    {
        m_batteryHistory->refresh();
        if (trayManager)
            trayManager->clearRecentReports();
        // The monotonic broadcast timer may have stopped during suspend.
        if (!areAirpodsConnected())
            m_deviceInfo->clearReports();
        updateBleScan();

        // Check if AirPods are already connected and activate A2DP profile
        if (areAirpodsConnected() && m_controls.manageAudioProfile())
        {
            LOG_INFO("AirPods already connected after wake-up, re-activating A2DP profile");
            scheduleA2dp(1000);
        }

        // Also check for already connected devices via BlueZ
        monitor->checkAlreadyConnectedDevices();
    }

private slots:
    void onTrayIconActivated()
    {
        reopen("app");
    }

    void onOpenApp() { reopen("app"); }
    void onOpenSettings() { reopen("settings"); }

    void sendHandshake() {
        LOG_INFO("Connected to device, sending initial packets");
        writePacketToSocket(AirPodsPackets::Connection::HANDSHAKE, "Handshake packet written: ");
    }

    void scheduleA2dp(int delayMs)
    {
        const QString address = m_deviceInfo->bluetoothAddress();
        if (!m_attempt || address.isEmpty())
            return;
        m_attempt->later(delayMs, [this, address]() {
            if (!areAirpodsConnected() || address != m_deviceInfo->bluetoothAddress())
                return;
            mediaController->activateA2dpProfile();
            LOG_INFO("A2DP profile activation requested");
        });
    }

    void closeAccessorySocket()
    {
        if (!socket)
            return;
        auto *previous = socket;
        socket = nullptr;
        m_attempt->retire();
        m_attempt = nullptr;
        previous->disconnect();
        previous->close();
        previous->deleteLater();
    }

    void onDeviceDisconnected()
    {
        LOG_INFO("Device disconnected");
        closeAccessorySocket();
        if (phoneSocket && phoneSocket->isOpen())
        {
            phoneSocket->write(AirPodsPackets::Connection::AIRPODS_DISCONNECTED);
            LOG_DEBUG("AIRPODS_DISCONNECTED packet written: " << AirPodsPackets::Connection::AIRPODS_DISCONNECTED.size() << " bytes");
        }

        m_deviceInfo->resetConnection();
        updateBleScan();
        emit airPodsStatusChanged();

        if (trayManager) {
            trayManager->showNotification(
                tr("AirPods Disconnected"),
                tr("Your AirPods have been disconnected"));
            trayManager->resetTrayIcon();
        }
    }

    void parseMetadata(const QByteArray &data)
    {
        // Verify the data starts with the METADATA header
        if (!data.startsWith(AirPodsPackets::Parse::METADATA))
        {
            LOG_ERROR("Invalid metadata packet: Incorrect header");
            return;
        }

        int pos = AirPodsPackets::Parse::METADATA.size(); // Start after the header

        // Check if there is enough data to skip the initial bytes (based on example structure)
        if (data.size() < pos + 6)
        {
            LOG_ERROR("Metadata packet too short to parse initial bytes");
            return;
        }
        pos += 6; // Skip 6 bytes after the header as per example structure

        auto extractString = [&data, &pos]() -> QString
        {
            if (pos >= data.size())
            {
                return QString();
            }
            int start = pos;
            while (pos < data.size() && data.at(pos) != '\0')
            {
                ++pos;
            }
            QString str = QString::fromUtf8(data.mid(start, pos - start));
            if (pos < data.size())
            {
                ++pos; // Move past the null terminator
            }
            return str;
        };

        m_deviceInfo->setDeviceName(extractString());
        m_deviceInfo->setModelNumber(extractString());
        m_deviceInfo->setManufacturer(extractString());

        const auto model = parseModelNumber(m_deviceInfo->modelNumber());
        if (model != AirPodsModel::Unknown)
            m_deviceInfo->setModel(model);
        emit modelChanged();

        LOG_INFO("Parsed AirPods metadata");
    }

    QString getEarStatus(char value)
    {
        return (value == 0x00) ? "In Ear" : (value == 0x01) ? "Out of Ear"
                                                            : "In case";
    }

    void openAccessory(const QString &address, int retries = 0)
    {
        if (address != m_controls.target() || !monitor->connectedAccessories().contains(address))
            return;
        const QBluetoothAddress peer(address);
        if (peer.isNull()) {
            m_controls.failed(address);
            return;
        }

        closeAccessorySocket();
        m_deviceInfo->prepareConnection(address);
        updateBleScan();
        auto *localSocket = new QBluetoothSocket(QBluetoothServiceInfo::L2capProtocol, this);
        auto *attempt = new BluetoothAttempt(localSocket, retries);
        socket = localSocket;
        m_attempt = attempt;
        const auto queueRetry = [this, address, attempt]() {
            if (!attempt->active() || attempt->pending() || areAirpodsConnected() || m_controls.canRetry())
                return;
            if (attempt->retry(m_retryAttempts, [this, address](int number) {
                    if (number <= m_retryAttempts)
                        openAccessory(address, number);
                    else
                        m_controls.failed(address);
                })) {
                m_controls.retrying(address);
                LOG_INFO("Scheduling retry " << attempt->retries() + 1 << " of " << m_retryAttempts
                          << " in " << attempt->retryDelayMs() << "ms");
            } else {
                m_controls.failed(address);
                LOG_ERROR("Failed to connect after " << attempt->retries() << " retries");
            }
        };
        const auto disconnected = [this, attempt, queueRetry]() {
            if (!attempt->active())
                return;
            attempt->disconnected();
            updateBleScan();
            queueRetry();
        };
        connect(localSocket, &QBluetoothSocket::stateChanged, attempt, [disconnected](QBluetoothSocket::SocketState state) {
            if (state == QBluetoothSocket::SocketState::UnconnectedState)
                disconnected();
        });
        connect(localSocket, &QBluetoothSocket::disconnected, attempt, disconnected);
        connect(localSocket, &QBluetoothSocket::connected, attempt, [this, address, attempt]() {
            if (!attempt->active())
                return;
            attempt->connected([this]() {
                mediaController->setConnectedDeviceMacAddress({});
                m_deviceInfo->clearReports();
                emit airPodsStatusChanged();
            });
            m_bleManager->stopScan();
            m_deviceInfo->getBattery()->reset();
            m_deviceInfo->getEarDetection()->reset();
            m_controls.ready(address);
            mediaController->setConnectedDeviceMacAddress(address, m_controls.manageAudioProfile());
            sendHandshake();
            if (m_controls.manageAudioProfile()) {
                scheduleA2dp(2000);
                notifyAndroidDevice();
            }
            emit airPodsStatusChanged();
        });
        connect(localSocket, &QBluetoothSocket::readyRead, attempt, [this, localSocket, attempt]() {
            if (!attempt->active())
                return;
            const auto data = localSocket->readAll();
            attempt->later(0, [this, attempt, data]() {
                if (!areAirpodsConnected())
                    return;
                parseData(data);
                if (attempt->active())
                    relayPacketToPhone(data);
            });
        });
        connect(localSocket, &QBluetoothSocket::errorOccurred, attempt,
                [queueRetry](QBluetoothSocket::SocketError error) {
            LOG_ERROR("Bluetooth socket error: " << error);
            queueRetry();
        });

        attempt->watchOpening(15'000, [localSocket, queueRetry] {
            LOG_WARN("Headphone control connection timed out");
            localSocket->abort();
            // Some BlueZ backends omit the disconnected signal on abort.
            queueRetry();
        });
        localSocket->connectToService(peer, QBluetoothUuid("74ec2172-0bad-4d01-8f77-997b2be0722a"));
    }

    void parseData(const QByteArray &data)
    {
        LOG_DEBUG("Received: " << data.size() << " bytes");

        if (data.startsWith(AirPodsPackets::Parse::HANDSHAKE_ACK))
        {
            writePacketToSocket(AirPodsPackets::Connection::SET_SPECIFIC_FEATURES, "Set specific features packet written: ");
        }
        else if (data.startsWith(AirPodsPackets::Parse::FEATURES_ACK))
        {
            writePacketToSocket(AirPodsPackets::Connection::REQUEST_NOTIFICATIONS, "Request notifications packet written: ");

            if (!m_attempt)
                return;
            m_attempt->later(2000, [this]() {
                if (m_deviceInfo->batteryStatus().isEmpty()) {
                    writePacketToSocket(AirPodsPackets::Connection::REQUEST_NOTIFICATIONS, "Request notifications packet written: ");
                }
            });
        }
        // Magic Cloud Keys Response
        else if (data.startsWith(AirPodsPackets::MagicPairing::MAGIC_CLOUD_KEYS_HEADER))
        {
            const auto keys = AirPodsPackets::MagicPairing::parseMagicCloudKeysPacket(data);
            if (keys.magicAccIRK.size() != 16 || keys.magicAccEncKey.size() != 16)
                return;
            LOG_INFO("Received pairing data");

            // Store the keys
            m_deviceInfo->setPairingKeys(keys.magicAccIRK, keys.magicAccEncKey);
            m_deviceInfo->saveToSettings(*m_settings);
        }
        // Get CA state
        else if (data.startsWith(AirPodsPackets::ConversationalAwareness::HEADER)) {
            if (auto result = AirPodsPackets::ConversationalAwareness::parseState(data))
            {
                updateConversationalAwareness(result.value());
                LOG_INFO("Conversational awareness state received: " << m_deviceInfo->conversationalAwareness());
            }
        }
        // Hearing Aid state
        else if (data.startsWith(AirPodsPackets::HearingAid::HEADER)) {
            if (auto result = AirPodsPackets::HearingAid::parseState(data))
            {
                m_deviceInfo->setHearingAidEnabled(result.value());
                LOG_INFO("Hearing aid state received: " << m_deviceInfo->hearingAidEnabled());
            }
        }
        else if (data.startsWith(AirPodsPackets::AllowOffOption::HEADER))
        {
            if (auto allowed = AirPodsPackets::AllowOffOption::parseState(data))
                m_deviceInfo->setOffAllowed(*allowed);
        }
        else if (data.startsWith(AirPodsPackets::AdaptiveNoise::HEADER))
        {
            if (const auto level = AirPodsPackets::AdaptiveNoise::parseLevel(data))
                m_deviceInfo->receiveAdaptiveLevel(*level);
        }
        // Noise Control Mode
        else if (data.startsWith(AirPodsPackets::NoiseControl::HEADER))
        {
            if (auto value = AirPodsPackets::NoiseControl::parseMode(data))
            {
                m_deviceInfo->receiveNoiseControlMode(value.value());
                LOG_INFO("Noise control mode received: " << m_deviceInfo->noiseControlMode());
            }
        }
        // Ear Detection
        else if (data.size() == 8 && data.startsWith(AirPodsPackets::Parse::EAR_DETECTION))
        {
            m_deviceInfo->getEarDetection()->parseData(data);
            mediaController->handleEarDetection(m_deviceInfo->getEarDetection());
        }
        // Battery Status
        else if (data.startsWith(AirPodsPackets::Parse::BATTERY_STATUS))
        {
            if (m_deviceInfo->getBattery()->parsePacket(data))
                LOG_INFO("Battery status: " << m_deviceInfo->batteryStatus());
        }
        // Conversational Awareness Data
        else if (data.startsWith(AirPodsPackets::ConversationalAwareness::DATA_HEADER))
        {
            mediaController->handleConversationalAwareness(data);
        }
        else if (data.startsWith(AirPodsPackets::Parse::METADATA))
        {
            parseMetadata(data);
            initiateMagicPairing();
            if (m_controls.manageAudioProfile() && m_deviceInfo->getEarDetection()->oneOrMorePodsInEar())
            {
                mediaController->activateA2dpProfile();
            }
            m_bleManager->stopScan();
            emit airPodsStatusChanged();
        }
        else if (data.startsWith(AirPodsPackets::OneBudANCMode::HEADER)) {
            if (auto value = AirPodsPackets::OneBudANCMode::parseState(data))
            {
                m_deviceInfo->setOneBudANCMode(value.value());
                LOG_INFO("One Bud ANC mode received: " << m_deviceInfo->oneBudANCMode());
            }
        }
        else
        {
            LOG_DEBUG("Unrecognized packet format: " << data.size() << " bytes");
        }
    }

    void closePhoneSocket()
    {
        if (!phoneSocket)
            return;
        auto *previous = phoneSocket;
        phoneSocket = nullptr;
        previous->disconnect();
        previous->close();
        previous->deleteLater();
    }

    void connectToPhone() {
        if (!CrossDevice.isEnabled)
            return;

        using State = QBluetoothSocket::SocketState;
        if (phoneSocket && phoneSocket->state() != State::UnconnectedState)
            return;

        closePhoneSocket();
        const auto configured = qEnvironmentVariable("PHONE_MAC_ADDRESS").replace('-', ':');
        const QBluetoothAddress phoneAddress(configured);
        if (phoneAddress.isNull()) {
            LOG_WARN("Set a valid phone address to enable cross-device connections");
            return;
        }

        phoneSocket = new QBluetoothSocket(QBluetoothServiceInfo::L2capProtocol, this);
        connect(phoneSocket, &QBluetoothSocket::connected, this, [this]() {
            LOG_INFO("Connected to phone");
            if (!lastBatteryStatus.isEmpty()) {
                phoneSocket->write(lastBatteryStatus);
                LOG_DEBUG("Sent last battery status to phone: " << lastBatteryStatus.size() << " bytes");
            }
            if (!lastEarDetectionStatus.isEmpty()) {
                phoneSocket->write(lastEarDetectionStatus);
                LOG_DEBUG("Sent last ear detection status to phone: " << lastEarDetectionStatus.size() << " bytes");
            }
        });

        connect(phoneSocket, QOverload<QBluetoothSocket::SocketError>::of(&QBluetoothSocket::errorOccurred), this, [this](QBluetoothSocket::SocketError error) {
            LOG_ERROR("Phone socket error: " << error);
        });

        phoneSocket->connectToService(phoneAddress, QBluetoothUuid("1abbb9a4-10e4-4000-a75c-8953c5471342"));
    }

    void relayPacketToPhone(const QByteArray &packet)
    {
        // Pairing material belongs only to this local accessory.
        if (!CrossDevice.isEnabled || packet.startsWith(AirPodsPackets::MagicPairing::MAGIC_CLOUD_KEYS_HEADER))
            return;
        if (phoneSocket && phoneSocket->isOpen())
        {
            phoneSocket->write(AirPodsPackets::Phone::NOTIFICATION + packet);
        }
        else
        {
            connectToPhone();
            LOG_WARN("Phone socket is not open, cannot relay packet");
        }
    }

    void handlePhonePacket(const QByteArray &packet) {
        if (packet.startsWith(AirPodsPackets::Phone::NOTIFICATION))
        {
            QByteArray airpodsPacket = packet.mid(4);
            if (socket && socket->isOpen()) {
                socket->write(airpodsPacket);
                LOG_DEBUG("Relayed packet to AirPods: " << airpodsPacket.size() << " bytes");
            } else {
                LOG_ERROR("Socket is not open, cannot relay packet to AirPods");
            }
        }
        else if (packet.startsWith(AirPodsPackets::Phone::CONNECTED))
        {
            LOG_INFO("AirPods connected");
            isConnectedLocally = true;
            CrossDevice.isAvailable = false;
        }
        else if (packet.startsWith(AirPodsPackets::Phone::DISCONNECTED))
        {
            LOG_INFO("AirPods disconnected");
            isConnectedLocally = false;
            CrossDevice.isAvailable = true;
        }
        else if (packet.startsWith(AirPodsPackets::Phone::STATUS_REQUEST))
        {
            LOG_INFO("Connection status request received");
            QByteArray response = (socket && socket->isOpen()) ? AirPodsPackets::Phone::CONNECTED
                                                               : AirPodsPackets::Phone::DISCONNECTED;
            phoneSocket->write(response);
            LOG_DEBUG("Sent connection status response: " << response.size() << " bytes");
        }
        else if (packet.startsWith(AirPodsPackets::Phone::DISCONNECT_REQUEST))
        {
            LOG_INFO("Disconnect request received");
            if (socket && socket->isOpen()) {
                closeAccessorySocket();
                LOG_INFO("Disconnected from AirPods");
                m_controls.failed(m_deviceInfo->bluetoothAddress());
                monitor->requestConnection(m_deviceInfo->bluetoothAddress(), false);
                updateBleScan();
                isConnectedLocally = false;
                CrossDevice.isAvailable = true;
            }
        }
        else
        {
            if (socket && socket->isOpen()) {
                socket->write(packet);
                LOG_DEBUG("Relayed packet to AirPods: " << packet.size() << " bytes");
            } else {
                LOG_ERROR("Socket is not open, cannot relay packet to AirPods");
            }
        }
    }

    void onPhoneDataReceived() {
        QByteArray data = phoneSocket->readAll();
        LOG_DEBUG("Data received from phone: " << data.size() << " bytes");
        QMetaObject::invokeMethod(this, "handlePhonePacket", Qt::QueuedConnection, Q_ARG(QByteArray, data));
    }

    void bleDeviceFound(const BleInfo &device)
    {
        if (areAirpodsConnected() || !m_bleManager->isScanning() ||
            !BLEUtils::isValidIrkRpa(m_deviceInfo->magicAccIRK(), device.address))
            return;
        const auto payload = BLEUtils::decryptLastBytes(device.encryptedPayload, m_deviceInfo->magicAccEncKey());
        if (payload.size() != 16)
            return;
        m_deviceInfo->applyAdvertisedModel(device.modelName);
        m_deviceInfo->getBattery()->parseEncryptedPacket(payload, device.primaryLeft,
            device.isThisPodInTheCase, isModelHeadset(m_deviceInfo->model()));
        m_deviceInfo->getEarDetection()->overrideEarDetectionStatus(device.isPrimaryInEar, device.isSecondaryInEar);
    }

public:
    void handleMediaStateChange(MediaController::MediaState state) {
        if (state != MediaController::Playing || !CrossDevice.isEnabled || areAirpodsConnected() ||
            !monitor->connectedAccessories().isEmpty())
            return;
        if (monitor->requestConnection(m_deviceInfo->lastAddress(), true))
            sendDisconnectRequestToAndroid();
    }

    void sendDisconnectRequestToAndroid()
    {
        if (!CrossDevice.isEnabled) return;

        if (phoneSocket && phoneSocket->isOpen())
        {
            phoneSocket->write(AirPodsPackets::Phone::DISCONNECT_REQUEST);
            LOG_DEBUG("Sent disconnect request to Android: " << AirPodsPackets::Phone::DISCONNECT_REQUEST.size() << " bytes");
        }
        else
        {
            LOG_WARN("Phone socket is not open, cannot send disconnect request");
        }
    }

    bool isPhoneConnected() {
        return phoneSocket && phoneSocket->isOpen();
    }

    bool reopen(const QString &page)
    {
        m_batteryHistory->refresh();
        if (parent->rootObjects().isEmpty())
            loadMainModule();
        auto *window = parent->rootObjects().value(0);
        return window && QMetaObject::invokeMethod(window, "reopen", Q_ARG(QVariant, QVariant(page)));
    }

    void loadMainModule() {
        parent->load(QUrl(QStringLiteral("qrc:/linux/Main.qml")));
    }

signals:
    void noiseControlModeChanged(NoiseControlMode mode);
    void earDetectionStatusChanged(const QString &status);
    void batteryStatusChanged(const QString &status);
    void conversationalAwarenessChanged(bool enabled);
    void deviceNameChanged(const QString &name);
    void modelChanged();
    void airPodsStatusChanged();
    void earDetectionBehaviorChanged(int behavior);
    void crossDeviceEnabledChanged(bool enabled);
    void notificationsEnabledChanged(bool enabled);
    void trayUsesThemeColorChanged(bool enabled);
    void retryAttemptsChanged(int attempts);
    void oneBudANCModeChanged(bool enabled);
    void phoneMacStatusChanged();
    void startHiddenChanged();
    void shareBatteryChanged();
    void panelSharingChanged();
    void preferredCodecChanged();
    void hearingAidEnabledChanged(bool enabled);

private:
    QBluetoothSocket *socket = nullptr;
    QBluetoothSocket *phoneSocket = nullptr;
    QByteArray lastBatteryStatus;
    QByteArray lastEarDetectionStatus;
    MediaController* mediaController;
    TrayIconManager *trayManager = nullptr;
    BluetoothMonitor *monitor;
    QSettings *m_settings;
    AutoStartManager *m_autoStartManager;
    int m_retryAttempts = 3;
    BluetoothAttempt *m_attempt = nullptr;
    AccessoryControls m_controls;
    bool m_hideOnStart = false;
    const QStringList m_codecs{"auto", "aac", "sbc_xq", "sbc"};
    DeviceInfo *m_deviceInfo;
    BatteryHistory *m_batteryHistory = nullptr;
    PanelBattery *m_panel = nullptr;
    BleManager *m_bleManager;
    SystemSleepMonitor *m_systemSleepMonitor = nullptr;
    QString m_phoneMacStatus;
};

int main(int argc, char *argv[]) {
    QApplication app(argc, argv);
    // A desktop's QWidget theme may have no matching Qt Quick Controls module.
    if (!qEnvironmentVariableIsEmpty("QT_STYLE_OVERRIDE"))
        QQuickStyle::setStyle(qEnvironmentVariable("QT_QUICK_CONTROLS_STYLE", "Basic"));

    QTranslator translator;
    if (Translations::load(translator, QLocale::system(), {
        QCoreApplication::applicationDirPath() + "/translations",
        QStandardPaths::writableLocation(QStandardPaths::GenericDataLocation) + "/librepods/translations",
        "/usr/share/librepods/translations",
        "/usr/local/share/librepods/translations"
    }))
        app.installTranslator(&translator);

    QCommandLineParser options;
    options.setApplicationDescription("LibrePods desktop client");
    options.addHelpOption();
    options.addOption({"debug", "Enable debug logging."});
    options.addOption({{"hide", "start-minimized"}, "Start with the window hidden. Use librepods-ctl show to open it."});
    options.addOption({"no-tray-icon", "Skip tray registration and exit when the main window closes."});
    options.process(app);

    QLocalServer server;
    const auto path = LocalControl::endpoint();
    switch (LocalControl::start(server, path)) {
    case LocalControl::Startup::AlreadyRunning:
        if (LocalControl::send(path, "reopen") == LocalControl::Reply::Accepted)
            return 0;
        LOG_ERROR("The running instance did not confirm the reopen request");
        return 1;
    case LocalControl::Startup::Failed:
        LOG_ERROR("Unable to open the desktop control socket");
        return 1;
    case LocalControl::Startup::Primary:
        break;
    }

    app.setDesktopFileName("me.kavishdevar.librepods");
    QQmlApplicationEngine engine;
    qmlRegisterType<Battery>("me.kavishdevar.Battery", 1, 0, "Battery");
    qmlRegisterType<DeviceInfo>("me.kavishdevar.DeviceInfo", 1, 0, "DeviceInfo");
    auto *trayApp = new AirPodsTrayApp(options, &engine);
    app.setQuitOnLastWindowClosed(!trayApp->trayEnabled());
    engine.rootContext()->setContextProperty("airPodsTrayApp", trayApp);

    // Expose PHONE_MAC_ADDRESS environment variable to QML for placeholder in settings
    {
        QProcessEnvironment env = QProcessEnvironment::systemEnvironment();
        QString phoneMacEnv = env.value("PHONE_MAC_ADDRESS", "");
        engine.rootContext()->setContextProperty("PHONE_MAC_ADDRESS", phoneMacEnv);
        // Initialize the visible status in the GUI
        trayApp->updatePhoneMacStatus(phoneMacEnv.isEmpty() ? QStringLiteral("No phone MAC set") : phoneMacEnv);
    }

    engine.addImageProvider("qrcode", new QRCodeImageProvider(trayApp->deviceInfo()));
    trayApp->loadMainModule();
    if (engine.rootObjects().isEmpty()) {
        LOG_ERROR("The LibrePods window failed to load");
        return 1;
    }

    if (auto *window = qobject_cast<QWindow *>(engine.rootObjects().first())) {
        LOG_DEBUG("Tray enabled" << trayApp->trayEnabled() << "Window visible" << window->isVisible());
        QObject::connect(window, &QWindow::visibleChanged, &app, [](bool visible) {
            LOG_DEBUG("Window visible" << visible);
        });
    }

    LocalControl::serve(server, [trayApp](const QByteArray &command) {
        if (command == "reopen")
            return trayApp->reopen("app");
        if (command == "connect" || command == "disconnect")
            return trayApp->requestBluetoothConnection(command == "connect");
        return trayApp->applyNoiseCommand(command);
    });
    return app.exec();
}

#include "main.moc"
