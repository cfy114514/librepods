#include "ble/blemanager.h"
#include "ble/bleutils.h"
#include "deviceinfo.hpp"
#include <QtTest>

Q_LOGGING_CATEGORY(librepods, "librepods")

namespace {
QByteArray report(const QByteArray &hex)
{
    return AirPodsPackets::Parse::BATTERY_STATUS + QByteArray::fromHex(hex);
}

QByteArray payload(quint8 primary, quint8 secondary, quint8 chargingCase)
{
    QByteArray bytes(16, char(0xff));
    bytes[1] = char(primary);
    bytes[2] = char(secondary);
    bytes[3] = char(chargingCase);
    return bytes;
}

const QByteArray maxHeader = QByteArray::fromHex("0719012d20284a12080005");
const auto maxAdvert = maxHeader + QByteArray(16, char(0x55));
}

class AccessoryTest : public QObject
{
    Q_OBJECT
private slots:
    void pairedAddressMatchesTheBluetoothCoreSample()
    {
        // Bluetooth Core, sample data for ah. LibrePods stores the IRK in wire order.
        const auto irk = QByteArray::fromHex("9b7d390aa610103405adc857a33402ec");
        const QString rpa("70:81:94:0D:FB:AA");
        QVERIFY(BLEUtils::verifyRPA(rpa, irk));
        QVERIFY(BLEUtils::isValidIrkRpa(irk, rpa.toLower()));
        QVERIFY(!BLEUtils::verifyRPA("70:81:94:0D:FB:AB", irk));
        for (auto size : {0, 1, 15, 17, 32})
            QVERIFY(!BLEUtils::verifyRPA(rpa, QByteArray(size, 'x')));
        for (const auto &invalid : {"70:81:94:0D:FB:AA\n", "70:81:94:0D:FB:1AA", "70:81:94:D:FB:AA",
                                    "70:81:94:0D:FB:+AA", "70-81-94-0D-FB-AA", "70:81:94:0D:FB"})
            QVERIFY2(!BLEUtils::verifyRPA(invalid, irk), invalid);
    }

    void broadcastUsesOnlyTheFinalBlockAndNeverStripsItsBytes()
    {
        // NIST SP 800-38A F.1.1, first block (CBC with an all-zero IV).
        const auto key = QByteArray::fromHex("2b7e151628aed2a6abf7158809cf4f3c");
        const auto block = QByteArray::fromHex("3ad77bb40d7a3660a89ecaf32466ef97");
        const auto expected = QByteArray::fromHex("6bc1bee22e409f96e93d7e117393172a");
        for (int prefix : {0, 1, 11, 16, 32, 256})
            QCOMPARE(BLEUtils::decryptLastBytes(QByteArray(prefix, 'x') + block, key), expected);
        for (int length = 0; length < 16; ++length)
            QVERIFY(BLEUtils::decryptLastBytes(block.left(length), key).isEmpty());
        for (int length : {0, 1, 15, 17, 32})
            QVERIFY(BLEUtils::decryptLastBytes(block, QByteArray(length, 'x')).isEmpty());
        QCOMPARE(BLEUtils::decryptLastBytes(QByteArray::fromHex("66e94bd4ef8a2c3b884cfa59ca342b2e"),
                                             QByteArray(16, 0)), QByteArray(16, 0));
    }

    void controlConstantsUseTheWireCommandId()
    {
        using namespace AirPodsPackets;
        QCOMPARE(ConversationalAwareness::HEADER, QByteArray::fromHex("04000400090028"));
        QCOMPARE(ConversationalAwareness::ENABLED, QByteArray::fromHex("0400040009002801000000"));
        QCOMPARE(ConversationalAwareness::DISABLED, QByteArray::fromHex("0400040009002802000000"));
        QCOMPARE(AllowOffOption::HEADER, QByteArray::fromHex("04000400090034"));
        QCOMPARE(OneBudANCMode::ENABLED, QByteArray::fromHex("0400040009001b01000000"));
        QCOMPARE(NoiseControl::HEADER, QByteArray::fromHex("0400040009000d"));
    }

    void controlsNeverInterpretADifferentReportOrPartialTail()
    {
        using namespace AirPodsPackets;
        const auto off = QByteArray::fromHex("0400040009003402000000");
        const auto ca = QByteArray::fromHex("0400040009002801000000");
        QVERIFY(!ConversationalAwareness::parseState(off));
        QVERIFY(!AllowOffOption::parseState(ca));
        QVERIFY(!NoiseControl::parseMode(ca));
        for (int length : {8, 11}) {
            QVERIFY(ConversationalAwareness::parseState(ca.left(length)) == true);
            QVERIFY(AllowOffOption::parseState(off.left(length)) == false);
        }
        for (int length : {0, 1, 2, 3, 4, 5, 6, 7, 9, 10, 12}) {
            const auto bytes = (ca + "x").left(length);
            QVERIFY(!ConversationalAwareness::parseState(bytes));
        }
    }

