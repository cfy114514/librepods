# Island receiver ownership regression

Run with Java and a cached Kotlin compiler, without Gradle or downloads:

```sh
python3 android-legacy/tests/island-receiver/run.py
```

`--island-source /path/to/IslandWindow.kt` selects a compatible wiring snapshot.
`--save-generated /tmp/IslandReceiverRegression.kt` exposes the compiled
test source. The runner prints the input SHA-256 and rejects changed extraction
boundaries.

The harness extracts the current class header, `OverlayWindow` initializer,
`show`, `close` and `forceClose`. It compiles the shared production overlay and
receiver implementation, preserving the constructor/parameter shadowing that
caused the regression. UI helpers use controlled doubles. The test advances
animation completion and Main-thread posts explicitly.

The Context double models the Android boundary rather than executing Android:
`LoadedApk.getReceiverDispatcher` and `forgetReceiverDispatcher` index receivers
by their registering Context and receiver identity; `ReceiverDispatcher.Args`
delivers that Context to `onReceive`.
[AOSP LoadedApk.java](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/app/LoadedApk.java)
and [ContextImpl.java](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/app/ContextImpl.java)
define this contract. A different Context cannot unregister a registration, and
the double throws instead of silently removing it. The fixture reproduces the
current service call site: constructor Application context, `show` Service context.

Both flavor minimums, API 33 and API 36, cover normal and forced close, the disconnect
receiver callback, repeated show/close calls, replacement islands, and close calls
posted from a background thread. Tests assert no retained receiver or battery
delivery after close, and preserve filter actions and exported flags. They do not
test real Binder delivery, overlay permissions, animation appearance, window
attachment, or broader popup trigger policy.
