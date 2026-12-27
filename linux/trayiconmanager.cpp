#include "trayiconmanager.h"
#include "deviceinfo.hpp"
#include "accessorycontrols.hpp"

#include <QSystemTrayIcon>
#include <QMenu>
#include <QAction>
#include <QApplication>
#include <QEvent>
#include <QPainter>
#include <QPainterPath>
#include <QPalette>
#include <QFont>
#include <QColor>
#include <QActionGroup>
#include <cmath>
#include <utility>

using namespace AirpodsTrayApp::Enums;

namespace {
double luminance(const QColor &color)
{
    const auto linear = [](double value) {
        return value <= 0.04045 ? value / 12.92 : std::pow((value + 0.055) / 1.055, 2.4);
    };
    return 0.2126 * linear(color.redF()) + 0.7152 * linear(color.greenF()) + 0.0722 * linear(color.blueF());
}

QColor batteryTextColor(const QPalette &palette, bool charging)
{
    const auto ink = palette.color(QPalette::Active, QPalette::WindowText);
    if (!charging) return ink;
    const auto background = luminance(palette.color(QPalette::Active, QPalette::Window));
    const auto contrast = [background](const QColor &color) {
        const auto level = luminance(color);
        return (qMax(level, background) + 0.05) / (qMin(level, background) + 0.05);
    };
    const QColor dark(0x08, 0x6b, 0x3b), light(0x81, 0xf0, 0xac);
    if (contrast(dark) >= 4.5) return dark;
    if (contrast(light) >= 4.5) return light;
    return ink;
}
}

TrayIconManager::TrayIconManager(QObject *parent, Clock now) : QObject(parent), m_now(std::move(now))
{
    m_expiry.setSingleShot(true);
    m_expiry.setTimerType(Qt::PreciseTimer);
    connect(&m_expiry, &QTimer::timeout, this, &TrayIconManager::updateTooltip);

    // Initialize tray icon
    trayIcon = new QSystemTrayIcon(QIcon(":/icons/assets/airpods.png"), this);
    trayMenu = new QMenu();
    trayMenu->installEventFilter(this);

    // Setup basic menu actions
    setupMenuActions();

    // Connect signals
    trayIcon->setContextMenu(trayMenu);
    connect(trayIcon, &QSystemTrayIcon::activated, this, &TrayIconManager::onTrayIconActivated);

    trayIcon->show();
}

TrayIconManager::~TrayIconManager()
{
    // QSystemTrayIcon does not own its context menu.
    trayIcon->setContextMenu(nullptr);
    delete trayMenu;
}

bool TrayIconManager::eventFilter(QObject *watched, QEvent *event)
{
    // Watch just the menu that receives the desktop palette, not every application event.
    if (watched == trayMenu &&
        (event->type() == QEvent::FontChange ||
         (m_trayUsesThemeColor && event->type() == QEvent::PaletteChange)))
        redrawBatteryIcon();
    return QObject::eventFilter(watched, event);
}

void TrayIconManager::setTrayUsesThemeColor(bool enabled)
{
    if (m_trayUsesThemeColor == enabled)
        return;
    m_trayUsesThemeColor = enabled;
    redrawBatteryIcon();
    emit trayUsesThemeColorChanged(enabled);
}

void TrayIconManager::showNotification(const QString &title, const QString &message)
{
    if (!m_notificationsEnabled)
        return;
    trayIcon->showMessage(title, message, QSystemTrayIcon::Information, 3000);
}

void TrayIconManager::updateAvailableControls(bool connected, bool noiseControl, bool adaptiveAudio, bool offAllowed)
{
    caToggleAction->setVisible(adaptiveAudio);
    caToggleAction->setEnabled(connected && adaptiveAudio);
    for (auto *action : noiseControlGroup->actions()) {
        const auto mode = NoiseControlMode(action->data().toInt());
        const bool available = noiseControl && (mode != NoiseControlMode::Adaptive || adaptiveAudio);
        action->setVisible(available);
        action->setEnabled(connected && available && (mode != NoiseControlMode::Off || offAllowed));
    }
}

void TrayIconManager::updateNoiseControlState(std::optional<NoiseControlMode> mode)
{
    const auto actions = noiseControlGroup->actions();
    for (auto *action : actions)
        action->setChecked(mode && action->data().toInt() == int(*mode));
}

