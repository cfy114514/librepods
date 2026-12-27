## Building the integrated Android app

Open `android/` in Android Studio. Keep `android-legacy/` alongside it. The main build compiles the shared Rust crate from that directory. Both projects include the microphone and translation code under `android/shared/`. Root-only camera commands are compiled into the FOSS flavor.

The verified environment uses JDK 25, SDK 37.0, NDK 30.0.14904198, CMake 3.22.1 and rustup. The Rust toolchain file pins the compiler and four Android targets. Run these commands from `android/`.

```sh
./gradlew :app:assembleFossDebug :core:testDebugUnitTest :app:testFossDebugUnitTest :app:compilePlayDebugKotlin :app:lintFossDebug
./gradlew :startup-test:assembleDebug :startup-test:lintDebug
python3 -m unittest discover -s tools
python3 tools/verify_apk.py debug app/build/outputs/apk/foss/debug/app-foss-debug.apk
(cd ../android-legacy/app/src/main/rust && cargo test --locked)
```

The debug APK is written to `app/build/outputs/apk/foss/debug/app-foss-debug.apk`. Android requires matching signatures for updates. If the installed APK uses a different signer, use the separate FOSS preview below. Android shares an app’s package and signer across user profiles. See [integration notes](../docs/android-integration.md) for feature coverage and hardware checks.

For the minified build, run `./gradlew :app:assembleFossRelease`. A checkout without release credentials produces an unsigned APK. Debug builds always use the Android debug key. CI checks the APK metadata, native library architectures, 16 KB load alignment on 64-bit devices, and 16 KB ZIP alignment with Android build tools 36.0.0. Only successful main pushes run the separate signing job. The publish workflow verifies the pinned certificate and checks the source revision again.

FOSS builds omit the Play billing and in-app review libraries. APK verification rejects Internet, network-state and Play billing permissions in every FOSS variant. A browser used to open a link and any system speech services run under their own permissions.

### Check a downloaded release

