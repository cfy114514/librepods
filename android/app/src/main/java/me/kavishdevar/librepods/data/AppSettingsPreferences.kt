package me.kavishdevar.librepods.data

import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.kavishdevar.librepods.utils.KeyedWorkSession

internal enum class AppSetting(val nameInPreferences: String, val default: Any) {
    PHONE_BATTERY("show_phone_battery_in_widget", false),
    PAUSE_CONVERSATION("conversational_awareness_pause_music", false),
    RELATIVE_VOLUME("relative_conversational_awareness_volume", true),
    DISCONNECT_UNWORN("disconnect_when_not_wearing", false),
    TAKEOVER_DISCONNECTED("takeover_when_disconnected", false),
    TAKEOVER_IDLE("takeover_when_idle", false),
    TAKEOVER_MUSIC("takeover_when_music", false),
    TAKEOVER_CALL("takeover_when_call", false),
    TAKEOVER_RINGING("takeover_when_ringing_call", false),
    TAKEOVER_MEDIA("takeover_when_media_start", false),
    ALTERNATE_HEAD("use_alternate_head_tracking_packets", true),
    VOLUME("conversational_awareness_volume", 43),
    CAMERA_PACKAGE("custom_camera_package", ""),
    CONNECTION("connection_successful", false),
    BOTTOM_POPUP("show_bottom_sheet_popup", true),
    ISLAND_POPUP("show_island_popup", true),
    MATERIAL("m3e_enabled", true),
    PREMIUM_EXPIRY("premium_expiry_time", 0L),
    FOSS_UPGRADED("foss_upgraded", false);

    companion object {
        fun snapshot(raw: Map<String, *>): Map<AppSetting, Any> = entries.associateWith { key ->
            val value = raw[key.nameInPreferences] ?: key.default
            require(key.default.javaClass.isInstance(value)) { "Wrong preference type: ${key.nameInPreferences}" }
            if (key == VOLUME) (value as Int).coerceIn(0, 100) else value
        }
    }
}

internal interface AppSettingsPreferenceBackend {
    fun read(): Map<AppSetting, Any>
    fun write(changes: Map<AppSetting, Any?>): Boolean
    fun register(listener: () -> Unit)
    fun unregister(listener: () -> Unit)
}

internal data class AppSettingsPreferenceState(
    val values: Map<AppSetting, Any>? = null, val readVersion: Long = 0,
    val readFailed: Boolean = false, val failedWrites: Set<Int> = emptySet()
) { val failed: Boolean get() = readFailed || failedWrites.isNotEmpty() }

