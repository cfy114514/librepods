package me.kavishdevar.librepods.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class SceneSettingStatus { WAITING, APPLIED, FAILED, UNCONFIRMED }
enum class SceneResultDetail {
    QUEUED, WAITING_FOR_DEVICE, DEVICE_REPORTED, NOT_SENT, WRITE_FAILED,
    NO_DEVICE_REPORT, DIFFERENT_VALUE, CONNECTION_CHANGED, SETTING_CHANGED,
    SUPPORT_CHANGED, EARLIER_REQUEST_UNRESOLVED
}
data class SceneSettingResult(val target: SceneValue, val status: SceneSettingStatus, val detail: SceneResultDetail)
data class SceneApplyState(
    val attempt: Long = 0,
    val preset: ScenePresetId? = null,
    val results: List<SceneSettingResult> = emptyList(),
    val isApplying: Boolean = false,
    val connectionChanged: Boolean = false
)

internal data class SceneContext(val peer: String, val selection: Long, val binding: Long, val deviceSession: Long)
internal data class SceneCommand(val attempt: Long, val context: SceneContext, val target: SceneValue)

/**
 * AACP has no transaction IDs. Applied means a fresh device report matched after dispatch;
 * a write or optimistic cache entry alone cannot confirm anything. After an unresolved write,
 * retries of that setting remain unconfirmed on the same connection while this controller lives:
 * a late earlier report cannot be attributed to the retry. A fresh settings ViewModel starts a new
 * history even if the service transport survives; observed values never prove causal acknowledgement.
 * All methods are short and never call transport or user callbacks.
 */
internal class ScenePresetController {
    private class Entry(val command: SceneCommand) {
        var boundary: Long? = null
        var written = false
        var latestSequence = Long.MIN_VALUE
        var reported: Int? = null
        var ambiguous = false
        var result = SceneSettingResult(command.target, SceneSettingStatus.WAITING, SceneResultDetail.QUEUED)
        val active: Boolean get() = result.status == SceneSettingStatus.WAITING
    }
    private var context: SceneContext? = null
    private data class TransportOwner(val peer: String, val binding: Long, val deviceSession: Long)
    private var unresolvedOwner: TransportOwner? = null
    private var attempt = 0L
    private var preset: ScenePresetId? = null
    private val entries = linkedMapOf<SceneSetting, Entry>()
    private val unresolved = mutableSetOf<SceneSetting>()
    private var connectionChanged = false
    private val mutableState = MutableStateFlow(SceneApplyState())
    val state: StateFlow<SceneApplyState> = mutableState

    @Synchronized fun setContext(next: SceneContext?) {
        if (context == next) return
        entries.values.forEach { if (it.active) finishUncertain(it, SceneResultDetail.CONNECTION_CHANGED) }
        if (entries.isNotEmpty()) connectionChanged = true
        context = next
        // A temporarily unavailable selection/permission is not proof of a new connection.
        // Returning to the same live transport must retain ambiguity from earlier writes.
        if (next != null) {
            val owner = TransportOwner(next.peer, next.binding, next.deviceSession)
            if (owner != unresolvedOwner) unresolved.clear()
            unresolvedOwner = owner
        }
        publish()
    }

    @Synchronized fun begin(expectedContext: SceneContext, plan: ScenePresetPlan): List<SceneCommand> {
        if (context != expectedContext || plan.settings.isEmpty()) return emptyList()
        // Replacing a run retires its queued work and callbacks. Dispatched unresolved work is
        // retained in the ambiguity set even though the old result is no longer displayed.
        entries.clear()
        attempt++
        preset = plan.id
        connectionChanged = false
        plan.settings.forEach { target ->
            entries[target.setting] = Entry(SceneCommand(attempt, expectedContext, target))
        }
        publish()
        return entries.values.map { it.command }
    }

    @Synchronized fun isCurrent(command: SceneCommand): Boolean = entry(command)?.active == true

    @Synchronized fun writeStarted(command: SceneCommand, receivedSequence: Long) {
        if (context != command.context) return
        val entry = entry(command)
        if (entry == null || !entry.active) {
            // Retirement can race the gap between the final transport guard and this hook.
            // Such a write can still reach the wire; never let its late report confirm a retry.
            if (entry?.boundary != null) return
            unresolved.add(command.target.setting)
            entries[command.target.setting]?.takeIf { it !== entry && it.boundary != null }?.let { successor ->
                successor.ambiguous = true
                if (successor.result.status == SceneSettingStatus.APPLIED) {
                    finishUncertain(successor, SceneResultDetail.SETTING_CHANGED)
                }
            }
            if (entry != null) {
                entry.boundary = receivedSequence
                entry.result = entry.result.copy(status = SceneSettingStatus.UNCONFIRMED,
                    detail = if (entry.result.detail == SceneResultDetail.NOT_SENT) SceneResultDetail.NO_DEVICE_REPORT else entry.result.detail)
            }
            publish()
            return
        }
        if (entry.boundary != null) return
        entry.boundary = receivedSequence
        entry.ambiguous = command.target.setting in unresolved
        unresolved.add(command.target.setting)
        entry.result = entry.result.copy(detail = SceneResultDetail.WAITING_FOR_DEVICE)
        publish()
    }

