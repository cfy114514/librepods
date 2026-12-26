#include "media/mediacontroller.h"
#include "airpods_packets.h"
#include "eardetection.hpp"
#include "logger.h"
#include <QtTest>
#include <QDBusVirtualObject>
#include <QDBusConnection>
#include <QDBusMessage>
#include <QDBusVariant>

Q_LOGGING_CATEGORY(librepods, "librepods")

namespace {
const QString address = "AA:BB:CC:DD:EE:FF";
const QString output = "bluez_output.AA_BB_CC_DD_EE_FF.1";

QByteArray eventPacket(quint8 level)
{
    return AirPodsPackets::ConversationalAwareness::DATA_HEADER + char(level);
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
    QString status = "Playing";
    QStringList commands;
    QString introspect(const QString &) const override { return {}; }
    bool handleMessage(const QDBusMessage &message, const QDBusConnection &bus) override
    {
        if (message.member() == "Get" &&
            message.arguments().value(1).toString() == "PlaybackStatus")
            return bus.send(message.createReply(QVariant::fromValue(QDBusVariant(status))));
        if (message.member() != "Pause" && message.member() != "Play")
            return false;
        commands.append(message.member());
        status = message.member() == "Play" ? "Playing" : "Paused";
        return bus.send(message.createReply());
    }
};

class MediaControllerTest : public QObject
{
    Q_OBJECT
private slots:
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
        QCOMPARE(player.commands, QStringList{"Pause"});
        detection.overrideEarDetectionStatus(true, true);
        media.handleEarDetection(&detection);
        QCOMPARE(player.commands, QStringList({"Pause", "Play"}));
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
        QCOMPARE(player.commands, QStringList{"Pause"});
        player.status = "Playing"; // User continued with one earbud.
        report(false, true);
        report(true, false);
        QCOMPARE(player.commands.size(), 1);
        report(false, false);
        QCOMPARE(player.commands.size(), 2);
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
        for (int start : {1, 2}) {
            for (int end : {3, 8, 9})
                QTest::addRow("%d-to-%d", start, end) << start << end;
        }
    }

    void speechIsOneSession()
    {
        QFETCH(int, start);
        QFETCH(int, end);
        Audio audio;
        MediaController media(audio);
        media.setConnectedDeviceMacAddress(address);
        const auto initial = audio.volume;
        for (int i : {start, 1, 2, 2, 0x7f})
            media.handleConversationalAwareness(eventPacket(i));
        QCOMPARE(audio.volumeWrites, QStringList{output});
        QCOMPARE(audio.volume.channels, initial.channels);
        for (int i = 0; i < initial.channels; ++i)
            QCOMPARE(audio.volume.values[i], initial.values[i] / 5);
        media.handleConversationalAwareness(eventPacket(end));
        media.handleConversationalAwareness(eventPacket(8));
        QCOMPARE(audio.volumeWrites.size(), 2);
        QVERIFY(pa_cvolume_equal(&audio.volume, &initial));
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