/** Shared bounded IO work; accepted writes survive the last UI subscriber leaving. */
internal class AppSettingsPreferences(
    dispatcher: CoroutineDispatcher, backend: () -> AppSettingsPreferenceBackend
) : Closeable {
    private inner class Write(val bucket: Int, val changes: Map<AppSetting, Any?>) : () -> Unit {
        override fun invoke() = write(this)
    }
    private val lock = Any()
    private val backend by lazy(backend)
    private var subscriberCount = 0
    private val desired = mutableMapOf<Int, Write>()
    private var readVersion = 0L
    private var closed = false
    // Registration and SDK operations are only accessed by this serial worker.
    private var registered = false
    private val mutableState = MutableStateFlow(AppSettingsPreferenceState())
    val state = mutableState.asStateFlow()
    private val listener: () -> Unit = { refresh() }
    private val worker = KeyedWorkSession<Int, () -> Unit>(WORK_KEYS, dispatcher) { it() }
    private val maintenance = ::maintain
    private val observed get() = !closed && subscriberCount > 0 // Read under lock.

    internal class Subscription internal constructor(
        private val parent: AppSettingsPreferences, val minimumReadVersion: Long
    ) : Closeable {
        private val closed = AtomicBoolean()
        fun refresh() { if (!closed.get()) parent.refresh() }
        fun retry() { if (!closed.get()) parent.retry() }
        override fun close() { if (closed.compareAndSet(false, true)) parent.unsubscribe() }
    }

    fun subscribe(): Subscription {
        val version = synchronized(lock) { check(!closed); subscriberCount++; ++readVersion }
        offerRead(version)
        return Subscription(this, version)
    }

    fun set(key: AppSetting, value: Any?): Boolean {
        require(key in USER_KEYS)
        validate(key, value)
        return offerWrite(key.ordinal, mapOf(key to value))
    }

    /** Premium migration/cleanup keeps its original atomic two-key edit. */
    fun setPremium(changes: Map<AppSetting, Any?>): Boolean {
        require(changes.isNotEmpty() && changes.keys.all { it in PREMIUM_KEYS })
        changes.forEach(::validate)
        return offerWrite(PREMIUM_BUCKET, changes)
    }

    private fun offerWrite(bucket: Int, changes: Map<AppSetting, Any?>, retryOf: Write? = null): Boolean {
        val request = synchronized(lock) {
            if (closed) return false
            val current = desired[bucket]
            if (retryOf != null && current !== retryOf) return false
            if (retryOf == null && bucket !in mutableState.value.failedWrites) {
                if (current?.changes == changes) return true
                val saved = mutableState.value.values
                if (current == null && saved != null && changes.all { (key, value) -> saved[key] == (value ?: key.default) }) return true
            }
            Write(bucket, changes.toMap()).also {
                desired[bucket] = it
                mutableState.value = mutableState.value.copy(values = mutableState.value.values?.let(::overlay))
            }
        }
        return worker.offerIf(bucket, request) { synchronized(lock) { !closed && desired[bucket] === request } }
    }

    private fun refresh() {
        val version = synchronized(lock) { if (!observed) return; ++readVersion }
        offerRead(version)
    }
    private fun offerRead(version: Long) {
        worker.offerIf(READ_BUCKET, { read(version) }) {
            synchronized(lock) { observed && readVersion == version }
        }
    }
    private fun retry() {
        val writes = synchronized(lock) { if (closed) return; desired.values.toList() }
        writes.forEach { offerWrite(it.bucket, it.changes, retryOf = it) }
        refresh()
    }
    private fun unsubscribe() {
        val empty = synchronized(lock) { closed || --subscriberCount == 0 }
        if (empty) worker.offer(MAINTAIN_BUCKET, maintenance)
    }

    private fun read(version: Long) {
        try {
            if (synchronized(lock) { !observed }) return
            if (!registered) {
                try { backend.register(listener); registered = true }
                catch (error: Exception) { runCatching { backend.unregister(listener) }; throw error }
            }
            if (synchronized(lock) { !observed }) { maintain(); return }
            val values = backend.read()
            publishRead(version) { it.copy(values = overlay(values), readVersion = version, readFailed = false) }
        } catch (_: Exception) {
            publishRead(version) { it.copy(readFailed = true) }
        }
    }

    private inline fun publishRead(version: Long, update: (AppSettingsPreferenceState) -> AppSettingsPreferenceState) {
        synchronized(lock) {
            if (observed && version == readVersion) mutableState.value = update(mutableState.value)
        }
    }
    private fun write(request: Write) {
        if (synchronized(lock) { closed || desired[request.bucket] !== request }) return
        try {
            check(backend.write(request.changes)) { "Preference commit failed" }
            val version = synchronized(lock) { readVersion }
            val values = backend.read()
            synchronized(lock) {
                if (closed) return
                if (desired[request.bucket] === request) desired.remove(request.bucket)
                mutableState.value = mutableState.value.copy(
                    values = if (version == readVersion) overlay(values) else mutableState.value.values?.let(::overlay),
                    failedWrites = if (desired[request.bucket] == null) mutableState.value.failedWrites - request.bucket else mutableState.value.failedWrites)
            }
        } catch (_: Exception) {
            synchronized(lock) {
                if (!closed && desired[request.bucket] === request)
                    mutableState.value = mutableState.value.copy(failedWrites = mutableState.value.failedWrites + request.bucket)
            }
        }
    }
    private fun overlay(values: Map<AppSetting, Any>): Map<AppSetting, Any> {
        if (desired.isEmpty()) return values.toMap()
        val merged = values.toMutableMap()
        for (request in desired.values) {
            for ((key, value) in request.changes) merged[key] = value ?: key.default
        }
        return if (merged.size > 1) merged else merged.toMap()
    }
    private fun maintain() {
        if (synchronized(lock) { !observed } && registered) {
            backend.unregister(listener)
            registered = false
        }
        if (synchronized(lock) { closed }) worker.close()
    }
    override fun close() {
        synchronized(lock) { if (closed) return; closed = true; desired.clear() }
        worker.offer(MAINTAIN_BUCKET, maintenance)
    }

    companion object {
        private val PREMIUM_KEYS = setOf(AppSetting.PREMIUM_EXPIRY, AppSetting.FOSS_UPGRADED)
        private val USER_KEYS = AppSetting.entries.toSet() - PREMIUM_KEYS - AppSetting.CONNECTION
        private val PREMIUM_BUCKET = AppSetting.entries.size
        private val READ_BUCKET = PREMIUM_BUCKET + 1
        private val MAINTAIN_BUCKET = READ_BUCKET + 1
        private val WORK_KEYS = USER_KEYS.map { it.ordinal }.toSet() + setOf(PREMIUM_BUCKET, READ_BUCKET, MAINTAIN_BUCKET)
        private fun validate(key: AppSetting, value: Any?) {
            require(value == null || key.default.javaClass.isInstance(value))
            if (key == AppSetting.VOLUME && value != null) require(value as Int in 0..100)
        }
    }
}
