package me.kavishdevar.librepods.shortcuts

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.StemPressType
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.BaseCapability
import me.kavishdevar.librepods.core.devices.CameraGesture
import me.kavishdevar.librepods.services.LibrePodsAccessibilityService
import me.kavishdevar.librepods.utils.NativeCameraShortcut
import me.kavishdevar.librepods.utils.sendCameraKey
import java.util.concurrent.atomic.AtomicBoolean

private val systemCameras = setOf(
    "com.google.android.GoogleCamera", "com.sec.android.app.camera", "com.android.camera",
    "com.oppo.camera", "com.motorola.camera2", "org.codeaurora.snapcam"
)

internal fun validCameraPackage(value: String): Boolean =
    value.length in 3..255 && NativeCameraShortcut.validPackage(value)

internal fun AirPodsModel.supportsCameraRemote() = !BuildConfig.PLAY_BUILD && this != AirPodsModel.UNKNOWN &&
    BaseCapability.STEM_CONFIG in AirPodsSpecs.getSpec(this).baseCapabilities

internal fun AppleSettings.matchesCamera(packageName: String): Boolean =
    cameraGesture != CameraGesture.OFF && (packageName in systemCameras ||
        (packageName == cameraPackage && validCameraPackage(packageName)))

/** Identity distinguishes two visits to the same camera. Never keep unrelated window names. */
internal class CameraWindow(val packageName: String, val enteredAt: Long)

internal fun AppleSettings.cameraPress(window: CameraWindow?): StemPressType? {
    if (window == null || !matchesCamera(window.packageName)) return null
    return when (cameraGesture) {
        CameraGesture.SINGLE_PRESS -> StemPressType.SINGLE_PRESS
        CameraGesture.LONG_PRESS -> StemPressType.LONG_PRESS
        CameraGesture.OFF -> null
    }
}

internal data class RawGestures(val single: Boolean, val long: Boolean)

internal fun AppleSettings.reporting(paid: Boolean, camera: StemPressType?): RawGestures {
    val shortcuts = paid && (leftLongPressAction != StemAction.CYCLE_listening_mode_MODES ||
        rightLongPressAction != StemAction.CYCLE_listening_mode_MODES ||
        leftListeningMask != null || rightListeningMask != null)
    return RawGestures(camera == StemPressType.SINGLE_PRESS, shortcuts || camera == StemPressType.LONG_PRESS)
}

internal fun Context.isUnlockedAndInteractive(): Boolean =
    getSystemService(PowerManager::class.java).isInteractive && !getSystemService(KeyguardManager::class.java).isKeyguardLocked

internal class CameraShutter(
    private val now: () -> Long,
    private val send: (() -> Boolean) -> Boolean
) {
    private val busy = AtomicBoolean(false)

    // Null is a stale or concurrent press. Only a current failed command needs user feedback.
    fun capture(window: CameraWindow, receivedAt: Long, current: () -> Boolean): Boolean? {
        if (receivedAt < window.enteredAt || now() - receivedAt !in 0..750 || !busy.compareAndSet(false, true)) return null
        return try {
            fun allowed() = now() - receivedAt in 0..4_000 && current()
            if (!allowed()) return null
            val sent = try {
                send(::allowed)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            sent.takeIf { allowed() }
        } finally {
            busy.set(false)
        }
    }
}

private val shutter = CameraShutter(SystemClock::elapsedRealtime, ::sendCameraKey)

internal suspend fun Context.takePicture(window: CameraWindow, receivedAt: Long, current: () -> Boolean) {
    val keyguard = getSystemService(KeyguardManager::class.java)
    val power = getSystemService(PowerManager::class.java)
    fun active() = current() && LibrePodsAccessibilityService.cameraWindow.value === window &&
        power.isInteractive && !keyguard.isKeyguardLocked
    val sent = runInterruptible(Dispatchers.IO) { shutter.capture(window, receivedAt, ::active) }
    if (sent == false) withContext(Dispatchers.Main.immediate) {
        if (active()) Toast.makeText(this@takePicture, R.string.camera_remote_failed, Toast.LENGTH_SHORT).show()
    }
}
