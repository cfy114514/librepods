#pragma once

#include <QIODevice>
#include <QObject>
#include <QTimer>
#include <functional>
#include <utility>

// Each socket owns one of these. close() may synchronously emit signals and
// deleteLater() is asynchronous, so retirement must take effect immediately.
class BluetoothAttempt final : public QObject
{
public:
    explicit BluetoothAttempt(QObject *socket, int retries = 0)
        : QObject(socket), m_retries(retries)
    {
        m_timer.setSingleShot(true);
        connect(&m_timer, &QTimer::timeout, this, [this]() {
            auto retry = std::exchange(m_retry, {});
            auto timeout = std::exchange(m_openTimeout, {});
            if (m_active && retry)
                retry(++m_retries);
            else if (m_active && timeout)
                timeout();
        });
    }

    bool active() const { return m_active; }
    bool pending() const { return bool(m_retry); }
    int retries() const { return m_retries; }
    int retryDelayMs() const { return 1500 * qMin(m_retries + 1, 4); }

    bool write(QIODevice &channel, const QByteArray &packet)
    {
        if (!active() || packet.isEmpty() || !channel.isWritable())
            return false;
        const auto accepted = channel.write(packet);
        return active() && accepted == packet.size();
    }

    // A service lookup can stall without an error signal. Reuse the one
    // timer for either that deadline or the delay before the next retry.
    void watchOpening(int timeoutMs, std::function<void()> onTimeout)
    {
        if (!active() || pending())
            return;
        m_openTimeout = std::move(onTimeout);
        m_timer.start(timeoutMs);
    }

    void connected(std::function<void()> onDisconnect = {})
    {
        m_timer.stop();
        m_retry = {};
        m_openTimeout = {};
        m_retries = 0;
        m_onDisconnect = std::move(onDisconnect);
    }

    // Qt can signal both a state change and a disconnect. Run cleanup once
    // per established link, never on a failed retry while BLE is active.
    void disconnected()
    {
        stopWatching();
        if (auto cleanup = std::exchange(m_onDisconnect, {}))
            cleanup();
    }

    void retire()
    {
        m_active = false;
        m_timer.stop();
        m_retry = {};
        disconnected();
    }

    bool retry(int limit, std::function<void(int)> callback, int delayMs = -1)
    {
        stopWatching();
        if (!active() || pending() || m_retries >= limit)
            return false;
        m_retry = std::move(callback);
        m_timer.start(delayMs < 0 ? retryDelayMs() : delayMs);
        return true;
    }

    void later(int delayMs, std::function<void()> callback)
    {
        QTimer::singleShot(delayMs, this, [this, callback = std::move(callback)]() {
            if (active())
                callback();
        });
    }

private:
    void stopWatching()
    {
        if (!m_openTimeout)
            return;
        m_timer.stop();
        m_openTimeout = {};
    }

    QTimer m_timer;
    std::function<void()> m_openTimeout;
    std::function<void(int)> m_retry;
    std::function<void()> m_onDisconnect;
    int m_retries;
    bool m_active = true;
};
