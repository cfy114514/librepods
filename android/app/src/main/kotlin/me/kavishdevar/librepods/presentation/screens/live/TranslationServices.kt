package me.kavishdevar.librepods.presentation.screens.live

import android.content.Intent
import android.provider.Settings
import android.view.translation.TranslationManager
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem

@Composable
internal fun TranslationServices(loading: Boolean, refresh: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun open(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(context, R.string.translation_settings_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
    }
    StyledList(title = stringResource(R.string.translation_tools)) {
        styledListItem(contentText = stringResource(R.string.translation_refresh), enabled = !loading, onClick = refresh)
        styledListItem(contentText = stringResource(R.string.translation_model_settings), onClick = {
            open {
                val intent = withContext(Dispatchers.IO) {
                    context.getSystemService(TranslationManager::class.java)?.onDeviceTranslationSettingsActivityIntent
                }
                checkNotNull(intent).send()
            }
        })
        styledListItem(contentText = stringResource(R.string.translation_voice_settings), onClick = {
            open { context.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
        })
        styledListItem(contentText = stringResource(R.string.translation_tts_settings), onClick = {
            open { context.startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
        })
    }
}
