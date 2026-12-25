#include "playerstatuswatcher.h"
#include <QDBusConnection>
#include <QDBusVariant>
#include <QVariantMap>
#include <QDBusReply>
#include <QDBusConnectionInterface>

PlayerStatusWatcher::PlayerStatusWatcher(const QString &playerService, QObject *parent)
    : QObject(parent),
      m_playerService(playerService)
{
    QDBusConnection::sessionBus().connect(
        playerService, "/org/mpris/MediaPlayer2", "org.freedesktop.DBus.Properties",
        "PropertiesChanged", this, SLOT(onPropertiesChanged(QString,QVariantMap,QStringList))
    );
    if (!playerService.isEmpty()) {
        auto *watcher = new QDBusServiceWatcher(playerService, QDBusConnection::sessionBus(),
                                                QDBusServiceWatcher::WatchForOwnerChange, this);
        connect(watcher, &QDBusServiceWatcher::serviceOwnerChanged,
                this, &PlayerStatusWatcher::onServiceOwnerChanged);
        updateStatus();
    }
}

void PlayerStatusWatcher::onPropertiesChanged(const QString &interface,
                                              const QVariantMap &changed,
                                              const QStringList &)
{
    if (interface == "org.mpris.MediaPlayer2.Player" && changed.contains("PlaybackStatus")) {
        emit playbackStatusChanged(changed.value("PlaybackStatus").toString());
    }
}

void PlayerStatusWatcher::updateStatus() {
    const auto status = getCurrentPlaybackStatus(m_playerService);
    if (!status.isEmpty())
        emit playbackStatusChanged(status);
}

void PlayerStatusWatcher::onServiceOwnerChanged(const QString &name, const QString &, const QString &newOwner)
{
    if (name == m_playerService && newOwner.isEmpty()) {
        emit playbackStatusChanged(""); // player disappeared
    } else if (name == m_playerService && !newOwner.isEmpty()) {
        updateStatus(); // player appeared/reappeared
    }
}

QString PlayerStatusWatcher::getCurrentPlaybackStatus(const QString &playerService)
{
    // Chromium exposes PlaybackStatus even though its introspection XML is empty.
    if (playerService.isEmpty())
        return {};
    auto get = QDBusMessage::createMethodCall(playerService, "/org/mpris/MediaPlayer2",
                                               "org.freedesktop.DBus.Properties", "Get");
    get << "org.mpris.MediaPlayer2.Player" << "PlaybackStatus";
    get.setAutoStartService(false);
    const QDBusReply<QDBusVariant> reply = QDBusConnection::sessionBus().call(get, QDBus::Block, 750);
    return reply.isValid() ? reply.value().variant().toString() : QString{};
}
