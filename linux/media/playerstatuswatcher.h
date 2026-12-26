#pragma once

#include <QDBusMessage>
#include <QHash>
#include <QObject>
#include <functional>

// Watches one MPRIS endpoint per unique bus owner. An application can expose
// multiple names for a player, and another process can take over the same name.
class PlayerStatusWatcher final : public QObject {
    Q_OBJECT
public:
    explicit PlayerStatusWatcher(std::function<bool()> canControl, QObject *parent = nullptr);

    void pausePlaying();
    void resumePaused();
    void cancelResume();

signals:
    void playbackStatusChanged(const QString &status);

private slots:
    void onPropertiesChanged(const QString &interface, const QVariantMap &changed,
                             const QStringList &invalidated, const QDBusMessage &message);
    void onServiceOwnerChanged(const QString &name, const QString &oldOwner, const QString &newOwner);

private:
    struct Player;
    QHash<QString, QString> m_owners;
    QHash<QString, Player *> m_players;
    std::function<bool()> m_canControl;
};
