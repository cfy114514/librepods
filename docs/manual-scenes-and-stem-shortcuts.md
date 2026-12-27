# Manual scenes and stem shortcuts

This iteration adds manual controls to the existing AirPods settings screen. It
does not add automatic scene switching, new firmware capabilities, or a way to
start ChatGPT voice mode directly.

## Scene presets

Open **Scene presets** in the connected AirPods settings. Choose Focus, Travel,
or Conversation, review the listed settings, and tap the named Apply button.

| Preset | Noise control | Conversation Awareness | Personalized Volume |
| --- | --- | --- | --- |
| Deep focus | Noise cancellation | Off | Off |
| Balanced focus | Adaptive | Off | Off |
| Quiet journey | Noise cancellation | Off | On |
| Aware journey | Transparency | On | On |
| Talk nearby | Transparency | On | Off |

The adaptive preset is hidden on models without adaptive listening support.
Unsupported or locked optional settings are listed as not included and remain
unchanged. The existing entitlement rules still apply. Model support does not
prove that every firmware accepts or reports a setting.

Each attempted setting has its own result:

- **Target value observed**: AirPods reported the requested value after dispatch.
  AACP has no per-command transaction identifier; this is not a causal command
  acknowledgement. The ordinary optimistic application cache cannot produce
  this result.
- **Failed**: the setting could not be sent.
- **Unconfirmed**: the outcome remains unknown, including a missing or different
  report or a write failure after dispatch began. The setting may have changed.

The attempt is bounded to eight seconds, including queue time. Changes can apply
partly and are not rolled back. Settings stay changed until changed again. A
retry after an unresolved write remains conservative on the same connection
within the current settings session because a delayed report could belong to the
earlier attempt. A fresh settings ViewModel starts a new history even if the
foreground service still holds the connection; the history is not durable across
that recreation. Every observed result remains a value observation, never a
command acknowledgement. Connection and selection changes retire pending work;
results from the previous connection are labeled. Demo mode sends no changes.

## Stem shortcuts

### Android 2.x media and listening actions

Select the left or right ear in the press-and-hold settings. On supported
models with advanced features enabled, choose **Play / Pause**, **Previous
track**, **Next track**, **Volume down** or **Volume up** independently for each ear. The other ear can keep
cycling listening modes. These choices leave single, double and triple presses
unchanged. An enabled camera gesture in the selected camera app takes priority.

A media command goes directly to Android when the connected pair is the
current media output. The player decides how to handle it. LibrePods drops
stale events and media gestures during detected calls. Other outputs receive
no command, and a failed media request does not launch the assistant.

Volume actions request a single step on the Android music stream with the
system volume panel. Android controls step size and limits. An explicit
adjustment takes priority over the current conversation fade. Repeated
reports within 180 ms cannot produce a burst of changes.

To give an ear its own listening cycle, select listening modes and turn on
the custom cycle for that side. Choose at least two supported modes. The app
must stay connected to apply separate cycles. Turn the option off to use the
shared list stored on the headphones.

If no shared list has arrived, use **Read controls from headphones**. A
missing list cannot be edited. If the headphones report fewer than two
usable modes, select at least two and tap **Save to headphones**. Read the
list again to verify. This keeps the other settings and hidden modes intact.
Reconnecting discards an unfinished repair. LibrePods does not automatically
reapply the shared list when the headphones connect.

### Double and triple press

In the device settings, open **Double and triple press** on a supported
earbud model, such as AirPods 4 with ANC. Select the side and press count,
choose an action and tap **Save**. **Cancel** leaves all four assignments
unchanged. The volume preset sets double press to quieter on the left and
louder on the right. It preserves both triple presses. **Reset** followed
by **Save** restores the native next-track and previous-track gestures.

The firmware forwards a press type for both ears together. With only one
side remapped, LibrePods handles the other side's original media key too.
With both sides at their defaults, that press type stays on the earbuds.
LibrePods requests native handling during detected calls and reapplies
the saved choices afterward. Keep the app connected for custom actions.
App launches and headset-button assistant activation remain long-press
options. The regular assistant request is available for double and triple
presses.

### Voice assistants

Select **Digital Assistant** for either ear to use the phone's configured
assistant. If that request opens a chooser but never starts voice input, try
**Assistant via headset button** on the same screen. This optional mode sends
one headset-button long press through Android's media service. It works only
with an unlocked, interactive phone and this pair selected for media output.
Detected calls block it. Android decides how to handle the gesture. If it
controls playback or does nothing, switch it off to return to the default
assistant request. A single hold never tries both paths.

### Apps and shortcuts

Open either side's press-and-hold settings and choose **App or shortcut**. Select
a launchable installed app or an available public Android action: **Open camera**
or **Show alarms**. Left and right targets are saved independently. The picker
does not enumerate arbitrary launcher-only dynamic or pinned app shortcuts.

With LibrePods visible and the phone unlocked, a press requests the action. In
the background, it posts a normal notification; unlock and tap it to continue.
Allow notifications, including the Stem shortcuts notification channel, for this
background path. If notifications are blocked, a message explains how to proceed
through the app or notification settings. No overlay, full-screen notification,
lock-screen dismissal, or background-launch exemption is used.

If the selected target disappears or refuses the launch, LibrePods requests the
configured default assistant through the public foreground assist API, then the
ASSIST and VOICE_COMMAND intents. If none is available, it prompts the user to
configure a default assistant. A nonthrowing launch is only a request; Android or
the target app may still prevent opening, and voice startup is not guaranteed.
Requests expire after one minute and are consumed once. Each side retains only
its latest pending request. The saved binding, original connection and age are
rechecked before execution and again before launching a target or requesting an
assistant. Disconnecting, selecting another device, or restarting the app expires
pending stem requests. Existing assistant assignments for other press types remain
supported.

## Verification and platform limits

For Android 2.x, run `./gradlew :core:testDebugUnitTest :app:testFossDebugUnitTest :app:compilePlayDebugKotlin` in `android/`. The following commands exercise the original fork in `android-legacy/`.

```sh
./gradlew :app:testFossDebugUnitTest :app:testPlayDebugUnitTest
python3 tests/scene-feedback/run.py --negative-controls
python3 tests/stem-dispatch/run.py --negative-controls
```

The source harness compiles production AACP, transport and scene logic with small
Android surface stubs. Its README specifies the boundary; it does not emulate
Bluetooth firmware, Android activity management, real Binder, or a physical
device. Both FOSS and Play builds and lint must also pass before delivery.

Public Android contracts used here:
[Activity.showAssist](https://developer.android.com/reference/android/app/Activity#showAssist(android.os.Bundle)),
[background activity launch restrictions](https://developer.android.com/guide/components/activities/background-starts),
and [shortcut host permission](https://developer.android.com/reference/android/content/pm/LauncherApps#hasShortcutHostPermission()).
