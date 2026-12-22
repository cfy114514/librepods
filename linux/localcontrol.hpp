#pragma once

#include <QDeadlineTimer>
#include <QDir>
#include <QFile>
#include <QLocalServer>
#include <QLocalSocket>
#include <QLockFile>
#include <QStandardPaths>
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
    if (path.isEmpty() || (command != "reopen" && noiseMode(command) < 0))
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
                    && (command == "reopen" || noiseMode(command) >= 0) && handler(command);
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
