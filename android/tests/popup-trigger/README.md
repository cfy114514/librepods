# Popup trigger and service scan lifecycle regression

Run `python3 android/tests/popup-trigger/run.py` from the Android directory's parent, or
`python3 tests/popup-trigger/run.py` from `android`. The runner uses the cached Kotlin
compiler through `regression_jvm` and downloads nothing. `--service-source` accepts an immutable service snapshot;
`--save-generated` saves the extracted Kotlin. Every source hash is printed.

The harness extracts the actual service popup fields/helpers, lid callback, BLE scan
owner/worker and adapter-state branch. It runs actual `BleLidState` transition dedup
and `CoalescedWorkSession` on controlled Main/IO queues. Window, preferences, adapter,
and service ownership are bounded collaborators. Scan registration and platform
callback ownership are additionally tested against full production `BLEManager` in
`tests/ble-scan-ordering`; the full window implementation is tested separately.

The 26 cases cover initial lid opening, manual/automatic dismissal, repeated lid
cycles, unchanged-advertisement dedup, obsolete close callbacks, failed attachment,
constructor failure, queued permission/preference/peer/key/source/service retirement,
Bluetooth-disabled cold start, repeated ON, coalesced OFF/ON, and queued shutdown.
Scan lifecycle cases apply to service sources with the scan owner.

These checks do not establish Android Binder timing, overlay OEM restrictions, actual
BLE delivery, or physical lid detection. The service still responds to authenticated
BLE lid transitions; an AACP reconnect alone does not force a bottom popup. Missing
permission or disabled settings do not replay the old opening when later enabled.
BLE's existing timeout can infer a closed lid after advertising silence.

`python3 tests/popup-trigger/negative-controls.py --output-dir /tmp/popup-controls`
checks six source mutants: missing close reset, unguarded old close callback,
failed-attach latching, removed permission recheck, lost scan generation retirement,
and absent adapter recovery. Each must compile and fail its exact runtime assertion;
compiler errors cannot satisfy a control.