    void noiseControlsAcceptOnlyReportedValuesOnTheCorrectCommand()
    {
        using namespace AirPodsPackets;
        for (int value = 0; value <= 255; ++value) {
            const auto packet = ControlCommand::createCommand(0x0D, value);
            for (int length : {8, 11}) {
                const auto mode = NoiseControl::parseMode(packet.left(length));
                QCOMPARE(mode.has_value(), value >= 1 && value <= 4);
                if (mode)
                    QCOMPARE(int(*mode), value - 1);
                QVERIFY(!AllowOffOption::parseState(packet.left(length)));
                const auto enabled = AllowOffOption::parseState(ControlCommand::createCommand(0x34, value).left(length));
                QCOMPARE(enabled.has_value(), value == 1 || value == 2);
                if (enabled)
                    QCOMPARE(*enabled, value == 1);
            }
        }
    }

    void offRestrictionsArePerConnectionAndDoNotChangeTheReportedMode()
    {
        DeviceInfo device;
        const QString address("02:00:00:00:00:01");
        device.prepareConnection(address);
        QSignalSpy changes(&device, &DeviceInfo::offAllowedChanged);
        QVERIFY(device.canSelectNoiseMode(NoiseControlMode::Off));
        QVERIFY(!device.canSelectNoiseMode(NoiseControlMode(255)));
        device.receiveNoiseControlMode(NoiseControlMode::Off);
        device.setOffAllowed(false);
        device.setOffAllowed(false);
        QCOMPARE(changes.count(), 1);
        QVERIFY(device.reportedNoiseMode() == NoiseControlMode::Off);
        QVERIFY(!device.canSelectNoiseMode(NoiseControlMode::Off));
        QVERIFY(device.canSelectNoiseMode(NoiseControlMode::NoiseCancellation));
        QVERIFY(device.canSelectNoiseMode(NoiseControlMode::Transparency));
        device.setModel(AirPodsModel::AirPodsPro);
        QVERIFY(!device.canSelectNoiseMode(NoiseControlMode::Adaptive));
        device.prepareConnection(address);
        QCOMPARE(changes.count(), 2);
        QVERIFY(device.offAllowed());
        QVERIFY(!device.reportedNoiseMode());
        // The restriction may arrive before the first mode report.
        device.setOffAllowed(false);
        device.clearReports();
        QVERIFY(device.offAllowed());
        device.setOffAllowed(false);
        device.prepareConnection("02:00:00:00:00:02");
        QVERIFY(device.offAllowed());
        device.setModel(AirPodsModel::AirPods3);
        for (int mode = 0; mode < 4; ++mode)
            QVERIFY(!device.canSelectNoiseMode(NoiseControlMode(mode)));
    }

    void onlyCurrentReportsSelectANoiseControl()
    {
        DeviceInfo device;
        const auto address = QStringLiteral("02:00:00:00:00:01");
        device.prepareConnection(address);
        QSignalSpy reports(&device, &DeviceInfo::reportedNoiseModeChanged);
        QCOMPARE(device.reportedNoiseModeIndex(), -1);
        device.setNoiseControlMode(NoiseControlMode::Adaptive);
        QVERIFY(!device.adaptiveModeActive());
        QCOMPARE(device.reportedNoiseModeIndex(), -1);
        QCOMPARE(reports.count(), 0);

        device.receiveNoiseControlMode(NoiseControlMode::Adaptive);
        device.receiveNoiseControlMode(NoiseControlMode::Adaptive);
        QCOMPARE(device.reportedNoiseModeIndex(), int(NoiseControlMode::Adaptive));
        QVERIFY(device.adaptiveModeActive());
        QCOMPARE(reports.count(), 1);
        device.prepareConnection(address);
        QVERIFY(!device.adaptiveModeActive());
        QCOMPARE(device.reportedNoiseModeIndex(), -1);
        QCOMPARE(reports.count(), 2);

        device.receiveNoiseControlMode(NoiseControlMode::Off);
        QCOMPARE(device.reportedNoiseModeIndex(), 0);
        device.resetConnection();
        device.resetConnection();
        QCOMPARE(device.reportedNoiseModeIndex(), -1);
        QCOMPARE(reports.count(), 4);
    }

