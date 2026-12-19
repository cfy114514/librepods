# Popup behavior and verification

The bottom popup responds to an observed lid opening from the selected AirPods'
authenticated BLE advertisements. It requires the existing overlay permission and
the bottom-popup setting. An ordinary control-channel reconnect alone does not
force it open. The top island shows “Connected” once for the selected AirPods'
Bluetooth Classic connection. Hiding the window or reopening only the AACP
control channel does not rearm it. A Classic link disconnection, turning
Bluetooth off or changing the selected AirPods allows a new connection to show
it again. Takeover and transfer statuses can still replace the top island.

Closing a bottom popup releases that window's display state. The last authenticated
lid state survives BLE advertising gaps, scanner restarts and service recreation within
the same app process. A gap can dismiss the current card. Later advertisements with the
same open state leave it dismissed. An authenticated close followed by an open can show
the card again. Changing the selected device or identity and turning Bluetooth off
reset the lid observation. The first explicit Classic disconnect also resets it.
The next explicit Classic connection allows a later disconnect to reset it again.
Service recreation in the same process retains that record. After a process restart
in the same phone boot, the first authenticated open report for the same peer and
identity uses the saved three-bit opening counter. The same count leaves the card
dismissed. A changed count or a newly observed close followed by an open can show
it again. The runtime checkpoint is excluded from backup. A process killed before
the asynchronous write completes can lose that update. The three-bit counter can
repeat if every intervening transition was missed. Each window owns its dismissal callback.
Before attaching a view, the app checks the current service,
selected peer, identity key, lid state, setting and permission.

Window attachment reports success explicitly. A failed attachment or setup step
cleans up the receiver, timer, animation and video resources and does not mark the
popup as shown. Normal dismissal, timeout and outside touch close the window.
The island's battery receiver is registered and unregistered through the same
Context.

Bluetooth becoming enabled can restart an idle scan after a disabled cold start.
Duplicate enabled events do not replace an active scan. Scan work is serialized on
IO, with lifecycle generations rejecting obsolete requests and callbacks. Turning
Bluetooth off also retires the existing BLE-only automatic-connection eligibility;
the existing safeguards for explicit requests and a live control link remain.
There is no timer-based retry loop, new permission, overlay bypass or forced
background activity launch.

The source regression harnesses are `popup-trigger`, `popup-window`,
`island-receiver`, `ble-scan-ordering`, `ble-presence-lifecycle` and
`disconnect-notification`. They use production code with controlled Android
surfaces, including failed attachment, late callbacks, blocked scanner calls and
repeated lifecycle events. They do not establish physical lid detection, Android
Binder timing or Samsung overlay behavior.

The service recreation cases start two BLE managers through separate service contexts
under one application. The unchanged open report and stale close reproduce on `0a17880`.
The current cases also check that a genuine close and reopen, a connection reset,
and a different selected identity can display the popup. All 39 scan ordering and 31
popup trigger cases passed. FOSS and Play Debug each built and passed 811 JVM tests
and Android Lint.

The duplicate Classic disconnect cases reproduce two unwanted openings on `07cbc0e`.
The updated 33-case popup suite covers a duplicate disconnect and a reported Classic
reconnection followed by repeated disconnects. The 40-case BLE scan suite covers the
same record across a manager replacement and an event from the retired manager.
All seven affected standalone suites passed 248 cases. FOSS and Play Debug each
built and passed 812 JVM tests and Android Lint.

The added overlap case completes an old manager's authenticated close after the
successor takes ownership of popup history for the same application. The successor
stays registered through the old manager's cleanup, suppresses a repeated open and
accepts a new close/open cycle. The 41-case scan suite passes. Temporarily bypassing
the owner check makes the overlap case fail when the retired manager publishes its
late close.

On `de78e74`, all 33 popup-trigger and 41 BLE scan scenarios passed. Three
independent fault injections in the production lid history reproduced a repeated
open after an advertising gap, after service recreation, and after a duplicate
Classic disconnect following service replacement. Each failed the corresponding
scanner assertion.

The scan replay also covers an already-open lid followed by an older close and
a newer open in one BLE batch. The current batch policy admits the newer open,
then a separately delivered close and open can display one card. Processing the
test batch in oldest-first order reproduces the unwanted second opening.

The combined service-to-window suite checks the actual attachment lifecycle for
continued open reports and explicit Classic resets. A changed counter while the
same manager continues to see an open lid leaves the dismissed card closed. An
admitted selected Classic disconnect can open it once. A duplicate keeps the
active card attached and leaves the display dismissed after its timeout. Eight
cases pass across the API 33 and 36 fixtures.

Manual follow-up should cover repeated lid openings while connected, process death
with the lid still open, startup with Bluetooth disabled followed by enabling it,
overlay denial and a later fresh lid transition, and dismissal while reconnecting.
Missing identity keys, absent BLE advertisements, disabled permissions/settings and
manufacturer background restrictions can still prevent a popup. Restoring a permission or
setting does not replay an old lid opening, and a scan failure does not trigger an
unbounded automatic retry.

To verify the reported background replay, use a phone paired to the selected
AirPods. Enable the bottom popup setting and overlay permission, keep the same
Classic connection, and put LibrePods in the background with the case closed.
Open it once and wait for the bottom card to disappear. Leave the lid open for
another 30–60 seconds, then bring LibrePods to the foreground and back to the
background with the lid still open. The opening should produce one bottom card
in total. A separate physical close and reopening should produce one more bottom
card. Record the bottom card with the case and earbud artwork separately from any
top island.

For the process-restart case, allow the first card to dismiss before terminating
the LibrePods process. Restart LibrePods with the same lid still open and the
phone's Bluetooth Classic link unchanged. Check that no card appears for that
opening, then close the case and open it again to check for one new card.
