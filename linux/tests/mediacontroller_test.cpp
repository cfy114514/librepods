#include "media/mediacontroller.h"
#include "airpods_packets.h"
#include "eardetection.hpp"
#include "logger.h"
#include <QtTest>
#include <QDBusVirtualObject>
#include <QDBusConnection>
#include <QDBusMessage>
#include <QDBusPendingCallWatcher>
#include <QScopeGuard>
#include <QDBusVariant>

Q_LOGGING_CATEGORY(librepods, "librepods")

namespace {
const QString address = "AA:BB:CC:DD:EE:FF";
const QString output = "bluez_output.AA_BB_CC_DD_EE_FF.1";

QByteArray eventPacket(quint8 level, quint8 flags = 0x01)
{
    return QByteArray::fromHex("040004004B000200") + char(flags) + char(level);
}

class Audio final : public PulseAudioController
{
public:
    QString defaultSink = output;
    pa_cvolume volume{2, {40003, 59117}};
    bool readable = true;
    bool writable = true;
    bool quantize = false;
    QStringList volumeWrites;
    QStringList switches;
    int cardReads = 0;
    int sinkReads = 0;
    Card card{"bluez_card.AA_BB_CC_DD_EE_FF", "off", {"a2dp-sink-sbc_xq", "a2dp-sink"}};

    QString getDefaultSink() override { ++sinkReads; return defaultSink; }
    std::optional<pa_cvolume> getSinkVolume(const QString &sink) override
    {
        if (!readable || sink != output) return std::nullopt;
        return volume;
    }
    bool setSinkVolume(const QString &sink, const pa_cvolume &v) override
    {
        if (!writable) return false;
        volumeWrites.append(sink);
        volume = v;
        if (quantize) {
            for (int i = 0; i < volume.channels; ++i)
                volume.values[i] -= volume.values[i] % 512;
        }
        return true;
    }
    Card getCardForDevice(const QString &mac) override
    {
        ++cardReads;
        return mac == "AA_BB_CC_DD_EE_FF" ? card : Card{};
    }
    bool setCardProfile(const QString &name, const QString &profile) override
    {
        if (!writable || name != card.name) return false;
        switches.append(profile);
        card.activeProfile = profile;
        return true;
    }
};
}

class BrowserPlayer final : public QDBusVirtualObject
{
public:
    explicit BrowserPlayer(const QDBusConnection &connection = QDBusConnection::sessionBus())
        : bus(connection) {}
    QString status = "Playing";
    QStringList commands;
    bool ignorePause = false;
    QString holdMethod;
    std::optional<QDBusMessage> heldReply;
    int reads = 0;
    bool publish(const QString &name = "org.mpris.MediaPlayer2.Stream")
    {
        if (!qEnvironmentVariableIsSet("LIBREPODS_PRIVATE_TEST_BUS") ||
            !bus.registerVirtualObject("/org/mpris/MediaPlayer2", this))
            return false;
        if (!bus.registerService(name)) {
            bus.unregisterObject("/org/mpris/MediaPlayer2");
            return false;
        }
        service = name;
        return true;
    }
    ~BrowserPlayer() override
    {
        if (service.isEmpty()) return;
        bus.unregisterObject("/org/mpris/MediaPlayer2");
        bus.unregisterService(service);
    }
    bool announce(const QString &value)
    {
        status = value;
        auto message = QDBusMessage::createSignal("/org/mpris/MediaPlayer2",
            "org.freedesktop.DBus.Properties", "PropertiesChanged");
        message << QString("org.mpris.MediaPlayer2.Player")
                << QVariantMap{{"PlaybackStatus", status}} << QStringList{};
        return bus.send(message);
    }
    bool invalidateStatus()
    {
        auto message = QDBusMessage::createSignal("/org/mpris/MediaPlayer2",
            "org.freedesktop.DBus.Properties", "PropertiesChanged");
        message << QString("org.mpris.MediaPlayer2.Player")
                << QVariantMap{} << QStringList{"PlaybackStatus"};
        return bus.send(message);
    }
    QString introspect(const QString &) const override { return {}; }
    bool handleMessage(const QDBusMessage &message, const QDBusConnection &connection) override
    {
        auto send = [&](const QDBusMessage &reply) {
            if (message.member() != holdMethod)
                return connection.send(reply);
            message.setDelayedReply(true);
            heldReply = reply;
            return true;
        };
        if (message.member() == "Get" &&
            message.arguments().value(1).toString() == "PlaybackStatus") {
            ++reads;
            return send(message.createReply(QVariant::fromValue(QDBusVariant(status))));
        }
        if (message.member() != "Pause" && message.member() != "Play")
            return false;
        commands.append(message.member());
        if (message.member() != "Pause" || !ignorePause)
            status = message.member() == "Play" ? "Playing" : "Paused";
        return send(message.createReply());
    }

private:
    QDBusConnection bus;
    QString service;
};

