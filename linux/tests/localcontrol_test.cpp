#include "localcontrol.hpp"

#include <QProcess>
#include <QTemporaryDir>
#include <QtTest>
#include <algorithm>

#include <sys/socket.h>
#include <sys/un.h>

using namespace LocalControl;

class LocalControlTest : public QObject
{
    Q_OBJECT

    void runClient(const QString &runtime, const QString &command, int expected, const QStringList &extra = {})
    {
        QProcess client;
        auto env = QProcessEnvironment::systemEnvironment();
        env.insert("XDG_RUNTIME_DIR", runtime);
        client.setProcessEnvironment(env);
        client.start(QCoreApplication::applicationDirPath() + "/librepods-ctl", QStringList{command} + extra);
        QVERIFY(client.waitForStarted());
        QTRY_COMPARE(client.state(), QProcess::NotRunning);
        QCOMPARE(client.exitStatus(), QProcess::NormalExit);
        QCOMPARE(client.exitCode(), expected);
    }

private slots:
    void connectionShortcutsNeverAcceptAddressesOrExtraArguments()
    {
        QTemporaryDir tmp;
        QVERIFY(tmp.isValid());
        QLocalServer server;
        QCOMPARE(start(server, tmp.filePath("librepods.sock")), Startup::Primary);
        QList<QByteArray> requests;
        serve(server, [&](const QByteArray &command) {
            requests.append(command);
            return requests.size() % 2 == 1;
        });
        for (const auto &command : {"connect", "disconnect"}) {
            runClient(tmp.path(), command, 0);
            runClient(tmp.path(), command, 1);
            runClient(tmp.path(), command, 1, {"11:22:33:44:55:66"});
            runClient(tmp.path(), QString(command) + ":0", 1);
            QVERIFY(!validCommand(QByteArray(command) + " "));
            QVERIFY(!validCommand(QByteArray(command) + "\nreopen"));
        }
        QCOMPARE(requests, (QList<QByteArray>{"connect", "connect", "disconnect", "disconnect"}));
    }

    void showReopensTheWindowWithoutAnAccessory()
    {
        QTemporaryDir tmp;
        QVERIFY(tmp.isValid());
        runClient(tmp.path(), "show", 1);
        QLocalServer server;
        QCOMPARE(start(server, tmp.filePath("librepods.sock")), Startup::Primary);
        QList<QByteArray> requests;
        serve(server, [&](const QByteArray &command) {
            requests.append(command);
            return requests.size() == 1;
        });
        runClient(tmp.path(), "show", 0);
        runClient(tmp.path(), "show", 1);
        runClient(tmp.path(), "show:unknown", 1);
        QCOMPARE(requests, (QList<QByteArray>{"reopen", "reopen"}));
    }

    void duplicateStartupLeavesOriginalReachableAndHandlesFragmentedCommands()
    {
        QTemporaryDir tmp;
        const auto path = tmp.filePath("librepods.sock");
        QLocalServer server, other;
        QCOMPARE(start(server, path), Startup::Primary);
        QList<QByteArray> commands;
        serve(server, [&commands](const QByteArray &command) {
            commands.append(command);
            return true;
        });
        QCOMPARE(start(other, path), Startup::AlreadyRunning);
        QVERIFY(!other.isListening());
        QLocalSocket client;
        client.connectToServer(path);
        QVERIFY(client.waitForConnected(500));
        client.write("reo");
        client.flush();
        QCoreApplication::processEvents();
        QVERIFY(commands.isEmpty());
        client.write("pen\n");
        client.flush();
        QTRY_VERIFY(client.canReadLine());
        QCOMPARE(client.readLine(), "ok\n");
        QCOMPARE(commands, QList<QByteArray>{"reopen"});
        QVERIFY(server.isListening());
    }

    void unrelatedFilesAndSymlinksSurviveStartup()
    {
        QTemporaryDir tmp;
        QFile file(tmp.filePath("librepods.sock"));
        QVERIFY(file.open(QIODevice::WriteOnly));
        file.write("keep");
        file.close();
        QLocalServer server;
        QCOMPARE(start(server, file.fileName()), Startup::Failed);
        const auto link = tmp.filePath("link");
        QVERIFY(file.link(link));
        QCOMPARE(start(server, link), Startup::Failed);
        QVERIFY(QFileInfo(link).isSymLink());
        QVERIFY(file.open(QIODevice::ReadOnly));
        QCOMPARE(file.readAll(), "keep");
    }

    void canReclaimAStaleSocketAfterAbnormalExit()
    {
        QTemporaryDir tmp;
        const auto path = tmp.filePath("librepods.sock");
        sockaddr_un address {};
        address.sun_family = AF_UNIX;
        const QByteArray name = QFile::encodeName(path);
        QVERIFY(name.size() < qsizetype(sizeof address.sun_path));
        ::memcpy(address.sun_path, name.constData(), size_t(name.size()));
        const int fd = ::socket(AF_UNIX, SOCK_STREAM, 0);
        QVERIFY(fd >= 0);
        const int result = ::bind(fd, reinterpret_cast<const sockaddr *>(&address), sizeof address);
        ::close(fd);
        QCOMPARE(result, 0);
        QLocalServer server;
        QCOMPARE(start(server, path), Startup::Primary);
        server.close();
        QVERIFY(!QFileInfo::exists(path));
    }

