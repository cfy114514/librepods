#pragma once

#include <QObject>
#include <QStringList>
#include <utility>

#include "connectedaccessory.hpp"

// One control channel belongs to one of the accessories already connected
// through BlueZ. Identity comes from the snapshot, never from a display label.
class AccessoryControls final : public QObject
{
    Q_OBJECT
    Q_PROPERTY(QStringList names READ names NOTIFY choicesChanged)
    Q_PROPERTY(int revision READ revision NOTIFY choicesChanged)
    Q_PROPERTY(int currentIndex READ currentIndex NOTIFY selectionChanged)
    Q_PROPERTY(bool needsChoice READ needsChoice NOTIFY selectionChanged)
    Q_PROPERTY(bool opening READ opening NOTIFY selectionChanged)
    Q_PROPERTY(bool canRetry READ canRetry NOTIFY selectionChanged)

public:
    using QObject::QObject;

    QStringList names() const { return m_names; }
    int revision() const { return m_revision; }
    int currentIndex() const { return int(m_addresses.indexOf(m_target)); }
    bool needsChoice() const { return m_addresses.size() > 1 && m_target.isEmpty(); }
    bool opening() const { return m_phase == Phase::Opening; }
    bool canRetry() const { return m_phase == Phase::Failed; }
    QString target() const { return m_target; }
    bool manageAudioProfile() const { return m_manageAudio; }

    void update(const ConnectedAccessories &devices, const QString &lastAddress)
    {
        const auto labels = accessoryLabels(devices);
        const auto addresses = labels.keys();
        const auto names = labels.values();
        if (addresses == m_addresses && names == m_names)
            return; // System battery notifications must not restart a connection.

        const bool initial = m_addresses.isEmpty();
        const bool lost = !m_target.isEmpty() && !devices.contains(m_target);
        m_addresses = addresses;
        m_names = names;
        ++m_revision;

        if (lost) {
            m_phase = Phase::Idle;
            m_manageAudio = false;
            const QString previous = std::exchange(m_target, {});
            emit targetLost(previous);
        }
        emit choicesChanged();

        if (m_target.isEmpty()) {
            // A single newly connected pair follows normal audio setup.
            // A fallback, a manual switch or a saved choice among multiple
            // pairs must not request a system audio profile change.
            if (m_addresses.size() == 1) {
                begin(m_addresses.first(), initial);
                return;
            }
            if (initial && labels.contains(lastAddress)) {
                begin(lastAddress, false);
                return;
            }
        }
        emit selectionChanged();
    }

    Q_INVOKABLE bool choose(int index, int revision)
    {
        // A device may have vanished or changed position while a menu was open.
        if (revision != m_revision || index < 0 || index >= m_addresses.size())
            return false;
        const auto selected = m_addresses.at(index);
        if (selected == m_target)
            return retry();
        begin(selected, false);
        return true;
    }

    Q_INVOKABLE bool retry()
    {
        if (!canRetry() || m_target.isEmpty())
            return false;
        begin(m_target, false);
        return true;
    }

    void ready(const QString &address) { mark(address, Phase::Ready); }
    void retrying(const QString &address) { mark(address, Phase::Opening); }
    void failed(const QString &address) { mark(address, Phase::Failed); }

signals:
    void choicesChanged();
    void selectionChanged();
    void targetLost(const QString &address);
    void openRequested(const QString &address);

private:
    enum class Phase { Idle, Opening, Ready, Failed };

    void begin(QString address, bool manageAudio)
    {
        m_target = address;
        m_manageAudio = manageAudio;
        m_phase = Phase::Opening;
        emit selectionChanged();
        emit openRequested(address);
    }

    void mark(const QString &address, Phase phase)
    {
        if (address.isEmpty() || address != m_target || phase == m_phase)
            return;
        m_phase = phase;
        emit selectionChanged();
    }

    QStringList m_addresses;
    QStringList m_names;
    QString m_target;
    Phase m_phase = Phase::Idle;
    int m_revision = 0;
    bool m_manageAudio = false;
};
