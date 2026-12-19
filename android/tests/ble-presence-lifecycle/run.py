#!/usr/bin/env python3
"""Run actual BLE expiry, audio takeover and profile dispatch code without Android."""
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from regression_jvm import between, print_sources, render, run
from regression_sources import battery_identity_source, ble_manager_sources, virtual_time_sources


def function(text, marker):
    """Extract a complete block declaration, rejecting ambiguous source boundaries."""
    if text.count(marker) != 1:
        raise ValueError(f"Expected one declaration: {marker!r}")
    start = text.index(marker)
    annotation = "    @Synchronized\n"
    if text[:start].endswith(annotation): start -= len(annotation)
    depth, parentheses, pos, state, body = 0, 0, start, "code", False
    while pos < len(text):
        char, pair = text[pos], text[pos:pos + 2]
        if state == "line":
            if char == "\n": state = "code"
        elif state == "comment":
            if pair == "*/": state, pos = "code", pos + 1
        elif state in ('"', "'"):
            if char == "\\": pos += 1
            elif char == state: state = "code"
        elif pair == "//": state, pos = "line", pos + 1
        elif pair == "/*": state, pos = "comment", pos + 1
        elif char in ('"', "'"): state = char
        elif not body and char == "(": parentheses += 1
        elif not body and char == ")": parentheses -= 1
        elif char == "{" and (body or parentheses == 0):
            body = True
            depth += 1
        elif body and char == "}":
            depth -= 1
            if depth == 0: return text[start:pos + 1]
        pos += 1
    raise ValueError(f"Unterminated declaration: {marker!r}")


