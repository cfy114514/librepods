#!/usr/bin/env python3
"""Run current disconnect receiver/publisher code on a controlled JVM event queue."""
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from regression_jvm import between, print_sources, render, run


def collect_sources(here, source, args, build):
    service_path = args.service_source or source / "services/AirPodsService.kt"
    service = service_path.read_text(encoding="utf-8")
    request_prefixes = ("    private class AudioProfileRequest(", "    private data class AudioProfileRequest(")
    if sum(service.count(prefix) for prefix in request_prefixes) != 1:
        raise ValueError("Expected exactly one AudioProfileRequest declaration")
    request_prefix = next(prefix for prefix in request_prefixes if prefix in service)
    request_end = "    private val profileOwnerToken = Any()" if "private val profileOwnerToken" in service else "    private class PendingAudioProfileRecipient("
    request = between(service, request_prefix, request_end)
    receiver = between(service, "        connectionReceiver = object : BroadcastReceiver() {", "        showIslandReceiver = object : BroadcastReceiver() {")
    legacy_registration = "        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {\n            registerReceiver(connectionReceiver"
    registration_start = legacy_registration if legacy_registration in service else (
        "        registerReceiver(connectionReceiver, deviceIntentFilter, RECEIVER_EXPORTED)"
    )
    intent_filter = between(service, "        val deviceIntentFilter = IntentFilter().apply {", registration_start)
    registration = between(service, registration_start, "        // Query connected profiles; discovery alone must not attach control or claim audio.")
    attempt_cleanup = between(service, "        fun closeAttempt(", "        fun isCurrentConnection()")
    sender = between(attempt_cleanup, "            synchronized(BluetoothConnectionManager) {", "\n        }")
    if "pendingAttSocket.get()" in sender:
        sender = "        val pendingAttSocket = AtomicReference(att)\n" + sender
    stale_watch = between(service, "    private fun clearStaleA2dpConnectionReceiver()", "    private fun dispatchProfileCleanup(")
    island_start = "    var islandOpen = false" if "    var islandOpen = false" in service else "    private var islandWindow:"
    popup = between(service, "    var popupShown = false", island_start)
    dispatch = between(service, "                for (request in requests) {", "\n            }\n        } catch (_: java.util.concurrent.CancellationException)")
    revoke = between(service, "    private fun revokeAudioRestore(", "    private fun restoreAudio(")
    revoke = revoke.replace("private fun revokeAudioRestore", "fun revokeAudioRestore", 1)
    finish = ""
    if "    private fun finishControlDisconnection()" in service:
        legacy_end = "    fun disconnectForCD()"
        finish_end = legacy_end if legacy_end in service else "    private fun pauseConnectedProfile(profile: Int)"
        finish = between(service, "    private fun finishControlDisconnection()", finish_end)
    ownership = ("private var ownedControlObservations: ControlObservations? = null\n"
                 "    private var ownedAttSocket: BluetoothSocket? = null\n"
                 "    private var controlObservationGeneration = 0L" if "private fun retireControlObservations()" in finish else
                 "private val ownedControlObservations = AtomicReference<ControlObservations?>()")
    replacements = dict(RECEIVER=receiver, FILTER=intent_filter, REGISTRATION=registration, SENDER=sender, WATCH=stale_watch,
                        POPUP=popup, DISPATCH=dispatch, REVOKE=revoke, FINISH=finish, REQUEST=request, OWNERSHIP=ownership)
    sources = [source / "services/AudioProfileOwnership.kt", source / "services/PendingProfileRequests.kt",
               source / "services/CloseableResourceScope.kt"]
    print_sources(service_path, *sources)
    sources.extend(sorted((here.parent / "service-fixtures").glob("*.kt")))
    generated = build / "DisconnectNotificationRegression.kt"
    generated.write_text(render((here / "DisconnectNotificationRegression.kt.in").read_text(encoding="utf-8"), replacements),
                         encoding="utf-8")
    return [*sources, generated]


if __name__ == "__main__":
    run(__file__, __doc__, "me.kavishdevar.librepods.services.DisconnectNotificationRegressionKt", collect_sources,
        path_options=(("--service-source", "Optional service snapshot for proving an old regression"),))
