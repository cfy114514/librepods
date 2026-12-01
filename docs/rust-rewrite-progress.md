# Android Rust rewrite

## Working checkpoint

- Branch: `codex/android-rust-overnight`, based on the fork's `codex/android-compact-rust` at `59baaa8` (`v1.0.6-airpods5.8-preview.1`). The fork's stable `main` was at `801b5ad` when fetched.
- The preview already ships the Rust JNI core for audio, battery display, BLE status, equalizer, card geometry, hearing settings, gestures, head tracking, orientation and boot events.
- AACP headphone accommodation now uses a Rust frame codec. The readback fixture distinguishes the first of four EQ blocks, and the wire fixture checks signed zero and raw float bits. TiPi routing replies now identify device names and event tags in binary Rust code. Normal release builds no longer decode the whole routing reply as UTF-8.
- The FOSS debug APK built and all 615 JVM tests passed. The APK contains the three new JNI symbols on all four Android ABIs, each with load-segment alignment of at least 16 KiB. Windows host `cargo test --locked` and formatting checks also passed.
- Use the Android Studio JBR at `C:\Program Files\Android\Android Studio\jbr` if Java is absent from `PATH`.
- No Android app was installed. ADB reported a phone in recovery mode, so Bluetooth and on-device verification require a running Android device and AirPods.

The current work window ends on 2026-12-02 at 08:00 Asia/Shanghai.
