#include "trayiconmanager.h"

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

using namespace AirpodsTrayApp::Enums;

TrayIconManager::TrayIconManager(QObject *parent) : QObject(parent)
{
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

void TrayIconManager::updateAvailableControls(bool connected, bool noiseControl, bool adaptiveAudio)
{
    caToggleAction->setVisible(adaptiveAudio);
    caToggleAction->setEnabled(connected);
    for (auto *action : noiseControlGroup->actions()) {
        const bool adaptive = action->data().toInt() == int(NoiseControlMode::Adaptive);
        action->setVisible(noiseControl && (!adaptive || adaptiveAudio));
        action->setEnabled(connected);
    }
}

void TrayIconManager::updateNoiseControlState(NoiseControlMode mode)
{
    QList<QAction *> actions = noiseControlGroup->actions();
    for (QAction *action : actions)
    {
        action->setChecked(action->data().toInt() == (int)mode);
    }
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

void TrayIconManager::updateBatteryStatus(const QString &status, int level)
{
    if (level < 0 || level > 100) {
        resetTrayIcon();
        return;
    }
    const auto tooltip = tr("Battery Status: ") + status;
    if (trayIcon->toolTip() != tooltip)
        trayIcon->setToolTip(tooltip);
    if (m_batteryLevel == level)
        return;
    m_batteryLevel = level;
    redrawBatteryIcon();
}

void TrayIconManager::resetTrayIcon()
{
    if (m_batteryLevel < 0)
        return;
    m_batteryLevel = -1;
    trayIcon->setIcon(QIcon(":/icons/assets/airpods.png"));
    trayIcon->setToolTip({});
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
        ? trayMenu->palette().color(QPalette::Active, QPalette::WindowText) : QColor(Qt::white);
    QPixmap pixmap(64, 64);
    pixmap.fill(Qt::transparent);
    QPainter painter(&pixmap);
    painter.setRenderHint(QPainter::Antialiasing);
    painter.translate(pixmap.width() / 2., pixmap.height() / 2.);
    painter.scale(qMin(1., (pixmap.width() - 4.) / bounds.width()),
                  qMin(1., (pixmap.height() - 4.) / bounds.height()));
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

