#pragma once

#include <QDeadlineTimer>
#include <QObject>
#include <QSystemTrayIcon>
#include <QTimer>
#include <functional>
#include <optional>

#include "connectedaccessory.hpp"
#include "battery.hpp"
#include "enums.h"

class QMenu;
class QAction;
class QActionGroup;
class AccessoryControls;

class TrayIconManager : public QObject
{
    Q_OBJECT
    Q_PROPERTY(bool notificationsEnabled READ notificationsEnabled WRITE setNotificationsEnabled NOTIFY notificationsEnabledChanged)

public:
    using Clock = std::function<qint64()>;
    explicit TrayIconManager(QObject *parent = nullptr,
                             Clock now = [] { return QDeadlineTimer::current(Qt::PreciseTimer).deadline(); });
    ~TrayIconManager() override;

    void setConnectedAccessories(const ConnectedAccessories &devices);
    void attachControlMenu(AccessoryControls &controls);
    void setConnectionMenu(bool connecting, const QStringList &names, quint64 revision, bool pending = false);
    void reportConnectionFailure(bool connecting);
    void selectAccessory(const QString &address);
    void updateBatteryStatus(const QString &status, int level, bool charging = false,
                             const QString &controlAddress = {});
    void clearRecentReports();
    void rememberControlReport(const QString &address, const Battery::Readings &updates);

    void updateAvailableControls(bool connected, bool noiseControl, bool adaptiveAudio, bool offAllowed);

    void updateNoiseControlState(std::optional<AirpodsTrayApp::Enums::NoiseControlMode> mode);

    void updateConversationalAwareness(bool enabled);

    void showNotification(const QString &title, const QString &message);

    bool notificationsEnabled() const { return m_notificationsEnabled; }
    void setNotificationsEnabled(bool enabled)
    {
        if (m_notificationsEnabled != enabled)
        {
            m_notificationsEnabled = enabled;
            emit notificationsEnabledChanged(enabled);
        }
    }

    bool trayUsesThemeColor() const { return m_trayUsesThemeColor; }
    void setTrayUsesThemeColor(bool enabled);
    void resetTrayIcon();

protected:
    bool eventFilter(QObject *watched, QEvent *event) override;

signals:
    void notificationsEnabledChanged(bool enabled);
    void trayUsesThemeColorChanged(bool enabled);

private slots:
    void onTrayIconActivated(QSystemTrayIcon::ActivationReason reason);

private:
    struct RecentReport {
        Battery::BatteryState reading;
        qint64 until;
    };
    Clock m_now;
    QTimer m_expiry;
    ConnectedAccessories m_devices;
    QMap<QString, QMap<Battery::Component, RecentReport>> m_recent;
    QString m_selected;
    QString m_status;
    QSystemTrayIcon *trayIcon;
    QMenu *trayMenu;
    QAction *caToggleAction;
    QAction *m_bluetoothAction = nullptr;
    QActionGroup *noiseControlGroup;
    bool m_notificationsEnabled = true;
    bool m_trayUsesThemeColor = false;
    bool m_charging = false;
    int m_batteryLevel = -1;

    void setupMenuActions();
    void updateTooltip();
    void redrawBatteryIcon();

signals:
    void trayClicked();
    void connectionRequested(bool connecting, int index, quint64 revision);
    void noiseControlChanged(AirpodsTrayApp::Enums::NoiseControlMode);
    void conversationalAwarenessToggled(bool enabled);
    void openApp();
    void openSettings();
};