def collect_sources(here, source, args, build):
    source = source / "services"
    service_path = args.service_source or source / "AirPodsService.kt"
    ownership_path = args.ownership_source or source / "AudioProfileOwnership.kt"
    sources = [ownership_path, args.queue_source or source / "PendingProfileRequests.kt",
               source / "ConnectionAttempts.kt", source / "CloseableResourceScope.kt", source / "HeadTrackingSession.kt"]
    service = service_path.read_text(encoding="utf-8")
    if "planTakeoverRequest(" in service:
        sources.append(source / "TakeoverPlan.kt")
    deadline_marker = "    private val audioConnectDeadline = serviceResources.track(AudioConnectDeadline(audioProfileOwnership, serviceScope))"
    if "private val audioConnectDeadline" in service:
        if service.count(deadline_marker) != 1: raise ValueError("Audio deadline initializer changed")
        sources.append(args.deadline_source or source / "AudioConnectDeadline.kt")
    receiver = function(service, "    private val bluetoothReceiver = object : BroadcastReceiver()")
    adapter_marker = "            if (action == BluetoothAdapter.ACTION_STATE_CHANGED) {"
    adapter = ""
    if args.service_source is None or adapter_marker in receiver:
        adapter = between(receiver, "            val action = intent.action ?: return",
                          "            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)")
        if receiver.index(adapter_marker) > receiver.index("intent.getParcelableExtra("):
            raise ValueError("Device extraction would drop adapter state broadcasts")
    replacements = {
        "DEADLINE_FIELD": deadline_marker if "private val audioConnectDeadline" in service else "",
        "PROFILE_TYPE": between(service, "    private enum class AudioProfileAction",
                                "    private val profileOwnerToken = Any()" if "private val profileOwnerToken" in service
                                else "    private class PendingAudioProfileRecipient("),
        "PROFILE_QUEUE": between(service, "    private val profileRequests = serviceResources.track(", "    private val batteryWidgetUpdates ="),
        "LISTENER": function(service, "    private val bleStatusListener = object : BLEManager.AirPodsStatusListener {"),
        "NOTIFICATION": function(service, "    fun updateNotificationContent("),
        "DEVICE_NAME": between(service, "    private val deviceName get()", "    private val cameraAction get()") if "    private val deviceName get()" in service else "",
        "SELECTED_PEER": between(service, "    private fun selectedPeer()", "    fun startHeadTracking()") if "    private fun selectedPeer()" in service else "",
        "ADAPTER": adapter,
        "TAKEOVER_TYPE": between(service, "    private enum class TakeoverAction", "    private val takeoverGeneration = AtomicLong()"),
        "TAKEOVER": between(service, "    fun takeOver(", "    @SuppressLint(\"MissingPermission\")\n    private fun performTakeover("),
        "CONNECT_TAKEOVER": function(service, "    private fun connectAudioForTakeover("),
        "SAVED_RECONNECT": function(service, "    fun reconnectFromSavedMac()"),
        "CONNECT": function(service, "    private fun connectAudioProfiles("),
        "PROFILE_OFFER": between(service, "    private fun withAudioProfile(", "    private fun acquireAudioProfile("),
        "PROFILE_DISPATCH": between(service, "                for (request in requests) {", "\n            }\n        } catch (_: java.util.concurrent.CancellationException)"),
        "PROFILE_FINISH": function(service, "            onFinished = {").replace("onFinished =", "val onFinished =", 1),
        "AUDIO_VALID": between(service, "    @SuppressLint(\"MissingPermission\")\n    private fun audioOperationValid(", "    fun disconnectAudio("),
        "DISCONNECT_AUDIO": function(service, "    fun disconnectAudio("),
        "REVOKE": function(service, "    private fun revokeAudioRestore("),
        "RETIRE": function(service, "    private fun finishControlDisconnection()"),
        "WATCH": between(service, "    private fun clearStaleA2dpConnectionReceiver()", "    private fun dispatchProfileCleanup("),
    }
    # These helpers are absent in the regression snapshot. Their callers are always
    # extracted from that same snapshot; no test-side replacement fixes old behavior.
    replacements["PRESENCE_HELPERS"] = "\n".join(
        function(service, marker) for marker in (
            "    private fun expireBlePresence()", "    private fun clearConnectionNotification()"
        ) if marker in service
    )
    sources.extend(virtual_time_sources(here))
    identity_path = source.parent / "data/BatteryHistory.kt"
    sources.extend(ble_manager_sources(source.parent, here.parent))
    print_sources(service_path, identity_path, *sources)
    sources.extend(sorted((here.parent / "service-fixtures").glob("*.kt")))
    content = render((here / "BlePresenceLifecycleRegression.kt.in").read_text(encoding="utf-8"), replacements)
    publication_source = between(service, "            // Publish AACP without waiting for the optional hearing-feature channel.",
                                 "            serviceResources.ensureOpen()")
    bound_socket = "val received = connectionAttempts.whileCurrent" in publication_source
    bound_att = bound_socket and "var att: BluetoothSocket? = null" in service
    optional_marker = "                    publish = { attached ->"
    exercises_optional = bound_socket and optional_marker in service and "    private inline fun currentSocketPeer(" in service
    optional_publish = (function(service, optional_marker).replace(
        "publish =", "val publish: (BluetoothSocket) -> Boolean =", 1)
        if exercises_optional else "val publish: (BluetoothSocket) -> Boolean = { error(\"No optional publication captured\") }")
    owned_att = "ownedControlObservations?.att" if bound_att else "ownedAttSocket"
    initial_att = (".apply { att = originalAtt }\n" if bound_att
                   else "\n    private var ownedAttSocket: BluetoothSocket? = originalAtt\n")
    attempt_end = "        fun isCurrentAttConnection(" if "        fun isCurrentAttConnection(" in service else (
        "        try {\n            if (!connectionAttempts.isCurrent(connection)")
    publication = render((here / "PublicationRace.kt.in").read_text(encoding="utf-8"), {
        "PUBLICATION": publication_source,
        "RETIRE_OBSERVATIONS": function(service, "    private fun retireControlObservations()") if bound_socket else "",
        "OWNERSHIP": (
            f"private var ownedControlObservations: ControlObservations? = ControlObservations(originalControl, 0, null, null){initial_att}"
            "    private var controlObservationGeneration = 0L\n"
            f"    private fun ownedSockets() = ownedControlObservations?.socket to {owned_att}"
            if bound_socket else
            "private val ownedControlSocket = AtomicReference<BluetoothSocket?>(originalControl)\n"
            "    private val ownedAttSocket = AtomicReference<BluetoothSocket?>(originalAtt)\n"
            "    private val ownedControlObservations = AtomicReference<ControlObservations?>()\n"
            "    private fun ownedSockets() = ownedControlSocket.get() to ownedAttSocket.get()"
        ),
        "BEFORE_PUBLISH": "" if bound_socket else "var packetGeneration = -1L\n        var observations: ControlObservations? = null",
        "SESSION": "received.deviceSession" if bound_socket else "packetGeneration",
        "CURRENT_SOCKET": (function(service, "    private inline fun currentSocketPeer(") + "\n" + between(
            service, "    internal fun isCurrentControlSocket(", "    internal fun isCurrentAttSocket(")
            if exercises_optional else ""),
        "CURRENT_ATTEMPT": (between(service, "        fun isCurrentConnection()", attempt_end)
                            if exercises_optional else ""),
        "OPTIONAL_PUBLISH": optional_publish,
        "CAPTURE_OBSERVATIONS": "checkNotNull(ownedControlObservations)" if bound_socket else "null",
        "EXERCISES_OPTIONAL": str(exercises_optional).lower(),
    })
    if args.save_generated:
        args.save_generated.parent.mkdir(parents=True, exist_ok=True)
        args.save_generated.write_text(content, encoding="utf-8")
        args.save_generated.with_name(args.save_generated.stem + ".publication.kt").write_text(publication, encoding="utf-8")
    generated = build / "BlePresenceLifecycleRegression.kt"
    generated.write_text(content, encoding="utf-8")
    publication_file = build / "PublicationRace.kt"
    publication_file.write_text(publication, encoding="utf-8")
    return [*sources, battery_identity_source(identity_path, build), generated, publication_file]


if __name__ == "__main__":
    run(__file__, __doc__, "me.kavishdevar.librepods.services.BlePresenceLifecycleRegressionKt", collect_sources,
        libraries=("kotlinx-coroutines-core*.jar",), rust_bridge="bluetooth/NativeBleStatus.kt", path_options=(
            ("--service-source", "Immutable service snapshot for regression proof"),
            ("--ownership-source", "Matching ownership snapshot, when replaying an old service"),
            ("--queue-source", "Matching profile queue snapshot, when replaying an old service"),
            ("--deadline-source", "Matching deadline snapshot, when replaying a service with explicit deadlines"),
            ("--save-generated", "Keep both extracted Kotlin files"),
        ))