    void cycleUsesReportsFromTheCurrentConnectionOnly()
    {
        DeviceInfo device;
        const QString first = "02:00:00:00:00:01";
        const QString other = "02:00:00:00:00:02";
        device.prepareConnection(first);
        QVERIFY(!device.reportedNoiseMode());
        device.setNoiseControlModeInt(int(NoiseControlMode::NoiseCancellation));
        QVERIFY(!device.reportedNoiseMode());
        // A report that matches the UI still counts.
        device.receiveNoiseControlMode(NoiseControlMode::NoiseCancellation);
        QVERIFY(device.reportedNoiseMode() == NoiseControlMode::NoiseCancellation);
        device.setNoiseControlMode(NoiseControlMode::Off);
        QVERIFY(device.reportedNoiseMode() == NoiseControlMode::NoiseCancellation);
        device.prepareConnection(first);
        QVERIFY(!device.reportedNoiseMode());
        device.receiveNoiseControlMode(NoiseControlMode::Off);
        QVERIFY(device.reportedNoiseMode() == NoiseControlMode::Off);
        device.prepareConnection(other);
        QVERIFY(!device.reportedNoiseMode());
        device.receiveNoiseControlMode(NoiseControlMode::Adaptive);
        device.resetConnection();
        QVERIFY(!device.reportedNoiseMode());
    }

    void controlDisconnectClearsReportsButKeepsTheAudioLink()
    {
        DeviceInfo device;
        const auto address = QStringLiteral("02:00:00:00:00:01");
        device.prepareConnection(address);
        device.setDeviceName("Desk");
        device.setModel(AirPodsModel::AirPodsPro3);
        device.receiveNoiseControlMode(NoiseControlMode::Adaptive);
        device.setConversationalAwareness(true);
        device.setHearingAidEnabled(true);
        device.setOneBudANCMode(true);
        device.getEarDetection()->overrideEarDetectionStatus(true, false);
        QVERIFY(device.getBattery()->parsePacket(report("010401410101")));
        QVERIFY(device.getBattery()->isLeftPodCharging());
        QSignalSpy tray(&device, &DeviceInfo::trayBatteryChanged);

        device.clearReports();
        QCOMPARE(device.bluetoothAddress(), address);
        QCOMPARE(device.lastAddress(), address);
        QCOMPARE(device.deviceName(), "Desk");
        QCOMPARE(device.model(), AirPodsModel::AirPodsPro3);
        QVERIFY(!device.reportedNoiseMode());
        QVERIFY(!device.adaptiveModeActive());
        QVERIFY(!device.conversationalAwareness());
        QVERIFY(!device.hearingAidEnabled());
        QVERIFY(!device.oneBudANCMode());
        QVERIFY(!device.getEarDetection()->oneOrMorePodsInEar());
        QCOMPARE(device.getBattery()->accessoryLevel(), -1);
        QVERIFY(device.batteryStatus().isEmpty());
        QCOMPARE(tray.size(), 1);
        QCOMPARE(tray.first().at(1).toInt(), -1);
        QVERIFY(!tray.first().at(2).toBool());

        device.resetConnection();
        QVERIFY(device.bluetoothAddress().isEmpty());
        QCOMPARE(device.lastAddress(), address);
        QCOMPARE(tray.size(), 1);
    }

    void adaptiveLevelChecksEveryWireValueAndLength()
    {
        using namespace AirPodsPackets::AdaptiveNoise;
        QCOMPARE(HEADER, QByteArray::fromHex("0400040009002e"));
        QVERIFY(!parseLevel(AirPodsPackets::NoiseControl::OFF));
        QVERIFY(getPacket(-1).isEmpty());
        for (int level = 0; level <= 255; ++level) {
            const QByteArray packet = ControlCommand::createCommand(0x2E, level);
            QCOMPARE(getPacket(level), level <= 100 ? packet : QByteArray{});
            for (int n = 0; n <= 12; ++n) {
                const auto result = parseLevel((packet + 'x').left(n));
                QCOMPARE(result.has_value(), (n == 8 || n == 11) && level <= 100);
                if (result)
                    QCOMPARE(*result, level);
            }
        }
    }

