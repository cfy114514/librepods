package me.kavishdevar.librepods.data

import java.util.UUID
import me.kavishdevar.librepods.core.data.StemAction

/** Only public Android actions that can be requested without launcher access. */
enum class SupportedStemShortcut(val id: String) {
    CAMERA("camera"),
    ALARMS("alarms")
}

sealed interface StemShortcutTarget {
    data class App(val packageName: String) : StemShortcutTarget
    data class SystemAction(val action: SupportedStemShortcut) : StemShortcutTarget
}

@kotlinx.serialization.Serializable
enum class StemShortcutSide(val id: String) {
    LEFT("left"), RIGHT("right");

    val targetKey get() = "${id}_long_press_shortcut"
    val actionKey get() = "${id}_long_press_action"
    fun actionKey(press: StemShortcutPress) = "${id}_${press.name.lowercase()}_action"

    companion object {
        fun fromString(value: String?) = entries.firstOrNull { it.id.equals(value, ignoreCase = true) }
    }
}

enum class StemShortcutPress {
    SINGLE_PRESS, DOUBLE_PRESS, TRIPLE_PRESS, LONG_PRESS;

    companion object {
        fun fromString(value: String?) = entries.firstOrNull { it.name == value }
    }
}

/** A small versioned format, never an arbitrary Intent URI or persisted activity component. */
object StemShortcutCodec {
    fun encode(target: StemShortcutTarget): String? = when (target) {
        is StemShortcutTarget.App -> target.packageName.takeIf { it.length in 1..255 }
            ?.let { NativeStemShortcutCodec.encode(it, app = true) }
        is StemShortcutTarget.SystemAction -> NativeStemShortcutCodec.encode(target.action.id, app = false)
    }

    fun decode(value: String?): StemShortcutTarget? {
        if (value == null || value.length > 272) return null
        return when (val target = NativeStemShortcutCodec.classify(value)) {
            NativeStemShortcutCodec.INVALID -> null
            NativeStemShortcutCodec.CAMERA -> StemShortcutTarget.SystemAction(SupportedStemShortcut.CAMERA)
            NativeStemShortcutCodec.ALARMS -> StemShortcutTarget.SystemAction(SupportedStemShortcut.ALARMS)
            else -> StemShortcutTarget.App(value.substring(target))
        }
    }
}

internal object NativeStemShortcutCodec {
    init { System.loadLibrary("librepods_core") }

    const val INVALID = 0
    const val CAMERA = -1
    const val ALARMS = -2

    const val REGISTER = 0
    const val DISCARD = 1
    const val CONSUME = 2
    const val INBOX_SLOT_MASK = 3
    const val INBOX_SLOT_BITS = 2

    const val RESUME = 0
    const val CHANGE_FOCUS = 1
    const val PAUSE = 2
    const val HANDLED = 1
    const val DISPATCH = 8

    external fun encode(value: String, app: Boolean): String?

    /** App records return the positive start offset of the package name. */
    external fun classify(value: String): Int

    /** Removed slot bits occupy the low two bits, followed by the remaining registration order. */
    external fun reduceInbox(order: Int, operation: Int, operand: Int): Int
    external fun advanceWindow(state: Int, event: Int, focused: Boolean): Int
    external fun requestIsFresh(createdAt: Long, now: Long, lifetime: Long): Boolean
}

/** The storage boundary is injectable so persistence and left/right isolation can be tested. */
class StemShortcutStore(
    private val readValue: (String) -> String?,
    private val writeValue: (String, String) -> Boolean,
) {
    fun read(side: StemShortcutSide): StemShortcutTarget? = StemShortcutCodec.decode(readValue(side.targetKey))

    fun write(side: StemShortcutSide, target: StemShortcutTarget): Boolean {
        val encoded = StemShortcutCodec.encode(target) ?: return false
        return writeValue(side.targetKey, encoded)
    }
}

sealed interface StemLaunchRequest {
    data class Target(val target: StemShortcutTarget) : StemLaunchRequest
    data object CurrentAssistant : StemLaunchRequest
    data object AssistIntent : StemLaunchRequest
    data object VoiceCommand : StemLaunchRequest
}

