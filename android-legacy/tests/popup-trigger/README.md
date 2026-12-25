# Popup trigger and service scan lifecycle regression

Run `python3 android-legacy/tests/popup-trigger/run.py` from the Android directory's parent, or
`python3 tests/popup-trigger/run.py` from `android`. The runner uses the cached Kotlin
compiler through `regression_jvm` and downloads nothing. `--service-source` accepts an immutable service snapshot;
`--ble-source` and `--lid-source` allow replaying the corresponding BLE and lid sources.
`--save-generated` saves the extracted Kotlin. Every source hash is printed.

The harness extracts the actual popup helpers, lid callbacks, BLE expiry and scanner
retirement, adapter state, and selected Classic disconnection branch. It runs `BleLidState`
and `CoalescedWorkSession` on controlled Main/IO queues. Window, preferences, adapter,
and service ownership are bounded collaborators. Scan registration and platform
callback ownership are additionally tested against full production `BLEManager` in
`tests/ble-scan-ordering`; the full window implementation is tested separately.

The 39 cases cover initial lid opening, manual/automatic dismissal, repeated lid
cycles, unchanged-advertisement dedup, obsolete close callbacks, failed attachment,
constructor failure, queued permission/preference/peer/key/source/service retirement,
BLE expiry and scanner restart during the same open lid state, duplicate Classic
disconnection reports before and after a reported reconnection, Bluetooth-disabled
cold start, coalesced OFF/ON, and queued shutdown. Standby scenarios exercise a dark
cold start, brief display changes, a sustained screen-off interval, wake and adapter
shutdown during the pending power change. They also check that a long interactive
period lets standby start immediately and that repeated display changes keep scan
registrations within the rolling 30-second budget.

These checks do not establish Android Binder timing, overlay OEM restrictions, actual
BLE delivery, or physical lid detection. BLE expiry dismisses the card while preserving
the last authenticated lid state. An authenticated close followed by another open can
display a new card. Pending windows recheck the selected device, service and overlay
permission when they attach.

`python3 tests/popup-trigger/negative-controls.py --output-dir /tmp/popup-controls`
checks seven source mutants: missing close reset, unguarded old close callback,
failed-attach latching, removed permission recheck, lost scan generation retirement,
a missing screen-off grace period and absent adapter recovery. Each must compile and fail its exact runtime assertion;
compiler errors cannot satisfy a control.
