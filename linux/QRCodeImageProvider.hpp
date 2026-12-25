#pragma once

#include <QQuickImageProvider>
#include <QPointer>
#include "deviceinfo.hpp"
#include <QPainter>
#include "thirdparty/QR-Code-generator/qrcodegen.hpp"

class QRCodeImageProvider : public QQuickImageProvider
{
public:
    explicit QRCodeImageProvider(DeviceInfo *device)
        : QQuickImageProvider(QQuickImageProvider::Image), m_device(device) {}

    QImage requestImage(const QString &id, QSize *size, const QSize &requestedSize) override
    {
        // Keep key material out of image URLs, caches and QML error logs.
        if (id != "current" || !m_device || !m_device->hasPairingKeys())
            return {};
        const auto data = QStringLiteral("librepods://add-magic-keys?enc_key=%1&irk=%2")
                              .arg(QString::fromLatin1(m_device->magicAccEncKey().toHex()),
                                   QString::fromLatin1(m_device->magicAccIRK().toHex()));

        // Generate QR code using the existing qrcodegen library
        qrcodegen::QrCode qr = qrcodegen::QrCode::encodeText(data.toUtf8().constData(), qrcodegen::QrCode::Ecc::MEDIUM);

        int scale = 8;
        QImage image(qr.getSize() * scale, qr.getSize() * scale, QImage::Format_RGB32);
        image.fill(Qt::white);

        QPainter painter(&image);
        painter.setPen(Qt::NoPen);
        painter.setBrush(Qt::black);

        for (int y = 0; y < qr.getSize(); y++)
        {
            for (int x = 0; x < qr.getSize(); x++)
            {
                if (qr.getModule(x, y))
                {
                    painter.drawRect(x * scale, y * scale, scale, scale);
                }
            }
        }

        if (size)
            *size = image.size();
        return image;
    }

private:
    QPointer<DeviceInfo> m_device;
};
