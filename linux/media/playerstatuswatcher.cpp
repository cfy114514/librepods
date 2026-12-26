#include "playerstatuswatcher.h"
#include <QDBusConnection>
#include <QDBusConnectionInterface>
#include <QDBusPendingCallWatcher>
#include <QDBusPendingReply>
#include <QDBusServiceWatcher>
#include <QDBusVariant>
#include <utility>

namespace {
constexpr auto path = "/org/mpris/MediaPlayer2";
constexpr auto playerInterface = "org.mpris.MediaPlayer2.Player";
constexpr auto properties = "org.freedesktop.DBus.Properties";
constexpr auto servicePrefix = "org.mpris.MediaPlayer2.";
constexpr int timeoutMs = 750;
}

// A pending reply belongs to this owner and the wear/route decision which
// requested it. Removing the owner also destroys its pending-call watchers.
struct PlayerStatusWatcher::Player final : QObject
{
    enum class Stage { Idle, CheckingPlaying, Pausing, PausedByUs, CheckingPaused };

    Player(PlayerStatusWatcher *watcher, const QString &owner)
        : QObject(watcher), watcher(watcher), owner(owner)
    {
        refresh();
    }

    void cancel()
    {
        ++operation;
        stage = Stage::Idle;
        resumeRequested = false;
    }

    void observe(const QString &value)
    {
        if (value != "Playing" && value != "Paused" && value != "Stopped")
            return;
        ++observation;
        refreshAgain = false;
        if (status == value)
            return;
        const bool first = status.isEmpty();
        status = value;
        const auto expected = stage == Stage::CheckingPlaying ? "Playing" : "Paused";
        if (stage != Stage::Idle && value != expected)
            cancel();
        if (!first)
            emit watcher->playbackStatusChanged(status);
    }

    void refresh()
    {
        // Some players invalidate PlaybackStatus on every metadata update.
        // Coalesce bursts and never apply an older read over a newer signal.
        if (refreshPending) {
            refreshAgain = true;
            return;
        }
        refreshPending = true;
        const auto revision = observation;
        readStatus([this, revision](const QString &value) {
            refreshPending = false;
            if (std::exchange(refreshAgain, false))
                refresh();
            else if (observation == revision)
                observe(value);
        });
    }

    void pause()
    {
        resumeRequested = false;
        if (stage == Stage::CheckingPlaying || stage == Stage::Pausing)
            return;
        // On removal of the last bud the user may have resumed with one in.
        // A player is allowed to omit PropertiesChanged, so read it again.
        const bool owned = stage == Stage::PausedByUs || stage == Stage::CheckingPaused;
        stage = owned ? Stage::PausedByUs : Stage::CheckingPlaying;
        const auto request = ++operation;
        readStatus([this, request, owned](const QString &before) {
            if (request != operation)
                return;
            if (owned && before == "Paused")
                return;
            if (before != "Playing" || !watcher->m_canControl()) {
                cancel();
                return;
            }
            status = before;
            ++observation;
            stage = Stage::Pausing;
            sendPause(request);
        });
    }

    void resume()
    {
        if (stage == Stage::CheckingPlaying) {
            cancel(); // Reinserted before Pause was sent.
            return;
        }
        if (stage == Stage::Pausing) {
            resumeRequested = true;
            return;
        }
        if (stage != Stage::PausedByUs)
            return;
        stage = Stage::CheckingPaused;
        const auto request = ++operation;
        readStatus([this, request](const QString &value) {
            if (request != operation)
                return;
            cancel();
            if (value == "Paused" && watcher->m_canControl())
                QDBusConnection::sessionBus().asyncCall(command("Play"), timeoutMs);
        });
    }

private:
    void sendPause(quint64 request)
    {
        call(command("Pause"), [this, request](const QDBusPendingCall &result) {
            if (request != operation)
                return;
            if (result.isError()) {
                cancel();
                return;
            }
            // A successful method call can be a no-op. Verify the change
            // before claiming permission to resume this particular player.
            readStatus([this, request](const QString &after) {
                if (request != operation)
                    return;
                if (after != "Paused") {
                    cancel();
                    return;
                }
                status = after;
                ++observation;
                stage = Stage::PausedByUs;
                if (resumeRequested)
                    resume();
            });
        });
    }

