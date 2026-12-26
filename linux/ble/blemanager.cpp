#include "blemanager.h"
#include "enums.h"
#include <QDebug>
#include <QTimer>
#include "logger.h"
#include <QMap>

AirpodsTrayApp::Enums::AirPodsModel getModelName(quint16 modelId)
{
    using namespace AirpodsTrayApp::Enums;
    static const QMap<quint16, AirPodsModel> modelMap = {
        {0x0220, AirPodsModel::AirPods1},
        {0x0F20, AirPodsModel::AirPods2},
        {0x1320, AirPodsModel::AirPods3},
        {0x1920, AirPodsModel::AirPods4},
        {0x1B20, AirPodsModel::AirPods4ANC},
        {0x0A20, AirPodsModel::AirPodsMaxLightning},
        {0x1F20, AirPodsModel::AirPodsMaxUSBC},
        {0x2D20, AirPodsModel::AirPodsMax2},
        // Both identifiers describe the AirPods 5 family. Metadata identifies the case.
        {0x3020, AirPodsModel::AirPods5},
        {0x3620, AirPodsModel::AirPods5},
        {0x0E20, AirPodsModel::AirPodsPro},
        {0x1420, AirPodsModel::AirPodsPro2Lightning},
        {0x2420, AirPodsModel::AirPodsPro2USBC}
    };

    return modelMap.value(modelId, AirPodsModel::Unknown);
}

QString getColorName(quint8 colorId)
{
    switch (colorId)
    {
    case 0x00:
        return "White";
    case 0x01:
        return "Black";
    case 0x02:
        return "Red";
    case 0x03:
        return "Blue";
    case 0x04:
        return "Pink";
    case 0x05:
        return "Gray";
    case 0x06:
        return "Silver";
    case 0x07:
        return "Gold";
    case 0x08:
        return "Rose Gold";
    case 0x09:
        return "Space Gray";
    case 0x0A:
        return "Dark Blue";
    case 0x0B:
        return "Light Blue";
    case 0x0C:
        return "Yellow";
    default:
        return "Unknown";
    }
}

QString getConnectionStateName(BleInfo::ConnectionState state)
{
    using ConnectionState = BleInfo::ConnectionState;
    switch (state)
    {
    case ConnectionState::DISCONNECTED:
        return QString("Disconnected");
    case ConnectionState::IDLE:
        return QString("Idle");
    case ConnectionState::MUSIC:
        return QString("Playing Music");
    case ConnectionState::CALL:
        return QString("On Call");
    case ConnectionState::RINGING:
        return QString("Ringing");
    case ConnectionState::HANGING_UP:
        return QString("Hanging Up");
    case ConnectionState::UNKNOWN:
    default:
        return QString("Unknown");
    }
}

BleManager::BleManager(QObject *parent) : QObject(parent)
{
    discoveryAgent = new QBluetoothDeviceDiscoveryAgent(this);
    // Yield discovery between windows so BlueZ can reconnect other bonded LE devices.
    discoveryAgent->setLowEnergyDiscoveryTimeout(4000);
    m_scanTimer = new QTimer(this);
    m_scanTimer->setSingleShot(true);
    connect(m_scanTimer, &QTimer::timeout, this, &BleManager::startScan);

    connect(discoveryAgent, &QBluetoothDeviceDiscoveryAgent::deviceDiscovered,
            this, &BleManager::onDeviceDiscovered);
    connect(discoveryAgent, &QBluetoothDeviceDiscoveryAgent::finished,
            this, &BleManager::onScanFinished);
    connect(discoveryAgent, &QBluetoothDeviceDiscoveryAgent::errorOccurred,
            this, &BleManager::onErrorOccurred);
}

void BleManager::startScan()
{
    m_scanRequested = true;
    if (discoveryAgent->isActive() || m_scanTimer->isActive())
        return;
    LOG_DEBUG("Starting BLE scan...");
    discoveryAgent->start(QBluetoothDeviceDiscoveryAgent::LowEnergyMethod);
}

void BleManager::stopScan()
{
    m_scanRequested = false;
    m_scanTimer->stop();
    if (discoveryAgent->isActive())
        discoveryAgent->stop();
}

bool BleManager::isScanning() const
{
    return m_scanRequested;
}