    void invalidOrOversizedMessagesHaveNoSideEffects()
    {
        QTemporaryDir tmp;
        QLocalServer server;
        const auto path = tmp.filePath("librepods.sock");
        QCOMPARE(start(server, path), Startup::Primary);
        int invoked = 0;
        serve(server, [&invoked](const QByteArray &) { ++invoked; return true; });
        for (const auto &message : QList<QByteArray>{
                "unknown\n", "\n", "noise:off\nnoise:anc\n", QByteArray(32, 'x'),
                "cycle:\n", "cycle:2\n", "cycle:21a\n", "cycle:04\n", "cycle:22\n",
                "cycle:01230\n", "cycle:12\nreopen\n", QByteArray("cycle:1\x00" "2\n", 10)}) {
            QLocalSocket client;
            client.connectToServer(path);
            QVERIFY(client.waitForConnected(500));
            client.write(message);
            client.flush();
            QTRY_VERIFY(client.canReadLine());
            QCOMPARE(client.readLine(), "no\n");
        }
        QCOMPARE(invoked, 0);
    }

    void commandLineExitCodeFollowsTheCurrentConnection()
    {
        QTemporaryDir tmp;
        QVERIFY(tmp.isValid());
        runClient(tmp.path(), "noise:anc", 1);
        QLocalServer server;
        QCOMPARE(start(server, tmp.filePath("librepods.sock")), Startup::Primary);
        QList<int> requested;
        bool connected = false;
        serve(server, [&](const QByteArray &command) {
            requested.append(noiseMode(command));
            return connected;
        });
        runClient(tmp.path(), "noise:wrong", 1);
        QVERIFY(requested.isEmpty());
        runClient(tmp.path(), "noise:anc", 1);
        connected = true;
        for (const auto &mode : {"off", "anc", "transparency", "adaptive"})
            runClient(tmp.path(), QString("noise:") + mode, 0);
        QCOMPARE(requested, (QList<int>{1, 0, 1, 2, 3}));
    }

    void cycleShortcutUsesOneBoundedRequestAndValidatesTheWholeList()
    {
        QTemporaryDir tmp;
        QVERIFY(tmp.isValid());
        QLocalServer server;
        QCOMPARE(start(server, tmp.filePath("librepods.sock")), Startup::Primary);
        QList<QByteArray> requests;
        bool ready = false;
        serve(server, [&](const QByteArray &command) {
            requests.append(command);
            return ready;
        });
        runClient(tmp.path(), "noise:cycle", 1);
        ready = true;
        runClient(tmp.path(), "noise:cycle", 0);
        runClient(tmp.path(), "noise:cycle", 0, {"transparency", "adaptive", "off", "anc"});
        runClient(tmp.path(), "noise:cycle", 1, {"off"});
        runClient(tmp.path(), "noise:cycle", 1, {"anc", "anc"});
        runClient(tmp.path(), "noise:cycle", 1, {"anc", "unknown"});
        runClient(tmp.path(), "noise:cycle", 1, {"off", "anc", "transparency", "adaptive", "off"});
        runClient(tmp.path(), "show", 1, {"off"});
        runClient(tmp.path(), "noise:anc", 1, {"adaptive"});
        QCOMPARE(requests, (QList<QByteArray>{"cycle:12", "cycle:12", "cycle:2301"}));
    }

    void cycleHonorsEveryModeOrderAndSkipsDisabledOrUnavailableModes()
    {
        const QStringList names = {"off", "anc", "transparency", "adaptive"};
        QByteArray order = "0123";
        QSet<QByteArray> covered;
        do {
            for (int size = 2; size <= 4; ++size) {
                const QByteArray sequence = order.left(size);
                if (covered.contains(sequence))
                    continue;
                covered.insert(sequence);
                QStringList choices;
                for (char digit : sequence)
                    choices << names.at(digit - '0');
                const QByteArray request = cycleRequest(choices);
                QCOMPARE(request, "cycle:" + sequence);
                QCOMPARE(nextNoiseMode(request, -1, true, true), -1);
                QCOMPARE(nextNoiseMode(request, 4, true, true), -1);
                for (bool adaptive : {true, false}) {
                    for (bool off : {true, false}) {
                        QList<int> supported;
                        for (char digit : sequence)
                            if ((adaptive || digit != '3') && (off || digit != '0'))
                                supported << (digit - '0');
                        for (int current = 0; current < 4; ++current) {
                            int expected = -1;
                            if (supported.size() >= 2) {
                                expected = supported.front();
                                for (int i = 1; i < supported.size(); ++i)
                                    if (supported[i - 1] == current)
                                        expected = supported[i];
                            }
                            QCOMPARE(nextNoiseMode(request, current, adaptive, off), expected);
                        }
                    }
                }
            }
        } while (std::next_permutation(order.begin(), order.end()));
        QCOMPARE(covered.size(), 60);
    }
};

QTEST_GUILESS_MAIN(LocalControlTest)
#include "localcontrol_test.moc"
