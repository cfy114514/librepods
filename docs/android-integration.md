# Android 2.x integration

The primary build in `android/` starts from upstream `android/rewrite` at `6221619`. The fork at `adf1f04` remains available in `android-legacy/`, including the Rust library shared by both builds. The legacy Android source tree initially matched the fork byte for byte. The two projects have the same package name and different storage models.

Upstream `main` at `89356c0` is a separate 1.x line. The rewrite already includes AirPods 5 and wireless case support, model artwork, listening mode terminology and the shared Chinese translations. The fork keeps its own release workflow. The upstream Play publishing workflow and 1.x screens are excluded.

## Weekend review

Both merges landed on December 20, 2026 in UTC+8. The comparison from October includes earlier work collected into the weekend branch.

- PR #11 (`3ddd4e6`) brought the Android and Rust branch together and added finding limitations and SDP checks. The legacy UI remains in the compatibility project. Finding documentation does not establish support for Apple's Find My network.
- PR #12 (`adf1f04`) improved scan failure handling, gated optimistic updates on accepted writes and tied release artifacts to the checked-out main revision. Its Python validation referenced an unimported subprocess module. The import is fixed. The new transport updates control and EQ state only after successful writes on the original socket.

## User-facing changes

- The device page offers five manual scenes with per-setting results. Model support and entitlement determine which commands are available. Only incoming device reports supply observations. Timeouts can leave a partial result.
- The battery card tracks the current left and right discharge segments. The disconnected device list can show dated readings from the last control reports. The history setting offers one, seven or thirty days. The display switch hides readings and does not delete them.
- The connection card combines control-channel receipts, observed media and calls profile broadcasts, and platform status. Missing profile broadcasts leave the state unknown. The card does not request another Bluetooth proxy.
- Long press supports separate app or system targets on each ear. Background requests require notification interaction. A changed assignment, expired request or replaced connection invalidates the action.
- On first load without a Room record, the app checks the legacy selected address before importing ear detection, disconnect behavior, head gestures, conversation options, history preferences and valid long-press assignments. Old history is read only for the same address. Legacy Bluetooth keys, billing data and global appearance preferences are excluded.

## Remaining differences and hardware checks

The rewrite provides its own island, proximity card, widget, motion and microphone implementations. The 1.x popup replay checkpoints, historical battery widget markers, complete Rust protocol pipeline and all automatic audio takeover policies have not been ported. Legacy test harnesses exercise the 1.x implementation. Core JVM tests exercise the new build.

Before a signed release, exercise a same-signature update with two paired devices. Confirm that history and shortcuts stay isolated, test a locked-screen shortcut, disconnect during a scene, cycle Bluetooth during scanning, and check media and calls after microphone use. Verify the island and widgets on the target launcher. English fallback applies to untranslated strings.