    void adaptiveRequestsWaitForMatchingConfirmation()
    {
        DeviceInfo device;
        device.prepareConnection("02:00:00:00:00:01");
        QSignalSpy changes(&device, &DeviceInfo::adaptiveNoiseLevelChanged);
        QVERIFY(!device.canRequestAdaptiveLevel(50));
        device.receiveNoiseControlMode(NoiseControlMode::Adaptive);
        device.receiveAdaptiveLevel(-1);
        device.receiveAdaptiveLevel(101);
        QVERIFY(!device.hasAdaptiveLevel());
        QVERIFY(!device.canRequestAdaptiveLevel(-1));
        QVERIFY(!device.canRequestAdaptiveLevel(101));
        QVERIFY(device.canRequestAdaptiveLevel(50));
        device.adaptiveLevelQueued(50);
        QVERIFY(device.adaptiveLevelPending() && !device.hasAdaptiveLevel());
        QVERIFY(!device.canRequestAdaptiveLevel(50));
        device.adaptiveLevelQueued(50);
        QCOMPARE(changes.count(), 1);
        device.adaptiveLevelQueued(73);
        device.receiveAdaptiveLevel(50);
        QVERIFY(device.adaptiveLevelPending() && device.hasAdaptiveLevel());
        QCOMPARE(device.adaptiveNoiseLevel(), 73);
        device.receiveAdaptiveLevel(73);
        QVERIFY(!device.adaptiveLevelPending());
        QVERIFY(!device.canRequestAdaptiveLevel(73));
        device.receiveAdaptiveLevel(73);
        QCOMPARE(changes.count(), 4);
        device.adaptiveLevelQueued(24);
        QVERIFY(device.canRequestAdaptiveLevel(73));
        device.adaptiveLevelQueued(73);
        device.receiveAdaptiveLevel(73);
        QVERIFY(!device.adaptiveLevelPending());
        device.adaptiveLevelQueued(3);
        device.receiveNoiseControlMode(NoiseControlMode::Transparency);
        QVERIFY(!device.adaptiveLevelPending());
        QCOMPARE(device.adaptiveNoiseLevel(), 73);
        device.receiveNoiseControlMode(NoiseControlMode::Adaptive);
        device.adaptiveLevelQueued(54);
        device.prepareConnection(device.bluetoothAddress());
        QVERIFY(!device.hasAdaptiveLevel() && !device.adaptiveLevelPending());
        device.setModel(AirPodsModel::AirPodsPro);
        device.receiveNoiseControlMode(NoiseControlMode::Adaptive);
        QVERIFY(!device.canRequestAdaptiveLevel(50));
    }

    void unconfirmedLevelRevertsToLatestReportAndCanBeRetried()
    {
        DeviceInfo device;
        device.receiveAdaptiveLevel(13);
        device.receiveNoiseControlMode(NoiseControlMode::Adaptive);
        device.adaptiveLevelQueued(0);
        device.receiveAdaptiveLevel(100);
        QVERIFY(device.adaptiveLevelPending());
        QCOMPARE(device.adaptiveNoiseLevel(), 0);
        QTRY_VERIFY_WITH_TIMEOUT(!device.adaptiveLevelPending(), 5000);
        QCOMPARE(device.adaptiveNoiseLevel(), 100);
        QVERIFY(device.canRequestAdaptiveLevel(0));
    }

    void reconnectingTheSameAccessoryCannotInheritTheAdaptiveLevel()
    {
        DeviceInfo device;
        const int initial = device.adaptiveNoiseLevel();
        const auto address = QStringLiteral("02:00:00:00:00:01");
        device.prepareConnection(address);
        device.receiveAdaptiveLevel(23);
        device.prepareConnection(address);
        QCOMPARE(device.adaptiveNoiseLevel(), initial);
        QVERIFY(!device.hasAdaptiveLevel());
    }

    void newAccessoryCannotInheritTheAdaptiveLevel()
    {
        DeviceInfo device;
        const int defaultLevel = device.adaptiveNoiseLevel();
        device.prepareConnection("02:00:00:00:00:01");
        device.receiveAdaptiveLevel(17);
        device.prepareConnection("02:00:00:00:00:02");
        QCOMPARE(device.adaptiveNoiseLevel(), defaultLevel);
    }

    void recognizesMaxAndKeepsSavedModelNumbers()
    {
        QCOMPARE(int(AirPodsModel::AirPods4ANC), 10);
        QCOMPARE(parseModelNumber("A3454"), AirPodsModel::AirPodsMax2);
        QCOMPARE(parseModelNumber("A3064"), AirPodsModel::AirPodsPro3);
        QCOMPARE(parseModelNumber("A3531"), AirPodsModel::AirPods5);
        QCOMPARE(parseModelNumber("A3441"), AirPodsModel::AirPods5WCC);
        for (const auto &number : {"A2096", "A3184", "A3454"}) {
            const auto model = parseModelNumber(number);
            QVERIFY(isModelHeadset(model));
            QCOMPARE(getModelIcon(model).first, "podmax.png");
            QVERIFY(getModelIcon(model).second.isEmpty());
        }
        QVERIFY(!isModelHeadset(AirPodsModel::AirPodsPro3));
        QVERIFY(!getModelIcon(AirPodsModel::AirPods5).second.isEmpty());
    }