class MediaControllerTest : public QObject
{
    Q_OBJECT
    static bool settled(const MediaController &media)
    {
        return media.findChildren<QDBusPendingCallWatcher *>().isEmpty();
    }
private slots:
    void invalidationBurstCannotReplaceANewerStatus()
    {
        if (!qEnvironmentVariableIsSet("LIBREPODS_PRIVATE_TEST_BUS"))
            QSKIP("Requires an isolated D-Bus session");
        const QString id = "librepods-test-stale";
        auto other = QDBusConnection::connectToBus(QDBusConnection::SessionBus, id);
        auto close = qScopeGuard([&] { QDBusConnection::disconnectFromBus(id); });
        BrowserPlayer player(other);
        QVERIFY(player.publish());
        Audio audio;
        MediaController media(audio);
        QSignalSpy changes(&media, &MediaController::mediaStateChanged);
        media.followMediaChanges();
        QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
        player.holdMethod = "Get";
        QVERIFY(player.invalidateStatus());
        QTRY_VERIFY_WITH_TIMEOUT(player.heldReply.has_value(), 1500);
        for (int i = 0; i < 100; ++i)
            QVERIFY(player.invalidateStatus());
        QVERIFY(player.announce("Paused"));
        QTRY_COMPARE_WITH_TIMEOUT(changes.size(), 1, 1500);
        QCOMPARE(changes.first().at(0).value<MediaController::MediaState>(), MediaController::Paused);
        player.holdMethod.clear();
        QVERIFY(other.send(*player.heldReply));
        QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
        QCOMPARE(changes.size(), 1);
        QCOMPARE(player.reads, 2); // Initial state and one refresh.
        player.status = "Playing";
        QVERIFY(player.invalidateStatus());
        QTRY_COMPARE_WITH_TIMEOUT(changes.size(), 2, 1500);
        QCOMPARE(changes.last().at(0).value<MediaController::MediaState>(), MediaController::Playing);
    }

    void bothRemovedPreferenceNeedsTheLastBudAndOnlyTheFirstReinsertion()
    {
        if (!qEnvironmentVariableIsSet("LIBREPODS_PRIVATE_TEST_BUS"))
            QSKIP("Requires an isolated D-Bus session");
        BrowserPlayer player;
        QVERIFY(player.publish());
        Audio audio;
        MediaController media(audio);
        media.setEarDetectionBehavior(MediaController::PauseWhenBothRemoved);
        media.setConnectedDeviceMacAddress(address);
        media.followMediaChanges();
        EarDetection detection;
        auto report = [&](bool left, bool right) {
            detection.overrideEarDetectionStatus(left, right);
            media.handleEarDetection(&detection);
            QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
        };
        report(true, true);
        report(true, false);
        QVERIFY(player.commands.isEmpty());
        report(false, false);
        QCOMPARE(player.commands, QStringList{"Pause"});
        report(false, true);
        report(true, true);
        QCOMPARE(player.commands, QStringList({"Pause", "Play"}));
        report(false, false);
        media.setEarDetectionBehavior(MediaController::PauseWhenOneRemoved);
        report(true, true);
        QCOMPARE(player.commands, QStringList({"Pause", "Play", "Pause"}));
    }

