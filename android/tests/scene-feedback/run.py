#!/usr/bin/env python3
"""Compile real scene/AACP sources using Java and a cached Kotlin compiler; no downloads."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile


PRODUCTION_SOURCES = (
    "bluetooth/AACPManager.kt",
    "bluetooth/BoundPacketWriter.kt",
    "bluetooth/AacpPacketDiagnostics.kt",
    "bluetooth/BluetoothConnectionManager.kt",
    "bluetooth/HeadTrackingMotion.kt",
    "bluetooth/NativeAacp.kt",
    "bluetooth/RtBuddyHeadTracking.kt",
    "utils/OwnedCallbackSlot.kt",
    "utils/InteractiveCommandQueue.kt",
    "utils/KeyedWorkSession.kt",
    "data/CustomEq.kt",
    "data/NativeEqualizer.kt",
    "data/AirPods.kt",
    "data/AirPodsName.kt",
    "data/BatteryHistory.kt",
    "data/Packets.kt",
    "data/CachedAirPodsInformation.kt",
    "data/ListeningModePolicy.kt",
    "data/ScenePresets.kt",
    "data/ScenePresetController.kt",
)
SCENE_VIEWMODEL_SOURCE = "presentation/viewmodel/AirPodsViewModel.kt"
SERVICE_SOURCE = "services/AirPodsService.kt"


def between(text, start, end):
    if text.count(start) != 1 or text.count(end) != 1:
        raise ValueError(f"Scene source boundary changed between {start.strip()!r} and {end.strip()!r}")
    begin, finish = text.index(start), text.index(end)
    if finish <= begin:
        raise ValueError("Scene source extraction boundaries are out of order")
    return text[begin:finish]


def extracted_manual_scene_adapter(snapshot):
    """Compile exact production method excerpts; fail closed when their boundaries change."""
    text = snapshot[SCENE_VIEWMODEL_SOURCE].decode().replace("\r\n", "\n")

    # Preserve the actual manual-edit ordering, mapper and context publication. The remainder
    # of setControlCommandValue sends a separate manual command and is outside this test.
    manual_method_end = "    private fun enqueueSetting(key: Int, packet: ByteArray): Boolean {\n"
    if manual_method_end not in text:
        manual_method_end = "    private fun enqueueSetting(key: Int, packet: ByteArray) {\n"
    manual_method = between(text, "    fun setControlCommandValue(\n", manual_method_end)
    prefix_end = "        val ownedValue = value.copyOf()\n"
    if manual_method.count(prefix_end) != 1:
        raise ValueError("ViewModel manual prefix boundary changed; review the harness adapter")
    prefix = manual_method[:manual_method.index(prefix_end)]
    mapper = between(text, "    private fun sceneSetting(identifier: ControlCommandIdentifiers): SceneSetting?",
                     "    private fun currentSceneContext(): SceneContext? {\n")
    synchronize = between(text, "    private fun synchronizeSceneContext() {\n", "    private fun observeSceneReports() {\n")
    excerpts = prefix + "    }\n\n" + mapper + synchronize
    wrapper = """package me.kavishdevar.librepods.bluetooth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import me.kavishdevar.librepods.data.SceneContext
import me.kavishdevar.librepods.data.ScenePresetController
import me.kavishdevar.librepods.data.SceneSetting