    void controlsFollowHardwareCapabilities()
    {
        DeviceInfo device;
        device.setModel(AirPodsModel::AirPodsMaxLightning);
        QVERIFY(device.supportsNoiseControl());
        QVERIFY(!device.supportsAdaptiveAudio());
        QVERIFY(!device.supportsHearingAid());
        QVERIFY(!device.supportsOneBudAnc());
        device.setModel(AirPodsModel::AirPodsMax2);
        QVERIFY(device.supportsAdaptiveAudio());
        QVERIFY(!device.supportsOneBudAnc());
        device.setModel(AirPodsModel::AirPods3);
        QVERIFY(!device.supportsNoiseControl());
        device.setModel(AirPodsModel::AirPodsPro);
        QVERIFY(device.supportsOneBudAnc());
        QVERIFY(!device.supportsAdaptiveAudio());
        device.setModel(AirPodsModel::AirPodsPro3);
        QVERIFY(device.supportsHearingAid());
        QVERIFY(device.supportsAdaptiveAudio());
    }

    void ignoresShortMaxAdvertisementsAndForeignLayouts()
    {
        for (int n = 0; n < maxAdvert.size(); ++n)
            QVERIFY(!BleInfo::fromManufacturerData(maxAdvert.left(n)));
        for (const auto &prefix : {"071900", "071906", "071801", "061901", "071a01"})
            QVERIFY(!BleInfo::fromManufacturerData(QByteArray::fromHex(prefix) + maxAdvert.mid(3)));
    }

    void parsesOnlyTheProximityRecord()
    {
        const auto bytes = QByteArray::fromHex("0101ff") + maxAdvert + QByteArray::fromHex("03028001");
        const auto device = BleInfo::fromManufacturerData(bytes);
        QVERIFY(device);
        QCOMPARE(device->modelName, AirPodsModel::AirPodsMax2);
        QCOMPARE(device->rawData, maxHeader);
        QCOMPARE(device->encryptedPayload, maxAdvert.mid(11));
        QVERIFY(device->primaryLeft);
        QVERIFY(device->isLeftPodInEar);
        QVERIFY(!device->isRightPodInEar);
        QCOMPARE(device->leftPodBattery, 100);
        QCOMPARE(device->rightPodBattery, 40);
        auto rightPrimary = maxAdvert;
        rightPrimary[5] = 0x08;
        rightPrimary[6] = char(0xfe);
        const auto flipped = BleInfo::fromManufacturerData(rightPrimary);
        QVERIFY(flipped);
        QVERIFY(!flipped->primaryLeft);
        QVERIFY(flipped->isRightPodInEar);
        QCOMPARE(flipped->leftPodBattery, -1);
        QCOMPARE(flipped->rightPodBattery, 100);
    }

    void proximityRecordSlicesAreBoundedByTheDeclaredLength()
    {
        const auto prefix = QByteArray::fromHex("01000303abcdef");
        const auto trailer = QByteArray::fromHex("0302aaaa");
        auto bytes = prefix + maxAdvert + trailer;
        const auto device = BleInfo::fromManufacturerData(bytes);
        QVERIFY(device);
        bytes.fill(char(0)); // Both extracted fields must own their bytes.
        QCOMPARE(device->rawData, maxHeader);
        QCOMPARE(device->encryptedPayload, QByteArray(16, char(0x55)));
        for (int n = 0; n < maxAdvert.size(); ++n)
            QVERIFY(!BleInfo::fromManufacturerData(prefix + maxAdvert.left(n)));
    }