    void stalledPlayerDoesNotBlockOtherPlayersOrPauseAfterReinsertion()
    {
        if (!qEnvironmentVariableIsSet("LIBREPODS_PRIVATE_TEST_BUS"))
            QSKIP("Requires an isolated D-Bus session");
        const QString id = "librepods-test-delayed";
        auto other = QDBusConnection::connectToBus(QDBusConnection::SessionBus, id);
        auto close = qScopeGuard([&] { QDBusConnection::disconnectFromBus(id); });
        BrowserPlayer fast;
        BrowserPlayer slow(other);
        QVERIFY(fast.publish());
        QVERIFY(slow.publish("org.mpris.MediaPlayer2.Slow"));
        Audio audio;
        MediaController media(audio);
        media.followMediaChanges();
        media.setConnectedDeviceMacAddress(address);
        QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
        QCOMPARE(slow.reads, 1);
        slow.holdMethod = "Get";
        EarDetection detection;
        detection.overrideEarDetectionStatus(true, true);
        media.handleEarDetection(&detection);
        detection.overrideEarDetectionStatus(false, true);
        media.handleEarDetection(&detection);
        QTRY_VERIFY_WITH_TIMEOUT(slow.heldReply && !fast.commands.isEmpty(), 1500);
        QVERIFY(!settled(media)); // Fast player has paused before the slow reply or timeout.
        detection.overrideEarDetectionStatus(true, true);
        media.handleEarDetection(&detection);
        QVERIFY(other.send(*slow.heldReply));
        QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
        QCOMPARE(fast.commands, QStringList({"Pause", "Play"}));
        QVERIFY(slow.commands.isEmpty());
    }

    void resumeWaitsForPauseConfirmationAndDoesNotFollowAReusedName()
    {
        if (!qEnvironmentVariableIsSet("LIBREPODS_PRIVATE_TEST_BUS"))
            QSKIP("Requires an isolated D-Bus session");
        const QString id = "librepods-test-owner";
        auto other = QDBusConnection::connectToBus(QDBusConnection::SessionBus, id);
        auto close = qScopeGuard([&] { QDBusConnection::disconnectFromBus(id); });
        Audio audio;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        EarDetection detection;
        auto report = [&](bool inEar) {
            detection.overrideEarDetectionStatus(inEar, inEar);
            media.handleEarDetection(&detection);
        };
        {
            BrowserPlayer old(other);
            QVERIFY(old.publish());
            media.followMediaChanges();
            QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
            old.holdMethod = "Pause";
            report(true);
            report(false);
            QTRY_VERIFY_WITH_TIMEOUT(old.heldReply.has_value(), 1500);
            report(true);
            QCOMPARE(old.commands, QStringList{"Pause"});
            old.holdMethod.clear();
            QVERIFY(other.send(*old.heldReply));
            QTRY_COMPARE_WITH_TIMEOUT(old.commands.size(), 2, 1500);
            QCOMPARE(old.commands.last(), QString("Play"));
            report(false);
            QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
            QCOMPARE(old.commands.last(), QString("Pause"));
        }
        BrowserPlayer replacement;
        replacement.status = "Paused";
        QVERIFY(replacement.publish());
        QTRY_COMPARE_WITH_TIMEOUT(replacement.reads, 1, 1500);
        report(true);
        QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
        QVERIFY(replacement.commands.isEmpty());
    }

    void latePlayerAndAliasesFollowOneOwner()
    {
        if (!qEnvironmentVariableIsSet("LIBREPODS_PRIVATE_TEST_BUS"))
            QSKIP("Requires an isolated D-Bus session");
        Audio audio;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        media.followMediaChanges();
        BrowserPlayer player;
        QVERIFY(player.publish());
        QTRY_COMPARE_WITH_TIMEOUT(player.reads, 1, 1500);
        // The fake has received Get. Wait for the watcher to consume the
        // initial Playing baseline before asking for two transitions.
        QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
        auto bus = QDBusConnection::sessionBus();
        const QString alias = "org.mpris.MediaPlayer2.StreamAlias";
        QVERIFY(bus.registerService(alias));
        QSignalSpy changes(&media, &MediaController::mediaStateChanged);
        QVERIFY(player.announce("Paused"));
        QVERIFY(player.announce("Playing"));
        QTRY_COMPARE_WITH_TIMEOUT(changes.count(), 2, 1500);
        QCOMPARE(player.reads, 1);
        EarDetection detection;
        detection.overrideEarDetectionStatus(true, true);
        media.handleEarDetection(&detection);
        detection.overrideEarDetectionStatus(true, false);
        media.handleEarDetection(&detection);
        QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
        QCOMPARE(player.commands, QStringList{"Pause"});
        QVERIFY(bus.unregisterService(alias));
        detection.overrideEarDetectionStatus(true, true);
        media.handleEarDetection(&detection);
        QTRY_COMPARE_WITH_TIMEOUT(player.commands.size(), 2, 1500);
        QCOMPARE(player.commands.last(), QString("Play"));
    }