/** Only the current-context provider and minimal UI state are supplied by the fixture. */
internal class ExtractedManualSceneAdapter(
    private val sceneController: ScenePresetController,
    private val currentSceneContext: () -> SceneContext?
) {
    private data class UiState(val canApplyScenePresets: Boolean = false)
    private val _uiState = MutableStateFlow(UiState())
    val canApplyScenePresets: Boolean get() = _uiState.value.canApplyScenePresets

"""
    return (wrapper + excerpts + "}\n").encode(), excerpts.encode()


def extracted_interactive_service(snapshot, template):
    text = snapshot[SERVICE_SOURCE].decode().replace("\r\n", "\n")
    worker = between(text, "    private data class InteractiveCommand(", "    private val metadataBindingLock")
    takeover = "    fun takeOver("
    legacy_takeover = "    @RequiresApi(Build.VERSION_CODES.R)\n" + takeover
    enqueue = between(text, "    internal fun enqueueInteractiveCommand(",
                      legacy_takeover if legacy_takeover in text else takeover)
    return (template.replace("@@INTERACTIVE_WORKER@@", worker)
            .replace("@@INTERACTIVE_ENQUEUE@@", enqueue)).encode()


def extracted_startup(snapshot, template):
    text = snapshot[SERVICE_SOURCE].decode().replace("\r\n", "\n")
    first_request = "            val startupCurrent ="
    if first_request not in text:
        return ("package me.kavishdevar.librepods.bluetooth\n"
                "internal fun startupIntegrationCases() = emptyList<IntegrationCase>()\n").encode()
    immediate = between(text, first_request, "            val readerJob = serviceScope.launch")
    delayed = between(text, "                    startupSequence = launch startup@ {",
                      "                    val buffer = ByteArray(1024)")
    return template.replace("@@IMMEDIATE@@", immediate).replace("@@DELAYED@@", delayed).encode()


def extracted_tipi(snapshot, template):
    text = snapshot[SERVICE_SOURCE].decode().replace("\r\n", "\n")
    ownership = between(text, "            override fun onOwnershipToFalseRequest(",
                        "            override fun onShowNearbyUI(")
    callbacks = between(text, "            override fun onStemPressReceived(",
                        "            override fun onHeadphoneAccommodationReceived(")
    release = between(text, "            private fun releaseConnectionOwnership(",
                      "            private fun deviceName(")
    first_reply_helper = "    private fun canReplyTo("
    helpers = between(text, first_reply_helper, "    private fun currentPacketPeer(") if first_reply_helper in text else ""
    return (template.replace("@@OWNERSHIP_CALLBACK@@", ownership)
            .replace("@@OTHER_CALLBACKS@@", callbacks)
            .replace("@@REPLY_HELPERS@@", helpers)
            .replace("@@RELEASE@@", release)).encode()


def extracted_proximity_owner(snapshot, template):
    text = snapshot[SERVICE_SOURCE].decode().replace("\r\n", "\n")
    callback = between(text, "            override fun onProximityKeysReceived(",
                       "            override fun onStemPressReceived(")
    guards = between(text, "    private inline fun currentSocketPeer(",
                     "    /** No profile acquisition or reconnect:")
    control = between(text, "    internal fun isCurrentControlSocket(",
                      "    internal fun isCurrentAttSocket(")
    return (template.replace("@@PROXIMITY_CALLBACK@@", callback)
            .replace("@@RECEIPT_GUARDS@@", guards + "\n" + control)).encode()


def build_native(rust_root, target):
    subprocess.run(["cargo", "build", "--locked", "--offline", "--lib", "--target-dir", str(target)],
                   cwd=rust_root, env={**os.environ, "RUSTUP_AUTO_INSTALL": "0"}, check=True)


def main():
    here = Path(__file__).resolve().parent
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--android-root", type=Path, default=here.parents[1])
    parser.add_argument("--compiler-lib", type=Path, help="Cached Gradle distribution lib directory")
    parser.add_argument("--case", help="Run only the named integration case")
    parser.add_argument("--negative-controls", action="store_true",
                        help="Also prove isolated deliberately broken source snapshots fail targeted cases")
    options = parser.parse_args()
    compiler_lib = options.compiler_lib
    if compiler_lib is None:
        roots = [Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")), Path("/workspace/gradle-cache")]
        compilers = sorted({jar for root in roots for jar in root.glob("wrapper/dists/gradle-*-bin/*/gradle-*/lib/kotlin-compiler-embeddable-*.jar")})
        if not compilers:
            parser.error("No cached Kotlin compiler found; set GRADLE_USER_HOME or --compiler-lib. This script downloads nothing.")
        compiler_lib = compilers[-1].parent
    if not list(compiler_lib.glob("kotlin-compiler-embeddable-*.jar")):
        parser.error(f"No Kotlin compiler jar in {compiler_lib}")
    java = shutil.which("java")
    if not java:
        parser.error("java is required")
    android_root = options.android_root.resolve()
    rust_root = android_root / "app/src/main/rust"
    source = android_root / "app/src/main/java/me/kavishdevar/librepods"
    source_bytes = {}
    for relative in (*PRODUCTION_SOURCES, SCENE_VIEWMODEL_SOURCE, SERVICE_SOURCE):
        path = source / relative
        if not path.is_file():
            parser.error(f"Missing source: {path}")
        source_bytes[relative] = path.read_bytes()
    harness_bytes = {path.relative_to(here): path.read_bytes()
                     for path in [*sorted((here / "stubs").glob("*.kt")), *sorted(here.glob("*Integration.kt"))]}
    if b"            val startupCurrent =" in source_bytes[SERVICE_SOURCE]:
        test_sources = android_root / "app/src/test/java/me/kavishdevar/librepods"
        for name in ("QueuedTestDispatcher.kt", "VirtualTimeDispatcher.kt"):
            harness_bytes[Path(name)] = (test_sources / name).read_bytes()
    service_template = (here / "InteractiveService.kt.in").read_text(encoding="utf-8")
    startup_template = (here / "StartupIntegration.kt.in").read_text(encoding="utf-8")
    tipi_template = (here / "TiPiIntegration.kt.in").read_text(encoding="utf-8")
    proximity_template = (here / "ProximityOwnershipIntegration.kt.in").read_text(encoding="utf-8")
    tipi_fixtures = (here.parents[1] / "app/src/test/resources/tipi-routing-packets.txt").read_bytes()
    revision = subprocess.run(["git", "-C", str(android_root), "rev-parse", "HEAD"],
                              text=True, capture_output=True)
    dirty = subprocess.run(["git", "-C", str(android_root), "status", "--porcelain", "--", "."],
                           text=True, capture_output=True)
    print(f"Production Android root: {android_root}", flush=True)
    print(f"Production HEAD: {revision.stdout.strip() or 'unknown'} ({'working changes present' if dirty.stdout else 'clean'})", flush=True)
    for relative, data in source_bytes.items():
        print(f"Source SHA256 {hashlib.sha256(data).hexdigest()} {relative}", flush=True)
    try:
        _, excerpts = extracted_manual_scene_adapter(source_bytes)
        extracted_interactive_service(source_bytes, service_template)
        extracted_startup(source_bytes, startup_template)
        extracted_tipi(source_bytes, tipi_template)
    except ValueError as error:
        parser.error(str(error))
    print(f"Extracted SHA256 {hashlib.sha256(excerpts).hexdigest()} ViewModel manual prefix, mapper and synchronizer", flush=True)
    coroutines = list(compiler_lib.glob("kotlinx-coroutines-core-jvm-*.jar"))
    if not coroutines:
        parser.error(f"No cached kotlinx-coroutines-core-jvm jar in {compiler_lib}")
    library_jars = [*compiler_lib.glob("kotlin-stdlib-*.jar"), *compiler_lib.glob("annotations-*.jar"), *coroutines]
    classpath = os.pathsep.join(map(str, library_jars))
    def compile_and_run(snapshot, build, native_target, case=None, capture=False):
        # Compile immutable copies, including when another worktree is still being edited.
        sources = []
        for relative, data in snapshot.items():
            target = build / "production" / relative
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)
            if relative in PRODUCTION_SOURCES:
                sources.append(target)
        adapter, _ = extracted_manual_scene_adapter(snapshot)
        adapter_source = build / "ExtractedManualSceneAdapter.kt"
        adapter_source.write_bytes(adapter)
        sources.append(adapter_source)
        service_source = build / "InteractiveService.kt"
        service_source.write_bytes(extracted_interactive_service(snapshot, service_template))
        sources.append(service_source)
        startup_source = build / "StartupIntegration.kt"
        startup_source.write_bytes(extracted_startup(snapshot, startup_template))
        sources.append(startup_source)
        tipi_source = build / "TiPiIntegration.kt"
        tipi_source.write_bytes(extracted_tipi(snapshot, tipi_template))
        sources.append(tipi_source)
        proximity_source = build / "ProximityOwnershipIntegration.kt"
        proximity_source.write_bytes(extracted_proximity_owner(snapshot, proximity_template))
        sources.append(proximity_source)
        resources = re.findall(r"R\.(drawable|string)\.(\w+)",
                               (snapshot["data/AirPods.kt"] + snapshot["data/Packets.kt"]).decode("utf-8"))
        resource_stub = build / "R.kt"
        resource_stub.write_text("package me.kavishdevar.librepods\nobject R {\n" + "".join(
            f"object {kind} {{\n" +
            "\n".join(f"const val {name} = {index}" for index, name in
                      enumerate(sorted({name for group, name in resources if group == kind}), 1)) + "\n}\n"
            for kind in ("drawable", "string")) + "}\n", encoding="utf-8")
        sources.append(resource_stub)
        for relative, data in harness_bytes.items():
            target = build / "harness" / relative
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)
            sources.append(target)
        classes = build / "classes"
        subprocess.run([java, "-cp", str(compiler_lib / "*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                        "-no-stdlib", "-no-reflect", "-nowarn", "-classpath", classpath,
                        "-d", str(classes), *map(str, sources)], check=True)
        (classes / "tipi-routing-packets.txt").write_bytes(tipi_fixtures)
        command = [java, f"-Djava.library.path={native_target / 'debug'}",
                   "-cp", os.pathsep.join([str(classes), classpath]),
                   "me.kavishdevar.librepods.bluetooth.AacpFeedbackIntegrationKt"]
        if case:
            command.append(case)
        return subprocess.run(command, text=True, stdout=subprocess.PIPE if capture else None,
                              stderr=subprocess.STDOUT if capture else None)

    with tempfile.TemporaryDirectory(prefix="librepods-scene-feedback-jvm-") as temporary:
        build = Path(temporary)
        native_target = build / "cargo-target"
        build_native(rust_root, native_target)
        result = compile_and_run(source_bytes, build / "baseline", native_target, options.case)
        if result.returncode or not options.negative_controls:
            raise SystemExit(result.returncode)
        native_feedback = "src/scene_feedback.rs"
        controller_source = "data/ScenePresetController.kt"
        if b"NativeSceneFeedback.receive(" in source_bytes[controller_source]:
            write_guard = (native_feedback, "    if !written || !report_matches {\n", "    if !report_matches {\n")
        else:
            written = "!entry.written" if b"var written = false" in source_bytes[controller_source] else "entry.written != true"
            write_guard = (controller_source, f"if ({written} || entry.reported != entry.command.target.value) return",
                           "if (entry.reported != entry.command.target.value) return")
        mutations = (
            ("optimistic_write_published_as_receive", "bluetooth/AACPManager.kt",
             "setControlCommandStatusValue(ControlCommandIdentifiers.fromByte(controlCommand.identifier)!!, controlCommand.value, current)",
             "setControlCommandStatusValue(ControlCommandIdentifiers.fromByte(controlCommand.identifier)!!, controlCommand.value, current)\n"
             "                storeReceivedControlCommand(NativeAacp.inspectFrame(packet), current)",
             "outgoing_cache_and_listeners_never_become_reports", None),
            ("confirmation_before_write_success", *write_guard,
             "matching_reply_during_failed_flush_cannot_apply", "Reply while write is incomplete must be staged"),
            ("manual_edit_rewrites_previous_context", controller_source,
             "if (entry.command.context != context) return",
             "// Removed context ownership guard for the isolated negative control.",
             "manual_changes_on_replacement_preserve_earlier_results", None),
            ("manual_edit_skips_current_context_refresh", SCENE_VIEWMODEL_SOURCE,
             "            synchronizeSceneContext()\n            sceneController.supersede(sceneSetting)",
             "            sceneController.supersede(sceneSetting)",
             "manual_prefix_refreshes_context_before_history_supersession",
             "Actual manual prefix must refresh same-MAC session context before superseding historical observed result"),
        )
        if b"            val startupCurrent =" in source_bytes[SERVICE_SOURCE]:
            mutations += (
                ("startup_resolves_global_socket_again", SERVICE_SOURCE,
                 "aacpManager.sendStartupRequest(opcode, keyMask, connectedSocket, canSendStartup)",
                 "aacpManager.sendPacket(NativeAacp.encodeStartupRequest(opcode, keyMask))",
                 "startup_replacement_between_group_frames", "Startup frame reached the replacement socket"),
                ("startup_ignores_captured_session", SERVICE_SOURCE,
                 "                isCurrentConnection() && aacpManager.isCurrentDeviceSession(received.deviceSession)",
                 "                isCurrentConnection()",
                 "startup_ready_continuation_requires_captured_session_and_peer",
                 "A ready continuation borrowed replacement session or peer"),
            )
        for name, relative, original, replacement, case, required_assertion in mutations:
            if options.case and options.case != case:
                continue
            is_native = relative == native_feedback
            text = (rust_root / relative).read_text(encoding="utf-8") if is_native else source_bytes[relative].decode("utf-8").replace("\r\n", "\n")
            if text.count(original) != 1:
                parser.error(f"Negative-control anchor changed in {relative}; review mutation {name}. No production files were edited.")
            changed = text.replace(original, replacement, 1)
            snapshot = dict(source_bytes)
            mutation_build = build / name
            mutation_target = native_target
            print(f"Checking isolated negative control: {name}", flush=True)
            if is_native:
                rust_copy = mutation_build / "rust"
                shutil.copytree(rust_root, rust_copy, ignore=shutil.ignore_patterns("target"))
                (rust_copy / relative).write_text(changed, encoding="utf-8")
                mutation_target = mutation_build / "cargo-target"
                build_native(rust_copy, mutation_target)
            else:
                snapshot[relative] = changed.encode()
            result = compile_and_run(snapshot, mutation_build, mutation_target, case, capture=True)
            failures = [line for line in result.stdout.splitlines() if line.startswith(f"FAIL {case}:")
                        and (required_assertion is None or required_assertion in line)]
            if result.returncode == 0 or not failures:
                print(result.stdout, flush=True)
                raise SystemExit(f"Negative control did not fail its intended assertion: {name}")
            print(f"PASS negative_control_{name}: {failures[0]}", flush=True)


if __name__ == "__main__":
    main()