    void modelAndKeysStayWithOneAccessory()
    {
        DeviceInfo device;
        const auto address = QStringLiteral("AA:BB:CC:DD:EE:FF");
        device.prepareConnection(address);
        device.setModel(parseModelNumber("A3454"));
        QSignalSpy keys(&device, &DeviceInfo::pairingKeysChanged);
        device.setPairingKeys(QByteArray(16, 'a'), QByteArray(16, 'b'));
        QVERIFY(device.hasPairingKeys());
        QCOMPARE(keys.size(), 1);
        QVERIFY(!device.property("magicAccIRK").isValid());
        QVERIFY(!device.property("magicAccEncKey").isValid());
        device.setConversationalAwareness(true);
        QVERIFY(device.getBattery()->parsePacket(report("010101410201")));
        device.resetConnection();
        QVERIFY(device.bluetoothAddress().isEmpty());
        QCOMPARE(device.lastAddress(), address);
        QVERIFY(!device.conversationalAwareness());
        QVERIFY(device.batteryStatus().isEmpty());
        device.applyAdvertisedModel(AirPodsModel::Unknown);
        QCOMPARE(device.model(), AirPodsModel::AirPodsMax2);
        device.prepareConnection(address);
        QCOMPARE(device.magicAccIRK().size(), 16);
        device.prepareConnection("11:22:33:44:55:66");
        QCOMPARE(device.model(), AirPodsModel::Unknown);
        QVERIFY(device.magicAccIRK().isEmpty());
        QVERIFY(device.magicAccEncKey().isEmpty());
        QVERIFY(!device.hasPairingKeys());
        QCOMPARE(keys.size(), 2);
        device.applyAdvertisedModel(AirPodsModel::AirPods5);
        QCOMPARE(device.model(), AirPodsModel::AirPods5);
        device.setModel(AirPodsModel::AirPods5WCC);
        device.applyAdvertisedModel(AirPodsModel::AirPods5);
        QCOMPARE(device.model(), AirPodsModel::AirPods5WCC);
    }

    void persistedIdentityIsSeparateFromALiveConnection()
    {
        QTemporaryDir directory;
        QVERIFY(directory.isValid());
        QSettings settings(directory.filePath("device.ini"), QSettings::IniFormat);
        DeviceInfo original;
        original.prepareConnection("AA:BB:CC:DD:EE:FF");
        original.setModel(AirPodsModel::AirPodsMax2);
        original.saveToSettings(settings);
        DeviceInfo restored;
        restored.loadFromSettings(settings);
        QCOMPARE(restored.model(), original.model());
        QCOMPARE(restored.lastAddress(), original.bluetoothAddress());
        QVERIFY(restored.bluetoothAddress().isEmpty());
        QVERIFY(restored.batteryStatus().isEmpty());
    }

    void headsetIsOneBatteryAndNeverInheritsBudReadings()
    {
        DeviceInfo device;
        auto *battery = device.getBattery();
        QVERIFY(battery->parsePacket(report("03020164020104016301010801110201")));
        QCOMPARE(device.batteryStatus(), "Left: 99%, Right: 100%, Case: 17%");
        QCOMPARE(battery->displayLevel(), 99);
        QVERIFY(battery->parseEncryptedPacket(payload(0xff, 0x80 | 39, 0x7f), false, false, true));
        QVERIFY(battery->isHeadsetAvailable());
        QVERIFY(battery->isHeadsetCharging());
        QCOMPARE(battery->getHeadsetLevel(), 39);
        QCOMPARE(battery->displayLevel(), 39);
        QCOMPARE(device.batteryStatus(), "Headset: 39%");
        QVERIFY(!battery->isLeftPodAvailable());
        QVERIFY(!battery->isRightPodAvailable());
        QVERIFY(!battery->isCaseAvailable());
        QCOMPARE(battery->getSecondaryPod(), Battery::Component::Unknown);
        QVERIFY(battery->parsePacket(report("010101000201")));
        QCOMPARE(device.batteryStatus(), "Headset: 0%");
        QVERIFY(battery->parsePacket(report("010401100201")));
        QVERIFY(!battery->isHeadsetAvailable());
        QCOMPARE(device.batteryStatus(), "Left: 16%");
    }

    void unavailableIsDifferentFromZero()
    {
        DeviceInfo device;
        auto *battery = device.getBattery();
        QVERIFY(!battery->parseEncryptedPacket(payload(101, 0xff, 0x7f), false, true, false));
        QVERIFY(!battery->parseEncryptedPacket(payload(0xff, 0x7f, 0xff), false, false, true));
        QCOMPARE(battery->displayLevel(), -1);
        QCOMPARE(battery->getPrimaryPod(), Battery::Component::Unknown);
        QVERIFY(battery->parseEncryptedPacket(payload(0x80, 0x7f, 75), false, true, false));
        QCOMPARE(device.batteryStatus(), "Right: 0%, Case: 75%");
        QVERIFY(battery->isRightPodCharging());
        QCOMPARE(battery->displayLevel(), 0);
        QCOMPARE(battery->getComponentStatus(Battery::Component::Right), "0% (Charging)");
        QVERIFY(!battery->isLeftPodAvailable());
        QVERIFY(battery->parsePacket(report("0204015105010201ff0401")));
        QCOMPARE(device.batteryStatus(), "Left: 81%, Case: 75%");
        QVERIFY(battery->isLeftPodCharging());
        QVERIFY(!battery->isRightPodAvailable());
        QVERIFY(battery->parsePacket(report("010401000001")));
        QCOMPARE(device.batteryStatus(), "Case: 75%");
        QCOMPARE(battery->displayLevel(), 75);
        QCOMPARE(battery->accessoryLevel(), -1);
        battery->reset();
        QCOMPARE(battery->displayLevel(), -1);
        QVERIFY(device.batteryStatus().isEmpty());
    }

