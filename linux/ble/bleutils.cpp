#include "bleutils.h"

#include <QByteArrayView>
#include <QRegularExpression>
#include <algorithm>
#include <memory>
#include <openssl/evp.h>

namespace {
constexpr int blockSize = 16;
enum class BlockUse { AddressHash, BatteryReport };

// These Bluetooth formats operate on a single unpadded block. Keep the
// protocol's byte order outside the EVP implementation.
QByteArray transformBlock(BlockUse use, QByteArrayView key, QByteArrayView input)
{
    if (key.size() != blockSize || input.size() != blockSize)
        return {};

    using Context = std::unique_ptr<EVP_CIPHER_CTX, decltype(&EVP_CIPHER_CTX_free)>;
    Context context(EVP_CIPHER_CTX_new(), EVP_CIPHER_CTX_free);
    const bool encrypt = use == BlockUse::AddressHash;
    const auto *cipher = encrypt ? EVP_aes_128_ecb() : EVP_aes_128_cbc();
    const unsigned char iv[blockSize]{};
    if (!context || !cipher ||
        EVP_CipherInit_ex(context.get(), cipher, nullptr, reinterpret_cast<const unsigned char *>(key.data()),
                          encrypt ? nullptr : iv, encrypt) != 1 ||
        EVP_CIPHER_CTX_set_padding(context.get(), 0) != 1)
        return {};

    unsigned char output[blockSize + EVP_MAX_BLOCK_LENGTH];
    int written = 0;
    int tail = 0;
    if (EVP_CipherUpdate(context.get(), output, &written,
                         reinterpret_cast<const unsigned char *>(input.data()), blockSize) != 1 ||
        written < 0 || written > blockSize ||
        EVP_CipherFinal_ex(context.get(), output + written, &tail) != 1 ||
        written + tail != blockSize)
        return {};
    return QByteArray(reinterpret_cast<const char *>(output), blockSize);
}
}

BLEUtils::BLEUtils(QObject *parent) : QObject(parent)
{
}

bool BLEUtils::verifyRPA(const QString &address, const QByteArray &irk)
{
    static const QRegularExpression format(QStringLiteral("^(?:[A-Fa-f0-9]{2}:){5}[A-Fa-f0-9]{2}\\z"));
    if (irk.size() != blockSize || address.size() != 17 || !format.match(address).hasMatch())
        return false;

    // The Bluetooth address is printed most significant byte first. The
    // paired key comes from the wire in the opposite order.
    const auto rpa = QByteArray::fromHex(address.toLatin1());
    auto key = irk;
    std::reverse(key.begin(), key.end());
    QByteArray input(blockSize, 0);
    input.replace(blockSize - 3, 3, rpa.constData(), 3);
    const auto result = transformBlock(BlockUse::AddressHash, key, input);
    return result.size() == blockSize && result.endsWith(rpa.last(3));
}

bool BLEUtils::isValidIrkRpa(const QByteArray &irk, const QString &rpa)
{
    return verifyRPA(rpa, irk);
}

QByteArray BLEUtils::decryptLastBytes(const QByteArray &data, const QByteArray &key)
{
    if (data.size() < blockSize)
        return {};
    return transformBlock(BlockUse::BatteryReport, key, QByteArrayView(data).last(blockSize));
}