    @Synchronized fun writeFinished(command: SceneCommand, success: Boolean) {
        val entry = activeEntry(command) ?: return
        entry.written = success
        applyFeedback(entry, NativeSceneFeedback.writeFinished(success, entry.boundary != null,
            entry.reported == command.target.value, entry.ambiguous))
        publish()
    }

    @Synchronized fun dispatchCompleted(command: SceneCommand) {
        val entry = activeEntry(command) ?: return
        val feedback = entry.finishReason(expired = false)
        if (feedback == NativeSceneFeedback.IGNORED) return
        applyFeedback(entry, feedback)
        publish()
    }

    @Synchronized fun rejected(command: SceneCommand) {
        val entry = activeEntry(command) ?: return
        entry.result = entry.result.copy(status = SceneSettingStatus.FAILED, detail = SceneResultDetail.NOT_SENT)
        publish()
    }

    @Synchronized fun received(reportContext: SceneContext, setting: SceneSetting, value: Int, sequence: Long) {
        if (context != reportContext) return
        val entry = entries[setting]?.takeIf { it.active } ?: return
        val boundary = entry.boundary ?: return
        val feedback = NativeSceneFeedback.receive(boundary, entry.latestSequence, sequence,
            entry.written, value == entry.command.target.value, entry.ambiguous)
        if (feedback == NativeSceneFeedback.IGNORED) return
        entry.latestSequence = sequence
        entry.reported = value
        applyFeedback(entry, feedback)
        publish()
    }

    @Synchronized fun supersede(setting: SceneSetting, reason: SceneResultDetail = SceneResultDetail.SETTING_CHANGED) {
        val entry = entries[setting] ?: return
        // Retained results describe their original connection/selection. An edit now belongs
        // to the current context and cannot revise that earlier attempt's observed outcome.
        if (entry.command.context != context) return
        if (entry.result.status == SceneSettingStatus.FAILED) return
        finishUncertain(entry, reason)
        publish()
    }

    @Synchronized fun retainSupported(supported: Set<SceneSetting>) {
        entries.values.forEach {
            if (it.active && it.command.target.setting !in supported) finishUncertain(it, SceneResultDetail.SUPPORT_CHANGED)
        }
        publish()
    }

    @Synchronized fun expire(expectedAttempt: Long) {
        if (attempt != expectedAttempt) return
        entries.values.filter { it.active }.forEach { entry ->
            applyFeedback(entry, entry.finishReason(expired = true))
        }
        publish()
    }

    private fun entry(command: SceneCommand): Entry? = entries[command.target.setting]?.takeIf {
        context == command.context && it.command == command
    }
    private fun activeEntry(command: SceneCommand): Entry? = entry(command)?.takeIf { it.active }
    private fun Entry.finishReason(expired: Boolean): Int = NativeSceneFeedback.finishReason(
        expired, written, boundary != null, reported != null, ambiguous)

    private fun applyFeedback(entry: Entry, feedback: Int) {
        when (feedback) {
            NativeSceneFeedback.WAITING -> return
            NativeSceneFeedback.WRITE_WITHOUT_DISPATCH -> {
                unresolved.add(entry.command.target.setting)
                finishUncertain(entry, SceneResultDetail.NO_DEVICE_REPORT)
            }
            SceneResultDetail.DEVICE_REPORTED.ordinal -> {
                unresolved.remove(entry.command.target.setting)
                entry.result = entry.result.copy(status = SceneSettingStatus.APPLIED, detail = SceneResultDetail.DEVICE_REPORTED)
            }
            else -> finishUncertain(entry, SceneResultDetail.entries[feedback])
        }
    }
    private fun finishUncertain(entry: Entry, detail: SceneResultDetail) {
        entry.result = entry.result.copy(
            status = if (entry.boundary == null && !entry.written) SceneSettingStatus.FAILED else SceneSettingStatus.UNCONFIRMED,
            detail = detail
        )
    }
    private fun publish() {
        mutableState.value = SceneApplyState(attempt, preset, entries.values.map { it.result },
            entries.values.any { it.active }, connectionChanged)
    }
}

internal object NativeSceneFeedback {
    init { System.loadLibrary("librepods_core") }

    const val IGNORED = -1
    const val WAITING = -2
    const val WRITE_WITHOUT_DISPATCH = -3

    /** Feedback uses SceneResultDetail ordinals for completed decisions. */
    external fun receive(boundary: Long, latest: Long, sequence: Long,
        written: Boolean, reportMatches: Boolean, ambiguous: Boolean): Int

    external fun writeFinished(success: Boolean, dispatched: Boolean, reportMatches: Boolean, ambiguous: Boolean): Int

    external fun finishReason(expired: Boolean, written: Boolean, dispatched: Boolean,
        reported: Boolean, ambiguous: Boolean): Int
}