    void advertisementsExpirePerPartEvenWhenLevelsAreUnchanged()
    {
        qint64 now = 0;
        Battery battery(nullptr, [&] { return now; });
        QSignalSpy updates(&battery, &Battery::batteryStatusChanged);
        QVERIFY(battery.parseEncryptedPacket(payload(0x80, 82, 60), true, true, false));
        QVERIFY(battery.isLeftPodCharging());
        QCOMPARE(battery.accessoryLevel(), 0);
        now = 20'000;
        QVERIFY(battery.parseEncryptedPacket(payload(0xff, 82, 60), true, false, false));
        QCOMPARE(updates.size(), 1);
        now = 29'999;
        battery.expireAdvertisements();
        QVERIFY(battery.isCaseAvailable());
        QVERIFY(!battery.parseEncryptedPacket(payload(0xff, 101, 0xff), true, true, false));
        now = 30'000;
        battery.expireAdvertisements();
        QCOMPARE(updates.size(), 2);
        QVERIFY(!battery.isLeftPodAvailable());
        QVERIFY(!battery.isLeftPodCharging());
        QVERIFY(!battery.isCaseAvailable());
        QCOMPARE(battery.accessoryLevel(), 82);

        now = 50'000;
        battery.expireAdvertisements();
        QCOMPARE(updates.size(), 3);
        QCOMPARE(battery.displayLevel(), -1);
        QCOMPARE(battery.getPrimaryPod(), Battery::Component::Unknown);
        battery.expireAdvertisements();
        QCOMPARE(updates.size(), 3);
    }

    void anOldAdvertisementCannotInvalidateANewerControlReport()
    {
        qint64 now = 1000;
        Battery battery(nullptr, [&] { return now; });
        QVERIFY(battery.parseEncryptedPacket(payload(45, 77, 100), true, true, false));
        now += 10'000;
        QVERIFY(battery.parsePacket(report("0104012d0201"))); // Same value from the control link.
        // A malformed partial update cannot extend the right battery's lifetime.
        QVERIFY(!battery.parsePacket(report("0202014d02010401ff0201")));
        now += 30'000;
        battery.expireAdvertisements();
        QCOMPARE(battery.accessoryLevel(), 45);
        QVERIFY(!battery.isRightPodAvailable());
        QVERIFY(!battery.isCaseAvailable());
        battery.reset();
        QVERIFY(battery.parseEncryptedPacket(payload(0x80, 0xff, 0xff), false, false, true));
        QVERIFY(battery.isHeadsetCharging());
        now += 30'000;
        battery.expireAdvertisements();
        QCOMPARE(battery.displayLevel(), -1);
        QVERIFY(!battery.isHeadsetCharging());
    }

    void droppedOrLateTimerCannotKeepAnotherComponentAlive()
    {
        qint64 now = 1;
        Battery battery(nullptr, [&] { return now; });
        QVERIFY(battery.parseEncryptedPacket(payload(100, 30, 23), false, true, false));
        now += 90'000;
        QVERIFY(battery.parseEncryptedPacket(payload(100, 0xff, 0xff), false, false, false));
        QCOMPARE(battery.displayLevel(), 100);
        QVERIFY(!battery.isCaseAvailable());
        battery.reset();
        QVERIFY(battery.parsePacket(report("010201130101")));
        now += 90'000;
        battery.expireAdvertisements();
        QCOMPARE(battery.displayLevel(), 19);
        QVERIFY(battery.isRightPodCharging());
    }

