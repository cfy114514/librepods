# Android Rust rewrite

This log describes the 1.x fork now in `android-legacy/`. Historical paths and build sizes below reflect their original checkout. See the [2.x integration notes](android-integration.md) for current coverage.

## Working checkpoint

- Branch: `codex/android-rust-overnight`, based on the fork's `codex/android-compact-rust` at `59baaa8` (`v1.0.6-airpods5.8-preview.1`). The fork's stable `main` was at `801b5ad` when fetched.
- The preview already ships the Rust JNI core for audio, battery display, BLE status, equalizer, card geometry, hearing settings, gestures, head tracking, orientation and boot events.
- AACP headphone accommodation now uses a Rust frame codec. The readback fixture distinguishes the first of four EQ blocks, and the wire fixture checks signed zero and raw float bits. TiPi routing replies now identify device names and event tags in binary Rust code. Normal release builds no longer decode the whole routing reply as UTF-8.
- Live head-tracking reads now pass the socket buffer and exact payload length to Rust. Normal motion reports skip the full-packet JVM copy and diagnostic log, including reports with multi-byte sequence numbers. Descriptor and malformed frames remain available for diagnostics.
- The Rust WAV decoder reads chunk headers and format fields in blocks through the caller's reusable buffer. The new regression covers fragmented reads, a skip fallback, a large caller limit, and propagation of the original I/O exception.
- AACP battery packets are decoded once in Rust. Live state and history share the unsigned readings in their original order. Missing levels preserve the last known percentage in live state without creating a history reading.
- The Rust AACP control codec builds both bare commands and complete send frames, and preserves the variable number of leading AACP headers on input. The service receives the already parsed command so the normal receive path decodes it once.
- The ATT reader uses the receive buffer directly for frame inspection. Only an accepted reply or a notification value gets an owned copy, so queued data survives the next read.
- Rust decodes AACP device-information fields and validates connected-device framing. The platform decoder supplies replacement characters for malformed UTF-8, while Kotlin formats addresses in wire order and owns the session snapshot.
- Rust validates proximity-key entry headers without reading the key values. Android copies the selected keys only after validation and still accepts the firmware's complete single-key reply. New packet diagnostics hide the key payload and existing app history is redacted when loaded. Previously exported logs are outside this change.
- Rust decodes AACP audio-source and stem events. Audio-source and TiPi routing replies now carry the sender address and metadata in one JNI return value, avoiding both temporary arrays previously used to reverse the address.
- Rust decodes ear detection and conversation awareness once per notification. Android keeps its existing broadcast values and media policy, including the different broadcast positions and policy tail in extended ear-detection frames.
- Rust builds the AACP handshake, feature flags, notification, proximity-key requests, equalizer-enable frames and rename commands. Startup sends retain their ordering and timing. Rename validation counts UTF-8 bytes without allocating a temporary array, and real sends build the final packet in one step.
- Rust builds the seven outbound TiPi layouts. Their bare and framed bytes match a fixture captured from the prior Kotlin writer, including case-sensitive source text, fixed padding and the nearby-UI offset. Kotlin still chooses the peers and sequences the sends.
- Rust builds ATT read/write requests and decodes receive headers without copying their bodies. The Android mailbox retains one matching reply, and notifications with a high handle byte never alias a supported one-byte handle.
- BLE proximity decoding now returns the model ID, color and connection code alongside battery and wear status in the same JNI value. Known labels and signed/unsigned unknown-code fallbacks match the existing scan behavior.
- Expired, duplicate and superseded BLE observations now skip address verification, encryption-key lookup and payload decoding. Final admission still checks the current identity and timestamp after decoding.
- Rust PCM conversion now selects the sample format once per block. The optimized Windows i5-13400F host benchmark lowered median PCM16 conversion from 28.1 to 15.5 ns per 1,024-sample block. PCM8 and float32 timings were close to baseline. All PCM8 and PCM16 values and one million float bit patterns matched exactly. This measured the conversion kernel and did not measure Android playback or JNI overhead.
- The Android release build keeps Cargo's default optimization profile. With Rust 1.100.1 and FOSS API 33, the stripped libraries across four ABIs totaled 2,067,372 bytes. Thin LTO with an explicit `cdylib` build saved 1,800 bytes in total and increased `armeabi-v7a` by 19,340 bytes. All 40 JNI exports and 16 KiB load alignment matched. The existing mixed `cdylib`/`rlib` invocation did not pass an LTO flag to `rustc`.
- Rust checks the AACP header and minimum payload size and returns the unsigned opcode in one call for normal dispatch. The short-packet diagnostics, unknown opcode callbacks and borrowed head-motion fast path preserve their previous behavior.
- Custom EQ writes now build the full wire frame in Rust, removing the extra JVM byte array from direct sends and queued slider updates. Exact bare packet bytes remain available. Custom EQ readback returns its fields as a JNI primitive, preserving the unsigned length, signed state and band values, and tolerance for trailing bytes.
- Rust builds the four legacy head-tracking start and stop variants and the discovered-service request in a single JNI output. The discovered path skips preparing a legacy packet. Exact bare and framed fixtures cover all legacy variants and the two-byte service ID.
- The AACP device-information decoder reads the payload into a 256-byte Rust stack buffer, which fits the documented 222-byte frame. Longer frames use a heap buffer and the same field scanner.
- The FOSS and Play debug APKs built and each passed all 639 JVM tests. Both export the three head-tracking JNI entry points on all four ABIs. The BLE scan ordering, head-tracking stop/discovery and ATT lifecycle reproductions passed 20, 26 and 7 cases respectively. Windows host `cargo test --locked` and formatting checks also passed.

## Signed release checkpoint

The candidates were built from source commit `e63f6b0` as `1.0.6-airpods5.8-preview.1`. The table records their original Gradle output paths. The local copies were removed after `b907780` was pushed. The signed preview from `59baaa8` is available in the `artifacts/android-1.0.6-airpods5.8-preview.1` branch.

| Variant | Local artifact | Bytes | Verification |
| --- | --- | ---: | --- |
| FOSS | `android/app/build/outputs/apk/foss/release/app-foss-release.apk` | 46,132,936 | APK signature v2 and 16 KiB ZIP alignment |
| Play | `android/app/build/outputs/bundle/playRelease/app-play-release.aab` | 22,448,123 | JAR signature integrity and `bundletool validate` |

Both candidates contain the same 42 Rust JNI exports in each of the four Android ABIs. The four Rust libraries in each candidate total 2,066,876 bytes and their ELF load segments are aligned to 16 KiB. The FOSS release APK updated successfully on an isolated Android 36 x86_64 emulator. A cold start displayed the release notes and loaded the packaged Rust library.