[This fork’s releases](https://github.com/cfy114514/librepods/releases) include signed FOSS APKs and checksum files. For [alpha.5](releases/v2.0.0-alpha.5.md), place the two downloads in the same directory. With `ANDROID_HOME` pointing to an SDK with Build Tools 36.0.0, run the following command from `android/`.

```sh
python3 tools/verify_apk.py release "$HOME/Downloads/LibrePods-2.0.0-alpha.5-foss-release.apk" \
  --checksums "$HOME/Downloads/SHA256SUMS.txt"
```

The release certificate pinned by **this fork** has the following SHA-256 fingerprint.

```text
307239d0eba8708609ff4da13d45ebc59f48d14f641a94f3cbe999f375da5b1d
```

Use `apksigner verify --print-certs your-download.apk` to read the signing certificate. For a signed release of this fork, `python3 tools/verify_apk.py release your-download.apk` also checks the package, build variant and native libraries. A local preview is signed with the developer’s Android debug key. Upstream and Play Store packages have their own signing identities. A file checksum identifies one specific APK and changes with every build.

### Keep another LibrePods installation

The minified FOSS preview uses the application ID `me.kavishdevar.librepods.preview`, the launcher name **LibrePods FOSS Test** and your local Android debug key. It keeps settings, permissions and widgets separate. Use the same debug key for later updates. Only enable one installation’s Bluetooth service and root module at a time.

```sh
./gradlew :app:assembleFossPreview
python3 tools/verify_apk.py preview app/build/outputs/apk/foss/preview/app-foss-preview.apk
```

The preview uses the release optimization settings and is excluded from release collection. Standard FOSS packages retain their package ID.

### Check the installed app

Use a disposable Android 13 or newer emulator for device tests. The debug
package shares its ID with the regular FOSS installation. Build both APKs
and target a single test emulator by its adb serial.

```sh
./gradlew :app:assembleFossDebug :app:assembleFossDebugAndroidTest
adb -s "$ANDROID_SERIAL" install -r app/build/outputs/apk/foss/debug/app-foss-debug.apk
adb -s "$ANDROID_SERIAL" install -r app/build/outputs/apk/androidTest/foss/debug/app-foss-debug-androidTest.apk
adb -s "$ANDROID_SERIAL" shell am instrument -w -e allowEmulatorVolume true \
  me.kavishdevar.librepods.test/androidx.test.runner.AndroidJUnitRunner
```

The tests check the installed language menu, shortcut registration and widget
layouts in an Android widget host. They copy a temporary synthetic recording
through an Android pipe in all three export modes. They also exercise the packaged Rust library
in the app process and check that a disconnected session cannot adjust audio. The explicit
`allowEmulatorVolume` argument also tests a real media step in each direction,
then uses a simulated conversation to lower and restore the emulator's media
volume. The test checks volume readback, verifies that the ringtone and voice-call
streams are unchanged and restores the initial music volume. Omit the argument
to skip volume changes.

To check a [cold start and the privacy page](../docs/android-startup.md) on an
installed FOSS release, run the separate `startup-test` helper on a disposable emulator.

### Capture the UI

For reproducible UI captures, run the following command in `android/`. The tests render the Compose screens with simulated readings using Robolectric on Android 13 and 17.

```sh
LIBREPODS_SCREENSHOT_DIR="$PWD/build/ui-snapshots" ./gradlew :app:testFossDebugUnitTest --rerun \
  --tests '*ControlsUiTest*' --tests '*MaterialWidgetTest*' \
  --tests '*MaterialOverlayTest*' --tests '*StemMediaUiTest*' \
  --tests '*OnboardingUiTest*' --tests '*DeviceListUiTest*' --tests '*ReleaseNotesUiTest*'
```

## Root Requirement

- Features requiring the VendorID hook ([the features marked with an asterisk here](https://github.com/kavishdevar/librepods#key-features)) will always require root regardless of your device/OS.
- You can use LibrePods without root on following device configurations:
  - All devices running Android 17+
  - Oppo/OnePlus/Realme devices running Android 16
  - Google Pixel devices running Android 16 March update or later **and the Google Play system update**
- On other devices, LibrePods needs root because of a bug in the Android Bluetooth stack Fluoride/non-compliance of Apple with Bluetooth standards. You must have an Xposed framework installed for the app to work around this and connect to AirPods. [This issue was being tracked here](https://issuetracker.google.com/issues/371713238). **Please do not comment on the issue thread.** The issue has already been resolved and should be available in **Android 17** for all devices.

> [!IMPORTANT]
> This workaround with Xposed is not guaranteed to work on all devices.

## Installation

### Google Play Store

If you are using a supported device/OS combination, you can install LibrePods from the Google Play Store. You can use the VendorID hook features with root even from the Play Store version.

<a href="https://play.google.com/store/apps/details?id=me.kavishdevar.librepods"><img width="170" alt="GetItOnGooglePlay_Badge_Web_color_English" src="https://github.com/user-attachments/assets/2948308f-af92-443f-94d9-ee381c3a6ccc"/></a>

### GitHub Releases

For the signed Android 2.x FOSS package maintained here, use [this fork’s release list](https://github.com/cfy114514/librepods/releases). Check the [signer](#check-a-downloaded-release) before updating. The [upstream downloads](https://github.com/librepods-org/librepods/releases) include separate builds and module archives. Check the [root requirements](#root-requirement) for your Android version and desired features.

### As a system app (root module)

If you want LibrePods to have privileged Bluetooth permissions to 
- show battery status in the system settings and widgets
- show AirPods icon in the system settings (xposed is also currently required for this)
- switch audio to phone speakers when you are not wearing your AirPods

you can install the root module. This is optional and only provides extra features, but it is not required for the app to work.

> [!IMPORTANT]
> When using the root module, do not install the Play Store version. There might be issues because of the signature mismatch between the Play Store version and the root module.

## Nightly/Development Builds

Want to try the latest features before they're officially released? You can grab nightly builds from the [latest nightly release](https://github.com/kavishdevar/librepods/releases?q=nightly).

> [!WARNING]
> These builds are automatically generated from the latest code and may contain new features and bug fixes that haven't been included in a stable release yet. However, please note that they may also be less stable than official releases, so use them at your own risk.

## Screenshots

|                                                                                 |                                            |                                                                      |
| ------------------------------------------------------------------------------- | ------------------------------------------ | -------------------------------------------------------------------- |
| ![Settings 1](./imgs/settings-1.png)                                            | ![Settings 2](./imgs/settings-2.png)       | ![Head Tracking and Gestures](./imgs/head-tracking-and-gestures.png) |
| ![Long Press Configuration](./imgs/long-press.png)                              | ![Customizations 1](./imgs/customizations-1.png)                                | ![accessibility](./imgs/accessibility.png) |
| ![transparency](./imgs/transparency.png)                                        | ![hearing-aid](./imgs/hearing-aid.png)     | ![hearing-test](./imgs/hearing-test.png)   |
| ![hearing-aid-adjustments](./imgs/hearing-aid-adjustments.png)                  | ![Battery Notification and QS Tile for NC Mode](./imgs/notification-and-qs.png) | ![Widget](./imgs/widget.png)               |


here's a very unprofessional demo video

https://github.com/user-attachments/assets/43911243-0576-4093-8c55-89c1db5ea533

### Troubleshooting steps for common errors
- Ensure the correct scope is set in LSPosed/Vector.
- Ensure there is no root-hiding module preventing the hook from loading on the Bluetooth app.
- Restart your phone after confirming the scope.

### A few notes

- Due to recent AirPods' firmware upgrades, you must enable `Off listening mode` to switch to `Off`. This is because in this mode, loud sounds are not reduced.

- When renaming your AirPods through the app, you'll need to re-pair them with your phone for the name change to take effect. This is a limitation of how Bluetooth device naming works on Android.