enum class StemLaunchAttempt { REQUESTED_UNCONFIRMED, UNAVAILABLE, FAILED }

enum class StemShortcutResult {
    TARGET_REQUESTED_UNCONFIRMED,
    ASSISTANT_REQUESTED_UNCONFIRMED,
    ASSISTANT_UNAVAILABLE,
    LOCKED,
}

/** A nonthrowing Android launch is a request, not evidence that another UI actually opened. */
fun executeStemShortcut(
    target: StemShortcutTarget?,
    isLocked: Boolean,
    attempt: (StemLaunchRequest) -> StemLaunchAttempt,
): StemShortcutResult {
    if (isLocked) return StemShortcutResult.LOCKED
    fun request(value: StemLaunchRequest): Boolean = try {
        attempt(value) == StemLaunchAttempt.REQUESTED_UNCONFIRMED
    } catch (_: RuntimeException) {
        // A handler may disappear or deny access between resolution and execution.
        false
    }
    if (target != null && request(StemLaunchRequest.Target(target))) {
        return StemShortcutResult.TARGET_REQUESTED_UNCONFIRMED
    }
    for (assistant in listOf(
        StemLaunchRequest.CurrentAssistant,
        StemLaunchRequest.AssistIntent,
        StemLaunchRequest.VoiceCommand,
    )) {
        if (request(assistant)) return StemShortcutResult.ASSISTANT_REQUESTED_UNCONFIRMED
    }
    return StemShortcutResult.ASSISTANT_UNAVAILABLE
}

enum class StemShortcutDelivery { FOREGROUND_REQUEST, NOTIFICATION_REQUEST, UNAVAILABLE }

fun stemShortcutNotificationAllowed(permissionGranted: Boolean, appEnabled: Boolean, channelEnabled: Boolean): Boolean =
    permissionGranted && appEnabled && channelEnabled

data class StemShortcutBinding(
    val side: StemShortcutSide,
    val action: StemAction,
    val target: StemShortcutTarget?,
    val press: StemShortcutPress = StemShortcutPress.LONG_PRESS,
)

fun readStemShortcutBinding(
    side: StemShortcutSide,
    press: StemShortcutPress,
    readValue: (String) -> String?,
): StemShortcutBinding? {
    val action = readValue(side.actionKey(press))?.let(StemAction::fromString)
    if (action != StemAction.DIGITAL_ASSISTANT && action != StemAction.CUSTOM_SHORTCUT) return null
    // This UI configures custom app targets for long press only. Existing assistant mappings retain all press types.
    if (action == StemAction.CUSTOM_SHORTCUT && press != StemShortcutPress.LONG_PRESS) return null
    val target = if (action == StemAction.CUSTOM_SHORTCUT) StemShortcutCodec.decode(readValue(side.targetKey)) else null
    return StemShortcutBinding(side, action, target, press)
}

const val STEM_SHORTCUT_REQUEST_LIFETIME_MS = 60_000L

/** Main-thread requests retain their original owner until the Activity consumes them, at most one per side. */
class StemShortcutRequests(private val newId: () -> String = { UUID.randomUUID().toString() }) {
    class Request internal constructor(
        val id: String,
        val binding: StemShortcutBinding,
        val createdAt: Long,
        private val isSourceCurrent: () -> Boolean,
    ) {
        fun isCurrent(now: Long, currentBinding: (StemShortcutBinding) -> StemShortcutBinding?): Boolean = try {
            isStemShortcutRequestCurrent(binding, currentBinding(binding), createdAt, now) && isSourceCurrent()
        } catch (_: RuntimeException) {
            false // Permission or service ownership can disappear while the request is pending.
        }
    }
    private val pending = arrayOfNulls<Request>(StemShortcutSide.entries.size)
    private var order = 0

    fun register(binding: StemShortcutBinding, createdAt: Long, isSourceCurrent: () -> Boolean): String {
        val request = Request(newId(), binding, createdAt, isSourceCurrent)
        val index = binding.side.ordinal
        val decision = NativeStemShortcutCodec.reduceInbox(order, NativeStemShortcutCodec.REGISTER, 1 shl index)
        order = decision ushr NativeStemShortcutCodec.INBOX_SLOT_BITS
        pending[index] = request
        return request.id
    }