    void liveReportsBeforeTheInitialReplySetTheBaselineOnce()
    {
        if (!qEnvironmentVariableIsSet("LIBREPODS_PRIVATE_TEST_BUS"))
            QSKIP("Requires an isolated D-Bus session");
        const QString id = "librepods-test-first-status";
        auto other = QDBusConnection::connectToBus(QDBusConnection::SessionBus, id);
        auto close = qScopeGuard([&] { QDBusConnection::disconnectFromBus(id); });
        Audio audio;
        MediaController media(audio);
        media.followMediaChanges();
        QSignalSpy changes(&media, &MediaController::mediaStateChanged);
        BrowserPlayer player(other);
        player.status = "Stopped";
        player.holdMethod = "Get";
        QVERIFY(player.publish());
        QTRY_VERIFY_WITH_TIMEOUT(player.heldReply.has_value(), 1500);
        QVERIFY(player.announce("Paused"));
        QVERIFY(player.announce("Playing"));
        QTRY_COMPARE_WITH_TIMEOUT(changes.size(), 1, 1500);
        QCOMPARE(changes.first().at(0).value<MediaController::MediaState>(), MediaController::Playing);
        QVERIFY(other.send(*player.heldReply));
        QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
        QCOMPARE(changes.size(), 1);
        QCOMPARE(player.reads, 1);
        QVERIFY(player.announce("Playing"));
        QVERIFY(player.announce("Paused"));
        QTRY_COMPARE_WITH_TIMEOUT(changes.size(), 2, 1500);
        QCOMPARE(changes.last().at(0).value<MediaController::MediaState>(), MediaController::Paused);
    }

    void routeChangeOrDisconnectWhileCheckingNeverControlsTheOldPlayer()
    {
        if (!qEnvironmentVariableIsSet("LIBREPODS_PRIVATE_TEST_BUS"))
            QSKIP("Requires an isolated D-Bus session");
        BrowserPlayer player;
        QVERIFY(player.publish());
        Audio audio;
        MediaController media(audio);
        media.followMediaChanges();
        QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
        EarDetection detection;
        auto report = [&](bool left, bool right) {
            detection.overrideEarDetectionStatus(left, right);
            media.handleEarDetection(&detection);
        };
        for (int mode = 0; mode < 3; ++mode) {
            media.setConnectedDeviceMacAddress({});
            media.setConnectedDeviceMacAddress(address);
            audio.defaultSink = output;
            report(true, true);
            report(false, false);
            if (mode == 0)
                audio.defaultSink.clear();
            else if (mode == 1)
                media.setConnectedDeviceMacAddress({});
            else
                report(true, true);
            QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
            QVERIFY(player.commands.isEmpty());
        }
    }

    void duplicatePlayingDoesNotRequestAnotherConnection()
    {
        if (!qEnvironmentVariableIsSet("LIBREPODS_PRIVATE_TEST_BUS"))
            QSKIP("Requires an isolated D-Bus session");
        BrowserPlayer player;
        QVERIFY(player.publish());
        Audio audio;
        MediaController media(audio);
        QSignalSpy changes(&media, &MediaController::mediaStateChanged);
        media.followMediaChanges();
        media.followMediaChanges(); // Installing the listener twice must be harmless.
        QVERIFY(player.announce("Playing"));
        QVERIFY(player.announce("Playing"));
        QVERIFY(player.announce("Paused"));
        QVERIFY(player.announce("Playing"));
        QVERIFY(player.announce("Playing"));
        QVERIFY(player.announce("Stopped"));
        QTRY_VERIFY(!changes.isEmpty() &&
                    changes.last().at(0).value<MediaController::MediaState>() == MediaController::Stopped);
        QCOMPARE(changes.size(), 3);
        QCOMPARE(changes.at(0).at(0).value<MediaController::MediaState>(), MediaController::Paused);
        QCOMPARE(changes.at(1).at(0).value<MediaController::MediaState>(), MediaController::Playing);
    }