void TrayIconManager::updateConversationalAwareness(bool enabled)
{
    caToggleAction->setChecked(enabled);
}

void TrayIconManager::setupMenuActions()
{
    // Open action
    QAction *openAction = new QAction(tr("Open"), trayMenu);
    trayMenu->addAction(openAction);
    connect(openAction, &QAction::triggered, this, &TrayIconManager::openApp);

    // Settings Menu

    QAction *settingsMenu = new QAction(tr("Settings"), trayMenu);
    trayMenu->addAction(settingsMenu);
    connect(settingsMenu, &QAction::triggered, this, &TrayIconManager::openSettings);

    trayMenu->addSeparator();

    // Conversational Awareness Toggle
    caToggleAction = new QAction(tr("Toggle Conversational Awareness"), trayMenu);
    caToggleAction->setCheckable(true);
    trayMenu->addAction(caToggleAction);
    connect(caToggleAction, &QAction::triggered, this, [this](bool checked)
            { emit conversationalAwarenessToggled(checked); });

    trayMenu->addSeparator();

    // Noise Control Options
    noiseControlGroup = new QActionGroup(trayMenu);
    const QPair<QString, NoiseControlMode> noiseOptions[] = {
        {tr("Adaptive"), NoiseControlMode::Adaptive},
        {tr("Transparency"), NoiseControlMode::Transparency},
        {tr("Noise Cancellation"), NoiseControlMode::NoiseCancellation},
        {tr("Off"), NoiseControlMode::Off}};

    for (auto option : noiseOptions)
    {
        QAction *action = new QAction(option.first, trayMenu);
        action->setCheckable(true);
        action->setData((int)option.second);
        noiseControlGroup->addAction(action);
        trayMenu->addAction(action);
        connect(action, &QAction::triggered, this, [this, mode = option.second]()
                { emit noiseControlChanged(mode); });
    }

    trayMenu->addSeparator();

    // Quit action
    QAction *quitAction = new QAction(tr("Quit"), trayMenu);
    trayMenu->addAction(quitAction);
    connect(quitAction, &QAction::triggered, qApp, &QApplication::quit);
}

void TrayIconManager::reportConnectionFailure(bool connecting)
{
    showNotification(connecting ? tr("Could not connect headphones") : tr("Could not disconnect headphones"),
                     tr("Check Bluetooth settings and try again."));
}

void TrayIconManager::setConnectionMenu(bool connecting, const QStringList &names, quint64 revision, bool pending)
{
    if (m_bluetoothAction) {
        trayMenu->removeAction(m_bluetoothAction);
        m_bluetoothAction->setEnabled(false);
        if (auto *old = m_bluetoothAction->menu()) {
            old->close();
            old->deleteLater();
        } else {
            m_bluetoothAction->deleteLater();
        }
        m_bluetoothAction = nullptr;
    }
    if (pending) {
        m_bluetoothAction = new QAction(connecting ? tr("Connecting headphones…") : tr("Disconnecting headphones…"),
                                        trayMenu);
        m_bluetoothAction->setObjectName("bluetoothAction");
        m_bluetoothAction->setEnabled(false);
        trayMenu->insertAction(caToggleAction, m_bluetoothAction);
        return;
    }
    if (names.isEmpty())
        return;
    auto *submenu = names.size() > 1
        ? new QMenu(connecting ? tr("Connect headphones") : tr("Disconnect headphones"), trayMenu)
        : nullptr;
    for (int i = 0; i < names.size(); ++i) {
        const QString name = QString(names.at(i)).replace('&', "&&");
        auto *action = submenu ? submenu->addAction(name)
                               : new QAction((connecting ? tr("Connect %1") : tr("Disconnect %1")).arg(name), trayMenu);
        connect(action, &QAction::triggered, this, [this, connecting, i, revision] {
            emit connectionRequested(connecting, i, revision);
        });
        m_bluetoothAction = submenu ? submenu->menuAction() : action;
    }
    m_bluetoothAction->setObjectName("bluetoothAction");
    trayMenu->insertAction(caToggleAction, m_bluetoothAction);
}

