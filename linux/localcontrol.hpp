#pragma once

#include <QDeadlineTimer>
#include <QDir>
#include <QFile>
#include <QLocalServer>
#include <QLocalSocket>
#include <QLockFile>
#include <QStandardPaths>
#include <QStringList>
#include <QTimer>

#include <cerrno>
#include <sys/stat.h>
#include <unistd.h>

namespace LocalControl {

enum class Startup { Primary, AlreadyRunning, Failed };
enum class Reply { Accepted, Rejected, NoResponse };

inline QString endpoint()
{
    const auto runtime = QStandardPaths::writableLocation(QStandardPaths::RuntimeLocation);
    return runtime.isEmpty() ? QString() : QDir(runtime).filePath("librepods.sock");
}

inline int noiseMode(const QByteArray &command)
{
    static const QList<QByteArray> modes = {"noise:off", "noise:anc", "noise:transparency", "noise:adaptive"};
    return modes.indexOf(command);
}

// Encode only the ordered mode IDs, so even four choices fit in one 32-byte request.
// The desktop process decides the next mode from the current accessory's report.
inline bool isCycle(const QByteArray &command)
{
    if (!command.startsWith("cycle:") || command.size() < 8 || command.size() > 10)
        return false;
    for (qsizetype i = 6; i < command.size(); ++i) {
        const char id = command.at(i);
        if (id < '0' || id > '3' || command.indexOf(id, 6) != i)
            return false;
    }
    return true;
}

inline QByteArray cycleRequest(const QStringList &choices)
{
    if (choices.isEmpty())
        return "cycle:12"; // Noise cancellation and transparency.
    if (choices.size() < 2 || choices.size() > 4)
        return {};
    QByteArray command("cycle:");
    for (const auto &choice : choices) {
        const int mode = noiseMode("noise:" + choice.toUtf8());
        if (mode < 0)
            return {};
        command.append(char('0' + mode));
    }
    return isCycle(command) ? command : QByteArray();
}

inline bool validCommand(const QByteArray &command)
{
    return command == "reopen" || command == "connect" || command == "disconnect"
        || noiseMode(command) >= 0 || isCycle(command);
}

inline int nextNoiseMode(const QByteArray &command, int current, bool supportsAdaptive, bool allowOff)
{
    if (!isCycle(command) || current < 0 || current > 3)
        return -1;
    QByteArray modes = command.mid(6);
    if (!supportsAdaptive)
        modes.replace("3", "");
    if (!allowOff)
        modes.replace("0", "");
    if (modes.size() < 2)
        return -1;
    const auto at = modes.indexOf(char('0' + current));
    // An out-of-list report starts the selected sequence at its first entry.
    return modes.at((at + 1) % modes.size()) - '0';
}

// Serialize only the bind step. Never unlink a live endpoint, a symlink or a regular file.
inline Startup start(QLocalServer &server, const QString &path)
{
    if (path.isEmpty())
        return Startup::Failed;
    QLockFile gate(path + ".lock");
    if (!gate.tryLock(1000))
        return Startup::Failed;

    struct stat info {};
    if (::lstat(QFile::encodeName(path).constData(), &info) == 0) {
        if (!S_ISSOCK(info.st_mode) || info.st_uid != ::geteuid())
            return Startup::Failed;
        QLocalSocket probe;
        probe.connectToServer(path);
        if (probe.waitForConnected(500))
            return Startup::AlreadyRunning;
        if (probe.error() != QLocalSocket::ConnectionRefusedError || !QLocalServer::removeServer(path))
            return Startup::Failed;
    } else if (errno != ENOENT) {
        return Startup::Failed;
    }

    server.setSocketOptions(QLocalServer::UserAccessOption);
    return server.listen(path) ? Startup::Primary : Startup::Failed;
}

inline Reply send(const QString &path, const QByteArray &command)
{
    if (path.isEmpty() || !validCommand(command))
        return Reply::Rejected;
    QLocalSocket socket;
    socket.setReadBufferSize(32);
    socket.connectToServer(path);
    if (!socket.waitForConnected(500))
        return Reply::NoResponse;
    const QByteArray message = command + '\n';
    if (socket.write(message) != message.size())
        return Reply::NoResponse;
    QDeadlineTimer deadline(3000);
    while (!socket.canReadLine()) {
        if (deadline.hasExpired() || !socket.waitForReadyRead(deadline.remainingTime()))
            return Reply::NoResponse;
    }
    return socket.readLine() == "ok\n" ? Reply::Accepted : Reply::Rejected;
}

// One bounded, newline-delimited request per connection. A complete queued Bluetooth write
// can be acknowledged here. Confirmation by the accessory arrives separately.
template<typename Handler>
void serve(QLocalServer &server, Handler handler)
{
    auto accept = [&server, handler] {
        while (auto *socket = server.nextPendingConnection()) {
            if (socket->state() == QLocalSocket::UnconnectedState) {
                socket->deleteLater();
                continue;
            }
            socket->setReadBufferSize(32);
            QObject::connect(socket, &QLocalSocket::disconnected, socket, &QObject::deleteLater);
            QTimer::singleShot(3000, socket, &QLocalSocket::abort);
            auto receive = [socket, handler] {
                if (socket->state() != QLocalSocket::ConnectedState)
                    return;
                if (!socket->canReadLine() && socket->bytesAvailable() < socket->readBufferSize())
                    return;
                const QByteArray line = socket->readLine(32);
                const QByteArray command = line.left(line.size() - 1);
                const bool accepted = line.endsWith('\n') && !socket->bytesAvailable()
                    && validCommand(command) && handler(command);
                socket->write(accepted ? "ok\n" : "no\n");
                socket->disconnectFromServer();
            };
            QObject::connect(socket, &QLocalSocket::readyRead, socket, receive);
            receive();
        }
    };
    QObject::connect(&server, &QLocalServer::newConnection, &server, accept);
    accept();
}

} // namespace LocalControl