std::optional<BleInfo> BleInfo::fromManufacturerData(const QByteArray &manufacturerData)
{
    // Paired buds use an 11-byte clear header and 16-byte payload. The short
    // Max advertisement, pairing mode and case-only reports use other layouts.
    QByteArrayView data(manufacturerData);
    while (data.size() >= 2) {
        const int length = quint8(data[1]) & 0x1f;
        if (data.size() < length + 2)
            return std::nullopt;
        if (data[0] == 0x07 && length == 25 && data[2] == 0x01)
            break;
        data = data.sliced(length + 2);
    }
    constexpr qsizetype headerSize = 11;
    constexpr qsizetype payloadSize = 16;
    if (data.size() < headerSize + payloadSize)
        return std::nullopt;

    BleInfo deviceInfo;
    deviceInfo.rawData = data.sliced(0, headerSize).toByteArray();
    deviceInfo.encryptedPayload = data.sliced(headerSize, payloadSize).toByteArray();

    // Parse device model (big-endian: high byte at data[3], low byte at data[4])
    deviceInfo.modelName = getModelName(static_cast<quint8>(data[4]) | (static_cast<quint8>(data[3]) << 8));

    // Status byte for primary pod and other flags
    quint8 status = static_cast<quint8>(data[5]);
    deviceInfo.status = status;

    // Pods battery byte (upper nibble: one pod, lower nibble: other pod)
    quint8 podsBatteryByte = static_cast<quint8>(data[6]);

    // Flags and case battery byte (upper nibble: flags, lower nibble: case battery)
    quint8 flagsAndCaseBattery = static_cast<quint8>(data[7]);

    // Lid open counter and device color
    quint8 lidIndicator = static_cast<quint8>(data[8]);
    deviceInfo.color = getColorName((quint8)(data[9]));

    deviceInfo.connectionState = static_cast<BleInfo::ConnectionState>(data[10]);

    // Determine primary pod (bit 5 of status) and value flipping
    bool primaryLeft = (status & 0x20) != 0; // Bit 5: 1 = left primary, 0 = right primary
    bool areValuesFlipped = !primaryLeft;    // Flipped when right pod is primary

    deviceInfo.primaryLeft = primaryLeft; // Store primary pod information

    // Parse battery levels
    int leftNibble = areValuesFlipped ? (podsBatteryByte >> 4) & 0x0F : podsBatteryByte & 0x0F;
    int rightNibble = areValuesFlipped ? podsBatteryByte & 0x0F : (podsBatteryByte >> 4) & 0x0F;
    auto percentage = [](int nibble) { return nibble == 15 ? -1 : qMin(100, nibble * 10); };
    deviceInfo.leftPodBattery = percentage(leftNibble);
    deviceInfo.rightPodBattery = percentage(rightNibble);
    int caseNibble = flagsAndCaseBattery & 0x0F; // Extracts lower nibble
    deviceInfo.caseBattery = percentage(caseNibble);

    // Parse charging statuses from flags (upper 4 bits of data[7])
    quint8 flags = (flagsAndCaseBattery >> 4) & 0x0F;
    deviceInfo.rightCharging = areValuesFlipped ? (flags & 0x01) != 0 : (flags & 0x02) != 0; // Depending on primary, bit 0 or 1
    deviceInfo.leftCharging = areValuesFlipped ? (flags & 0x02) != 0 : (flags & 0x01) != 0;  // Depending on primary, bit 1 or 0
    deviceInfo.caseCharging = (flags & 0x04) != 0;                                           // bit 2

    // Additional status flags from status byte (data[5])
    deviceInfo.isThisPodInTheCase = (status & 0x40) != 0; // Bit 6
    deviceInfo.isOnePodInCase = (status & 0x10) != 0;     // Bit 4
    deviceInfo.areBothPodsInCase = (status & 0x04) != 0;  // Bit 2

    // In-ear detection with XOR logic
    bool xorFactor = primaryLeft ^ deviceInfo.isThisPodInTheCase;
    deviceInfo.isLeftPodInEar = xorFactor ? (status & 0x08) != 0 : (status & 0x02) != 0;  // Bit 3 or 1
    deviceInfo.isRightPodInEar = xorFactor ? (status & 0x02) != 0 : (status & 0x08) != 0; // Bit 1 or 3

    // Determine primary and secondary in-ear status
    deviceInfo.isPrimaryInEar = primaryLeft ? deviceInfo.isLeftPodInEar : deviceInfo.isRightPodInEar;
    deviceInfo.isSecondaryInEar = primaryLeft ? deviceInfo.isRightPodInEar : deviceInfo.isLeftPodInEar;

    // Microphone status
    deviceInfo.isLeftPodMicrophone = primaryLeft ^ deviceInfo.isThisPodInTheCase;
    deviceInfo.isRightPodMicrophone = !primaryLeft ^ deviceInfo.isThisPodInTheCase;

    deviceInfo.lidOpenCounter = lidIndicator & 0x07; // Extract bits 0-2 (count)
    quint8 lidState = static_cast<quint8>((lidIndicator >> 3) & 0x01); // Extract bit 3 (lid state)
    if (deviceInfo.isThisPodInTheCase) {
        deviceInfo.lidState = static_cast<BleInfo::LidState>(lidState);
    }

    // Update timestamp
    deviceInfo.lastSeen = QDateTime::currentDateTime();

    return deviceInfo;
}

void BleManager::onDeviceDiscovered(const QBluetoothDeviceInfo &info)
{
    auto device = BleInfo::fromManufacturerData(info.manufacturerData(0x004C));
    if (!device)
        return;
    device->name = info.name().isEmpty() ? "AirPods" : info.name();
    device->address = info.address().toString();
    emit deviceFound(*device);
}

void BleManager::onScanFinished()
{
    if (m_scanRequested)
        m_scanTimer->start(6000);
}

void BleManager::onErrorOccurred(QBluetoothDeviceDiscoveryAgent::Error error)
{
    LOG_ERROR("BLE scan error occurred:" << error);
    stopScan();
}
