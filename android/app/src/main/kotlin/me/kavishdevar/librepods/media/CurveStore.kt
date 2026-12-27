// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted from Howenxiang's librepods-org/librepods#1042 (f28ec991).
package me.kavishdevar.librepods.media

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.nio.charset.StandardCharsets.UTF_8
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal interface MediaStore {
    fun load(address: String): MediaCurve?
    fun save(address: String, curve: MediaCurve)
    fun delete(address: String)
}

/** Device-bound, private local storage excluded from Android backup. No raw audiograms. */
internal class CurveStore(context: Context) : MediaStore, CurveFiles {
    private val root by lazy { File(context.noBackupFilesDir, "media-eq") }
    private val alias = context.packageName + ".mediaTone.v1"
    private val keys by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    private fun file(address: String): AtomicFile {
        require(address.isNotBlank())
        val name = MessageDigest.getInstance("SHA-256").digest(address.toByteArray(UTF_8))
            .joinToString("") { "%02x".format(it) }
        return AtomicFile(File(root, "tone-$name"))
    }

    private fun key(create: Boolean): SecretKey {
        (keys.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create)
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(
            alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return gen.generateKey()
    }

    override fun load(address: String): MediaCurve? {
        val source = file(address)
        if (!source.baseFile.exists()) return null
        require(source.baseFile.length() == (MediaCurve.ENCODED_SIZE + 28).toLong())
        val packet = source.readFully()
        val size = packet.size - 12 - 16
        require(size == MediaCurve.ENCODED_SIZE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, packet, 0, 12))
        cipher.updateAAD(address.toByteArray(UTF_8))
        return requireNotNull(MediaCurve.decode(cipher.doFinal(packet, 12, packet.size - 12)))
    }

    override fun save(address: String, curve: MediaCurve) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        cipher.updateAAD(address.toByteArray(UTF_8))
        check(cipher.iv.size == 12)
        val packet = cipher.iv + cipher.doFinal(curve.encode())
        val target = file(address)
        val stream = target.startWrite()
        try {
            stream.write(packet)
            target.finishWrite(stream)
        } catch (e: Exception) {
            target.failWrite(stream)
            throw e
        }
        check(target.readFully().contentEquals(packet))
    }

    override fun delete(address: String) {
        val target = file(address)
        target.delete()
        check(!target.baseFile.exists())
    }

    private fun copies(): List<File> {
        if (!root.exists()) return emptyList()
        val owned = Regex("""tone-[0-9a-f]{64}(?:\.(?:new|bak))?""")
        return checkNotNull(root.listFiles()).filter { it.isFile && owned.matches(it.name) }
    }

    override fun hasCopies() = copies().isNotEmpty()

    override fun deleteCopies() {
        var complete = true
        for (file in copies()) if (!file.delete() && file.exists()) complete = false
        check(complete)
    }
}