    void manualPlayThenPauseCancelsEarResume()
    {
        if (!qEnvironmentVariableIsSet("LIBREPODS_PRIVATE_TEST_BUS"))
            QSKIP("Requires an isolated D-Bus session");
        BrowserPlayer player;
        QVERIFY(player.publish());
        Audio audio;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        media.followMediaChanges();
        QSignalSpy changes(&media, &MediaController::mediaStateChanged);
        EarDetection detection;
        detection.overrideEarDetectionStatus(true, true);
        media.handleEarDetection(&detection);
        detection.overrideEarDetectionStatus(true, false);
        media.handleEarDetection(&detection);
        QTRY_COMPARE(player.commands, QStringList{"Pause"});
        QVERIFY(player.announce("Paused"));
        QVERIFY(player.announce("Playing"));
        QVERIFY(player.announce("Paused"));
        QTRY_VERIFY(changes.size() >= 2 &&
                    changes.last().at(0).value<MediaController::MediaState>() == MediaController::Paused);
        detection.overrideEarDetectionStatus(true, true);
        media.handleEarDetection(&detection);
        QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
        QCOMPARE(player.commands, QStringList{"Pause"});
    }

    void ignoredPauseDoesNotClaimTheUsersNextPause()
    {
        if (!qEnvironmentVariableIsSet("LIBREPODS_PRIVATE_TEST_BUS"))
            QSKIP("Requires an isolated D-Bus session");
        BrowserPlayer player;
        player.ignorePause = true;
        QVERIFY(player.publish());
        Audio audio;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        media.followMediaChanges();
        EarDetection detection;
        detection.overrideEarDetectionStatus(true, true);
        media.handleEarDetection(&detection);
        detection.overrideEarDetectionStatus(false, false);
        media.handleEarDetection(&detection);
        QTRY_COMPARE(player.commands, QStringList{"Pause"});
        QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
        QVERIFY(player.reads >= 3);
        player.status = "Paused";
        detection.overrideEarDetectionStatus(true, true);
        media.handleEarDetection(&detection);
        QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
        QCOMPARE(player.commands, QStringList{"Pause"});
    }

    void firstReadingAndRepeatedReportsDoNotRequestAProfile()
    {
        Audio audio;
        audio.defaultSink.clear(); // This test never addresses the session's media players.
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        EarDetection detection;
        detection.overrideEarDetectionStatus(true, true);
        for (int i = 0; i < 1000; ++i)
            media.handleEarDetection(&detection);
        QCOMPARE(audio.cardReads, 0);
        QCOMPARE(audio.sinkReads, 0);
        QVERIFY(audio.switches.isEmpty());

        detection.overrideEarDetectionStatus(false, false);
        media.handleEarDetection(&detection);
        media.activateA2dpProfile();
        QVERIFY(audio.switches.isEmpty());
        detection.overrideEarDetectionStatus(false, true);
        media.handleEarDetection(&detection);
        QCOMPARE(audio.switches, QStringList{"a2dp-sink"});
        detection.overrideEarDetectionStatus(true, false); // Primary and secondary swapped.
        media.handleEarDetection(&detection);
        QCOMPARE(audio.cardReads, 1);

        media.setConnectedDeviceMacAddress({});
        media.setConnectedDeviceMacAddress(address);
        detection.overrideEarDetectionStatus(true, true);
        media.handleEarDetection(&detection);
        QCOMPARE(audio.cardReads, 1);
    }

    void pausesAnUnintrospectableBrowserAndResumesOnlyOurPause()
    {
        if (!qEnvironmentVariableIsSet("LIBREPODS_PRIVATE_TEST_BUS"))
            QSKIP("Requires an isolated D-Bus session");
        auto bus = QDBusConnection::sessionBus();
        BrowserPlayer player;
        const QString service = "org.mpris.MediaPlayer2.Browser";
        const QString path = "/org/mpris/MediaPlayer2";
        QVERIFY(bus.registerService(service));
        QVERIFY(bus.registerVirtualObject(path, &player));
        Audio audio;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        EarDetection detection;
        detection.overrideEarDetectionStatus(true, true);
        media.handleEarDetection(&detection);
        detection.overrideEarDetectionStatus(true, false);
        media.handleEarDetection(&detection);
        media.handleEarDetection(&detection);
        QTRY_COMPARE(player.commands, QStringList{"Pause"});
        detection.overrideEarDetectionStatus(true, true);
        media.handleEarDetection(&detection);
        QTRY_COMPARE(player.commands, QStringList({"Pause", "Play"}));
        player.status = "Paused";
        detection.overrideEarDetectionStatus(false, false);
        media.handleEarDetection(&detection);
        detection.overrideEarDetectionStatus(true, true);
        media.handleEarDetection(&detection);
        QCOMPARE(player.commands.size(), 2);
        bus.unregisterObject(path);
        QVERIFY(bus.unregisterService(service));
    }