void TrayIconManager::attachControlMenu(AccessoryControls &controls)
{
    auto *menu = new QMenu(tr("Control headphones"), trayMenu);
    menu->setObjectName("controlTargets");
    trayMenu->insertMenu(caToggleAction, menu);
    auto *retry = new QAction(tr("Retry controls"), trayMenu);
    retry->setObjectName("retryControls");
    trayMenu->insertAction(caToggleAction, retry);
    connect(retry, &QAction::triggered, &controls, &AccessoryControls::retry);

    const auto refresh = [menu, retry, &controls] {
        const auto actions = menu->actions();
        menu->menuAction()->setVisible(actions.size() > 1);
        retry->setVisible(controls.canRetry());
        for (int i = 0; i < actions.size(); ++i) {
            const bool selected = controls.currentIndex() == i;
            actions.at(i)->setChecked(selected);
            actions.at(i)->setEnabled(!selected);
        }
    };
    const auto rebuild = [menu, &controls, refresh] {
        menu->close();
        menu->clear();
        const auto names = controls.names();
        for (int i = 0; i < names.size(); ++i) {
            // Escape the mnemonic marker, including in names from BlueZ.
            auto *action = menu->addAction(QString(names.at(i)).replace('&', "&&"));
            action->setCheckable(true);
            connect(action, &QAction::triggered, &controls, [&controls, i, revision = controls.revision()] {
                controls.choose(i, revision);
            });
        }
        refresh();
    };
    connect(&controls, &AccessoryControls::choicesChanged, menu, rebuild);
    connect(&controls, &AccessoryControls::selectionChanged, menu, refresh);
    rebuild();
}

void TrayIconManager::setConnectedAccessories(const ConnectedAccessories &devices)
{
    const bool lostSelection = m_devices.contains(m_selected) && !devices.contains(m_selected);
    m_devices = devices;
    if (lostSelection)
        m_selected.clear();
    if (lostSelection || (!devices.isEmpty() && m_selected.isEmpty()))
        resetTrayIcon();
    else
        updateTooltip();
}

void TrayIconManager::selectAccessory(const QString &address)
{
    if (address == m_selected)
        return;
    m_selected = address;
    resetTrayIcon();
}

void TrayIconManager::clearRecentReports()
{
    m_recent.clear();
    updateTooltip();
}

void TrayIconManager::rememberControlReport(const QString &address, const Battery::Readings &updates)
{
    if (address.isEmpty() || address != m_selected || !m_devices.contains(address) || updates.isEmpty())
        return;

    using Status = Battery::BatteryStatus;
    using Part = Battery::Component;
    auto &parts = m_recent[address];
    if (updates.contains(Part::Headset))
        parts.clear();
    else
        parts.remove(Part::Headset);
    const auto deadline = m_now() + 5 * 60 * 1000;
    for (auto it = updates.cbegin(); it != updates.cend(); ++it) {
        if (it->status == Status::Disconnected || it->status == Status::Unknown)
            parts.remove(it.key());
        else
            parts.insert(it.key(), {it.value(), deadline});
    }
    // The selected pair's live text takes priority. An existing timer can
    // recheck extended deadlines without restarting it on every report.
    if (parts.isEmpty() || m_status.isEmpty() || !m_expiry.isActive())
        updateTooltip();
}

void TrayIconManager::updateBatteryStatus(const QString &status, int level, bool charging,
                                         const QString &controlAddress)
{
    if (!controlAddress.isEmpty() && controlAddress != m_selected)
        return;
    if (level < 0 || level > 100) {
        resetTrayIcon();
        return;
    }
    // Without a control address this is a proximity reading. Never attach it
    // to another pair, even between a BlueZ connection and the handshake.
    if (!m_devices.isEmpty() && !m_devices.contains(controlAddress))
        return;
    const bool repaint = m_batteryLevel != level || m_charging != charging;
    m_status = status;
    m_batteryLevel = level;
    m_charging = charging;
    updateTooltip();
    if (repaint)
        redrawBatteryIcon();
}

void TrayIconManager::resetTrayIcon()
{
    const bool repaint = m_batteryLevel >= 0;
    m_status.clear();
    m_batteryLevel = -1;
    m_charging = false;
    if (repaint)
        trayIcon->setIcon(QIcon(":/icons/assets/airpods.png"));
    updateTooltip();
}

