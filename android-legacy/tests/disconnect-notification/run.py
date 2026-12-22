#!/usr/bin/env python3
"""Run current disconnect receiver/publisher code on a controlled JVM event queue."""
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from regression_jvm import between, print_sources, render, run
from regression_sources import battery_identity_source


def ownership_requires_rust(source):
    ownership = source / "services/AudioProfileOwnership.kt"
    return "NativeAudioProfileOwnership" in ownership.read_text(encoding="utf-8")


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
    bound_control = "private fun retireControlObservations()" in finish
    bound_att = bound_control and "var att: BluetoothSocket? = null" in service
    ownership = (
        "private var ownedControlObservations: ControlObservations? = null\n"
        + ("" if bound_att else "    private var ownedAttSocket: BluetoothSocket? = null\n")
        + "    private var controlObservationGeneration = 0L"
        if bound_control else "private val ownedControlObservations = AtomicReference<ControlObservations?>()"
    )
    own_sockets = ("ownedControlObservations = binding\n        binding.att = att" if bound_att else
                   "ownedControlObservations = binding\n        ownedAttSocket = att" if bound_control else
                   "ownedControlObservations.set(binding)")
    owns_att = "ownedControlObservations?.att" if bound_att else "ownedAttSocket" if bound_control else "null"
    changed_peer = "    private fun retireControlForChangedPeer()"
    exercises_peer = changed_peer in service
    retire_peer = (between(service, changed_peer, "    val earDetectionNotification")
                   if exercises_peer else "private fun retireControlForChangedPeer() = Unit")
    selected_peer = (between(service, "    private fun selectedPeer()", "    fun startHeadTracking()")
                     if exercises_peer else "")
    explicit_start = "    fun disconnectAirPods() {"
    explicit_end = "        retiredAtt?.let { attManager.detachReader(it) }"
    exercises_explicit = explicit_start in service and explicit_end in service
    explicit_retire = (between(service, explicit_start, explicit_end) + "\n    }"
                       if exercises_explicit else "fun disconnectAirPods() = Unit")
    bound_attempt = "fun closeAttempt(binding: ControlObservations?" in attempt_cleanup
    attempt_retire = (attempt_cleanup + "\n        closeAttempt(binding, notifyDisconnect = true)"
                      if bound_attempt else "sourceDisconnect(socket, att)")
    replacements = dict(RECEIVER=receiver, FILTER=intent_filter, REGISTRATION=registration, SENDER=sender, WATCH=stale_watch,
                        POPUP=popup, DISPATCH=dispatch, REVOKE=revoke, FINISH=finish, REQUEST=request, OWNERSHIP=ownership,
                        OWN_SOCKETS=own_sockets, OWNS_ATT=owns_att, RETIRE_PEER=retire_peer, SELECTED_PEER=selected_peer,
                        EXPLICIT_RETIRE=explicit_retire, ATTEMPT_RETIRE=attempt_retire,
                        EXERCISES_BINDINGS=str(bound_control).lower(), EXERCISES_PEER=str(exercises_peer).lower(),
                        EXERCISES_EXPLICIT=str(exercises_explicit).lower(), BOUND_ATTEMPT=str(bound_attempt).lower())
    sources = [source / "services/AudioProfileOwnership.kt", source / "services/PendingProfileRequests.kt",
               source / "services/CloseableResourceScope.kt"]
    identity_path = source / "data/BatteryHistory.kt"
    print_sources(service_path, *sources, *([identity_path] if exercises_peer else []))
    if exercises_peer:
        sources.append(battery_identity_source(identity_path, build))
    sources.extend(sorted((here.parent / "service-fixtures").glob("*.kt")))
    generated = build / "DisconnectNotificationRegression.kt"
    generated.write_text(render((here / "DisconnectNotificationRegression.kt.in").read_text(encoding="utf-8"), replacements),
                         encoding="utf-8")
    return [*sources, generated]


if __name__ == "__main__":
    run(__file__, __doc__, "me.kavishdevar.librepods.services.DisconnectNotificationRegressionKt", collect_sources,
        requires_rust=ownership_requires_rust,
        path_options=(("--service-source", "Optional service snapshot for proving an old regression"),))