    void repeatedReportsOnlyRefreshChangedBatteryProperties()
    {
        Battery battery;
        QSignalSpy readings(&battery, &Battery::batteryStatusChanged);
        QSignalSpy primary(&battery, &Battery::primaryChanged);
        const auto leftFirst = report("0204012802010201320201");
        const auto rightFirst = report("0202013202010401280201");
        QVERIFY(battery.parsePacket(leftFirst));
        for (int i = 0; i < 5000; ++i) {
            QVERIFY(battery.parsePacket(i % 2 ? rightFirst : leftFirst));
            QVERIFY(battery.parseEncryptedPacket(payload(50, 40, 0xff), false, false, false));
        }
        QCOMPARE(readings.size(), 1);
        QVERIFY(primary.size() > 1);
        QVERIFY(battery.parsePacket(report("010401280501")));
        QCOMPARE(readings.size(), 2);
        battery.reset();
        battery.reset();
        QCOMPARE(readings.size(), 3);
    }

    void trayChargeTracksTheDisplayedComponentEvenWhenTheLevelDoesNotMove()
    {
        DeviceInfo device;
        auto *battery = device.getBattery();
        QSignalSpy updates(&device, &DeviceInfo::trayBatteryChanged);
        QSignalSpy labels(&device, &DeviceInfo::batteryStatusChanged);
        const auto check = [&](const QByteArray &data, int level, bool charging) {
            QVERIFY(battery->parsePacket(report(data)));
            QCOMPARE(updates.size(), 1);
            const auto change = updates.takeFirst();
            QCOMPARE(change.at(0).toString(), device.batteryStatus());
            QCOMPARE(change.at(1).toInt(), level);
            QCOMPARE(change.at(2).toBool(), charging);
            QCOMPARE(battery->displayLevel(), level);
        };
        // A charging case and a fuller charging bud cannot tint the lower bud.
        check("03040128020102013201010801100101", 40, false);
        check("010401280501", 40, true); // optimized charging
        QCOMPARE(labels.size(), 1);
        check("010201280201", 40, false); // tied, only one charging
        check("010201280101", 40, true);
        check("010401ff0401", 40, true); // single bud
        check("010201ff0401", 16, true); // case only
        QCOMPARE(battery->accessoryLevel(), -1);
        check("010101000201", 0, false); // Max at 0%
        check("010101000101", 0, true);
        check("010101ff0401", -1, false);
    }

    void malformedReportsNeverPartiallyApply()
    {
        Battery battery;
        const auto valid = report("03020164020104016301010801110201");
        QVERIFY(battery.parsePacket(valid));
        QSignalSpy changed(&battery, &Battery::batteryStatusChanged);
        for (int n = 0; n < valid.size(); ++n)
            QVERIFY(!battery.parsePacket(valid.left(n)));
        for (const auto &invalid : {"00", "010401650201", "010401010901", "011001010201",
                                     "0202010102010201020201", "0202010102010101120201",
                                     "0202010102010401630100"})
            QVERIFY(!battery.parsePacket(report(invalid)));
        QVERIFY(!battery.parseEncryptedPacket(QByteArray(15, 1), true, true, false));
        QCOMPARE(changed.size(), 0);
        QCOMPARE(battery.getRightPodLevel(), 100);
        QCOMPARE(battery.getPrimaryPod(), Battery::Component::Right);
    }

    void unchangedEarReportsDoNotInvalidateBothBudColumns()
    {
        DeviceInfo device;
        auto *ears = device.getEarDetection();
        QSignalSpy changes(&device, &DeviceInfo::primaryChanged);
        for (int i = 0; i < 1000; ++i)
            ears->overrideEarDetectionStatus(true, false);
        QCOMPARE(changes.size(), 1);
        const auto report = AirPodsPackets::Parse::EAR_DETECTION + QByteArray::fromHex("0001");
        QVERIFY(ears->parseData(report));
        QCOMPARE(changes.size(), 1);
        ears->overrideEarDetectionStatus(false, true);
        QCOMPARE(changes.size(), 2);
        ears->reset();
        ears->reset();
        QCOMPARE(changes.size(), 3);
    }

    void earDetectionRequiresTheFullPacket()
    {
        EarDetection detection;
        const auto valid = AirPodsPackets::Parse::EAR_DETECTION + QByteArray::fromHex("0001");
        for (int n = 0; n < valid.size(); ++n)
            QVERIFY(!detection.parseData(valid.left(n)));
        QVERIFY(!detection.parseData(QByteArray(8, 0)));
        QVERIFY(detection.parseData(valid));
        QVERIFY(detection.isPrimaryInEar());
        QVERIFY(!detection.isSecondaryInEar());
    }
};

QTEST_GUILESS_MAIN(AccessoryTest)
#include "accessory_test.moc"
