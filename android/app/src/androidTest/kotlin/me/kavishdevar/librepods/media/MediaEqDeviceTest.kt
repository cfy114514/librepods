package me.kavishdevar.librepods.media

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.os.Bundle
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.utils.AudioOwner
import me.kavishdevar.librepods.utils.musicAttributes
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Uses the installed app UID, Android Keystore and AudioFlinger. No audible samples. */
class MediaEqDeviceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val curve = MediaCurve.flat.setLevel(0, -5).setLevel(12, -19).setBalance(4)

    @Test fun explicitSaveReopensWithTheSystemKeystoreAndDeletesIndependently() {
        val directory = File(app.noBackupFilesDir, "media-eq")
        val before = directory.listFiles().orEmpty().toSet()
        val a = UUID.randomUUID().toString()
        val b = UUID.randomUUID().toString()
        val storage = CurveStore(app)
        assertNull(storage.load(a))
        assertEquals(before, directory.listFiles().orEmpty().toSet())
        val imported = curve.importThresholds(List(16) { it * 3f })!!
        try {
            storage.save(a, curve)
            storage.save(b, imported)
            assertTrue(storage.hasCopies())
            val added = directory.listFiles().orEmpty().toSet() - before
            assertEquals(2, added.size)
            assertTrue(added.all { it.isFile && it.length() == MediaCurve.ENCODED_SIZE + 28L })
            val reopened = CurveStore(app)
            assertEquals(curve, reopened.load(a))
            assertEquals(imported, reopened.load(b))
            val edited = curve.copyLevels(1)
            reopened.save(a, edited)
            assertEquals(edited, storage.load(a))
            reopened.delete(a)
            assertNull(storage.load(a))
            assertEquals(imported, storage.load(b))
        } finally {
            storage.delete(a)
            storage.delete(b)
        }
        assertEquals(before, directory.listFiles().orEmpty().toSet())
    }

    private fun withSilentTrack(test: (AudioTrack) -> Unit) {
        val available = AudioEffect.queryEffects().orEmpty().any {
            it.type == AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING
        }
        assumeTrue("No platform dynamics processing", available)
        val audio = app.getSystemService(AudioManager::class.java)
        val volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val track = AudioTrack.Builder().setAudioAttributes(musicAttributes()).setAudioFormat(
            AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(48_000).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
        ).setBufferSizeInBytes(19_200).build()
        try {
            assertTrue(track.audioSessionId > 0)
            assertEquals(AudioTrack.STATE_INITIALIZED, track.state)
            test(track)
        } finally {
            track.release()
        }
        assertEquals(volume, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

    @Test fun aSilentStereoTrackCanApplyAndVerifyBothChannelsAndRestoreFlat() = withSilentTrack { track ->
        val effect = AndroidMediaEffect(track.audioSessionId, curve)
        try {
            assertTrue(effect.controlled())
            assertEquals(19_200, track.write(ByteArray(19_200), 0, 19_200))
            track.play()
            for (balance in listOf(-60, -20, 0, 20, 60)) {
                effect.update(curve.setBalance(balance))
                assertTrue(effect.controlled())
            }
            val times = LongArray(40) { i ->
                val next = curve.setLevel(3, -1 - i % 20)
                val start = SystemClock.elapsedRealtimeNanos()
                effect.update(next)
                (SystemClock.elapsedRealtimeNanos() - start) / 1000
            }.sorted()
            InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply {
                putString("mediaEqMicros", "count=40 median=${times[19]} p95=${times[37]}")
            })
            effect.update(MediaCurve.flat)
            assertTrue(effect.controlled())
        } finally {
            effect.release()
        }
    }

    @Test fun aPlayerWithItsOwnProcessorKeepsControlAndItsSettings() = withSilentTrack { track ->
        val primary = DynamicsProcessing(track.audioSessionId)
        try {
            val band = primary.getPreEqBandByChannelIndex(0, 0)
            band.gain = -3.5f
            primary.setPreEqBandByChannelIndex(0, 0, band)
            primary.enabled = true
            assertTrue(primary.hasControl())
            assertTrue(primary.enabled)
            val engine = MediaEngine(::AndroidMediaEffect)
            try {
                val media = MediaPlayback(routed = true, interrupted = false, playing = true)
                val result = engine.evaluate(media, Player(track.audioSessionId, "local"), curve)
                assertEquals(MediaStatus.UNAVAILABLE, result)
                assertTrue(primary.hasControl())
                assertTrue(primary.enabled)
                assertEquals(-3.5f, primary.getPreEqBandByChannelIndex(0, 0).gain, 0.01f)
            } finally {
                engine.stop()
            }
        } finally {
            primary.release()
        }
    }

    @Test fun aMissingPairNeverAttachesAnEffectToThePhone() {
        val owner = AudioOwner(MacAddress("02:00:00:00:00:01"), 9)
        val attempts = AtomicInteger()
        val idle = CountDownLatch(1)
        val processor = MediaAssist(app, current = { it == owner }, interrupted = { false }, create = { _, _ ->
            attempts.incrementAndGet()
            error("Unexpected session")
        })
        try {
            processor.start(owner, curve) { if (it == MediaStatus.WRONG_ROUTE) idle.countDown() }
            assertTrue(idle.await(8, TimeUnit.SECONDS))
            assertEquals(0, attempts.get())
        } finally {
            processor.close()
        }
    }
}