    void oneBudAtConnectAndRepeatedReportsLeaveManualPlaybackAlone()
    {
        if (!qEnvironmentVariableIsSet("LIBREPODS_PRIVATE_TEST_BUS"))
            QSKIP("Requires an isolated D-Bus session");
        auto bus = QDBusConnection::sessionBus();
        BrowserPlayer player;
        const QString service = "org.mpris.MediaPlayer2.Manual";
        const QString path = "/org/mpris/MediaPlayer2";
        QVERIFY(bus.registerService(service));
        QVERIFY(bus.registerVirtualObject(path, &player));
        Audio audio;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        EarDetection detection;
        auto report = [&](bool left, bool right) {
            detection.overrideEarDetectionStatus(left, right);
            media.handleEarDetection(&detection);
        };
        report(true, false);
        report(true, false);
        report(true, true);
        QCOMPARE(player.commands.size(), 0);
        report(false, true);
        QTRY_COMPARE(player.commands, QStringList{"Pause"});
        QTRY_VERIFY_WITH_TIMEOUT(settled(media), 1500);
        player.status = "Playing"; // User continued with one earbud.
        report(false, true);
        report(true, false);
        QCOMPARE(player.commands.size(), 1);
        report(false, false);
        QTRY_COMPARE(player.commands.size(), 2);
        media.setEarDetectionBehavior(MediaController::Disabled);
        media.setEarDetectionBehavior(MediaController::PauseWhenOneRemoved);
        report(true, true);
        QCOMPARE(player.commands.size(), 2);
        bus.unregisterObject(path);
        QVERIFY(bus.unregisterService(service));
    }

    void speechIsOneSession_data()
    {
        QTest::addColumn<int>("start");
        QTest::addColumn<int>("end");
        QTest::addColumn<int>("openingFlag");
        QTest::addColumn<int>("closingFlag");
        for (int start : {1, 2})
            for (int end : {0, 3, 6, 7, 8, 9})
                for (int first : {1, 129})
                    for (int last : {1, 129})
                        QTest::addRow("%02x:%d-to-%02x:%d", first, start, last, end)
                            << start << end << first << last;
    }

    void speechIsOneSession()
    {
        QFETCH(int, start);
        QFETCH(int, end);
        QFETCH(int, openingFlag);
        QFETCH(int, closingFlag);
        Audio audio;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        const auto initial = audio.volume;
        media.handleConversationalAwareness(eventPacket(start, openingFlag));
        QCOMPARE(audio.volumeWrites, QStringList{output});
        for (int i : {1, 2, 2, 4, 5, 0x7f})
            media.handleConversationalAwareness(eventPacket(i, openingFlag));
        QCOMPARE(audio.volumeWrites, QStringList{output});
        QCOMPARE(audio.volume.channels, initial.channels);
        for (int i = 0; i < initial.channels; ++i)
            QCOMPARE(audio.volume.values[i], initial.values[i] / 5);
        media.handleConversationalAwareness(eventPacket(end, closingFlag));
        QCOMPARE(audio.volumeWrites.size(), 2);
        QVERIFY(pa_cvolume_equal(&audio.volume, &initial));
        media.handleConversationalAwareness(eventPacket(8));
        QCOMPARE(audio.volumeWrites.size(), 2);
    }

    void ignoresOtherConversationSubtypes()
    {
        Audio audio;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        for (int flag = 0; flag <= 255; ++flag) {
            if (flag == 1 || flag == 0x81) continue;
            media.handleConversationalAwareness(eventPacket(1, flag));
        }
        QVERIFY(audio.volumeWrites.isEmpty());
        media.handleConversationalAwareness(eventPacket(1));
        for (int flag = 0; flag <= 255; ++flag) {
            if (flag == 1 || flag == 0x81) continue;
            media.handleConversationalAwareness(eventPacket(3, flag));
        }
        QCOMPARE(audio.volumeWrites.size(), 1);
    }

