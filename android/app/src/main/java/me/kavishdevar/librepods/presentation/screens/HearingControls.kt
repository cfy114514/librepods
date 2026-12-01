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
import me.kavishdevar.librepods.data.HearingAidSettings
import me.kavishdevar.librepods.data.TransparencySettings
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
    private val leftGain get() = gain + if (balance < 0f) -balance else 0f
    private val rightGain get() = gain + if (balance > 0f) balance else 0f

    fun hearingAid(preserveEarGains: Boolean) = HearingAidSettings(
        leftEQ = leftEq, rightEQ = rightEq,
        leftAmplification = if (preserveEarGains) deviceLeftGain else leftGain,
        rightAmplification = if (preserveEarGains) deviceRightGain else rightGain,
        leftTone = tone, rightTone = tone, leftConversationBoost = boost, rightConversationBoost = boost,
        leftAmbientNoiseReduction = noise, rightAmbientNoiseReduction = noise,
        netAmplification = if (preserveEarGains) deviceLeftGain + deviceRightGain / 2 else gain,
        balance = if (preserveEarGains) 0.5f + (deviceRightGain - deviceLeftGain) / 2 else balance,
        ownVoiceAmplification = ownVoice
    )

    fun transparency() = TransparencySettings(
        enabled = enabled, leftEQ = leftEq, rightEQ = leftEq,
        leftAmplification = leftGain, rightAmplification = rightGain,
        leftTone = tone, rightTone = tone, leftConversationBoost = boost, rightConversationBoost = boost,
        leftAmbientNoiseReduction = noise, rightAmbientNoiseReduction = noise,
        netAmplification = gain, balance = balance
    )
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
    val state = rememberSaveable { mutableStateOf(HearingForm()) }
    val editor = rememberDeviceSettingsEditor<Pair<ByteArray, HearingForm>> { (original, form) ->
        val bytes = when (page) {
            HearingPage.Transparency -> encodeTransparencySettings(form.transparency())
            else -> encodeHearingAidSettings(original, form.hearingAid(preserveEarGains = page == HearingPage.Test))
        }
        if (bytes != null) write(page.handle, bytes)
    }
    LaunchedEffect(source) {
        val current = read()
        if (page == HearingPage.Transparency) {
            val p = parseTransparencySettingsResponse(current) ?: return@LaunchedEffect
            editor.applyDeviceUpdate {
                Log.d("TransparencySettings", "Initial transparency settings: $p")
                state.value = HearingForm(p.netAmplification, p.balance, p.leftTone, p.leftAmbientNoiseReduction,
                    p.leftConversationBoost, p.leftEQ, enabled = p.enabled, initialized = true)
            }
        } else {
            val p = parseHearingAidSettingsResponse(current)
            if (p != null) editor.applyDeviceUpdate {
                state.value = HearingForm(p.netAmplification, p.balance, p.leftTone, p.leftAmbientNoiseReduction,
                    p.leftConversationBoost, p.leftEQ, p.rightEQ, p.leftAmplification, p.rightAmplification,
                    ownVoice = p.ownVoiceAmplification, initialized = true)
                if (page == HearingPage.Test) Log.d("UpdateHearingTestScreen", "Updated hearing aid settings from notification")
            } else if (page == HearingPage.Test) Log.w("UpdateHearingTestScreen", "Failed to parse hearing aid settings from notification")
        }
    }
    return HearingDraft(state) { form ->
        // Hearing-aid writes preserve the current packet's header and trailing fields.
        val original = if (page == HearingPage.Transparency) source else read().copyOf()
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
