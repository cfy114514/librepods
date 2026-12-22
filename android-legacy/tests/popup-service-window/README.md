# Bottom popup service-to-window regression

Run `python3 android-legacy/tests/popup-service-window/run.py` from the repository root.
The runner uses the cached Kotlin compiler and the shared popup-window platform
fixtures.

The replay joins the production service's lid callbacks and popup ownership to
the complete bottom window implementation. It uses the BLE manager's lid
admission and expiry bodies with synthetic reports from an already authenticated
identity. The activity's actual start, resume and stop observer is exercised with
a fixture binding to the same service.

On API 33 and 36 boundary fixtures, the original opening attaches one bottom
card with the selected model's case artwork and battery. The cards are dismissed
by BLE silence, the window's own timer or an outside touch. After a 45-second gap,
the fixture returns to the activity and leaves it again with the same lid open.
Further open reports must not attach another card. A separate close and reopening
must attach exactly one more. Each case checks removal of the window, battery
receiver, timer and animations.

The Classic reset replay passes an admitted selected-peer disconnection through
production popup reset and attaches one more card for the still-open lid. Repeated
opens alone, an updated counter alone for an open lid, and duplicate disconnects
leave the current or dismissed card unchanged. A separate close and open can still
attach the next card. The broadcast's peer and transport checks are covered in
`android-legacy/tests/popup-trigger`.

The fixture does not exercise real Bluetooth discovery or Classic connectivity,
Android task visibility, platform service binding, overlay policy or rendered
pixels. The corresponding paired-device check remains in
`docs/popup-behavior.md`.
