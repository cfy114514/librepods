package me.kavishdevar.librepods.bluetooth

import java.lang.ref.Cleaner
import java.lang.ref.Reference
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** Reuse the initialized cipher while the configured proximity key remains unchanged. */
@OptIn(ExperimentalEncodingApi::class)
internal class CachedProximityDecryptor(
    private val createCipher: ((ByteArray) -> Cipher)? = null,
    private val onError: (Exception) -> Unit = {}
) {
    private var encodedKey: String? = null
    private var cipher: ProximityBlockCipher? = null

    @Synchronized
    fun decryptLastBlock(data: ByteArray, currentEncodedKey: String?): ByteArray? {
        if (data.size < PROXIMITY_BLOCK_SIZE) return null
        if (encodedKey != currentEncodedKey) {
            encodedKey = currentEncodedKey
            val retired = cipher
            cipher = null
            retired?.close()
            cipher = try {
                currentEncodedKey?.let { configure(Base64.decode(it)) }
            } catch (e: Exception) {
                onError(e)
                null
            }
        }
        val currentCipher = cipher ?: return null
        return try {
            currentCipher.decrypt(data)
        } catch (e: Exception) {
            // A provider failure may leave cipher state undefined; rebuild on the next packet.
            encodedKey = null
            cipher = null
            currentCipher.close()
            onError(e)
            null
        }
    }

    private fun configure(key: ByteArray): ProximityBlockCipher {
        val injected = createCipher
        if (injected != null) return PlatformProximityCipher(injected(key))
        return try {
            when (key.size) {
                16, 24, 32 -> NativeProximityCipher(key)
                // Retain the provider's error for legacy configurations with unsupported sizes.
                else -> PlatformProximityCipher(platformCipher(key))
            }
        } finally {
            key.fill(0)
        }
    }
}

private const val PROXIMITY_BLOCK_SIZE = 16

private interface ProximityBlockCipher : AutoCloseable {
    fun decrypt(data: ByteArray): ByteArray
    override fun close() = Unit
}

private class PlatformProximityCipher(private val cipher: Cipher) : ProximityBlockCipher {
    override fun decrypt(data: ByteArray): ByteArray =
        cipher.doFinal(data, data.size - PROXIMITY_BLOCK_SIZE, PROXIMITY_BLOCK_SIZE)
}

@Suppress("GetInstance")
private fun platformCipher(key: ByteArray): Cipher = Cipher.getInstance("AES/ECB/NoPadding").apply {
    init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
}

/** The cache monitor serializes explicit close and decrypt. The cleaner covers an abandoned cache. */
private class NativeProximityCipher(key: ByteArray) : ProximityBlockCipher {
    private val release = Release()
    private val cleanable = cleaner.register(this, release)

    init {
        release.handle.set(NativeProximityDecryptor.create(key))
        Reference.reachabilityFence(this)
    }

    override fun decrypt(data: ByteArray): ByteArray = try {
        NativeProximityDecryptor.decrypt(release.handle.get(), data)
    } finally {
        Reference.reachabilityFence(this)
    }

    override fun close() = cleanable.clean()

    private class Release : Runnable {
        val handle = AtomicLong()

        override fun run() {
            val pointer = handle.getAndSet(0L)
            if (pointer != 0L) NativeProximityDecryptor.release(pointer)
        }
    }

    private companion object {
        val cleaner: Cleaner = Cleaner.create()
    }
}

private object NativeProximityDecryptor {
    init { System.loadLibrary("librepods_core") }

    external fun create(key: ByteArray): Long
    external fun decrypt(handle: Long, data: ByteArray): ByteArray
    external fun release(handle: Long)
}
