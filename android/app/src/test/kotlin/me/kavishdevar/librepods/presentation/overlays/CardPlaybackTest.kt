package me.kavishdevar.librepods.presentation.overlays

import android.app.Application
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.util.TypedValue
import me.kavishdevar.librepods.core.R as coreR
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class CardPlaybackTest {
    private val video = coreR.raw.airpods_pro_2_prox_loop
    private val ready = mutableListOf<Boolean>()
    private val media = mutableListOf<MediaPlayer>()
    private val players = mutableListOf<ShadowMediaPlayer>()
    private val textures = mutableListOf<SurfaceTexture>()
    private var failures = 0
    private lateinit var playback: CardPlayback

    private fun prepare(resource: Int = video) {
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(6_000, 1_000) }
        ShadowMediaPlayer.setCreateListener { player, shadow ->
            media += player
            players += shadow
        }
        playback = CardPlayback(
            RuntimeEnvironment.getApplication().resources, resource, {}, { ready += it }, { failures++ }
        )
    }

    private fun attach(): SurfaceTexture {
        val texture = SurfaceTexture(0)
        textures += texture
        playback.onSurfaceTextureAvailable(texture, 300, 100)
        return texture
    }

    @After fun release() {
        if (::playback.isInitialized) playback.close()
        textures.forEach { it.release() }
    }

    @Test fun cardChoosesItsOwnThemeWithoutChangingTheApplication() {
        val app = RuntimeEnvironment.getApplication()
        val original = app.resources.configuration.uiMode
        fun path(dark: Boolean): String {
            val value = TypedValue()
            videoResources(app, dark).getValue(video, value, true)
            return value.string.toString()
        }
        assertNotEquals(path(false), path(true))
        assertEquals(original, app.resources.configuration.uiMode)
    }

    @Test fun onlyTheCurrentSurfaceCanStartOrStopPlayback() {
        prepare()
        val first = attach()
        val old = players.single()
        val delayed = checkNotNull(old.onPreparedListener)
        val next = attach()
        assertEquals(ShadowMediaPlayer.State.END, old.state)
        val current = players.last()
        delayed.onPrepared(media.first())
        playback.onSurfaceTextureUpdated(first)
        playback.onSurfaceTextureDestroyed(first)
        assertTrue(ready.isEmpty())
        assertEquals(ShadowMediaPlayer.State.PREPARING, current.state)
        current.invokePreparedListener()
        assertEquals(ShadowMediaPlayer.State.STARTED, current.state)
        repeat(10) { playback.onSurfaceTextureUpdated(next) }
        assertEquals(listOf(true), ready)
        playback.onSurfaceTextureDestroyed(next)
        playback.close()
        assertEquals(ShadowMediaPlayer.State.END, current.state)
        assertEquals(listOf(true, false), ready)
        assertEquals(0, failures)
    }

    @Test fun decoderFailureReleasesPlaybackAndShowsTheStaticCard() {
        prepare()
        val texture = attach()
        val player = players.single()
        player.invokeErrorListener(MediaPlayer.MEDIA_ERROR_UNKNOWN, 0)
        assertEquals(ShadowMediaPlayer.State.END, player.state)
        playback.onSurfaceTextureUpdated(texture)
        assertTrue(ready.isEmpty())
        assertEquals(1, failures)
    }

    @Test fun missingVideoDoesNotCrashOrLeakThePlayer() {
        prepare(0)
        attach()
        assertEquals(1, failures)
        assertEquals(ShadowMediaPlayer.State.END, players.single().state)
    }
}
