package me.kavishdevar.librepods.core.data.heartrate

import kotlin.time.Instant
import me.kavishdevar.librepods.core.data.apple.BuddyState
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.BaseCapability

fun AirPodsModel.supportsHeartRate() = this != AirPodsModel.UNKNOWN &&
    BaseCapability.HRM in AirPodsSpecs.getSpec(this).baseCapabilities

private val validBpm = 1..254

val AppleState.liveHeartRate: HeartRateSample?
    get() = currentHeartRate?.takeIf { hrmState == BuddyState.ACTIVE && it.bpm in validBpm }

internal fun AppleState.withHeartRateReport(payload: ByteArray, now: Instant, received: Long): AppleState {
    if (hrmState == BuddyState.INACTIVE || payload.size != 18 || payload[17].toInt() != 0) return this
    val bpm = payload[1].toInt() and 0xff
    if (bpm !in validBpm) return this
    return copy(hrmState = BuddyState.ACTIVE, currentHeartRate = HeartRateSample(bpm, now, received))
}

internal fun AppleState.expireHeartRate(expected: HeartRateSample): AppleState =
    if (hrmState == BuddyState.ACTIVE && currentHeartRate === expected) {
        copy(hrmState = BuddyState.WAITING, currentHeartRate = null)
    } else this

fun AppleState.alertSample(settings: AppleSettings, connected: Boolean): HeartRateSample? =
    liveHeartRate?.takeIf { sample ->
        connected && settings.hrmAlertEnabled &&
            sample.bpm > settings.hrmAlertThreshold.coerceIn(120, 200)
    }