    void ignoresWrongDeviceAndMalformedPackets()
    {
        Audio audio;
        MediaController media(audio);
        QVERIFY(!media.isActiveOutputDeviceAirPods());
        media.handleConversationalAwareness(eventPacket(1));
        media.setConnectedDeviceMacAddress(address);
        media.handleConversationalAwareness(eventPacket(1).chopped(1));
        media.handleConversationalAwareness(eventPacket(1) + "x");
        media.handleConversationalAwareness(QByteArray(10, '\x01'));
        audio.defaultSink = "alsa_output.pci";
        QVERIFY(!media.isActiveOutputDeviceAirPods());
        media.handleConversationalAwareness(eventPacket(1));
        audio.defaultSink = "bluez_sink.00_11_22_33_44_55.a2dp_sink";
        QVERIFY(!media.isActiveOutputDeviceAirPods());
        media.handleConversationalAwareness(eventPacket(2));
        QVERIFY(audio.volumeWrites.isEmpty());
    }

    void restoresOriginalSinkAcrossRouteChangeAndDisconnect()
    {
        Audio audio;
        const auto initial = audio.volume;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        media.handleConversationalAwareness(eventPacket(2));
        audio.defaultSink = "alsa_output.pci";
        media.handleConversationalAwareness(eventPacket(3));
        QCOMPARE(audio.volumeWrites, QStringList({output, output}));
        QVERIFY(pa_cvolume_equal(&audio.volume, &initial));
        audio.defaultSink = output;
        media.handleConversationalAwareness(eventPacket(1));
        media.setConnectedDeviceMacAddress({});
        media.handleConversationalAwareness(eventPacket(1));
        QCOMPARE(audio.volumeWrites.size(), 4);
        QVERIFY(pa_cvolume_equal(&audio.volume, &initial));
    }

    void failedReadsAndWritesNeverBecomeTheBaseline()
    {
        Audio audio;
        const auto initial = audio.volume;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        audio.readable = false;
        media.handleConversationalAwareness(eventPacket(1));
        audio.readable = true;
        audio.writable = false;
        media.handleConversationalAwareness(eventPacket(1));
        audio.writable = true;
        media.restoreConversationVolume();
        QVERIFY(audio.volumeWrites.isEmpty());
        media.handleConversationalAwareness(eventPacket(2));
        audio.writable = false;
        media.handleConversationalAwareness(eventPacket(3));
        audio.writable = true;
        media.handleConversationalAwareness(eventPacket(9));
        QCOMPARE(audio.volumeWrites.size(), 2);
        QVERIFY(pa_cvolume_equal(&audio.volume, &initial));
    }

    void preservesManualChangesAndRestoresOnShutdown()
    {
        Audio audio;
        {
            MediaController media(audio);
            media.setConnectedDeviceMacAddress(address);
            media.handleConversationalAwareness(eventPacket(1));
            pa_cvolume_set(&audio.volume, 1, 23456);
            media.handleConversationalAwareness(eventPacket(3));
            QCOMPARE(audio.volumeWrites.size(), 1);
            media.handleConversationalAwareness(eventPacket(2));
            QCOMPARE(audio.volume.values[0], 23456u / 5);
        }
        QCOMPARE(audio.volume.channels, 1);
        QCOMPARE(audio.volume.values[0], 23456u);
    }

    void restoresAfterHardwareVolumeRounding()
    {
        Audio audio;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        pa_cvolume_set(&audio.volume, 2, 372 * 128);
        const auto initial = audio.volume;
        audio.quantize = true;
        media.handleConversationalAwareness(eventPacket(2));
        QVERIFY(audio.volume.values[0] != initial.values[0] / 5);
        audio.quantize = false;
        media.restoreConversationVolume();
        QVERIFY(pa_cvolume_equal(&audio.volume, &initial));
    }

    void doesNotSwitchDuringACallOrAfterRemoval()
    {
        Audio audio;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        audio.defaultSink.clear();
        audio.card.activeProfile = "headset-head-unit";
        audio.card.captureActive = true;
        media.activateA2dpProfile();
        QVERIFY(audio.switches.isEmpty());
        audio.card.captureActive = false;
        media.activateA2dpProfile();
        QCOMPARE(audio.switches, QStringList{"a2dp-sink"});
        EarDetection detection;
        detection.overrideEarDetectionStatus(false, false);
        media.handleEarDetection(&detection);
        media.activateA2dpProfile(); // Delayed connect event while both pods are out.
        QCOMPARE(audio.switches, QStringList{"a2dp-sink"});
        detection.overrideEarDetectionStatus(true, true);
        media.handleEarDetection(&detection);
        QCOMPARE(audio.switches.last(), "a2dp-sink");
    }

