# Scene feedback integration

Run from any directory after the scene feature sources are present:

```sh
python3 /path/to/librepods/android-legacy/tests/scene-feedback/run.py
```

To test another worktree or run the optional negative controls:

```sh
python3 android-legacy/tests/scene-feedback/run.py --android-root /path/to/other/android --negative-controls
```

The runner compiles the actual production `AACPManager`, `BoundPacketWriter`,
`InteractiveCommandQueue`, `KeyedWorkSession`, `ScenePresetController`, scene
plans, model capability table and their small dependencies. It invokes the cached Kotlin compiler
directly and builds the production Rust JNI library into a temporary host Cargo target.
It requires a JDK, the project's Rust toolchain and cached Cargo dependencies, and a cached Gradle
distribution with Kotlin 2.2 or newer and `kotlinx-coroutines-core-jvm`. Compiler
discovery checks `GRADLE_USER_HOME` (or `~/.gradle`) and `/workspace/gradle-cache`;
`--compiler-lib /path/to/gradle/lib` overrides it.
No Gradle process, downloads, device or Bluetooth hardware are needed.

Each run prints the source root, Git HEAD, dirty state and SHA256 of each
production Kotlin source, then compiles temporary copies of the bytes read. The
normal Rust build uses the selected checkout.
All compilation output and mutated copies are removed on exit. Use
`--case case_name` to run one named case.

The integration cases check these contracts:

- Outgoing writes and ordinary optimistic cache/listener notifications cannot
  produce incoming device reports or advance the receive watermark.
- Incoming payloads are independently owned, malformed and retired reports are
  rejected, observers survive device sessions, and sequence numbers stay
  monotonic across a reset.
- TiPi routing reads only the bytes delivered by the socket, publishes the
  device type before callbacks, and suppresses callbacks for a retired source.
- The service's TiPi new-device callback sends checked-in golden media and
  add-device frames in order, preserving the local address casing. A still-current
  callback attempts the second frame after a first-write failure. Replacing
  the socket or resetting its device session between the writes prevents the
  second frame. Both incoming ownership-release paths use the same captured
  socket and session and stop if it retires before the write.
- The production service still routes each valid stem press and bud to the
  configured action or camera. Malformed stem reports retain their diagnostics
  after the peer check. Unknown audio kinds log the signed wire byte, preserve
  the prior source and let the service apply ownership policy for that source.
- Receive stamps precede ordinary callbacks. A callback that synchronously
  dispatches another command cannot make an earlier report look fresh.
- Dispatch occurs inside the actual output stream monitor after waiting and the
  final connection check. Watermark reads do not acquire the AACP monitor.
- Socket replacement, session reset, disconnect and cancellation while waiting
  for the stream prevent dispatch, writes and optimistic cache publication.
  Retirement during the dispatch callback is checked again before physical
  output. A superseding or expired attempt cannot revive confirmation through
  that callback, and observed retired dispatches retain conservative retry
  uncertainty.
- Reports arriving during `write` or from another thread during a blocked
  `flush` remain pending until successful write completion. A failed write or
  flush cannot confirm the setting. After dispatch, transport failure remains
  **unconfirmed** because some bytes may already have reached the device.
- A matching report received before dispatch cannot confirm, even if delivered
  after dispatch. A newer mismatching report wins over a delayed older match.
- A grouped preset can independently report applied, failed-before-dispatch and
  unconfirmed settings. Missing, unrelated and late reports cannot invent
  confirmation. Unknown multibyte payloads cannot confirm single-byte settings.
- The actual asynchronous command worker cannot send queued group settings after
  expiry or connection replacement while the first command is flushing. Late
  write completion cannot revive retired results. Superseding a group preserves
  uncertainty for its already-sent setting without poisoning discarded unsent
  settings. Latches, not timing assumptions, hold the worker at the flush boundary.
- Connection replacement, session reset, manual edits and superseding attempts
  invalidate earlier work and callbacks. An unresolved same-setting retry stays
  unconfirmed in the same connection while the same controller lives because AACP
  has no transaction IDs. Temporary context loss and selection-only changes do
  not clear that history. A fresh settings ViewModel creates a new controller and
  loses this history even if the service transport survives; these tests do not
  establish a durable connection-wide ledger or causal command acknowledgement.
- A report captured before a same-MAC session reset cannot confirm a new-session
  attempt. Recreating only the controller does allow fresh value observations
  without the old controller's unresolved-write history; a dedicated case records
  this limit rather than claiming causal attribution. Manual edits after a context
  change cannot rewrite the retained previous connection's outcome or its reason.
- The exact production manual-edit prefix, setting mapper and context synchronizer
  refresh context before supersession. A same-MAC AACP session reset before the
  queued context notification must preserve the old observed outcome and retire
  pending work with `CONNECTION_CHANGED`. Controlled selection changes and context
  unavailability exercise the same ordering. With unchanged context, all three
  mapped manual settings still retire their scene result with `SETTING_CHANGED`.
- Real model capability and premium policies omit unsupported settings and hide
  unsupported scenes.
- AACP startup sends exact immediate, spaced and delayed wire bytes. A virtual
  clock checks the packet and callback order. Replacing the connection between
  writes, changing the session on the same socket, and waiting on an old output
  monitor never redirects startup packets. A still-current startup continues
  after a transport write failure.

Latches and held stream monitors establish event order; timeouts only bound a
failure. The Android stubs provide socket properties, logging, resource IDs and
parcel annotations. The controller fixture supplies callbacks and controlled
transport events, including the ViewModel's single-byte report check. The
asynchronous cases compile and run the production `AirPodsService` enqueue method
and worker, from framed command creation through `BluetoothConnectionManager`
and the socket output stream. The runner also compiles the exact `setControlCommandValue` prefix before the
manual send, `sceneSetting` mapper and `synchronizeSceneContext` method from the
production ViewModel. It records the full source and excerpt hashes and rejects
changed extraction boundaries. Only this adapter's current-context provider and
minimal UI state are supplied by the fixture; the real AACP session generation
provides the same-MAC reset identity. Selection and availability are fixture inputs.
Complete service and ViewModel lifecycle, Android broadcast scheduling,
rendering, firmware behavior and physical Bluetooth still require Android
build or device checks. Observer close tests cover future packets.
`APPLIED` means the target value was observed after dispatch and successful
write; it does not prove the scene caused that report.

With `--negative-controls`, a passing normal run is followed by compilable
mutations made only in temporary source copies:

1. Publish an outgoing optimistic write through the receive path. The
   `outgoing_cache_and_listeners_never_become_reports` assertion must fail.
2. Remove the successful-write prerequisite for confirmation from a temporary
   copy of the Rust reducer, or the Kotlin controller on older checkouts. The
   `matching_reply_during_failed_flush_cannot_apply` assertion must fail.
3. Remove the context-ownership check from manual supersession. The
   `manual_changes_on_replacement_preserve_earlier_results` assertion must fail.
4. Restore the old production manual-edit prefix that supersedes without first
   synchronizing context. The
   `manual_prefix_refreshes_context_before_history_supersession` assertion must
   fail for the same-MAC session change before its context notification.
5. Resolve a fresh global socket for each startup frame. The
   `startup_replacement_between_group_frames` assertion must fail.
6. Remove the startup device-session check. The
   `startup_ready_continuation_requires_captured_session_and_peer` assertion
   must fail when a new session reuses the same socket.

A compiler error does not count as a successful negative control. Each mutation
must fail its named runtime assertion. If its source anchor changes, the runner
stops and asks for mutation review instead of silently skipping the control.
