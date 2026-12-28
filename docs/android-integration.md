# Android 2.x integration

The main Android project is [android](../android/README.md). Its Compose screens, navigation, artwork and Apple and Material themes come from upstream `android/rewrite` at `6221619`. Merge `deccaae` includes that commit and the fork’s `adf1f04`. Upstream `main` at `89356c0` is a separate 1.x line. The rewrite includes AirPods 5 and wireless case support, the listening mode terminology, model artwork and Chinese translations. Release automation stays with the fork.

[android-legacy](../android-legacy/README.md) contains the fork’s previous UI and protocol implementation. Both builds compile the Rust crate in `android-legacy/app/src/main/rust` and share Kotlin audio services, resources and tests under `android/shared`. Keep both directories together. The 2.x build uses selected Rust codecs and the rewritten connection manager. A passing legacy harness only establishes behavior of its own source.

The rewrite also incorporates the behavior of upstream 1.x changes `a7537f2`, `1783bb7` and `95ecc0e`. A FOSS user who explicitly proceeds after a compatibility warning reaches permission setup. Both back actions revoke that choice. The empty device list repeats the warning before pairing. A FOSS preference cannot override the Play compatibility check. Both builds require Bluetooth Connect and Scan before setup can finish.

## Weekend review

The first-parent history shows two early commits and two PR merges. The first two were on Saturday, December 19, 2026 in UTC. All four were on Sunday, December 20 in UTC+8. The integration preserves the commits and applies specific corrections.

| Commit | Local time (UTC+8) | Scope and outcome |
| --- | --- | --- |
| `08e7046` | 03:22 | The preview brought in Android, Rust, services, release changes and Linux retries. The upstream UI replaces its 1.x screens. Linux now retires queued work with the socket, checks complete writes and omits pairing material from logs and phone forwarding. |
| `5031ed3` | 03:38 | The head-tracking harness previously searched into later code for a `try` block. Extraction now requires the guard within the expected method. |
| `3ddd4e6` (PR 11) | 14:46 | Retained SDP checks, protocol coverage and [finding limitations](find-my-research.md). The app makes no claim to participate in Apple’s Find My network. |
| `adf1f04` (PR 12) | 15:06 | Kept scan recovery, write checks and release provenance. Fixed a missing Python import in release validation. Build jobs now verify both packages before a separate main-push signing job receives credentials. |

## Upgrade and storage

- The 2.x FOSS preview uses `me.kavishdevar.librepods.preview` for a separate installation. It does not inherit another package's data or permissions. Choose one controller for each pair and enable only one Bluetooth module.
- Standard builds of both projects use `me.kavishdevar.librepods`. Android accepts an in-place update to 2.0.0-alpha.6 (200000006) from alpha.5 (200000005), alpha.4 (200000004) or 1.x (73) with the same signer. Android normally blocks downgrades and installations with a different signer. Keep existing data on devices with other signers and use a separate emulator or device for testing.
- The first load of a pair without a 2.x Room row checks the 1.x selected address. Only that pair can import ear detection, head gestures, overlays, disconnect behavior, supported audio takeover settings, conversation volume, history preferences and valid long-press actions. A saved camera package does not enable remote control. Old battery history is scoped to its recorded owner.
- Existing 2.x records win. Legacy pairing keys, billing state, global appearance and active sleep timers are excluded from the import. Room storage errors offer a retry and do not trigger a destructive reset.
- Room schema 6 has migration paths from versions 1–5. The new idle scanning preference is off by default and keeps the previous scan mode, report delay and screen-off preference intact. A null system color in schema 1 gets a valid default before applying non-null constraints. Screen-off scan suspension is opt-in. Older heart rate rows have no verifiable source, so the migration leaves the source null. New local history is opt-in and keeps at most 120 readings per pair. Clearing it disables local saving for that pair. Health Connect has its own permission and records.
- Cloud backup excludes databases, shared preferences, recordings and old logs. Android’s direct device transfer keeps settings and excludes transient lid counters, recent audio releases and packet logs. Active timers, audio releases and lid checkpoints only apply to the current boot. A same-device app update does not require cloud restore.

