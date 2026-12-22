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
            auto retry = std::move(m_retry);
            if (m_active && retry)
                retry(++m_retries);
        });
    }

    bool active() const { return m_active; }
    bool pending() const { return m_timer.isActive(); }
    int retries() const { return m_retries; }

    bool write(QIODevice &channel, const QByteArray &packet)
    {
        if (!active() || packet.isEmpty() || !channel.isWritable())
            return false;
        const auto accepted = channel.write(packet);
        return active() && accepted == packet.size();
    }

    void connected()
    {
        m_timer.stop();
        m_retry = {};
        m_retries = 0;
    }

    void retire()
    {
        m_active = false;
        connected();
    }

    bool retry(int limit, std::function<void(int)> callback, int delayMs = 1500)
    {
        if (!active() || pending() || m_retries >= limit)
            return false;
        m_retry = std::move(callback);
        m_timer.start(delayMs);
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
    QTimer m_timer;
    std::function<void(int)> m_retry;
    int m_retries;
    bool m_active = true;
};