    void changingTheControlTargetNeverRequestsAnAudioProfile()
    {
        Audio audio;
        MediaController media(audio);
        QSignalSpy requests(&media, &MediaController::a2dpTransportMissing);
        media.setConnectedDeviceMacAddress(address, false);
        media.activateA2dpProfile();
        EarDetection detection;
        detection.overrideEarDetectionStatus(false, false);
        media.handleEarDetection(&detection);
        detection.overrideEarDetectionStatus(true, true);
        media.handleEarDetection(&detection);
        QCOMPARE(audio.cardReads, 0);
        QVERIFY(audio.switches.isEmpty() && requests.isEmpty());
        media.setConnectedDeviceMacAddress(address);
        media.activateA2dpProfile();
        QCOMPARE(audio.switches, QStringList{"a2dp-sink"});
        // A retry already scheduled by a previous owner must be cancelled.
        media.setConnectedDeviceMacAddress("01:01:01:01:01:01");
        media.activateA2dpProfile();
        const auto reads = audio.cardReads;
        media.setConnectedDeviceMacAddress(address, false);
        QTest::qWait(1100);
        QCOMPARE(audio.cardReads, reads);
        QVERIFY(requests.isEmpty());
    }

    void preservesNegotiatedA2dp()
    {
        Audio audio;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        for (const auto &profile : {"a2dp-sink", "a2dp-sink-aac", "a2dp-sink-sbc_xq", "a2dp_sink"}) {
            audio.card.activeProfile = profile;
            media.activateA2dpProfile();
        }
        QVERIFY(audio.switches.isEmpty());
    }

    void preferenceAndFallbacks()
    {
        Audio audio;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        media.activateA2dpProfile();
        media.activateA2dpProfile();
        QCOMPARE(audio.switches, QStringList{"a2dp-sink"});
        media.setPreferredCodec("sbc_xq");
        media.activateA2dpProfile();
        media.activateA2dpProfile();
        QCOMPARE(audio.switches.last(), "a2dp-sink-sbc_xq");
        media.setPreferredCodec("aac"); // Unavailable, do not disrupt the stream.
        media.activateA2dpProfile();
        QCOMPARE(audio.switches.size(), 2);
        audio.card.availableProfiles.append("a2dp-sink-aac");
        media.activateA2dpProfile();
        QCOMPARE(audio.switches.last(), "a2dp-sink-aac");
        media.setPreferredCodec("auto");
        QCOMPARE(audio.switches.size(), 3);
        audio.card.activeProfile = "off";
        audio.card.availableProfiles = {"a2dp_sink"};
        media.activateA2dpProfile();
        QCOMPARE(audio.switches.last(), "a2dp_sink");
    }

    void lateCardAndProfileAppearWithoutAnotherEarEvent()
    {
        Audio audio;
        MediaController media(audio);
        QSignalSpy transport(&media, &MediaController::a2dpTransportMissing);
        media.setConnectedDeviceMacAddress(address);
        const auto card = audio.card;
        audio.card = {};
        media.activateA2dpProfile();
        media.activateA2dpProfile();
        QTRY_COMPARE_WITH_TIMEOUT(transport.size(), 1, 5000);
        audio.card = card;
        QTRY_COMPARE_WITH_TIMEOUT(audio.switches.size(), 1, 2500);
        QCOMPARE(audio.switches.last(), "a2dp-sink");
        QCOMPARE(transport.size(), 1);
    }

    void retryIsRetiredOnDeviceChange()
    {
        Audio audio;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        audio.card.availableProfiles.clear();
        media.activateA2dpProfile();
        media.setConnectedDeviceMacAddress({});
        audio.card.availableProfiles = {"a2dp-sink"};
        media.setConnectedDeviceMacAddress(address);
        QTest::qWait(1200);
        QVERIFY(audio.switches.isEmpty());
    }

    void unavailableCardAndFailedSwitchCanRecover()
    {
        Audio audio;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        audio.card.availableProfiles.clear();
        media.activateA2dpProfile();
        audio.card.availableProfiles.append("a2dp-sink-sbc");
        audio.writable = false;
        media.activateA2dpProfile();
        QVERIFY(audio.switches.isEmpty());
        audio.writable = true;
        media.activateA2dpProfile();
        QCOMPARE(audio.switches, QStringList{"a2dp-sink-sbc"});
    }
};

QTEST_GUILESS_MAIN(MediaControllerTest)
#include "mediacontroller_test.moc"