The December 3 branch build for `b8aec08` includes the bottom connection card fixes
for BLE advertising gaps, service recreation in the same process, and repeated Classic
disconnect reports. Android CI passed the signed FOSS build, JVM and lifecycle tests,
and Android Lint. The downloadable APK matched the release signing fingerprint and
both published SHA-256 checksums. It includes the required JNI exports in all four
ABIs and passed 16 KiB ZIP and ELF alignment checks.
[CI run](https://github.com/cfy114514/librepods/actions/runs/46934292595) ·
[Signed FOSS artifact](https://github.com/cfy114514/librepods/actions/runs/46934292595/artifacts/15636512563)

End-to-end Bluetooth checks still require an Android device paired with AirPods.

Use the Android Studio JBR at `C:\Program Files\Android\Android Studio\jbr` if Java is absent from `PATH`.

The overnight work window ended on 2026-12-02 at 08:00 Asia/Shanghai.

## Historical source counts and Liquid Glass

The current Rust migration is evaluated by feature completeness, protocol behavior and Liquid Glass parity. The source counts here record earlier checkpoints. They counted nonblank lines in tracked first-party Android production Kotlin, Java, Rust, C and C++ sources and headers under `android/app/src/main`, excluding the vendored XZ decoder, tests, resources and generated files. The baseline was `801b5ad`, the parent of the first Android Rust commit.

| Checkpoint | Lines | Change from baseline |
| --- | ---: | ---: |
| Before the Rust rewrite (`801b5ad`) | 34,095 | |
| Overnight checkpoint (`302a16d`) | 26,992 | −20.83% |
| Battery, glass buttons and retired Android utilities | 26,236 | −23.05% |
| Connection cleanup, live audio, headset metadata and shared scaffold | 26,082 | −23.50% |
| Profile registration, retired AACP sends and connection island | 25,999 | −23.75% |
| Widget publication, Material backdrop and retired Quick Settings dialog | 25,440 | −25.38% |
| Connected settings, camera form retirement and PCM16 fast path | 25,243 | −25.96% |
| Live battery snapshots, TiPi routing scan and diagnostic collector | 25,196 | −26.10% |
| Direct AACP settings state, live audio command handling and sleep timer rendering | 25,136 | −26.28% |
| Shared hearing model, device information and hidden Apple toolbar rendering | 25,018 | −26.62% |
| Connected-device decoding, Adaptive Audio rendering and shared history workers (`b907780`) | 25,014 | −26.63% |
| Scene presets, stem shortcuts, battery sessions and connection health merged into the Rust branch | 27,834 | −18.36% |
| Single-call routing replies, shared observation sampling and simplified settings | 27,682 | −18.81% |
| Connection island fix, Rust ATT routing and settings rendering | 27,674 | −18.83% |
| Rust battery session framing, shared carousel layout and Android receiver cleanup | 27,592 | −19.07% |
| Complete AACP send frames, shared capture sessions and settings choices | 27,481 | −19.40% |
| Shared Rust receive classification, atomic service flags and settings input | 27,404 | −19.62% |
| Rust Transparency frames, shared BLE admission and embedded settings controls | 27,244 | −20.09% |
| Shared AACP and ATT ownership, profile state and Hearing Aid confirmation | 27,211 | −20.19% |
| Bound Rust AACP startup frames and shared device settings rows | 27,128 | −20.43% |
| Rust ear and conversation dispatch, shared battery ownership and presentation | 27,025 | −20.74% |
| Lease-bound ATT warm-up reads and shared connection health evidence | 26,993 | −20.83% |

- Rust writes all three AACP battery readings into a buffer owned by the notification handler. Repeated and unknown components still reach history in wire order. The JNI method uses the same buffer across calls.
- The unused Radare offset finder and Bluetooth metadata declarations were removed. The rebuilt FOSS and Play APKs retain the Xposed Java and native entry lists and the native hook in all four ABIs.
- Liquid Glass buttons create their touch highlight shader on the first press, reuse the inner-shadow blur and skip drawing a fully transparent inner shadow. The call, press-and-hold and microphone pages share their scroll layout.
- Both debug APKs built and passed 639 JVM tests each. On an Android 36 x86_64 emulator, the Apple-style Settings and Troubleshooting buttons responded to touch and returned to the start screen in light and dark mode. The sampled idle screen and return button regions matched the earlier build pixel for pixel. The largest mean channel difference in sampled pressed regions was 0.172 out of 255. These comparisons cover the tested emulator screens.

Socket retirement now shares one identity-checked publication step. The primary AACP and optional ATT deadlines still own different resource scopes. Live Listen and Live Translation share foreground acknowledgement and stop dispatch. The Bluetooth metadata table supplies all 17 existing IDs and generates the writer's allowed set.

Rust validates the inner head-tracking envelope during the existing JNI call. The compiled Kotlin dispatch constructs one motion sample without a report wrapper and still delivers discovery before it evaluates whether to deliver motion. The head-tracking stop and discovery harness passed 26 cases and the disconnect notification harness passed 14, including late cleanup after both sockets have been replaced. FOSS and Play each passed 639 JVM tests.

Apple and Material share one scaffold. In Android 36 emulator comparisons, the home and settings screens matched pixel for pixel below the status bar in both light and dark mode. Settings navigation and back worked in all four configurations. The Apple header continued to blur content while scrolling. The manual scrolls landed at slightly different positions in the two builds.

A2DP and HEADSET create a listener only when entering a platform registration. Requests joining an outstanding registration reuse it, and the next proxy takes the existing ordered map of pending actions. An undelivered registration can still outlive its request deadline, so the service retains it for a later callback. The shared pause action retains the existing permission gates and is still queued independently for each profile.

Rust returns validated AACP reply offsets in one JNI primitive, eliminating the temporary Java array. Unknown key records, duplicate ordering and complete single-key replies remain covered. Removed unused direct-send wrappers after checking production callers, while keeping queued writes and their legacy packet fixtures.

The connection island skips layout writes when the integer height or text margin stays the same. In an Android 36 emulator, the static region of the resting island matched the earlier build in light and dark mode. Short-pull rebound, upward dismissal and downward expansion into the app worked in both modes. FOSS and Play each passed 640 JVM tests. Rust passed 8 tests, and the standalone disconnect, BLE presence, and head-tracking suites passed 14, 52, and 26 cases respectively.

The service and offline receivers share one widget publisher. Battery widgets reuse the history projection and phone reading for each batch and still render using each widget's dimensions. On the Android 36 emulator, two battery widgets and an ANC widget matched the previous output pixel for pixel across service running and stopped states, resizing, and the phone battery switch.

Incoming control notifications carry the AACP opcode and control value in one JNI result. Rust validates the frame and copies only the needed bytes from a padded notification. Fixtures cover the signed and padded values, and the standalone bare and repeated-header decoder stays available.

Material stops recording the navigation body into an unused Haze layer. Apple and Material home and settings matched the previous static app content in both themes. The Apple toolbar and blurred content matched at the same settled scroll positions in both themes, and scrolling and navigating back worked.

Removed the retired Quick Settings activity and its private volume controls, accounting for 521 nonblank lines. Both Debug manifests retain the tile and its binding permission. The emulator showed the same unavailable AirPods / Disconnected tile. Also removed unused ATT wrappers and the service's write-only AirPods information fields. The ATT reader regression passed seven cases and the information writer preserves all twelve preference keys inside the selected-peer guard.

The FOSS and Play Debug builds each passed 628 JVM tests after the retirement work. The difference from 640 comes from the twelve tests for the retired dialog's volume session. Both Debug APKs were rebuilt after the information cleanup, and FOSS passed twenty focused AACP validation and information-cache tests. Rust and the standalone head-tracking regressions passed eight and twenty-six cases respectively.

Connected settings use the existing shared list and toggle components directly. The listening-mode selector and sleep timer reuse their available modes while retaining their separate current-mode defaults. On the Android 36 emulator, the demo settings passed Apple and Material scrolling, audio and connection row checks, and serial-number cycling in both light and dark mode. The eight top and bottom app-content captures matched the previous build pixel for pixel.

The active Camera Control route owns the package field after the old App Settings form and its store entry were removed. The emulator rejected an invalid package, saved a valid package without surrounding spaces, and cleared the override when the field was blank.

Idle and stationary-pressed Liquid Glass buttons skip drag geometry and continue applying pressure scaling. The transform matched the previous output over 2,240 JVM comparisons. In the Apple emulator appearance, the Settings back button's resting, dragged and settled regions matched in both themes. The largest mean channel difference during the held press was 0.0173 out of 255. A normal tap still navigated back.

Rust reads PCM16 WAV blocks directly into its sample buffer. The new regression checks a full block, a short final block and the untouched output tail. On the Windows host JNI benchmark, 2,048-sample blocks went from 809 to 659 ns. The 1,024-sample playback block showed no clear improvement. FOSS and Play Debug each built and passed 629 JVM tests. The standalone WAV and Rust suites passed seven and eight cases respectively.

The battery state publishes one immutable list per changed reading set. BLE and AACP still preserve the last known percentages when a component becomes unavailable, and packet history still receives the original readings in wire order. The service reuses one list for broadcasts, Bluetooth metadata and the connection notification. The battery snapshot fixture covers duplicate reports, invalidation and old snapshot immutability. The BLE presence and disconnect notification harnesses passed 52 and 14 cases.

Rust scans TiPi routing replies once and reads replies through 256 bytes into a stack buffer. Binary tag matching, device-type priority and independent event bits matched the reference across 2,560 generated replies. The Windows host JNI median for a synthetic 96-byte reply without tags went from 474 to 98 ns, and a 96-byte reply with all tags early went from 224 to 129 ns. Android timings remain to be measured.

Liquid Glass icon buttons reuse the recorded inner-shadow layer when the outline, dimensions and radius are unchanged. Compose checks covered 160 cases, including fractional bounds and density changes. The Android 36 emulator matched the Settings back button at rest, dragged and settled in both themes. The largest mean channel difference while held was 0.0674 out of 255.

The diagnostic collector shares subprocess setup and cleanup for one-shot commands and log capture. Standalone process tests verified stop, cancellation, timeout and replacement while an old capture retires. The emulator opened the troubleshooting guide, previewed a saved log, exposed Save and Share, and deleted the test entry. FOSS and Play Debug both built and passed 631 JVM tests.

The settings ViewModel observes the existing AACP manager directly. It keeps the same 26 controls in order and drops three unused UI fields. The call, long-press and microphone pages use the existing choice component with fewer adapters. On the emulator, Apple light and Material dark passed selection and navigation for all three pages. The 12 app-content captures matched the previous build pixel for pixel.

Live Listen and Live Translation use one foreground command and microphone-lease path. The focused JVM fixture covered startup, timeout, stale commands, stop and cleanup. On the emulator, Live Listen displayed the missing-earbuds error, released its service and accepted another request.

Rust directly decodes the captured motion-only envelope with one to five sequence bytes. Descriptor and other frames still use field parsing. Differential coverage checks truncation, byte mutations and duplicate commands. The Rust suite passed nine cases, the head-tracking JVM suite passed ten and the standalone stop/discovery harness passed 26. On the Windows host, a one-byte-sequence motion frame had a median of 92.3 ns compared with 112.7 ns before. The measurements overlap and Android timing remains unmeasured.

The Sleep Timer sheet no longer records an unused backdrop layer. The Android 36 emulator tested Apple light and dark duration adjustment, target selection, Back and swipe dismissal. At the same settled scroll position, all four app-content captures matched the previous build pixel for pixel. FOSS and Play Debug each built and passed 631 JVM tests.

Hearing Aid and Transparency share a stereo model, while their editors retain each page's channel and voice rules. JNI passes the channel controls directly to Rust without a temporary JVM array. The encoding and editor fixtures cover both Transparency lengths, optional voice, Hearing Aid header and tail preservation, and raw float bits. A draft saved by the previous build restored with the same values. The combined hearing slice removes 106 nonblank lines.

Device settings derive model information, firmware and serials from one owned device record. The service publishes changed cache values, and the ViewModel checks the selected peer against the same record it displays. The navigation header observes its title and play state independently of other device state. On Android 36, all 12 device settings, About and firmware captures matched across four Apple and Material appearances. The demo paused and resumed head tracking from the toolbar in Apple light and Material dark.

The Apple scaffold skips its full-page Haze capture while the toolbar is fully hidden and keeps capture during the transition. The Android 36 emulator navigated to Release Notes, swiped to the next card and returned in both themes. The first card and returned Settings content matched pixel for pixel, including a quick Back during entry.

At the hearing and toolbar checkpoint, FOSS and Play Debug each passed 633 JVM tests, the Rust suite passed nine tests, and the standalone BLE lifecycle regression passed 52 cases.

Rust now validates and extracts connected-device records in one JNI call. The tests cover wire order, signed metadata, trailing bytes and the 255-record limit. Android reads saved stem actions from the existing preferences and shares workers and snapshots for packet and battery history. Both Debug builds passed 634 JVM tests, and Rust passed eleven tests.

Adaptive Audio settings no longer record the whole page into an unused graphics layer. On the Android 36 emulator, the resting app content matched the previous build pixel for pixel in Apple light, Apple dark and Material dark. The slider responded to adjustment in all three appearances. The manually dragged Apple captures settled at slightly different positions.

The October branch's scene presets, per-side stem shortcuts, battery sessions, connection health and popup fixes now use the Rust branch's current transport and ownership checks. Scenes use the same queue as manual settings and check incoming device reports for a matching value. Battery sessions reuse the Rust-decoded readings and keep the originating socket and receive time. App and system actions remain behind the existing guarded shortcut flow.

After the merge, FOSS and Play Debug built, passed 733 JVM tests each and passed lint. Standalone tests passed 89 BLE, 75 overlay/disconnect and 103 scene, stem and observation scenarios. On Android 36, Apple light and Material dark opened and refreshed Connection Health, opened Scene Presets in demo mode and saved the camera action in the stem shortcut picker.

The merged features increased first-party production source by 2,820 nonblank lines.

The Rust AACP dispatcher now validates and decodes TiPi routing replies in one JNI call. The receive fixture verifies that reused-buffer trailing bytes never trigger callbacks and that the device type is updated before ownership and nearby-UI callbacks run. Rust also returns WAV metadata without allocating a Java array. PCM streaming retains unsigned RIFF lengths and reads bounded blocks even when the advertised length exceeds 2 GiB.

The service uses one published control connection record and one receive-thread context. A generation check fences availability reads across connection replacement, including when the same empty state returns. Battery sessions and connection health share one sampler for in-flight reads and lifecycle retirement. Connected settings share their listener lifecycle and write preparation.

Opaque Material sheets skip background sampling, vibrancy, blur and lens effects. On Android 36, Apple light Connection Health, Scene Presets and the shortcut picker matched the earlier app content pixel for pixel. Material dark Connection Health and Scene Presets also matched. The Material picker differed at 361 edge pixels, with a maximum channel difference of 13 out of 255. Both themes passed health refresh, opening Scene Presets and saving a stem shortcut.

The troubleshooting list and log preview matched the previous build pixel for pixel. The emulator exercised individual deletion and a partial bulk deletion. A failed deletion kept the affected entry visible, and opening another log no longer replaces the file associated with a pending export.

FOSS and Play Debug built and each passed 734 JVM tests. The Rust suite passed eleven tests. The standalone scene and session-health suites passed 41 and 32 scenarios respectively.

The “Connected” island remembers whether it has been shown for the selected AirPods' Bluetooth Classic link. The previous APK reopened the island after its timeout in an Android 36 background replay. The fixed APK ignored five repeated broadcasts after the timeout and showed the next island after the adapter was turned off and back on. The island harness passed 28 cases, including a selected-device Classic disconnection and a replaced control socket.

The ATT reader routes frames in Rust before asking the pending-response mailbox to match a reply. In the same ten-frame replay, mailbox lookups went from ten to four. Notification callbacks still use owned values and preserve the original handle and response matching. The standalone reader and Rust tests passed eight and eleven cases respectively.

The discharge estimator retains the current discharge segment for each bud. A 25,445-observation comparison matched the previous display and estimates. Head tracking shares the applied request with startup and retry handling. FOSS and Play Debug each passed 736 JVM tests. The half-step PCM gain path matched the previous output across all 65,536 input samples at eight gain settings in a desktop JVM comparison.

Apple settings record the page backdrop while a sheet needs it. On Android 36, the Connection Health, Scene Presets and stem picker captures matched the earlier Apple light content outside the system bars. The health refresh and picker save also passed in Material dark. The Apple light purchase and license screens matched before and after the unused page backdrop was removed. Equalizer drag and reset worked in the Apple light demo.

The Rust AACP dispatcher identifies exact three-slot battery session notifications during frame inspection. The existing battery decoder still accepts the same frames for live and history updates, and session recording keeps the original socket and receipt time. Connection health and battery history share Bluetooth address normalization.

Onboarding and Release Notes share the Material carousel frame and their centered headings. The carousel settings, insets and card masks retain the same values. Service and overlay receiver registrations use the API 33 forms supported by both APK flavors.

FOSS and Play Debug each built and passed 736 JVM tests and Android Lint. Rust passed eleven unit tests, and the standalone lifecycle suites passed 315 cases. The release-note geometry harness matched native and preview drawing commands for 4,675 outlines.

This checkpoint removes 82 more production lines. The source is 6,503 nonblank lines below the original count, with 10,545 lines remaining to reach half.

Rust now emits only complete wire frames for AACP control commands, startup requests, device renames, audio routing and head tracking. The fixtures check the full frames, including the earlier encoders' payload bytes. The control decoder still accepts both bare packets and repeated headers.

Live Listen and Live Translation share capture phases, lease IDs and retirement checks. Each feature supplies its own errors and publishes its own finished state. Startup settings and the camera listener share preference registration and rollback, and the settings lists reuse their existing themed rows with typed choices.

Compared with `8f5836a`, all 16,898 frames in the host JNI comparison matched byte for byte. FOSS and Play Debug each passed 737 JVM tests and Android Lint. All 315 standalone lifecycle cases and eleven Rust unit tests passed. The 16 settings-choice comparisons matched row order, selection, availability and click behavior.

This checkpoint removes another 111 nonblank production lines. The source is 6,614 lines below the original count, with 10,434 lines remaining to reach half.

The AACP inspector reads one prefix for control commands and head-tracking lengths. An independent host JNI comparison matched the previous output for 314,132 inputs. The ATT reader and response mailbox use the same native frame classification. ANC updates consume the decoded command byte directly.

The service keeps its nine observed flags in one atomic snapshot. The order and startup defaults of all 21 seeded preferences and the four distinct key-removal defaults match the previous implementation. Rename uses its existing single-line input, and connection-health, scene and shortcut sheets share the bottom-sheet footer.

FOSS and Play Debug each passed 737 JVM tests and Android Lint. All 315 standalone lifecycle cases and eleven Rust tests passed. Native and preview drawing commands matched for 4,675 release-note outlines.

The warmed Android 36 software emulator rendered the Apple-light reference home from `59484e9`. Recurring Quickstep and Android system ANR dialogs covered the reference, so the pixel comparison for the connection-health sheet remains unverified.

This checkpoint removes another 77 nonblank production lines. The source is 6,691 lines below the original count, with 10,357 lines remaining to reach half.

Rust now creates fresh Transparency frames without reading a newly zeroed Java array. Hearing Aid edits keep their original packet headers and trailing bytes. BLE admission applies one observation watermark, and the lid timeout continues to measure from delivery of the newest accepted broadcast. Scene settings share a command and capability mapping, and the result status determines whether a setting still awaits confirmation.

The settings switch and noise-control selector use their existing production drawing and gesture logic in the settings components. The source comparison matched the Apple switch and noise-control rendering inputs, gesture settings and row semantics. This checkpoint has no new device pixel comparison.

A host comparison against `8b3a67e` matched all 21,196 hearing encode outputs or expected exceptions. It covered both Transparency lengths, invalid inputs, raw float bits and Hearing Aid headers and tails. Both debug APKs contain the new hearing JNI entry point in all four Android ABIs and passed signature and 16 KiB ZIP alignment checks.

FOSS and Play Debug each passed 737 JVM tests and Android Lint. Rust passed 11 tests, and the standalone suites passed 315 scenarios. All four scene negative controls failed the intended assertions. Native and preview drawing commands matched for all 4,675 release-note outlines.

This checkpoint removes another 160 nonblank production lines. The source is 6,851 lines below the original count, with 10,197 lines remaining to reach half.

The AACP connection owns its optional ATT socket through the same service binding. The publication lock now orders service replacement with socket publication and explicit or peer-change retirement. A reader disconnect still notifies observers only when it removes the exact published AACP socket. Process-level profile acquisition and service-level profile requests reuse their own ticket checks, and the audio ownership state now shares the snapshot read by media callbacks.

Hearing Aid owns its confirmation dialog. Its Material and Apple Liquid Glass drawing and transition bodies matched the previous source, with the same text, actions and gesture modifiers. Device pixel comparison remains outstanding.

The standalone suites passed 319 scenarios. The BLE publication replay rejected a delayed optional ATT attachment after a peer change or a same-peer AACP replacement. It also rejected delayed primary publication after service replacement. The disconnect replay preserved a true EOF notice and verified that old cleanup retained neither ownership nor control over the replacement sockets. The new tests reproduced three obsolete-service publication and retirement failures against `ca609bc`. Rust passed 11 tests, and native and preview drawing commands matched for all 4,675 release-note outlines.

FOSS and Play Debug each built and passed 737 JVM tests and Android Lint. Both APKs passed signature, 16 KiB ZIP alignment and four-ABI checks.

This checkpoint removes another 33 nonblank production lines. The source is 6,884 lines below the original count, with 10,164 lines remaining to reach half.

One Rust encoder produces all six AACP startup request forms, including the separately framed handshake and RtBuddy head-tracking discovery. The immediate, spaced, and delayed requests keep their order and key masks. The sender checks the originating AACP socket and device session through the last output-stream lock check. A host comparison against `5df869f` matched the output bytes or exception for all 65,536 selector and key-mask combinations.

The device settings page uses its existing rows directly for call controls and press-and-hold actions. The source comparison preserved row order, labels, navigation, state and the Apple and Material previews. ATT refresh keeps its pending, publishing, subscribed and finished phases in one field. Device pixel comparison remains outstanding.

The standalone suites passed 324 scenarios. The startup replay exercised all three send schedules, connection replacement inside each send group, an old writer blocked on the output stream, a new session on the same socket, peer selection changes and an ordinary write failure. The ATT refresh replay gave the same results for all five before and after scenarios. Rust passed 11 tests, and native and preview drawing commands matched for all 4,675 release-note outlines.

FOSS and Play Debug each built and passed 737 JVM tests and Android Lint. Both APKs passed signature and 16 KiB ZIP alignment checks and contained the shared startup JNI entry point on all four ABIs.

This checkpoint removes another 83 nonblank production lines. The source is 6,967 lines below the original count, with 10,081 lines remaining to reach half.

The Rust AACP inspector returns the ear and conversation data as part of its frame classification. Extended ear reports retain their original broadcast positions and use the final pair for the wear policy. Conversation levels stay unsigned and malformed events cannot update the live conversation. Device information scanning walks nonempty fields after the binary prefix and marker, preserving offsets and the existing missing-field behavior.

Separate host JNI builds matched `3bc8616` for 724,001 ear frames, 16,844,065 conversation frames and 52,773 device-information inputs. The comparisons covered long and truncated frames, unknown or malformed fields, all unsigned conversation levels, and the device-information buffer boundaries.

Battery history and sessions use the existing lease and connection objects as ownership keys. The persisted battery history uses the same keys and scheduling. The battery display keeps its two previews, charging animation behavior and JNI method signature. Device pixel comparison remains outstanding.

The standalone suites passed 324 scenarios. The battery session and observation tests rejected all four isolated regressions, and the focused battery history and session suite passed 59 JVM tests. Rust passed 11 tests, and native and preview drawing commands matched for all 4,675 release-note outlines.

FOSS and Play Debug each built and passed 737 JVM tests and Android Lint. Both APKs passed signature and 16 KiB ZIP alignment checks. All four ABIs exported the shared AACP inspector and the battery view JNI entry point.

This checkpoint removes another 103 nonblank production lines. The source is 7,070 lines below the original count, with 9,978 lines remaining to reach half.

ATT startup reads and cached settings reads now use the same reader-bound request path. Startup captures one reader before its first read and keeps forcing a wire request for each characteristic. Settings keep using nonempty cache entries. Both paths retain the two-second deadline, response draining and notification-before-reply precedence. ATT settings writes use the existing binding validation.

Passive connection health uses the last observation's identity to fence delayed profile queries, including when a new event repeats the same value and timestamp. App Settings and unsupported-device onboarding share the same two adjacent information cards. Their rows, order and navigation remain the same. Device pixel comparison remains outstanding.

The standalone suites passed 328 scenarios, including all 12 ATT lifecycle cases. Two of the new cases reproduced the old startup read on a replacement reader using `5176b02`, including replacement on the same socket after the first startup request. The session health and observation suites rejected four isolated regressions. Rust passed 11 tests, and native and preview drawing commands matched for all 4,675 release-note outlines.

FOSS and Play Debug each built and passed 737 JVM tests and Android Lint. Both debug APKs passed signature, 16 KiB ZIP alignment and four-ABI checks.

This checkpoint removes another 32 nonblank production lines. The source is 7,102 lines below the original count, with 9,946 lines remaining to reach half.

## TiPi response migration

Rust validates one address snapshot for both new-device responses and encodes them in one JNI call. The encoder preserves the source address's original case, the wire format and the Media Information then Add Device order. An invalid address rejects the entire pair. Android sends the pair and ownership-release replies through the AACP socket and device session that received the initiating packet. An ordinary failure on the first new-device write still allows the second write to be attempted on that session.

Separately compiled JNI builds matched `303cca8` for 20,240 paired inputs and 32,256 individual routing requests. The inputs covered valid mixed-case addresses, malformed addresses, consistently rejected requests and existing individual packet bytes and exceptions.

The hosted routing replay preserved the golden packet order and reproduced two stale-writer failures against `303cca8`. In the updated implementation both tests pass, including socket replacement and a new device session on the same socket. All 50 scene cases and 11 Rust tests passed.

FOSS and Play Debug each built and passed 738 JVM tests and Android Lint. The standalone suites passed 332 scenarios, and native and preview drawing commands matched for all 4,675 release-note outlines. Both APKs passed signature and 16 KiB ZIP alignment checks and contained the paired encoder on all four ABIs. Liquid Glass pixel parity remains unverified on a device.

## AACP event decoding and runtime calculations

The Rust AACP inspector extracts stem events and audio sources from the prefix it already reads. A stem frame that is too long still reaches the existing malformed-event path after the peer guard. Unknown audio-source values keep their signed diagnostic, leave the cached source intact and still invoke the existing callback. The direct parsers retain their legacy framing rules.

Separate host JNI builds matched `81748ef` for 69,632 stem packets, 266,240 audio-source packets and 65,536 extended ear packets at the new prefix boundary. The comparison covered every stem byte pair, every audio-source type byte, malformed headers, short and overlong frames, and the direct-parser results.

The battery session estimator computes its conservative drain rate, elapsed-time adjustment and five-minute rounding in Rust. The original readiness, expiry and retained observations still feed the same display. A host comparison matched the complete presentation for 30,504 snapshots and 61,008 side results, including estimates from zero to 720 minutes.

Live Listen PCM gain and clipping run in Rust. Kotlin retains the gain normalization and unity bypass and continues to own audio routing, partial writes and timeouts. Before and after output matched for all 65,536 PCM16 values at 84 gains. Tests also covered the captured prefix of a larger buffer and partial writes. An alternating x86 host JNI replay lowered the median time for the tested non-unity gains on 480-sample chunks. Android timing remains unverified.

The scene replay passed all 53 cases on both source revisions. An isolated negative control restored rejection of all negative inspector results and reproduced a lost callback for high-bit audio metadata. The session-health and stem-dispatch suites passed 32 and 21 cases respectively. Rust passed 12 unit tests.

FOSS and Play Debug each built and passed 739 JVM tests and Android Lint. The standalone suites passed 335 scenarios, and native and preview commands matched for all 4,675 release-note outlines. Both APKs passed signature and 16 KiB ZIP alignment checks and contained the AACP, gain and estimator JNI entries on all four ABIs. Device pixel comparison remains outstanding.

## Rename packets and sleep timer deadlines

Rust validates the original UTF-16 code units and uses the same conversion to write the AACP rename frame. Android applies its blank-name rule before calling Rust and maps the result to the screen messages. The one-byte length and original error precedence govern validation. Valid names retain their exact whitespace and Unicode code points on the wire. The service queues the rename and checks its device session.

Rust selects the sleep timer clock, checks the delivery window and decides whether a reboot expires a timer. Kotlin owns the persisted record and Android alarm scheduling. The deadline calculation falls back to the wall clock when a boot counter is unavailable and uses the signed arithmetic of existing records.

Host JNI replay matched `b93d837` for 1,250,804 rename inputs and 86,000 timer inputs. The rename comparison covered every BMP code unit, every supplementary Unicode scalar and mixed input at the payload boundary. The timer comparison covered persisted deadlines, reboot confirmation, clock changes and pending delivery. The focused suites passed 12 rename tests and 13 timer tests on each revision. Rust passed 12 tests.

FOSS and Play Debug each built and passed 744 JVM tests and Android Lint. Both APKs passed signature, ZIP integrity, and 16 KiB ZIP and ELF alignment checks. The rename and sleep timer JNI entry points were present on all four ABIs.

The standalone suites passed 335 scenarios. Native and preview drawing commands matched for all 4,675 release-note outlines. On-device rename, Android alarm delivery and Liquid Glass pixels still require device verification.

## Connection health and device information

Rust classifies connection health from the platform sample, both audio profiles, the control link, and the foreground service. Android attributes device evidence to the selected Bluetooth address, collects the underlying observations and builds the report. The initial settings card constructs its empty report without a native library.

The host replay matched `871e852` for 1,363,027 complete reports, covering all 14 statuses and four background policies. The comparison included row order, nullable timestamps, previous profile states, and exact freshness boundaries for the platform and device evidence.

Rust reads the 11 AACP INFORMATION fields and decodes valid UTF-8 before returning the strings to Android. Malformed fields use the platform's UTF-8 replacement rules on bytes from the same packet snapshot. The parser skips the binary prefix and padding and fills absent fields with empty strings.

The INFORMATION replay matched `871e852` for 134,927 packets, including consecutive malformed bytes, supplementary characters, and long fields around the native buffer boundary. The focused suites passed 16 connection-health tests and 17 AACP packet tests on each revision.

FOSS and Play Debug each built and passed 750 JVM tests and Android Lint. Rust passed 12 tests and the standalone suites passed 335 scenarios. Native and preview drawing commands matched for all 4,675 release-note outlines. Both APKs passed signature, ZIP integrity, and 16 KiB ZIP and ELF alignment checks. Each contained both new JNI entry points on all four ABIs. Connection-health behavior with paired AirPods and Liquid Glass pixels still require device verification.

## Scene preset confirmation and discharge projection

Rust accepts scene reports only when their signed sequence follows both the dispatch boundary and the newest accepted report. It classifies write completion, missing dispatch evidence and expiration. Kotlin owns the attempt and transport checks, unresolved history, AACP writes and state publication.

The host replay matched `b7985b4` at 907,786 operation checkpoints in 50,297 scenarios. It compared ordered results, queued commands and their eligibility across signed sequence boundaries, connection replacement and late write or report callbacks. All four statuses and 11 result details were exercised.

The battery session now selects the retained sample window, accounts for the latest real observation, computes the observed duration and decides estimate readiness in Rust. Kotlin uses those results to assemble the presentation.

The discharge replay matched 55,400 complete presentations from `b7985b4`, including both components, ordered sample values, observed minutes and optional remaining time. The battery presentation and repository suites passed 24 tests on each revision.

Each revision passed 24 focused scene tests and 53 scene integration cases. All six negative controls failed their intended assertions. Removing the Rust write-success guard reproduced an early APPLIED result while a matching report was still pending the write outcome.

FOSS and Play Debug each built and passed 756 JVM tests and Android Lint. Rust passed 12 tests and the standalone suites passed 335 scenarios. Native and preview drawing commands matched for all 4,675 release-note outlines. Both APKs passed signature, ZIP integrity, and 16 KiB ZIP and ELF alignment checks and contained all four new JNI entry points on every ABI. Paired-device scene results, battery display under live evidence and Liquid Glass pixels still require device verification.

## BLE address authentication and head gesture feedback

Rust prepares the BLE address and key bytes for AES, then compares the three-byte hash using RustCrypto AES. Android parses the address text and manages the IRK cache, ownership and final scan admission. Unsupported AES key lengths retain the platform provider's error behavior.

The host replay matched `72a8363` for 49,659 synthetic address and key inputs, including supported AES key sizes, all individual hash bits, malformed address text, and exception precedence. The default build and the forced software AES backend both matched the JCA baseline. The Bluetooth known-answer vector also ran directly in Rust.

Rust tracks the two raw head-gesture axes and applies the dominant-axis rule, vertical tie handling and strict feedback threshold. Android offers feedback before reading both clocks, recording the recognition sample and scheduling detection. The host replay matched `72a8363` across 64,520 inputs, including signed deltas, cancellation resets, ordered side effects and recognition scores.

FOSS and Play Debug each built and passed 761 JVM tests and Android Lint. Rust passed 13 tests and the standalone suites passed 335 scenarios, including 33 BLE scan-ordering cases and 56 BLE presence scenarios. Native and preview drawing commands matched for all 4,675 release-note outlines. Both APKs passed signature, ZIP integrity, and 16 KiB ZIP and ELF alignment checks. The RPA and gesture JNI entry points were present on all four ABIs. Live BLE admission, gesture feedback on a paired device and Liquid Glass pixels still require device verification.

## Proximity tail decoding and battery report ingestion

Rust decodes the final AES block of an admitted BLE proximity advertisement. Each decoder retains one native key schedule for its configured key. The synchronized cache releases it when it observes key rotation or removal, and the Android cleaner releases an abandoned cache entry. The Kotlin scan path determines whether the configured key belongs to the selected device and falls back to the public battery fields whenever it has no plaintext.

The default and forced-software AES builds matched `ba47d07` across 35,729 decryption calls, including 31,918 complete plaintext blocks and 12,288 concurrent calls. The comparison included full blocks, null results and error callback messages for all three supported AES key sizes, rotation, malformed keys and short packets. A separate host JNI stress test completed 48,000 live decryptions and observed handle cleanup for 756 explicit retirements and 3,000 abandoned decoder entries.

Rust classifies incoming battery observations, detects a new discharge segment and decides when an accepted report adds a sample. Kotlin owns connection and receipt guards, the observation deque and state publication. The host replay matched `ba47d07` for 90,733 receipt attempts, comparing complete repository snapshots, acceptance and clock reads.

The scan replay passed all 35 cases on both revisions. The new encrypted-tail cases cover matching, conflicting and missing owners, exact and coarse battery output, and key rotation. The observation-read runner now builds and loads the host JNI library when the tested repository uses native battery ingestion. Old and new revisions passed all 10 cases, and both isolated negative controls failed their intended ownership assertions.

FOSS and Play Debug each built and passed 764 JVM tests and Android Lint. Rust passed 14 tests and the standalone suites passed 337 scenarios. Native and preview drawing commands matched for all 4,675 release-note outlines. Both APKs passed signature, ZIP integrity, and 16 KiB ZIP and ELF alignment checks. All four ABIs exported the new proximity and battery receipt JNI functions. Live BLE reception and Liquid Glass pixels still require device verification.

## Conversation volume ramps and stem shortcut records

Rust calculates the starting and target volumes for speech attenuation and restoration. The plan chooses whether to begin a phrase or schedule a ramp, including interruptions during restoration and the original signed integer rounding. Android owns the audio backend, captured pause, lease guards and 50 ms scheduler.

The host replay matched `9f119b6` across 649,244 ordered events in 6,853 scenarios. It compared audio reads and writes, timer scheduling and cancellation, begin and end callbacks, and failures. Both revisions also passed 28 conversation volume tests and five adjacent ramp tests.

Rust validates and serializes the existing versioned stem shortcut records for apps and system actions. Kotlin reads and writes the stored target and delivers the existing Android requests. The host comparison matched `9f119b6` for 160,575 encode inputs and 304,646 decode inputs, including malformed UTF-16 and the ASCII grammar and length boundaries. Both revisions passed 29 focused codec tests, and the candidate passed all 21 dispatch cases and five negative controls.

FOSS and Play Debug each built and passed 770 JVM tests and Android Lint. Rust passed 16 tests and the standalone suites passed 337 scenarios. Native and preview drawing commands matched for all 4,675 release-note outlines. Both APKs passed signature, ZIP integrity, and 16 KiB ZIP and ELF alignment checks. All four ABIs exported the volume plan and stem shortcut JNI functions. Audio timing, shortcut launches on paired devices and Liquid Glass pixels still require device verification.

## Head tracking startup and packet diagnostics

Rust classifies head tracking startup, the first motion sample, one-shot retry, failure, late recovery and stop. Android retains request identity, packet selection, the two-second timeout and status publication. Steady motion and closed sample gates return before the JNI call.

The host replay matched `41c002b` across 46,004 scenarios and 939,000 operation snapshots. It checked applied request identity, returned retry claims, replacement and stop behavior, and 461,675 actual status flow notifications. The trace exercised 30,000 steady samples and matched 2,705,719 total events.

Rust formats the summary for a live AACP proximity-key response from its packet length. The historical log classifier receives only 23 leading UTF-16 units and the total entry length. It matches the legacy fixed-offset redaction rule for malformed and well-formed entries. Ordinary packet logs continue to use Kotlin's HexFormat after the host comparison showed extra overhead from a JNI formatter.

The redaction replay matched `41c002b` for 37,332 packet traces and 40,007 restored log strings, including the full output and memoized object reuse. It exercised 9,594 live and 12,305 restored redactions. Each revision passed the nine focused formatter tests. Both revisions also passed nine startup tests and all 29 head tracking stop and discovery cases.

FOSS and Play Debug each built and passed 776 JVM tests and Android Lint. Rust passed 18 unit tests and the standalone suites passed 337 scenarios. Native and preview drawing commands matched for all 4,675 release-note outlines. Both APKs passed signature, ZIP integrity, and 16 KiB ZIP and ELF alignment checks and contained the new JNI entry points on all four ABIs. Head tracking startup on paired devices and Liquid Glass pixels still require device verification.

## Audio profile reconnect grants and camera readiness

Rust selects which in-flight policy writes can enroll a profile for restore, decides whether a returned release earns a grant, and checks each enrolled profile against its live grant at Binder admission. Android retains exact ticket identity, the separate media and grant epochs, the order of the profile sets, Binder calls, and its ownership monitor.

Rust parses fragmented camera process output for the readiness line and shares the stem shortcut package grammar with the camera's dotted-name rule. Android owns process creation, its readiness deadline and interruption checks, and camera command delivery.

The audio replay matched `51b86f3` across 4,180 scenarios and 356,226 trace rows, including ordered tickets, synchronous reentry, failed policy calls, and results delivered after ownership changes. A separate 48-case replay covered nested Binder calls, concurrent pending profiles and signed profile IDs. The camera replay matched the same revision for 26,187 simulated process runs and 197,511 package names, including the order of permission checks, reads, writes and cleanup.

The disconnect harness builds and loads the host library when the selected checkout uses the native audio grant policy. Both revisions passed 18 disconnect cases, 56 BLE presence scenarios and 43 focused ownership tests.

FOSS and Play Debug each built and passed 781 JVM tests and Android Lint. Rust passed 20 unit tests and the standalone suites passed 337 scenarios. Native and preview drawing commands matched for all 4,675 release-note outlines. Both APKs passed signature, ZIP integrity, and 16 KiB ZIP and ELF alignment checks. All four ABIs exported the audio grant and camera JNI entry points. Audio reconnects and camera actions on paired devices, plus Liquid Glass pixels, still require device verification.

## Live translation recognition and temporary Premium

Rust determines when a new recognition turn can start, how a current turn completes, and when to retry or stop after an Android recognition error. Kotlin retains the synchronized callback gate, Android recognizer and timers. The native calls receive state, turn IDs and error categories. Microphone samples and recognized text stay on the existing Android path.

The host replay matched `5aac6b9` across 3,397 scenarios and 498,422 ordered events. It exercised late and duplicate callbacks, pause and resume during synthesized speech, the recognition watchdog, and busy backoff with synthetic input and a virtual clock.

Rust resolves temporary Premium expiry, the 28-day Play migration, and preference cleanup after a paid entitlement. The host replay matched the same revision across 323,060 calls, including exact preference edit order, absent device migration, malformed settings and signed deadline boundaries.

FOSS and Play Debug each built and passed 788 JVM tests and Android Lint. Rust passed 23 unit tests, the standalone suites passed 337 scenarios, and the SDP hook fixture passed. Native and preview drawing commands matched for all 4,675 release-note outlines. Both APKs passed signature, ZIP integrity, and 16 KiB ZIP and ELF alignment checks. All four ABIs exported the new JNI entry points. Offline recognition on Android and Liquid Glass pixels still require device verification.

## Listening-mode masks and TiPi takeover packets

Rust applies the press-and-hold listening-mode mask and selects the next mode for the legacy ANC broadcast. The cycle preserves Off, Transparency, Adaptive and Noise Cancellation order, along with the separate Off setting and the existing fallback for an empty mask. Android keeps the full signed preference and sends only the low byte. A host comparison against `7b55bfa` matched 76,380 toggle and cycle inputs, including signed values and unknown modes.

The host replay of the settings and broadcast entry points matched 183,887 scenarios from the same revision. It compared command identifiers and bytes, signed preference writes, dispatch and save order, diagnostics, and explicit mode requests.

Rust builds the TiPi takeover batch from one host snapshot. It keeps the first occurrence of each address, skips invalid and local addresses, and encodes the ownership, media-stopped, nearby and normal or reverse takeover frames in their existing order. Kotlin preserves address trimming and local address normalization. The sender checks the bound socket and device generation for each write and stops at the first failure.

The batch replay matched `7b55bfa` byte for byte across 145,314 requests and 316,752 frames. It covered every UTF-16 code unit, malformed source addresses, ownership-only results and snapshots with up to 4,096 unique addresses. Both revisions passed 26 focused AACP and takeover tests.

The sender replay matched all 424 scenarios. It compared socket writes, flushes, return values, ownership cache state and observer calls. Failure at each packet boundary and replacement of the socket or device generation preserved the original partial-send behavior.

FOSS and Play Debug each built and passed 795 JVM tests and Android Lint. Rust passed 25 tests, the standalone suites passed 337 scenarios, and the SDP hook fixture passed. Native and preview drawing commands matched for all 4,675 release-note outlines. Both APKs passed signature, ZIP integrity and 16 KiB ZIP and ELF alignment checks, and all four ABIs exported the new JNI entry points. Mode cycling and TiPi takeover on paired AirPods, plus Liquid Glass pixels, still require device verification.

## Battery history display and TiPi media state

Rust validates historical levels and timestamps in one call for the left bud, right bud and case. It selects the oldest eligible timestamp and keeps the first component on a tie. Kotlin retains peer matching, the first valid live reading, and local formatting. The history summary, detail view and widget use the same selection. Missing or fully covered history returns without native work, including the initial empty history view.

The host replay matched `8967b2b` for 47,430 results and events. It compared complete widget rows, the oldest raw timestamp, detail and summary text, and formatter order and failures. Cases included exact expiry, signed timestamp boundaries, tied history and duplicate live readings.

Rust selects the first valid nonlocal TiPi host and encodes the playing or stopped frame. Kotlin trims one captured host snapshot and keeps the original local address validation and media observation and socket guards. An empty host snapshot returns before the native call.

The media replay matched `8967b2b` across 145,322 requests. All 74,945 generated frames matched byte for byte, including 37,502 playing frames. The 70,377 absent results matched as well. Both revisions passed 31 focused AACP tests.

The service sender matched 172 additional scenarios. The replay exercised admission, observation and ownership checks, socket replacement, and write and flush failures through the existing sender.

FOSS and Play Debug each built and passed 798 JVM tests and Android Lint. Rust passed 27 tests, the standalone suites passed 337 scenarios, and the SDP hook fixture passed. Native and preview drawing commands matched for all 4,675 release-note outlines. Both APKs passed signature, ZIP integrity and 16 KiB ZIP and ELF alignment checks. All four ABIs exported the new JNI entry points. The widget display and media-state behavior on Android hardware and Liquid Glass pixels still require device verification.

## Troubleshooting log preview and sleep timer delivery

Rust selects the last 2,000 log lines and clips individual lines after 4,096 UTF-16 units. Kotlin reads the last 256 KiB and retains the JVM's UTF-8 decoder, file exceptions and share and save paths. The native parser preserves how LF cuts the partial first line, then recognizes CR, LF and CRLF and keeps empty final lines. Kotlin slices the original decoded string using the returned ranges, preserving the legacy behavior at a split surrogate pair.

The host replay matched `7126ce7` for 3,792 synthetic files and paths. It compared every UTF-16 unit and truncation flag, including a matrix containing all 65,536 two-byte combinations, malformed input, file exceptions, and the original file contents. Both revisions passed 11 focused checks with JNI checking enabled.

Rust combines the sleep timer's clock comparisons to decide how to restore a persisted record and whether delivery should clear, reschedule an early alarm, reuse a pending record, or begin delivery. Kotlin retains peer and token checks, both clock snapshots, record persistence, alarm operations and the service request path.

The timer replay matched `7126ce7` across 56,235 operations and 1,097,471 ordered effects. It exercised confirmed and inferred reboots, pending grace boundaries, stale alarms, clock arithmetic and injected platform failures. Reported exceptions, persisted records, scheduled alarms, and service requests matched.

FOSS and Play Debug each built and passed 802 JVM tests and Android Lint. Rust passed 29 tests, the standalone suites passed 337 scenarios, and the SDP hook fixture passed. Native and preview drawing commands matched for all 4,675 release-note outlines. Both APKs passed signature, ZIP integrity and 16 KiB ZIP and ELF alignment checks. All four ABIs exported the new JNI entry points. Alarm delivery on Android hardware and Liquid Glass pixels still require device verification.

## Scene preset composition

Rust composes the existing scene groups, ordered wire values and omission reasons. Kotlin supplies the available listening modes and model and entitlement facts. The ViewModel still verifies capability, entitlement and current connection before sending each command. The dialog uses the same preset, setting and omission order.

The host replay matched `a20192a` across 35,010 records. It covered all 32,768 capability and entitlement combinations, the real ViewModel command and connection checks, and the dialog's group, label and button decisions. The replay compared actual AACP command identifiers and values and controller state. Both revisions also passed the six focused unit tests and 53 scene integration cases.

FOSS and Play Debug each built and passed 803 JVM tests and Android Lint. Rust passed 30 tests, the standalone suites passed 337 scenarios, and the SDP hook fixture passed. Native and preview drawing commands matched for all 4,675 release-note outlines. Both APKs passed signature, ZIP integrity and 16 KiB ZIP and ELF alignment checks. All four ABIs exported the scene composer. Preset application on paired hardware and Liquid Glass pixels still require device verification.

## Head-tracking sessions and ear detection

Rust decides when a head-tracking lease changes the desired stream. Kotlin keeps the synchronized lease registry, exact peer equality and lock-free ticket readers. A switch still publishes a disabled ticket for the new peer before publishing the enabled ticket. Other consumers on the same peer retain the active ticket until the final release.

The host replay matched `3def398` for 43,449 events, including mixed consumers, stale and equivalent leases, signed counters, concurrent lease IDs and extracted service startup and shutdown actions. A separate 49,152-step ownership replay also matched. Both revisions passed 17 focused tests and all 29 head-tracking stop and discovery cases.

The AACP inspector now packs the restore, forced pause, play and ordinary pause decisions for each preceding wear count in its existing result. It preserves the reported ear bytes and the last-pair interpretation for extended reports. Android selects the matching decision after updating notification state and continues to own preference and ownership checks, restore admission, media actions and logging.

The ear-detection replay matched `3def398` for 137,824 frames and 1,741,965 ordered effects in 101,824 traces. It compared the original status broadcast bytes, extended reports that retain prior status, all 65,536 raw ear-byte combinations, blocked requests, forced pauses and asynchronous cleanup. It exercised the production packet reader and service callback with synthetic platform effects.

FOSS and Play Debug each built and passed 806 JVM tests and Android Lint. Rust passed 31 tests, the standalone suites passed 337 scenarios, and the SDP hook fixture passed. Native and preview drawing commands matched for all 4,675 release-note outlines. Both APKs passed signature, ZIP integrity and 16 KiB ZIP and ELF alignment checks. All four ABIs exported the head-tracking session and AACP parser entries. Paired-device head tracking, ear detection and Liquid Glass pixels still require device verification.

## Audio profile reconnect plans and stem shortcut dispatch

Rust plans per-profile reconnect work from the operation, permissions and media request. Kotlin keeps the live grant checks, policy and connect calls, receiver lifecycle, and media operations outside the policy lock. A rejected policy blocks automatic restore, while explicit connect follows the existing fallback. The service still checks current ownership after Binder returns.

The host replay matched `deccb7e` for 1,312 scenarios and 43,776 ordered events. It exercised profile order and permission, held releases, accepted and rejected Binder calls, exceptions, stale original connections, receiver cleanup and completion. Both revisions passed 43 focused ownership tests and 59 BLE presence scenarios, including three new reconnect checks through the production service excerpt.

Rust also tracks the order of the two pending stem-shortcut sides, selects and removes requests, resolves one-shot window dispatch, and checks request expiry. Kotlin retains request objects and invokes their binding and source callbacks after removal. Replay on both revisions matched 86,095 registrations, 21,096 discards, 63,865 consume attempts, 140,000 window events and 75,360 expiry checks. Both revisions passed 31 focused tests. The standalone suite passed 21 scenarios and detected all five intentional regressions.

FOSS and Play Debug each built and passed 808 JVM tests and Android Lint. The combined Rust suite passed 32 tests. Both APKs passed signature, ZIP integrity and 16 KiB ZIP and ELF alignment checks. All four ABIs exported the new reconnect and dispatch entries.

## Playback callbacks and FOSS entitlement transitions

Rust decides whether to retry a pending play, suppress a callback caused by the app's own controls, or request audio ownership. The replay window is 2.5 seconds and the self-action window is 800 milliseconds. Android publishes playback flags, pairs media-key events, and reports audio state before the ordinary takeover decision. Recovery from a pause for another device updates the playback flags before checking for a takeover already in progress.

The playback replay matched `0a17880` across 5,268 scenarios and 106,078 ordered events with the production media controller and simulated Android audio interfaces. It compared full state and event traces, including both timing boundaries, nullable configuration, calls and exceptions, deferred callbacks, and a replacement owner during a query or key dispatch.

Rust admits FOSS reads and unlock results against the current ticket and computes the entitlement update. Kotlin synchronizes transitions, publishes `StateFlow` and calls observers synchronously. The host replay matched `0a17880` for 240,000 operations and 53,015 callbacks, including equal-state publications, reentrant observers, callback exceptions and signed revision wrap. Both implementations passed the eight focused tests.

FOSS and Play Debug each built and passed 811 JVM tests and Android Lint. The Rust suite passed 35 tests, the standalone suites passed 346 scenarios, and the SDP hook fixture passed. Native and preview drawing commands matched across 4,675 release-note outlines. Both APKs passed signature, ZIP and 16 KiB ZIP and ELF alignment checks. All four ABIs exported the three new JNI entries.

## Interactive AACP control admission

Rust validates the single-byte values for listening mode, Conversation Awareness,
Personalized Volume and stem configuration. Kotlin checks the payload length before
calling Rust, then checks the current socket and the caller's guard before it captures
the device session or encodes the frame. The native list of command identifiers also
initializes the Android queue, in its existing order.

The host replay matched `a74146e` in all 67,688 cases. It checked every byte pair,
1,792 payload-length cases and 360 callback or failure cases through the production
service, AACP manager, queue and writer with simulated Bluetooth I/O. It compared
complete wire bytes, callback order and connection replacement. The associated JVM
test checks the native table against the Kotlin protocol identifiers and frame parser.

FOSS and Play Debug each built and passed 812 JVM tests and Android Lint, including
18 focused AACP tests per variant. Rust passed 35 tests, the standalone suites passed
349 scenarios, and the SDP hook fixture passed. Both APKs passed signature, ZIP and
16 KiB ZIP and ELF alignment checks. All four ABIs exported both new JNI methods.
Native and preview drawing commands matched across 4,675 release-note outlines.

## Headphone Accommodation frame admission

The existing Rust frame inspector and the direct EQ decoder share the same exact-length
and identifier checks. The inspector carries the result in its existing return value.
Kotlin displays the existing diagnostics and checks session ownership before applying
the received EQ values and notifying its observer.

The host replay matched `07cbc0e` in all 42,848 scenarios. It covered every identifier,
short, exact and oversized frames, raw floating-point bits, and session retirement during
state publication. The before and after traces matched byte for byte, including warning
text and callback order. Both host builds exported the same JNI interfaces.

FOSS and Play Debug each built and passed 813 JVM tests and Android Lint. The Rust
suite passed 35 tests, the standalone suites passed 352 scenarios, and the SDP hook
fixture passed. Both APKs passed signature, ZIP and 16 KiB ZIP and ELF alignment checks.
Each of the four ABIs exported the same JNI entry points as the previous checkpoint.
Native and preview drawing commands matched across 4,675 release-note outlines.

## Persisted battery readings

Rust validates the three stored level and timestamp pairs. Kotlin reads the existing
preference fields and types, normalizes the selected address, and publishes the accepted
readings in left, right and case order. The file admits positive future timestamps.
The display separately applies its existing clock and age checks.

The host replay matched `21c7ec1` across all 8,905 trace records with the production
store and repository. It covered malformed and mixed preference values, signed time
boundaries, failed loads and writes, retry ordering, and selection changes before
load and during save. Both revisions passed the 39 battery history JVM tests.

FOSS and Play Debug each built and passed 813 JVM tests and Android Lint. The Rust
suite passed 36 tests, the standalone suites passed 352 scenarios, and the SDP hook
fixture passed. Both APKs passed signature, ZIP and 16 KiB ZIP and ELF alignment checks.
All four ABIs exported the saved-reading validation entry and the existing JNI interfaces.
Native and preview drawing commands matched across 4,675 release-note outlines.

## Persisted sleep timer records

Rust validates the saved token, mode and deadline fields. Kotlin reads the typed
existing preferences, checks the canonical device address, and owns legacy cleanup,
alarm scheduling and service delivery. Clock and delivery policy read the boot and
delivery fields after record admission.

The production record and manager replay matched `59fb8f6` across 73,034 trace
records. It covered all UTF-16 units, invalid preference types, signed clock boundaries,
legacy cleanup, restore after reboot, stale owners, and the order of alarm and service
calls. Both revisions passed all 15 focused JVM tests.

FOSS and Play Debug each built and passed 813 JVM tests and Android Lint. The Rust
suite passed 37 tests, the standalone suites passed 352 scenarios, and the SDP hook
fixture passed. The APKs passed signature, ZIP and 16 KiB ZIP and ELF alignment checks
and exported the admitted-record JNI entry on all four ABIs. Native and preview
drawing commands matched across 4,675 release-note outlines.

## AACP frame inspection

The JNI entry delegates frame classification to a Rust function that can also read
directly from a host test fixture. It reads up to 13 prefix bytes, requests the two-byte
tail for longer ear-detection reports, and reads the complete TiPi routing reply
only after the prefix passes validation. Rust tests check read boundaries, failure
precedence and packed frame results.

Separate host libraries matched `b8aec08` across 1,009,750 JNI packets and 42,848
production receiver traces. The comparison covered malformed frames, diagnostics,
EQ value bits, and callback ordering. All JNI symbols matched. Mixed ordinary frames,
extended ear-detection frames, and short TiPi replies were within one percent in the
optimized x86 host benchmark. Android device timings require separate measurement.

FOSS and Play Debug each built and passed 813 JVM tests and Android Lint. The Rust
suite passed 40 tests, the standalone suites passed 352 scenarios and the SDP hook
fixture passed. Both APKs passed signature, ZIP and 16 KiB ZIP and ELF alignment
checks. The 92 JNI symbols matched the previous build on all four ABIs. Native and
preview drawing commands matched across 4,675 release-note outlines.

## ATT frame routing

Rust separates the routing decision from its JNI byte source. Non-positive sizes
return before a buffer read. An oversized declaration reads the buffer length, and
an admitted frame reads up to its first three bytes. The existing result encodes
reply type, notification handle and the truncated-notification decision. Host
tests check read order and operation failures directly.

Separate host libraries matched `b8aec08` across 2,152,576 packed routes and
300,672 Kotlin projections. Both versions passed ten mailbox tests and twelve
reader lifecycle scenarios. The optimized JNI benchmarks had overlapping x86 host
sample ranges. Device timing requires separate measurement.

FOSS and Play Debug each built and passed 813 JVM tests and Android Lint. The Rust
suite passed 42 tests, the standalone suites passed 352 scenarios, and the SDP hook
fixture passed. Both APKs passed signature, ZIP and 16 KiB ZIP and ELF alignment
checks. The 92 JNI symbols matched the previous build on all four ABIs. Native and
preview drawing commands matched across 4,675 release-note outlines.

## AACP proximity response metadata

The Rust parser requests the seven-byte frame header and the four-byte header of
each entry. It returns the positions of accepted entries in the same packed format.
Kotlin copies the key bytes at those positions and handles device ownership and
preference updates. Rust tests assert the read ranges, error precedence, and the
complete-entry behavior for older firmware.

The baseline and candidate matched for 326,505 synthetic packets through the real
JNI and Kotlin parsers. The comparison covered returned positions, entry order,
copied bytes, and exception types and messages. Both versions passed the 19 focused
AACP JVM tests.

FOSS and Play Debug each built and passed 813 JVM tests and Android Lint. Rust
passed 46 tests, the standalone suites passed 353 scenarios, and the SDP hook
fixture passed. The 41 BLE scan cases include the overlapping service handoff.
Both APKs passed signature, ZIP and 16 KiB ZIP and ELF alignment checks, and the
92 JNI symbols matched the previous build on all four ABIs. Native and preview
drawing commands matched across 4,675 release-note outlines.

## Streaming WAV header parsing

The Rust parser accepts a bounded stream reader so it can be tested without a JVM.
The Android adapter keeps the caller's reusable buffer and the same DataInputStream
operations. Header parsing stops at the first PCM byte and preserves unsigned data
lengths, including lengths over 2 GiB.

Separate optimized host libraries replayed 11,271 synthetic streams through the
production Kotlin reader with JNI checking enabled. The packed metadata, PCM output
and 397,953 ordered stream operations matched. All 1,084 injected stream exceptions
retained their original object identity. Both revisions passed eight focused JVM
tests and exported the same JNI symbols.

## AACP proximity key publication

The service prepares the key and owner fields after Rust decodes the reply. It
rechecks the original socket, device session and selected peer under the connection
publication lock, then applies the preference update in one operation. An earlier
reply cannot overwrite the replacement connection's keys for BLE discovery.

The old receiver failed a replay in which a replacement peer wrote its keys before
the older callback resumed. The fixed receiver passed that replay and the equivalent
case with a reused socket and a new session. The reused-socket case failed when the
exact receipt check was removed. The two cases run through the production AACP
receive path and native parser with JNI checking.

FOSS and Play Debug each built and passed 813 JVM tests and Android Lint. Rust
passed 50 tests, the standalone suites passed 355 scenarios, and the SDP hook
fixture passed. Both APKs passed signature, ZIP and 16 KiB ZIP and ELF alignment
checks and had the same 92 JNI exports on all four ABIs. The unsigned FOSS Release
passed its packaging checks. Native and preview drawing commands matched across
4,675 release-note outlines.

## Bluetooth peer identity and battery session decisions

Rust validates the shared six-octet Bluetooth address and returns its canonical
uppercase form. Kotlin retains its existing Unicode whitespace handling. A replay
of 1,349,294 calls matched `07a09f2`, including every UTF-16 unit at every address
position and on either edge. Canonical, already-uppercase strings reuse the input
reference.

An admitted battery report is read once for the first value and duplicate status
of each bud. Rust returns both receipt decisions in one JNI call. Kotlin checks
connection ownership, receipt age and ordering before reading the report and
owns the observation queues and publication. The production replay matched both
versions across 67,091 events and 33,968 accepted updates.

Rust also classifies the display status of both connected buds in one call before
Kotlin prepares a discharge projection. A host replay matched all 48,974 snapshots
and all nine display states. The 44 disconnected and mismatched-device cases also
ran without a native library.

FOSS and Play Debug each built and passed 814 JVM tests and Android Lint. Rust
passed 53 tests, the standalone suites passed 356 scenarios, and the SDP hook
fixture passed. The BLE scan suite contains 42 cases, including reopening within
one batch. Both Debug APKs passed signature, ZIP integrity and 16 KiB ZIP and ELF
alignment checks. The FOSS Release APK and Play Release bundle passed local
packaging checks. Each ABI retained the previous 92 JNI exports and added three
entry points. Native and preview drawing commands matched across 4,675 outlines.

## BLE address verification

One Rust call reads a six-octet platform address in Bluetooth byte order and
checks it against the configured identity key. Kotlin keeps the existing
address and key cache. The public helper continues to accept its existing
numeric spellings and uses the platform provider for unsupported key sizes.

Optimized host builds matched `b02f88e` on 230,735 calls, including 105 positive
results and 199,675 exceptions. The replay checked exact exception classes and
messages with JNI checking enabled. The common verification path measured a
median of 266 ns before and 195 ns afterward on the x86 host. This measures the
direct helper on a cache miss. Android scan timing requires separate measurement.

## Owned listening modes and device takeover

Rust resolves the available listening modes and the next mode using the selected
model, the saved settings owner, and the current device reply. Kotlin checks
socket ownership before passing a device reply to Rust and keeps the preference
and device writes. Separate production replays matched `b02f88e` on 1,119,744
preference cases and 328,960 device-reply cases. The fallback cases also ran with
no native library loaded.

Rust computes the initial takeover policy once for each valid request, including
queue priority, whether to reverse the connection, and whether to resume audio
or restart head tracking. Kotlin manages live connection state and callbacks.
Replaying the production service methods matched 142,106 ordered events in 1,740
scenarios, including connection replacements, delays, and platform failures.

FOSS and Play Debug each built and passed 816 JVM tests and Android Lint. Rust
passed 55 tests, the standalone suites passed 356 scenarios, and the SDP hook
fixture passed. The Debug APKs, unsigned FOSS Release APK, and Play Release bundle
passed packaging and 16 KiB alignment checks. Each ABI retained the previous 95
JNI exports and added three. Native and preview drawing commands matched across
4,675 outlines. The background popup remains on the paired-device checklist.

## Bottom connection card after process restart

Rust exposes the three-bit BLE lid-opening counter alongside the existing state
and battery metadata. On the first scan after an Android process restart, the
bottom card restores the last authenticated opening for the same phone boot and
selected identity. A matching counter suppresses the repeated card. A different
counter or a separately observed close and open can trigger the card again. The
scanner loads that record before registration on the IO dispatcher, and a reset
received before the read completes still clears the saved opening.

An independent replay used four separate JVM processes and the production
scanner and JNI. The baseline replayed a still-open lid after restart. The
candidate suppressed that repeat, admitted a changed counter, showed the next
opening after an observed close, and accepted a fresh opening after the boot
number changed. The combined service-to-window test passed six background cases
with the production bottom popup implementation. The BLE scan suite passed 46
cases, and fault injections independently failed the same-opening and explicit
reset assertions.

FOSS and Play Debug each built and passed 816 JVM tests and Android Lint. Rust
passed 56 tests, the standalone suites passed 366 scenarios, and the SDP hook
fixture passed. The FOSS Release APK and Play Release bundle passed local
packaging checks, including 98 JNI exports on all four ABIs and 16 KiB alignment.
All 4,675 release-note drawing outlines matched. The paired-device checks in
`popup-behavior.md` cover Android background behavior and process restart timing.

## AACP battery, conversation awareness, and saved diagnostics

The 22-byte AACP battery path validates the header and decodes the three wire
readings in one Rust call. The callback receives an independent snapshot before
its next session check. The outer report retains its readings if a nested
delivery reuses the thread-local scratch buffer. The host replay matched
`f7c0f13` across 69,464 received packets and 1,000 direct decodes, including the
raw callbacks, diagnostics, and live battery cache.

Rust also projects the system headset percentage and Apple `+IPHONEACCEV` value
from the same set of valid bud readings. A real zero percent still reaches the
system battery broadcast. Android preserves the broadcast order and permissions.
The two implementations matched 371,560 projection cases and 3,488 service
broadcast traces.

The AACP inspector now returns the speech phase alongside the original unsigned
conversation level. Android applies that phase under the existing socket and
session checks before coalescing volume work on the main thread. Both versions
produced the same 9,564 ordered effects in 30,721 replays of the production
service path.

Restoring old packet diagnostics reads only the first 23 UTF-16 code units in
Rust. The checked JNI replay matched 1,703,988 entries, 262,445 device names,
and 1,024 log previews on the shared reader. On the x86 host, a typical
unredacted entry allocated 64 bytes before the change and zero afterward. The
median direct call took 32 ns before and 39 ns afterward. Android timing remains
unmeasured.

FOSS and Play each built and passed 817 JVM tests and Android Lint. Rust passed
57 tests and the standalone suites passed 375 cases, with a separate SDP hook
pass. The Release packages passed 16 KiB alignment checks and had 101 JNI
symbols per ABI. The glass sheet suite checked backdrop recording and effect
inputs, and all 4,675 release-note outlines matched. Rendered pixels and frame
timing remain on the device checklist.

AirPods streaming, hearing controls for paired models, Quick Settings mode changes, Android frame timing and rooted Bluetooth diagnostic capture still require device verification.
