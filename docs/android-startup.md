# Check cold startup on Android

The `startup-test` module runs in its own process. It can observe the welcome page of a
signed FOSS release or a side-by-side FOSS Test APK without modifying either APK.
Only the helper has an instrumentation entry. The helper has no launcher icon.

## Run a smoke test

Use a disposable Android 13 or newer emulator with the chosen APK installed and still on
its welcome page. Set `ANDROID_SERIAL` to that emulator. Run the following from `android/`.

```sh
./gradlew :startup-test:assembleDebug
adb -s "$ANDROID_SERIAL" install -r -t startup-test/build/outputs/apk/debug/startup-test-debug.apk
pkg=me.kavishdevar.librepods.preview
adb -s "$ANDROID_SERIAL" shell am force-stop "$pkg"
adb -s "$ANDROID_SERIAL" shell am instrument -w -e preview true -e navigate true \
  me.kavishdevar.librepods.startuptest/.ColdStartProbe
```

For a standard FOSS release, set `pkg=me.kavishdevar.librepods` and omit `-e preview true`.
The `-t` flag allows adb to install the test-only helper. Its package is separate from both apps.
The force-stop closes that app. The test leaves its data intact and does not grant
permissions or accept the privacy policy.

With `-e navigate true`, the test opens the privacy page, waits for the localized
policy date, presses Back and looks for the welcome action again. Expect
`returnedFromPolicy=true` and `INSTRUMENTATION_CODE: -1`. A nonnegative result,
an error line or a missing result needs investigation. Check the instrumentation
output even when adb exits successfully.

If the app uses a different language from the system, pass the same language tag
to the probe, for example `-e locale zh-CN`. This selects the expected strings in
the installed APK. It leaves the app language unchanged.

## Compare launches

Omit `-e navigate true` for timing runs. Repeat the force-stop and instrumentation
commands for each launch. Keep the language, font size, screen orientation and
optimization state the same between builds.

| Output | Meaning |
| --- | --- |
| `LaunchState` | Android must classify this launch as `COLD`. |
| `TotalTime` | Time reported by Android's `am start -W`, in milliseconds. |
| `firstWindowMs` | First accessibility window owned by the target app. |
| `readyMs` | Both the app title and a visible, enabled privacy action are present. |

The probe starts its clock just before asking Android to launch the app. It observes
the accessibility tree, which can lag a rendered frame. Do not subtract Android's
`TotalTime` from these measurements to estimate rendering cost. For profile comparisons,
check `adb -s "$ANDROID_SERIAL" shell dumpsys package dexopt` after each install.
A sideloaded APK can initially use the `verify` compiler filter. For an installation
using dex metadata, pair the exact APK with the matching `.dm` for the device API
level and verify `speed-profile` and `install-dm`.

Alternate the installation order and report successful launches, failures, individual
timings and medians separately for each configuration. Emulator results describe that
environment. Check performance claims on representative hardware.
