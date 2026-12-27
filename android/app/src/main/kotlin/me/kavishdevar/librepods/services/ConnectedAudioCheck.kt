package me.kavishdevar.librepods.services

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothProfile.A2DP
import android.bluetooth.BluetoothProfile.HEADSET
import android.content.Context
import androidx.annotation.MainThread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AudioProfileListener
import java.util.concurrent.ConcurrentHashMap

internal enum class AudioCheckStatus { IDLE, CHECKING, NO_AUDIO, NO_SERVICE, INCOMPLETE }

/** A user-initiated inventory of connected audio profiles, independent of startup discovery. */
internal class ConnectedAudioCheck(
    private val main: CoroutineScope,
    private val clock: () -> Long,
    private val connected: (MacAddress, Int, Long) -> Unit
) {
    // The last validity check may run on the binder worker.
    private class Attempt {
        val changed = ConcurrentHashMap.newKeySet<MacAddress>()
        var job: Job? = null
        var deadline: Job? = null
    }
    @Volatile private var active: Attempt? = null
    private val result = MutableStateFlow(AudioCheckStatus.IDLE)
    val status = result.asStateFlow()

    @MainThread fun changed(address: MacAddress) {
        val attempt = active
        if (attempt == null) result.value = AudioCheckStatus.IDLE
        else attempt.changed.add(address)
    }

    @MainThread fun reset() {
        val previous = active
        active = null
        result.value = AudioCheckStatus.IDLE
        previous?.deadline?.cancel()
        previous?.job?.cancel()
    }

    @MainThread fun start(
        read: suspend (Int) -> Set<MacAddress>?,
        inspect: suspend (MacAddress, current: () -> Boolean) -> ControlReport
    ) {
        if (!main.isActive || active != null) return
        val attempt = Attempt()
        active = attempt
        result.value = AudioCheckStatus.CHECKING
        // A binder read can outlive coroutine cancellation. Retire the request
        // independently of it (5 s for profiles, 15 s for discovery, 1 s grace).
        attempt.deadline = main.launch {
            delay(21_000)
            if (active === attempt) {
                active = null
                result.value = AudioCheckStatus.INCOMPLETE
                attempt.job?.cancel()
            }
        }
        attempt.job = main.launch {
            val at = clock()
            val profiles = listOf(A2DP, HEADSET).map { profile ->
                async { profile to safely { withTimeoutOrNull(5_000) { read(profile) } } }
            }.awaitAll()
            ensureActive()
            if (active !== attempt) return@launch
            val peers = mutableSetOf<MacAddress>()
            var incomplete = false
            for ((profile, addresses) in profiles) {
                if (addresses == null) incomplete = true
                for (address in addresses.orEmpty()) {
                    if (address in attempt.changed) {
                        incomplete = true
                        continue
                    }
                    connected(address, profile, at)
                    peers += address
                }
            }
            val answered = peers.map { address ->
                async {
                    val current = { active === attempt && address !in attempt.changed && main.isActive }
                    if (current()) safely { inspect(address, current) }?.takeIf { current() } else null
                }
            }.awaitAll()
            if (active !== attempt) return@launch
            attempt.deadline?.cancel()
            active = null
            result.value = when {
                ControlReport.AVAILABLE in answered -> AudioCheckStatus.IDLE
                incomplete || answered.any { it != ControlReport.NOT_LISTED } -> AudioCheckStatus.INCOMPLETE
                peers.isEmpty() -> AudioCheckStatus.NO_AUDIO
                else -> AudioCheckStatus.NO_SERVICE
            }
        }
    }

    private inline fun <T> safely(action: () -> T): T? = try {
        action()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: RuntimeException) {
        null
    }
}

/** The listener only retains a weak reference to the pending reply. A late proxy is still closed. */
internal suspend fun Context.bondedAudio(
    adapter: BluetoothAdapter,
    profile: Int
): Set<MacAddress>? {
    val reply = CompletableDeferred<Set<MacAddress>?>()
    return try {
        ProfileRead(reply, adapter, profile).bind(this)
        reply.await()
    } finally {
        reply.cancel()
    }
}

private class ProfileRead(
    reply: CompletableDeferred<Set<MacAddress>?>, adapter: BluetoothAdapter, profile: Int
) : AudioProfileListener<CompletableDeferred<Set<MacAddress>?>>(reply, adapter, profile) {
    override fun current(owner: CompletableDeferred<Set<MacAddress>?>) = owner.isActive

    @SuppressLint("MissingPermission")
    override fun use(owner: CompletableDeferred<Set<MacAddress>?>, proxy: BluetoothProfile) {
        owner.complete(proxy.connectedDevices?.filter { it.bondState == BluetoothDevice.BOND_BONDED }
            ?.mapTo(mutableSetOf()) { MacAddress(it.address) })
    }

    override fun rejected(owner: CompletableDeferred<Set<MacAddress>?>) { owner.complete(null) }
    override fun released(owner: CompletableDeferred<Set<MacAddress>?>) { owner.complete(null) }
}
