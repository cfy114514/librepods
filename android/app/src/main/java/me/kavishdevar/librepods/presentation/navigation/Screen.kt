package me.kavishdevar.librepods.presentation.navigation

import androidx.annotation.StringRes
import androidx.navigation3.runtime.NavKey
import me.kavishdevar.librepods.R
import kotlinx.serialization.Serializable

@Serializable
sealed interface Screen: NavKey {
    val showTopBar: Boolean
        get() = this != Onboarding && this != ReleaseNotes

    /** The resource is resolved by Compose so titles follow configuration and language changes. */
    abstract class WithTitle(@get:StringRes val titleResource: Int = 0)

    @Serializable
    data object Onboarding : Screen

    @Serializable
    data object AirPodsSettings: Screen

    @Serializable
    data object Rename : WithTitle(R.string.name), Screen

    @Serializable
    data object AppSettings : WithTitle(R.string.settings), Screen

    @Serializable
    data object Troubleshooting : WithTitle(R.string.troubleshooting), Screen

    @Serializable
    data object HeadTracking : WithTitle(R.string.head_tracking), Screen

    @Serializable
    data object Accessibility : WithTitle(R.string.accessibility), Screen

    @Serializable
    data object TransparencyCustomization : WithTitle(R.string.customize_transparency_mode), Screen

    @Serializable
    data object HearingAid : WithTitle(R.string.hearing_aid), Screen

    @Serializable
    data object HearingAidAdjustments : WithTitle(R.string.adjustments), Screen

    @Serializable
    data object AdaptiveStrength : WithTitle(R.string.customize_adaptive_audio), Screen

    @Serializable
    data object CameraControl : WithTitle(R.string.camera_control), Screen

    @Serializable
    data object OpenSourceLicenses : WithTitle(R.string.open_source_licenses), Screen

    @Serializable
    data object UpdateHearingTest : WithTitle(R.string.update_hearing_test), Screen

    @Serializable
    data object VersionInfo : WithTitle(R.string.version), Screen

    @Serializable
    data object HearingProtection : WithTitle(R.string.hearing_protection), Screen

    @Serializable
    data object Purchase : WithTitle(R.string.unlock_advanced_features), Screen

    @Serializable
    data object Equalizer : WithTitle(R.string.equalizer), Screen

    @Serializable
    data class LongPress(
        val bud: String
    ): Screen

    @Serializable
    data class CallControl(
        val action: String
    ): Screen

    @Serializable
    data object MicrophoneSettings : WithTitle(R.string.microphone_mode), Screen

    @Serializable
    data object LiveListen : WithTitle(R.string.live_listen), Screen

    @Serializable
    data object BatteryHistory : WithTitle(R.string.battery_history), Screen

    @Serializable
    data object LiveTranslation : WithTitle(R.string.live_translation), Screen

    @Serializable
    data object ReleaseNotes : Screen
}