void TrayIconManager::updateTooltip()
{
    // A short in-memory fallback for a pair that is still connected to
    // BlueZ while another pair owns the control socket. Never use it as a
    // source for the numeric icon, charging flag or system battery provider.
    const auto now = m_now();
    qint64 next = 0;
    for (auto it = m_recent.begin(); it != m_recent.end();) {
        auto &parts = it.value();
        if (!m_devices.contains(it.key()))
            parts.clear();
        for (auto part = parts.begin(); part != parts.end();) {
            if (part->until <= now) {
                part = parts.erase(part);
            } else {
                if (!next || part->until < next)
                    next = part->until;
                ++part;
            }
        }
        if (parts.isEmpty())
            it = m_recent.erase(it);
        else
            ++it;
    }
    if (next)
        m_expiry.start(int(next - now));
    else
        m_expiry.stop();

    QString tooltip;
    if (m_devices.size() <= 1 && !m_status.isEmpty()) {
        tooltip = tr("Battery Status: ") + m_status;
        if (m_charging)
            tooltip += QStringLiteral("\n") + tr("Charging");
    } else {
        const auto names = accessoryLabels(m_devices);
        QStringList entries;
        for (auto it = m_devices.cbegin(); it != m_devices.cend(); ++it) {
            const auto &address = it.key();
            auto name = names.value(address);
            const bool selected = address == m_selected;
            QString reading;
            if (selected && !m_status.isEmpty()) {
                name += QStringLiteral(" · ") + tr("Active");
                reading = m_status;
                if (m_charging)
                    reading += QStringLiteral(" · ") + tr("Charging");
            } else if (it->systemBattery >= 0 && it->systemBattery <= 100) {
                reading = tr("System: %1%").arg(it->systemBattery);
            } else if (m_recent.contains(address)) {
                Battery::Readings parts;
                const auto recent = m_recent.value(address);
                for (auto part = recent.cbegin(); part != recent.cend(); ++part)
                    parts.insert(part.key(), part->reading);
                reading = tr("Last reported: %1").arg(DeviceInfo::batterySummary(parts));
            } else {
                reading = tr("No battery report");
            }
            auto entry = name + QStringLiteral("\n") + reading;
            if (selected)
                entries.prepend(entry);
            else
                entries.append(entry);
        }
        tooltip = entries.join('\n');
    }
    if (trayIcon->toolTip() != tooltip)
        trayIcon->setToolTip(tooltip);
}

void TrayIconManager::redrawBatteryIcon()
{
    if (m_batteryLevel < 0)
        return;

    // Fit the actual glyph outlines, including overhang. Keep digits tall when 100%
    // needs condensing to fit a small panel. The tooltip is never a data source.
    QFont font = trayMenu->font();
    font.setBold(true);
    font.setPixelSize(36);
    QPainterPath glyphs;
    glyphs.addText(0, 0, font, QString::number(m_batteryLevel) + "%");
    const QRectF bounds = glyphs.boundingRect();
    if (bounds.isEmpty())
        return;
    const QColor ink = m_trayUsesThemeColor
        ? batteryTextColor(trayMenu->palette(), m_charging) : QColor(Qt::white);
    QPixmap pixmap(64, 64);
    pixmap.fill(Qt::transparent);
    QPainter painter(&pixmap);
    painter.setRenderHint(QPainter::Antialiasing);
    // The bolt remains visible on monochrome panels and with theme colors off.
    const qreal reserved = m_charging ? 16. : 0.;
    if (m_charging) {
        painter.setPen(Qt::NoPen);
        painter.setBrush(ink);
        painter.drawPolygon(QPolygonF{{32, 2}, {42, 2}, {35, 8}, {40, 8},
                                     {26, 17}, {30, 10}, {23, 10}});
    }
    painter.translate(pixmap.width() / 2., (pixmap.height() + reserved) / 2.);
    painter.scale(qMin(1., (pixmap.width() - 4.) / bounds.width()),
                  qMin(1., (pixmap.height() - reserved - 4.) / bounds.height()));
    painter.translate(-bounds.center());
    painter.fillPath(glyphs, ink);
    painter.end();

    trayIcon->setIcon(QIcon(pixmap));
}

void TrayIconManager::onTrayIconActivated(QSystemTrayIcon::ActivationReason reason)
{
    if (reason == QSystemTrayIcon::Trigger)
    {
        emit trayClicked();
    }
}

