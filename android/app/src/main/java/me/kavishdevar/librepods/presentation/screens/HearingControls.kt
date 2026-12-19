package me.kavishdevar.librepods.presentation.screens

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.bluetooth.ATTHandles
import me.kavishdevar.librepods.data.HearingChannel
import me.kavishdevar.librepods.data.HearingSettings
import me.kavishdevar.librepods.data.encodeHearingAidSettings
import me.kavishdevar.librepods.data.encodeTransparencySettings
import me.kavishdevar.librepods.data.parseHearingAidSettingsResponse
import me.kavishdevar.librepods.data.parseTransparencySettingsResponse
import me.kavishdevar.librepods.presentation.components.StyledSlider
import me.kavishdevar.librepods.presentation.components.StyledToggle
import java.io.Serializable

/** The shared controls edit the left channel's tone, noise reduction and boost for both ears. */
internal data class HearingForm(
    val gain: Float = 0.5f,
    val balance: Float = 0.5f,
    val tone: Float = 0.5f,
    val noise: Float = 0f,
    val boost: Boolean = false,
    val leftEq: FloatArray = FloatArray(8),
    val rightEq: FloatArray = FloatArray(8),
    val deviceLeftGain: Float = 0.5f,
    val deviceRightGain: Float = 0.5f,
    val ownVoice: Float = 0.5f,
    val enabled: Boolean = false,
    val initialized: Boolean = false
) : Serializable {
    private companion object {
        // Keep drafts saved by rememberSaveable readable across the packet model change.
        private const val serialVersionUID = -7065737695561194551L
    }

    fun settings(page: HearingPage): HearingSettings {
        val transparency = page == HearingPage.Transparency
        val preserveEarGains = page == HearingPage.Test
        val leftGain = if (preserveEarGains) deviceLeftGain else gain + if (balance < 0f) -balance else 0f
        val rightGain = if (preserveEarGains) deviceRightGain else gain + if (balance > 0f) balance else 0f
        return HearingSettings(
            left = HearingChannel(leftEq, leftGain, tone, boost, noise),
            right = HearingChannel(if (transparency) leftEq else rightEq, rightGain, tone, boost, noise),
            enabled = transparency && enabled, ownVoiceAmplification = if (transparency) null else ownVoice
        )
    }
}

internal enum class HearingPage(val handle: ATTHandles) {
    Adjustments(ATTHandles.HEARING_AID), Test(ATTHandles.HEARING_AID), Transparency(ATTHandles.TRANSPARENCY)
}

internal class HearingDraft(private val state: MutableState<HearingForm>, private val submit: (HearingForm) -> Unit) {
    val value get() = state.value

    fun edit(change: HearingForm.() -> HearingForm) {
        val next = value.change()
        state.value = next
        if (next.initialized) submit(next)
    }

    fun editBand(left: Boolean, index: Int, level: Float) = edit {
        if (left) copy(leftEq = leftEq.copyOf().also { it[index] = level })
        else copy(rightEq = rightEq.copyOf().also { it[index] = level })
    }
}

@Composable
internal fun rememberHearingDraft(
    page: HearingPage,
    read: () -> ByteArray,
    write: (ATTHandles, ByteArray) -> Unit
): HearingDraft {
    val source = read()
    val state = rememberSaveable(page) { mutableStateOf(HearingForm()) }
    val transparency = page == HearingPage.Transparency
    val editor = rememberDeviceSettingsEditor<Pair<ByteArray, HearingForm>> { (original, form) ->
        val settings = form.settings(page)
        val bytes = if (transparency) encodeTransparencySettings(settings) else encodeHearingAidSettings(original, settings)
        if (bytes != null) write(page.handle, bytes)
    }
    LaunchedEffect(source) {
        val current = read()
        val p = if (transparency) parseTransparencySettingsResponse(current) else parseHearingAidSettingsResponse(current)
        if (p == null) {
            editor.discard()
            state.value = HearingForm()
            if (page == HearingPage.Test) Log.w("UpdateHearingTestScreen", "Failed to parse hearing aid settings from notification")
            return@LaunchedEffect
        }
        editor.applyDeviceUpdate {
            val left = p.left
            state.value = if (transparency) {
                Log.d("TransparencySettings", "Initial transparency settings: $p")
                HearingForm(p.netAmplification, p.balance, left.tone, left.noiseReduction,
                    left.conversationBoost, left.eq, enabled = p.enabled, initialized = true)
            } else {
                HearingForm(p.netAmplification, p.balance, left.tone, left.noiseReduction,
                    left.conversationBoost, left.eq, p.right.eq, left.amplification, p.right.amplification,
                    ownVoice = checkNotNull(p.ownVoiceAmplification), initialized = true)
            }
            if (page == HearingPage.Test) Log.d("UpdateHearingTestScreen", "Updated hearing aid settings from notification")
        }
    }
    return HearingDraft(state) { form ->
        // Hearing-aid writes preserve the current packet's header and trailing fields.
        val original = if (transparency) source else read().copyOf()
        editor.userEdited(original to form)
    }
}

@Composable
internal fun HearingControls(draft: HearingDraft, afterAmplification: @Composable () -> Unit = {}) {
    val form = draft.value
    HearingSlider(R.string.amplification, form.gain, { draft.edit { copy(gain = it) } }, startIcon = "􀊥", endIcon = "􀊩")
    afterAmplification()
    HearingSlider(R.string.balance, form.balance, { draft.edit { copy(balance = it) } },
        R.string.left, R.string.right, snapPoints = listOf(-1f, 0f, 1f))
    HearingSlider(R.string.tone, form.tone, { draft.edit { copy(tone = it) } }, R.string.darker, R.string.brighter)
    HearingSlider(R.string.ambient_noise_reduction, form.noise, { draft.edit { copy(noise = it) } },
        R.string.less, R.string.more, range = 0f..1f)
    StyledToggle(
        label = stringResource(R.string.conversation_boost),
        checked = form.boost,
        description = stringResource(R.string.conversation_boost_description),
        onCheckedChange = { draft.edit { copy(boost = it) } }
    )
}

@Composable
private fun HearingSlider(
    label: Int, value: Float, onChange: (Float) -> Unit, startLabel: Int? = null, endLabel: Int? = null,
    startIcon: String? = null, endIcon: String? = null, snapPoints: List<Float> = emptyList(),
    range: ClosedFloatingPointRange<Float> = -1f..1f
) {
    StyledSlider(
        label = stringResource(label), value = value, onValueChange = onChange, valueRange = range,
        startLabel = startLabel?.let { stringResource(it) }, endLabel = endLabel?.let { stringResource(it) },
        startIcon = startIcon, endIcon = endIcon, snapPoints = snapPoints, independent = true
    )
}