    fun discard(id: String) {
        val matches = matchingSlots(id)
        if (matches != 0) {
            removePending(NativeStemShortcutCodec.reduceInbox(order, NativeStemShortcutCodec.DISCARD, matches))
        }
    }

    fun consume(id: String?, now: Long, currentBinding: (StemShortcutBinding) -> StemShortcutBinding?): Request? {
        if (id == null) return null
        val matches = matchingSlots(id)
        if (matches == 0) return null
        val decision = NativeStemShortcutCodec.reduceInbox(order, NativeStemShortcutCodec.CONSUME, matches)
        val selected = decision and NativeStemShortcutCodec.INBOX_SLOT_MASK
        if (selected == 0) return null
        val request = checkNotNull(pending[selected.countTrailingZeroBits()])
        removePending(decision)
        // Remove before invoking callbacks: replay, recreation, and failed attempts cannot consume twice.
        return request.takeIf { it.isCurrent(now, currentBinding) }
    }

    private fun matchingSlots(id: String): Int {
        var matches = 0
        for (index in pending.indices) if (pending[index]?.id == id) matches = matches or (1 shl index)
        return matches
    }

    private fun removePending(decision: Int) {
        val slots = decision and NativeStemShortcutCodec.INBOX_SLOT_MASK
        order = decision ushr NativeStemShortcutCodec.INBOX_SLOT_BITS
        for (index in pending.indices) if (slots and (1 shl index) != 0) pending[index] = null
    }
}

/** Window focus and resume can arrive in either order. Consume a dispatch only once. */
class StemShortcutDispatchLifecycle(handled: Boolean = false) {
    private var state = if (handled) NativeStemShortcutCodec.HANDLED else 0
    val handled: Boolean get() = state and NativeStemShortcutCodec.HANDLED != 0

    fun onResume(windowFocused: Boolean): Boolean =
        advance(NativeStemShortcutCodec.RESUME, windowFocused)

    fun onFocusChanged(windowFocused: Boolean): Boolean =
        advance(NativeStemShortcutCodec.CHANGE_FOCUS, windowFocused)

    fun onPause() { advance(NativeStemShortcutCodec.PAUSE, windowFocused = false) }

    private fun advance(event: Int, windowFocused: Boolean): Boolean {
        state = NativeStemShortcutCodec.advanceWindow(state, event, windowFocused)
        return state and NativeStemShortcutCodec.DISPATCH != 0
    }
}

/** Retains the source of a packet while its UI work is queued on the main thread. */
class StemShortcutEventGuard(
    private val source: Any,
    private val service: Any,
    private val deviceSession: Long,
    private val peer: String,
) {
    fun isCurrent(
        currentSource: Any?,
        currentService: Any?,
        currentSession: Long,
        currentPeer: String?,
        sourceUsable: Boolean,
    ): Boolean = source === currentSource && service === currentService && deviceSession == currentSession &&
        peer.equals(currentPeer, ignoreCase = true) && sourceUsable
}

fun isStemShortcutRequestCurrent(
    requested: StemShortcutBinding,
    current: StemShortcutBinding?,
    createdAt: Long,
    now: Long,
): Boolean = requested == current &&
    NativeStemShortcutCodec.requestIsFresh(createdAt, now, STEM_SHORTCUT_REQUEST_LIFETIME_MS)

/** A service running in the foreground is not itself a visible activity or a BAL exemption. */
fun deliverStemShortcut(
    activityVisible: Boolean,
    isLocked: Boolean,
    requestForeground: () -> Boolean,
    postNotification: () -> Boolean,
): StemShortcutDelivery {
    if (activityVisible && !isLocked && requestForeground()) return StemShortcutDelivery.FOREGROUND_REQUEST
    return if (postNotification()) StemShortcutDelivery.NOTIFICATION_REQUEST else StemShortcutDelivery.UNAVAILABLE
}
