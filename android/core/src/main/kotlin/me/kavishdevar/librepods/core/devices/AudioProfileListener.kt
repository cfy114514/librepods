package me.kavishdevar.librepods.core.devices

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import java.lang.ref.WeakReference

/**
 * One request to the system for a profile proxy. Android can keep this
 * listener indefinitely, including while the radio is off. Subclasses must
 * store only request identifiers. The owner holds callbacks and device state.
 *
 * Binder calls and proxy release run on IO even if the request is retired
 * before delivery. [current] can be called off the main thread.
 */
abstract class AudioProfileListener<T : Any>(
    owner: T,
    private val adapter: BluetoothAdapter,
    protected val requested: Int
) : BluetoothProfile.ServiceListener {
    private val recipient = WeakReference(owner)
    private val delivered = mutableListOf<WeakReference<BluetoothProfile>>()
    private var claimed = false

    protected abstract fun current(owner: T): Boolean
    protected abstract fun use(owner: T, proxy: BluetoothProfile)
    protected open fun rejected(owner: T) = Unit
    protected open fun released(owner: T) = Unit

    fun bind(context: Context) {
        val app = context.applicationContext
        io.execute {
            val owner = recipient.get() ?: return@execute
            if (!current(owner)) return@execute
            try {
                if (!adapter.getProfileProxy(app, this, requested)) reject()
            } catch (e: RuntimeException) {
                reject()
                Log.w(TAG, "Profile unavailable: ${e.javaClass.simpleName}")
            }
        }
    }

    private fun reject() {
        synchronized(this) {
            if (claimed) return
            claimed = true
        }
        recipient.get()?.let(::rejected)
    }

    final override fun onServiceDisconnected(profile: Int) = reject()

    final override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
        val first = synchronized(this) {
            if (delivered.any { it.get() === proxy }) return
            delivered.removeAll { it.get() == null }
            delivered.add(WeakReference(proxy))
            val available = !claimed
            claimed = true
            available
        }
        io.execute {
            val owner = if (first) recipient.get() else null
            try {
                if (owner != null && current(owner)) {
                    if (profile == requested) use(owner, proxy) else rejected(owner)
                }
            } catch (e: RuntimeException) {
                Log.w(TAG, "Profile operation failed: ${e.javaClass.simpleName}")
            } finally {
                try {
                    adapter.closeProfileProxy(profile, proxy)
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Could not release audio profile: ${e.javaClass.simpleName}")
                } finally {
                    if (owner != null) released(owner)
                }
            }
        }
    }

    private companion object {
        const val TAG = "AudioProfileListener"
        val io = Dispatchers.IO.asExecutor()
    }
}
