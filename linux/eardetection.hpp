#pragma once

#include <QObject>
#include <QByteArray>
#include <QPair>
#include "logger.h"
#include "airpods_packets.h"

class EarDetection : public QObject
{
    Q_OBJECT

public:
    enum class EarDetectionStatus
    {
        InEar,
        NotInEar,
        InCase,
        Disconnected,
    };
    Q_ENUM(EarDetectionStatus)

    explicit EarDetection(QObject *parent = nullptr) : QObject(parent) {}

    void reset()
    {
        update(EarDetectionStatus::Disconnected, EarDetectionStatus::Disconnected);
    }

    bool parseData(const QByteArray &data)
    {
        if (data.size() != 8 || !data.startsWith(AirPodsPackets::Parse::EAR_DETECTION))
        {
            return false;
        }

        const auto [primary, secondary] = parseStatusBytes(data);
        update(primary, secondary);
        return true;
    }
    void overrideEarDetectionStatus(bool primaryInEar, bool secondaryInEar)
    {
        update(primaryInEar ? EarDetectionStatus::InEar : EarDetectionStatus::NotInEar,
               secondaryInEar ? EarDetectionStatus::InEar : EarDetectionStatus::NotInEar);
    }

    bool isPrimaryInEar() const { return primaryStatus == EarDetectionStatus::InEar; }
    bool isSecondaryInEar() const { return secondaryStatus == EarDetectionStatus::InEar; }
    bool oneOrMorePodsInCase() const { return primaryStatus == EarDetectionStatus::InCase || secondaryStatus == EarDetectionStatus::InCase; }
    bool oneOrMorePodsInEar() const { return isPrimaryInEar() || isSecondaryInEar(); }

    EarDetectionStatus getprimaryStatus() const { return primaryStatus; }
    EarDetectionStatus getsecondaryStatus() const { return secondaryStatus; }

signals:
    void statusChanged();

private:
    void update(EarDetectionStatus primary, EarDetectionStatus secondary)
    {
        if (primaryStatus == primary && secondaryStatus == secondary)
            return;
        primaryStatus = primary;
        secondaryStatus = secondary;
        LOG_DEBUG("Ear Detection Status: Primary - " << primaryStatus
                  << ", Secondary - " << secondaryStatus);
        emit statusChanged();
    }

    QPair<EarDetectionStatus, EarDetectionStatus> parseStatusBytes(const QByteArray &data) const
    {
        quint8 primaryByte = static_cast<quint8>(data[6]);
        quint8 secondaryByte = static_cast<quint8>(data[7]);

        auto primaryStatus = parseStatusByte(primaryByte);
        auto secondaryStatus = parseStatusByte(secondaryByte);

        return qMakePair(primaryStatus, secondaryStatus);
    }

    EarDetectionStatus parseStatusByte(quint8 byte) const
    {
        if (byte == 0x00)
            return EarDetectionStatus::InEar;
        if (byte == 0x01)
            return EarDetectionStatus::NotInEar;
        if (byte == 0x02)
            return EarDetectionStatus::InCase;
        return EarDetectionStatus::Disconnected;
    }

    EarDetectionStatus primaryStatus = EarDetectionStatus::Disconnected;
    EarDetectionStatus secondaryStatus = EarDetectionStatus::Disconnected;
};
