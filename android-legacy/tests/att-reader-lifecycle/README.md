# ATT reader lifecycle regression

Run from any directory:

```sh
python3 /path/to/librepods/android-legacy/tests/att-reader-lifecycle/run.py
```

The Android Debug CI workflow runs this harness after the JVM unit tests.

The script compiles the current production `ATTManager.kt`, `AttResponseMailbox.kt`,
`BoundPacketWriter.kt`, and `OwnedCallbackSlot.kt` directly, then runs twelve JVM
assertion tests. When the source tree uses `NativeAtt.kt`, it also builds and loads
the Rust JNI library in Cargo's offline mode. The harness runs without Gradle or
Bluetooth hardware. Compilation output is temporary and removed when the script
exits.

A JDK and cached Kotlin compiler jars version 2.2 or newer (for `toHexString`)
from a Gradle distribution are required. Discovery checks `GRADLE_USER_HOME` (or `~/.gradle`) and
`/workspace/gradle-cache`. The pinned Rust toolchain and Cargo dependencies must
already be available locally when running the JNI cases. For another compiler
location, pass
`--compiler-lib /path/to/gradle/lib`. To check a separate source tree, pass
`--android-root /path/to/other/android`.

The tests cover EOF, a read exception, EOF with a pending request, repeated stop,
a delayed retired reader, replacement while the old socket close is blocked, and
a detached reader finishing after the same socket receives a new reader.
Queued startup and settings reads also wait on the exact request monitor while
the reader is swapped. Both cases include a successor that reuses its predecessor's
socket. A settings read returns a copy of the cached value, and a forced startup
read bypasses and refreshes that cache. The service's extracted warm-up announces
the connection before forcing its first read, and never retargets the later
handles after a same-socket replacement. Old snapshots remain compilable with
their original eager-read API and fail the two startup identity assertions if
unbound.
The mixed-frame case sends ten PDUs through one reusable read buffer. It verifies
the notification handle and payload, notification precedence over a read reply,
and delivery of write and matching ATT error replies. To compare reader work,
count calls to the three-argument `AttResponseMailbox.offer` in temporary source
copies and run this fixture against `d467ea6` and the current reader.
Latches coordinate the actual production reader thread and request thread;
joining the reader verifies that its `finally` block completed before assertions.
Timeouts bound failures and are not used to establish event ordering.

The small Android API substitutes and fake streams model transport events only.
They do not duplicate manager lifecycle logic. Passing these tests establishes
the JVM lifecycle behavior under those events; it does not validate Android's
Bluetooth implementation or real-device transport behavior.