    QDBusMessage command(const QString &method) const
    {
        auto message = QDBusMessage::createMethodCall(owner, path, playerInterface, method);
        message.setAutoStartService(false);
        return message;
    }

    void call(const QDBusMessage &message, std::function<void(const QDBusPendingCall &)> done)
    {
        auto *pending = new QDBusPendingCallWatcher(
            QDBusConnection::sessionBus().asyncCall(message, timeoutMs), this);
        connect(pending, &QDBusPendingCallWatcher::finished, this,
                [done = std::move(done)](QDBusPendingCallWatcher *reply) {
                    reply->deleteLater();
                    done(*reply);
                });
    }

    void readStatus(std::function<void(const QString &)> done)
    {
        // Chromium exposes PlaybackStatus with empty introspection XML.
        auto get = QDBusMessage::createMethodCall(owner, path, properties, "Get");
        get << QString(playerInterface) << QString("PlaybackStatus");
        get.setAutoStartService(false);
        call(get, [done = std::move(done)](const QDBusPendingCall &result) {
            const QDBusPendingReply<QDBusVariant> reply(result);
            done(reply.isValid() ? reply.value().variant().toString() : QString{});
        });
    }

    PlayerStatusWatcher *watcher;
    const QString owner;
    QString status;
    quint64 operation = 0;
    quint64 observation = 0;
    Stage stage = Stage::Idle;
    bool resumeRequested = false;
    bool refreshPending = false;
    bool refreshAgain = false;
};

PlayerStatusWatcher::PlayerStatusWatcher(std::function<bool()> canControl, QObject *parent)
    : QObject(parent), m_canControl(std::move(canControl))
{
    auto bus = QDBusConnection::sessionBus();
    if (!bus.interface())
        return;
    // Qt treats a trailing '*' as an argument namespace, including the dot.
    auto *services = new QDBusServiceWatcher("org.mpris.MediaPlayer2*", bus,
        QDBusServiceWatcher::WatchForOwnerChange, this);
    connect(services, &QDBusServiceWatcher::serviceOwnerChanged,
            this, &PlayerStatusWatcher::onServiceOwnerChanged);
    bus.connect({}, path, properties, "PropertiesChanged", this,
        SLOT(onPropertiesChanged(QString,QVariantMap,QStringList,QDBusMessage)));

    // Only query the local bus daemon synchronously. An unresponsive browser
    // must never block the tray while another player is being paused.
    const auto names = bus.interface()->registeredServiceNames().value();
    for (const auto &name : names) {
        if (name.startsWith(servicePrefix))
            onServiceOwnerChanged(name, {}, bus.interface()->serviceOwner(name).value());
    }
}

void PlayerStatusWatcher::onServiceOwnerChanged(const QString &name, const QString &, const QString &newOwner)
{
    if (!name.startsWith(servicePrefix))
        return;
    const auto oldOwner = m_owners.value(name);
    if (oldOwner == newOwner)
        return;
    m_owners.remove(name);
    if (!oldOwner.isEmpty() && m_owners.key(oldOwner).isEmpty())
        delete m_players.take(oldOwner);
    if (newOwner.isEmpty())
        return;
    m_owners.insert(name, newOwner);
    if (!m_players.contains(newOwner))
        m_players.insert(newOwner, new Player(this, newOwner));
}

void PlayerStatusWatcher::onPropertiesChanged(const QString &interface, const QVariantMap &changed,
                                              const QStringList &invalidated, const QDBusMessage &message)
{
    if (interface != playerInterface)
        return;
    auto *player = m_players.value(message.service());
    if (!player)
        return;
    if (changed.contains("PlaybackStatus"))
        player->observe(changed.value("PlaybackStatus").toString());
    else if (invalidated.contains("PlaybackStatus"))
        player->refresh();
}

void PlayerStatusWatcher::pausePlaying()
{
    for (auto *player : std::as_const(m_players))
        player->pause();
}

void PlayerStatusWatcher::resumePaused()
{
    for (auto *player : std::as_const(m_players))
        player->resume();
}

void PlayerStatusWatcher::cancelResume()
{
    for (auto *player : std::as_const(m_players))
        player->cancel();
}