## Controls in the rewritten UI

| Surface | Behavior |
| --- | --- |
| Setup | Choose a language at first run or in app settings. The 15 entries come from the packaged Android locale configuration. Direct Bluetooth control passes the app’s version check on Android 17 and later, and on Android 16 for OnePlus, OPPO, realme and Google devices with a `CP1A` build ID. When the Bluetooth prompt is denied, the setup page links to Android app permissions. Grant all stops before the optional prompts. The device information and support views work on API 33–35 without reading API 36 fields. |
| Device list | A wide screen can show the list beside the selected device. A separating hinge splits the panes when both fit. Swipe back or use system Back to leave the detail pane. A manual return to the list takes priority over single-device navigation. |
| Device page | Five manual scenes display per-setting results. Eligibility depends on the device and entitlement. A timeout can leave a partial result. Only incoming reports count as device observations. |
| Reconnection | A connected A2DP or headset profile can start automatic attachment. A bare ACL event cannot. After the last profile drops, the service waits three seconds and verifies that both profiles are down. It keeps the control link for reinsertion if Android accepted the app’s request to drop the final audio profile. A manual disconnect followed by ear removal cannot restart that timer. |
| Ear detection and routing | When both automatic ear detection and **Disconnect audio when removed** are enabled, the app requests a temporary disconnect for each active audio profile. It can request a restore only for profiles Android agreed to release on that connection. Bluetooth preferences stay unchanged. Some Android versions and vendors restrict these operations. A successful request cannot verify audible sound. |
| Disconnect in Android settings | After releasing control, LibrePods suppresses passive discovery for that pair across app restarts. An observed lid close following an open lid, an audio reconnection or unpairing clears the hold. If the lid report is missed, a fresh discovery can connect again after five minutes. Expiry alone does nothing. Explicit connection requests remain available. |
| Manual Bluetooth control | On Android 17 and later with Companion Device Manager, connect the headphones first. In their settings choose **Allow Bluetooth control** above the disconnect button. Android manages this optional association. The card checks the exact paired address again before requesting call and media audio. If just one route is up, tapping the connect icon requests the missing route and keeps controls available through the existing one. If the second route is already connecting, the app leaves it alone. Without a working route it waits for an audio profile event and lets you retry after 30 seconds without an answer. Revoking the association in Android removes the extra control. Earlier versions retain nearby control and the system Bluetooth picker. |
| Scanning | By default, standby uses lower-power settings and ages out stale observations. If Android's registration limit or a brief screen change delays standby, LibrePods requests batches at most once a second after the next check while the screen is off and no paired signal is fresh. A fresh earbud or case report restores the usual interval. Optionally pause scanning with the screen off. Nearby detection and automatic switching then wait for wake. A single start budget covers retries, wake events and settings changes. Android may further delay delivery. |
| Scan startup | **Find nearby** shows **Starting** while Android registers a scanner. Registration and cleanup run in order on a background worker. Stopping or pausing immediately rejects older callbacks, including errors. If Android is busy, settings changes can wait while the existing scan continues. |
| Idle checks | With the display on and a batch delay below one second, you can turn on **Check less often when idle**. After 30 seconds without a signal from a paired device, LibrePods requests a batch once a second. The first case popup may appear a little later. A new case or earbud signal restores the usual interval. Changing the request interval keeps the same scan running. Immediate delivery and delays of a second or more bypass this option. |
| [Nearby search](#nearby-search) | Open **Find nearby** on a saved device card. Losing the audio connection leaves the finder open. Forgetting the pair closes it. |
| Listening controls | The tile prefers a single eligible pair or a single worn pair. With multiple candidates it opens device selection. Notifications and listening widgets use their own target. Long press the app icon for **Switch mode** or pin a shortcut. The pair keeps two modes for this action. Commands are checked against the current connection. |
| Reconnect from Quick Settings | If no listening mode is available, tap the tile and unlock to reconnect one nearby pair. On Android 17 and later, a pair with Bluetooth control enabled can also be selected without a fresh nearby report when no pair is visible. The tile and device card share a single audio request and retry state. Multiple candidates open the app. A phone call or a call reported by the pair blocks tile reconnection. |
| Nearby connections | With the other host ringing, in a call or hanging up, local calls and new media playback need separate opt-ins. Both start off unless an address-matched 1.x setting explicitly allowed that trigger during calls. Existing playback and unknown accessory states cannot interrupt a call. Automatic takeover requires one eligible, recently seen, worn pair. |
| Settings | Dynamic lists refresh rows and actions together. Switch rows expose their current state. The Apple switch sends one change on a completed drag, even with delayed device feedback. Cancelling or returning to the original state sends nothing. |
| Device identity | In **About**, tap **Model Number** to compare the A-number printed on an earbud or inside an ear cup. The case has a separate number. **This connection** requires a valid report from the current device session. **Saved** shows the last known number. The lookup runs offline and leaves the device unchanged. Reveal serials only when needed and close the dialog before sharing screenshots. |
| Battery and overlays | Earbuds keep separate discharge segments. AirPods Max use a single headset series. Time left is a rough estimate when enough observations are available. Dated history can cover one, seven or thirty days. Hiding history leaves the records intact. A stale scan closes the proximity card. A new lid event can show it again. The optional video follows the card theme and falls back to the device image if decoding is unavailable. |
| [Case popup](popup-behavior.md#android-2x) | Open **Overlays** for a pair. The on-page preview needs no permission. With overlay access, test the full-size card or follow the guidance below the switch to verify a real opening. Both previews use the current model and available battery levels and cannot connect a device. |
| Connection island | New installs size each island for the display, text scale and camera cutout. On a narrow cover screen at larger text sizes, the expanded island can omit the decorative picture to make room for the device name. Existing installations keep their saved pixel sizes. Switch automatic sizing on or off separately for compact and expanded views. Turning it off restores that view’s manual width and height. |
| Reconnection | The island waits for a live earbud or headset reading. If that reading disappears, a dash replaces the previous charge. A real zero stays visible. With ear detection and **Keep compact island visible** enabled, putting the buds back in restores a window hidden on removal in the same session. Manually dismissed windows stay closed. |
| Launcher widgets | Battery widgets can follow a connected pair or pin one device. Automatic mode prefers connected, nearby, then historical readings. A disconnected Max keeps a single headset slot. The optional Material treatment uses system colours and marks charging with a wavy ring. A star marks history. A dash indicates missing data. Zero is valid. Restore remaps old widget IDs in one transaction. |
| Shortcuts | Each ear can have its own listening cycle or a long-press action. Supported earbuds also expose double and triple presses. The volume preset changes one Android step per double press. Review before saving or reset to firmware defaults. Media keys require a current session, the matching output and no known active call. [Setup and limitations](manual-scenes-and-stem-shortcuts.md#stem-shortcuts). A background app launch needs notification interaction. Expired requests and replaced sessions are rejected. The optional FOSS camera action requires the selected camera in the foreground with the screen unlocked and the existing root integration enabled. |
| Head gestures | Choose which motion answers or declines calls. The preview and a ringing call can share the motion stream. Media gestures require an explicit foreground session for the current device. Pausing the preview stops its detector and clears its calibration. An optional on-screen posture reminder needs a fresh upright calibration and five continuous seconds above the tilt threshold. It stores no movement history. |
| Sleep | Manual per-pair timers coexist with sleep detection. Scheduling uses inexact Android alarms. An expired, cancelled or retargeted timer cannot change another session. |
| Media handoff | If the headphones report a change from local to remote ownership during a connection, LibrePods cancels pending automatic playback for that pair. It sends a pause only for fresh reports with active media still routed to the same pair, outside a call. An initial remote report after connecting does not pause playback. |
| Audio | Automatic pause and conversation volume follow the media route. The high-quality recorder uses the AirPods microphone. Live Listen uses the phone microphone and the selected AirPods. A change to the input or output stops the stream. |
| Microphone mode | Automatic, Always Right and Always Left refer to the headset microphone. The checkmark follows the latest report on this connection. No report leaves all choices unchecked. Select a side or read the controls explicitly. An edit waits up to four seconds for a matching report. The app does not resend the choice after a timeout or reconnect. |
| Conversation Awareness | The optional **Only with both earbuds in** setting applies to LibrePods playback actions on earbud models. It requires a distinct in-ear report for each side. Losing one ends the local volume adjustment. Ear detection may still pause media independently. The setting never toggles the firmware control. A stop-speaking report can restore the volume or resume an app-initiated speech pause even if the noise control mode never changes. Manual volume changes still take priority. |
| Translation | Uses installed system recognition, translation and speech services. Captions work without a voice model. Speaker output requires an explicit selection. The most recent twelve lines stay in memory during a session. |
| Hearing | Adjust left and right ears separately or select both. Review the changed values for each ear before saving hearing results, amplification or custom transparency. The editor accepts 0–100 dB HL at eight frequencies per ear and preserves untouched imports outside that range. Saving checks the baseline, reply and readback. If an acknowledged hearing aid change takes time to appear on both sides, LibrePods can read up to three more times within the same four-second deadline. It sends the write only once. A new session invalidates pending confirmations. Enabling Hearing Aid has a separate confirmation. The swipe gesture switch applies immediately. Model, vendor integration and entitlement checks still apply. |
| Contact | GitHub issues can open with a blank template or optional version, build and device details. The URL reaches GitHub as soon as it opens. A missing email app leaves the draft intact. |
| [Media output](connection-health.md#android-20) | If playback advances but you hear nothing, choose **Check media output** under **Connection health**. It reads Android’s output for music once and warns if media is muted or at zero. It leaves playback, routing and volume unchanged. |
| Control updates | **Refresh status** in Connection health rereads available evidence. **Read controls from headphones** requests notifications once over the existing control connection. The app waits four seconds for a new control value. Silence is inconclusive. This check does not change a setting, reconnect or confirm the audio route. |
| Heart rate | With monitoring enabled on a supported model, the live reading and measurement time appear together. Both disappear when monitoring stops or the reading expires. The 15-second window includes time spent asleep. The service checks again on screen wake. Local history and high heart rate alerts are separate options. |
| Health Connect | When allowed, the app groups up to 15 readings or 15 seconds of data per write. Stopping a measurement flushes the remaining readings. Permission is checked at the start and again before writing. A revoked permission, a failed write or terminating the service may discard pending readings. The app keeps no export file and never resends local history. Health Connect outages do not delay live alerts or local saves. |
| Diagnostics | Support reports can be previewed before connecting. Only reviewed status fields reach the document picker. Raw packets, addresses, names, keys and audio are excluded. Debug packet summaries are a separate opt-in, bounded session view. |

A successful socket write means that the transport accepted the bytes. Device reports and readback provide stronger evidence. This distinction matters for rename, mode changes, hearing settings and scenes.

Motion and heart rate reports can cross Bluetooth reads or share a read. The receiver uses the RTBuddy length field to separate these reports and preserves a following control message at the declared boundary. Each socket keeps at most one partial report with up to 16 KiB of payload. It rejects continuations after two seconds. A fresh control header at the start of a read takes precedence over a truncated report. Ordinary messages keep their original read boundary.

## When Android plays audio but the device list is empty

Tap **Check connected headphones** on the empty list. LibrePods reads
Android’s connected media and call profiles and checks paired devices for
the AirPods control service. It can refresh an incomplete service list once
per device, even if both profiles report the same pair. This action does
not start a device scan, pair with anything or change your audio route.

- If no paired audio device was connected, enable media or calls for your
  AirPods in **Bluetooth settings** and check again.
- If audio was connected but no control service was reported, reconnect your
  AirPods in Bluetooth settings. A Bluetooth name alone cannot identify a pair.
- If the check was incomplete, verify Bluetooth and the **Nearby devices**
  permission. An incomplete result cannot establish compatibility.

## Checking Conversation Awareness

Start a track through the headphones, enable Conversation Awareness and speak.
If **Pause music** is on, the app pauses the track instead of changing volume.
If you hear no change, check the current media output and any two-earbud
requirement first. The headphones also need to report speech.

Choose what the two percentages mean under **Base percentages on**. For
example, with your music at 10 out of 20 and the first slider at 50%,
**Volume before speaking** lowers it to 5. **Maximum volume** keeps it at
10. Neither choice raises quiet audio. To disable automatic changes, turn
off **Conversation Awareness** in **Audio**.

LibrePods checks the media volume after each step. A slow Bluetooth update has up
to 240 ms to appear. If the phone still reports the previous level, the app stops
the adjustment and shows a hint under Conversation Awareness. The hint clears
after a confirmed adjustment or a disconnect. It stays in memory for this
connection and is excluded from diagnostic exports.

If the headphones stop reporting speech before the end of a conversation,
tap **Restore previous volume** under the sliders. The button appears once
LibrePods has confirmed a lower volume. The app checks that the same headphones
still have the same media level and volume scale before restoring it. This
action leaves playback paused if you paused it.

[Android 17 can silently ignore background volume changes](https://developer.android.com/about/versions/17/changes/bg-audio),
including after a service starts at boot. Open LibrePods and try again during
playback. An unconfirmed change alone cannot identify the cause.

## Media EQ on this phone

Connect one pair, select it as the only media output and open **Audio → Media EQ**. Lower the volume first. Switching off EQ, taking a call or changing outputs can restore a louder signal. Select a frequency on the chart or with a frequency button. Adjust the left and right levels in 0.5 dB steps. The two lines show the requested levels after balance. Each band can cut up to 10 dB. Near the balance limit, the app reduces existing differences to keep the final gain between −30 and 0 dB. The separate **Equalizer** entry controls supported headphone firmware.

Turn on **Use until disconnected**, then open one compatible music or video app. The phone has to report the matching Bluetooth output and one media player. The player has to announce a positive audio effect session. Reopen the player if it was already running. Some players and device audio stacks do not support this. Media EQ never requests session zero or changes the system volume. A flat curve releases processing. Calls, competing audio and a change of output suspend it. Check the status before comparing the sound.

On supported pairs with access to hearing settings, turn off Media EQ to import a fresh hearing profile. Import replaces the draft after confirmation. It uses relative differences for attenuation, leaves the headphone settings alone and provides no hearing test or medical correction. Save explicitly to keep a curve in encrypted, device-local storage excluded from backup. Activation always starts off on a new connection. Delete a saved curve from Media EQ, or clear all saved copies from **Settings** without connecting the headphones. The latter leaves current playback and unsaved edits alone until disconnection.

The implementation adapts [Howenxiang’s proposal](https://github.com/librepods-org/librepods/pull/1042). Test live routing and audible changes with real headphones. The silent stereo instrumentation tests only exercise the Android processor, player priority, storage and refusal of a missing output.

## Saving a recording

Open **Settings → Saved recordings** to browse files without connecting your headphones. You can also use the list in **Recorder**. Tap a recording to open it in a player. Android grants that player read access to the selected file. Tap the save button on the right to write a WAV copy to a location you choose. LibrePods processes audio on the phone. Choosing a cloud folder gives the storage provider the copy.

| Option | Effect on the copy |
| --- | --- |
| Original audio | The default for each new export. Copies every byte, including the WAV header. |
| Reduce low rumble | Applies an 85 Hz high-pass filter to each channel. Available from 12 ms. |
| Reduce steady background noise | Also reduces persistent sounds such as hiss. Available from 640 ms. Voices may sound different. Sudden noises and other speakers can remain audible. |

Effects work on finalized PCM recordings from the app. They leave your original file, microphone and calls unchanged. Older or incomplete files can still open in a player. If a save fails or you cancel it, check the destination for a partial file. LibrePods does not delete documents from your storage provider.

## Battery readings from nearby devices

The last known levels for a paired set of earbuds and its case can come from Bluetooth advertisements as well as a control connection. Each component keeps its own observation time. A delayed batch can fill a missing slot without replacing a newer reading. A change to 0% counts. For an unchanged level, advertisements refresh the stored time at most once every 30 seconds.

Historical levels are for display only. They cannot indicate active charging, start a discharge estimate or trigger a connection. Hiding history on a device also hides its saved readings in widgets.

## Nearby search

If the app opens a connected device’s settings, go back to the device list. Choose **Find nearby** under the pair you misplaced. The button appears once LibrePods has the pairing information needed to recognize its Bluetooth broadcasts. You can search while audio is disconnected.

Walk a few steps and pause. More bars and a less negative reading mean a stronger signal. For example, −48 dBm is stronger than −73 dBm. Compare each meter with its own earlier reading. Walls, body position and the transmitter affect signal strength, so the display cannot tell you a distance or direction.

The earbuds and a compatible case can broadcast independently. AirPods Max have one meter. After five seconds without a fresh report from a component, its meter clears the bars and shows when the phone last heard that component during this search. The time uses Android’s scan timestamp, even when the phone receives a batch later. Pausing or leaving the screen clears these signal times. Some models go quiet when asleep or only broadcast briefly.

The **Last reported battery** card below the meters can help when a device is quiet. Each component shows the time of its own battery report, including a real 0%. These times can come from a Bluetooth advertisement or a control connection. They do not tell you when audio disconnected or where the device was. The card uses the same per-device history switch and age limit as the device list and works when scanning is unavailable.

To follow one meter by touch, choose the buds, headphones or case under **Vibrate the phone when the signal gets stronger**. Your phone gives a short tap when the selected signal strengthens. During a steady rise, another tap needs a further 5 dB gain. Taps are at least 1.5 seconds apart and follow Android’s touch feedback settings. The option starts off and resets when you leave the finder or the app pauses.

The finder uses the existing scan and only listens for readings while its page is active. It leaves the scan settings and audio connection alone. Signal history stays in memory and clears when you leave. The feature does not require a location permission, Apple account or network connection. It cannot ring the case.

## Verification

Use [build and capture commands](../android/README.md) for the 2.x app. The [中文验收清单](android-verification-zh.md) covers real hardware checks. The upstream rewrite and legacy implementation still differ in the Bluetooth stack, the full Rust protocol pipeline and some automatic audio policies. Firmware behavior, vendor hooks, microphone routing, launcher rendering and background limits require testing on the target system. Tests check all 15 packaged languages for matching application and shared resource keys, formatting arguments, escaped percentages and locale-specific plural forms. These checks cannot verify the quality of the translations. Some screens still contain English text outside Android string resources.

Run the legacy checks from the repository root with the same SDK and JDK used for the build.

```sh
(cd android-legacy && ./gradlew :app:testFossDebugUnitTest :app:assembleFossDebug)
(cd android-legacy/app/src/main/rust && cargo test --locked)
python3 android-legacy/tests/test_sdp_hook.py
for check in android-legacy/tests/*/run.py; do python3 "$check" || exit 1; done
```

The manual workflow that publishes a preview requires a successful CI main push, a matching checked-out revision, the pinned release certificate, a matching APK checksum and a matching tag. Debug-signed packages are for testing only.
