package me.kavishdevar.librepods.presentation.overlays

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.annotation.RawRes
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

// Both variants share the same R.raw ID. Open the descriptor from the card's own night mode.
internal fun videoResources(context: Context, dark: Boolean): Resources {
    val override = Configuration().apply {
        uiMode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
    }
    return context.createConfigurationContext(override).resources
}

@Composable
internal fun ProximityVideo(@RawRes video: Int, dark: Boolean, onUnavailable: () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val resources = remember(context, configuration, dark) { videoResources(context, dark) }
    val fallback by rememberUpdatedState(onUnavailable)

    key(video, resources) {
        var ready by remember { mutableStateOf(false) }
        var ratio by remember { mutableFloatStateOf(1050f / 354f) }
        val playback = remember {
            CardPlayback(resources, video, { ratio = it }, { ready = it }, { fallback() })
        }
        // A stalled decoder must not leave a blank card.
        LaunchedEffect(ready) {
            if (!ready) {
                delay(4_000)
                if (!ready) fallback()
            }
        }
        AndroidView(
            modifier = Modifier.fillMaxWidth().aspectRatio(ratio).alpha(if (ready) 1f else 0f),
            factory = { owner ->
                TextureView(owner).apply {
                    isOpaque = false
                    surfaceTextureListener = playback
                }
            },
            onRelease = {
                it.surfaceTextureListener = null
                playback.close()
            }
        )
    }
}

internal class CardPlayback(
    private val resources: Resources,
    @RawRes private val video: Int,
    private val resize: (Float) -> Unit,
    private val ready: (Boolean) -> Unit,
    private val fallback: () -> Unit
) : TextureView.SurfaceTextureListener {
    private var player: MediaPlayer? = null
    private var output: Surface? = null
    private var texture: SurfaceTexture? = null
    private var rendered = false

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        close()
        try {
            val current = MediaPlayer()
            player = current
            texture = st
            val surface = Surface(st)
            output = surface
            val descriptor = resources.openRawResourceFd(video) ?: return fail()
            descriptor.use { current.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            current.setSurface(surface)
            current.setVolume(0f, 0f)
            current.isLooping = true
            current.setOnErrorListener { source, _, _ ->
                if (source === player) fail()
                true
            }
            current.setOnVideoSizeChangedListener { source, w, h ->
                if (source === player && w > 0 && h > 0) resize(w.toFloat() / h)
            }
            current.setOnPreparedListener { source ->
                if (source === player) {
                    try {
                        source.start()
                    } catch (_: IllegalStateException) {
                        fail()
                    }
                }
            }
            current.prepareAsync()
        } catch (_: Exception) {
            fail()
        }
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
        if (texture !== st || rendered) return
        rendered = true
        ready(true)
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) = Unit

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        if (texture === st) close()
        return true
    }

    private fun fail() {
        close()
        fallback()
    }

    fun close() {
        texture = null
        val old = player
        player = null
        old?.release()
        output?.release()
        output = null
        if (rendered) ready(false)
        rendered = false
    }
}
