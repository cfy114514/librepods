# Android Rust rewrite

## Working checkpoint

- Branch: `codex/android-rust-overnight`, based on the fork's `codex/android-compact-rust` at `59baaa8` (`v1.0.6-airpods5.8-preview.1`). The fork's stable `main` was at `801b5ad` when fetched.
- The preview already ships the Rust JNI core for audio, battery display, BLE status, equalizer, card geometry, hearing settings, gestures, head tracking, orientation and boot events.
- AACP headphone accommodation now uses a Rust frame codec. The readback fixture distinguishes the first of four EQ blocks, and the wire fixture checks signed zero and raw float bits. TiPi routing replies now identify device names and event tags in binary Rust code. Normal release builds no longer decode the whole routing reply as UTF-8.
- Live head-tracking reads now pass the socket buffer and exact payload length to Rust. Normal motion reports skip the full-packet JVM copy and diagnostic log, including reports with multi-byte sequence numbers. Descriptor and malformed frames remain available for diagnostics.
- The Rust WAV decoder reads chunk headers and format fields in blocks through the caller's reusable buffer. The new regression covers fragmented reads, a skip fallback, a large caller limit, and propagation of the original I/O exception.
- AACP battery packets are decoded once in Rust. Live state and history share the unsigned readings in their original order. Missing levels preserve the last known percentage in live state without creating a history reading.
- The Rust AACP control codec builds both bare commands and complete send frames, and preserves the variable number of leading AACP headers on input. The service receives the already parsed command so the normal receive path decodes it once.
- The ATT reader uses the receive buffer directly for frame inspection. Only an accepted reply or a notification value gets an owned copy, so queued data survives the next read.
- Rust locates AACP device-information fields and validates connected-device framing. Kotlin still applies its UTF-8 replacement rules, formats addresses in wire order, and owns the session snapshot.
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
- The AACP device-information decoder reads the payload into a 256-byte Rust stack buffer, which fits the documented 222-byte frame. Longer frames use one allocation, with the same field offsets, padding rules and Kotlin UTF-8 decoding.
- The FOSS and Play debug APKs built and each passed all 639 JVM tests. Both export the three head-tracking JNI entry points on all four ABIs. The BLE scan ordering, head-tracking stop/discovery and ATT lifecycle reproductions passed 20, 26 and 7 cases respectively. Windows host `cargo test --locked` and formatting checks also passed.

## Final local release candidates

The candidates were built from source commit `e63f6b0` as `1.0.6-airpods5.8-preview.1`.

| Variant | Local artifact | Bytes | Verification |
| --- | --- | ---: | --- |
| FOSS | `android/app/build/outputs/apk/foss/release/app-foss-release.apk` | 46,132,936 | APK signature v2 and 16 KiB ZIP alignment |
| Play | `android/app/build/outputs/bundle/playRelease/app-play-release.aab` | 22,448,123 | JAR signature integrity and `bundletool validate` |

Both candidates contain the same 42 Rust JNI exports in each of the four Android ABIs. The four Rust libraries in each candidate total 2,066,876 bytes and their ELF load segments are aligned to 16 KiB. The FOSS release APK updated successfully on an isolated Android 36 x86_64 emulator. A cold start displayed the release notes and loaded the packaged Rust library.

The physical phone was still in recovery over ADB at 07:32 on 2026-12-02. End-to-end Bluetooth checks still require Android to boot normally and connect to AirPods.

Use the Android Studio JBR at `C:\Program Files\Android\Android Studio\jbr` if Java is absent from `PATH`.

The overnight work window ends on 2026-12-02 at 08:00 Asia/Shanghai.
