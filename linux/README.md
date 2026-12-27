# LibrePods for Linux · Qt

This branch builds the Qt desktop client and its companion tool, `librepods-ctl`.
It supports noise control on compatible models, battery status, media controls,
Conversation Awareness, ear detection and optional handoff with Android.

![LibrePods showing a connected pair with adaptive noise control](imgs/main-app.png)
![The same pair disconnected, with saved readings and their report times](imgs/battery-history.png)

Both screenshots use simulated battery reports.

## Get the desktop client

Open [Build LibrePods Linux](https://github.com/cfy114514/librepods/actions/workflows/ci-linux.yml)
and choose a successful run for `main`. Sign in to GitHub to download the
**librepods-linux** artifact. Extract both binaries into the same folder.
These are Linux executables built on Ubuntu 24.04 for x86-64. Install the Qt
runtime modules for your distribution, then run these commands from that folder.

```bash
chmod u+x librepods librepods-ctl
./librepods
```

Keep the app running and try `./librepods-ctl show` in a second terminal.
See [keyboard shortcuts](#cli-control) to switch between listening modes.
For Android handoff you will also need the phone's Bluetooth address.

Upstream develops a separate [Rust client](https://github.com/librepods-org/librepods/tree/linux/rust/linux-rust).
See [PR #241](https://github.com/librepods-org/librepods/pull/241) for its design,
[upstream releases](https://github.com/librepods-org/librepods/releases?q=linux-v0)
for published builds and [Rust CI](https://github.com/librepods-org/librepods/actions/workflows/ci-linux-rust.yml)
for development artifacts.

## Build from source

Choose one set of dependencies, then run the build from the repository root.
The Qt project uses CMake, Qt Quick Controls, Qt Bluetooth, D-Bus, Linguist Tools,
OpenSSL and the PulseAudio client library. A PipeWire desktop can provide the
PulseAudio interface through `pipewire-pulse`.

### Debian and Ubuntu

```bash
sudo apt-get install build-essential cmake ninja-build pkg-config dbus-daemon \
    libssl-dev libpulse-dev libxkbcommon-dev qt6-base-dev qt6-connectivity-dev \
    qt6-declarative-dev qt6-svg-dev qt6-tools-dev qt6-tools-dev-tools qt6-l10n-tools \
    qml6-module-qtquick qml6-module-qtquick-controls qml6-module-qtquick-layouts \
    qml6-module-qtquick-templates qml6-module-qtquick-window qml6-module-qtqml-workerscript
```

### Arch Linux and EndeavourOS

```bash
sudo pacman -S --needed base-devel cmake ninja pkgconf dbus openssl libpulse \
    qt6-base qt6-connectivity qt6-declarative qt6-svg qt6-tools
```

### Fedora

```bash
sudo dnf install gcc-c++ cmake ninja-build pkgconf-pkg-config dbus-daemon \
    openssl-devel pulseaudio-libs-devel qt6-qtbase-devel qt6-qtconnectivity-devel \
    qt6-qtdeclarative-devel qt6-qtsvg-devel qt6-qttools-devel qt6-linguist
```

### Compile, test and run

Run these commands in the directory containing `linux/CMakeLists.txt` and `android/`.
The last line starts the desktop app and requires a graphical session.

```bash
cmake -S linux -B build/linux -G Ninja -DCMAKE_BUILD_TYPE=Release -DBUILD_TESTING=ON -DLIBREPODS_TEST_WINDOW=ON
cmake --build build/linux --parallel 2
ctest --test-dir build/linux --output-on-failure --no-tests=error --timeout 90
./build/linux/librepods
```

The tests use an offscreen window, a temporary profile and private D-Bus sessions.
They exercise reconnection, controls, battery reporting, media playback and the
window without Bluetooth hardware. Install `dbus-run-session` before configuring
for this set of tests. If you only want to build the binaries, use
`-DBUILD_TESTING=OFF` and omit the window option and the `ctest` command.

To inspect the real Qt views with simulated device reports, point
`LIBREPODS_TEST_IMAGE_DIR` at an existing directory. The desktop test saves
PNG screenshots of the controls, disconnected window, battery history and
settings, including narrow windows with larger text in five languages.

```bash
mkdir -p build/linux/screens
LIBREPODS_TEST_IMAGE_DIR="$PWD/build/linux/screens" ctest --test-dir build/linux -R '^desktop$' --output-on-failure
```

### Install for your user

```bash
cmake --install build/linux --prefix "$HOME/.local"
```

Make sure `$HOME/.local/bin` is on your desktop session's `PATH`. The install step
includes both executables, the application launcher, its icon and translations.
For a desktop shortcut, you can also use the absolute path to `librepods-ctl`.

## Qt desktop settings

The desktop app follows your system language. It includes Italian, Korean,
Simplified Chinese, Traditional Chinese and Turkish translations, with English
as the default. Chinese locales such as Hong Kong and Singapore use the matching
script when there is no exact regional translation. To try a custom translation,
put the matching file (for example, `librepods_zh_HK.qm`) in
`~/.local/share/librepods/translations/` or under your `XDG_DATA_HOME` and
restart the app. A translations folder beside the executable takes priority.

Press **Tab** to move between controls. When the listening modes have focus,
use **Left** and **Right** to step through them, **Up** and **Down** to switch
rows, or a number key from **1** to **4** to choose a mode by position.
Only modes supported by your model appear. The selection updates when the
headphones report their mode. Press **Esc** to return from Settings.

Use **Show Magic Cloud Keys QR** only when pairing another trusted device
you own. The code contains private pairing data. Avoid screen sharing or
taking screenshots during transfer. Press **Esc** or **Close** to clear it.
Hiding the app or changing pairing data also dismisses the code.

- **Auto-Start on Login** creates an entry in your own desktop session only when you enable it. A Nix package with `.librepods-wrapped` and an executable `librepods` launcher in the same directory uses the launcher so Qt can find its modules. If you enabled this option in an earlier release, switch it off and back on to recreate the entry. Existing settings are left alone on startup.
- **Start Hidden (Tray Only)** keeps the window closed on startup when a system tray is available. The `--hide` flag always requests hidden startup.
- **Use theme color for tray battery** follows the desktop text color and uses a contrasting green for charging when the palette permits. Leave it off for white numbers on a dark panel. The bolt follows the percentage shown, usually the lower earbud. If both earbuds show the same level, both must be charging. The case is shown only when no earbud or headset reading is available.
- **Share battery level with BlueZ** is off by default. When enabled, LibrePods uses the system battery provider API for connected AirPods without a native battery reading. Desktops can show the Max headset level or the lower available earbud level. The case is excluded. If BlueZ lacks the API or rejects registration, the LibrePods window and tray still work. No system Bluetooth configuration changes are required.
- **Share battery levels with desktop panels** enables the read-only [Quickshell and Waybar interface](#quickshell-and-waybar) for this desktop session.
- **Remember battery levels for 7 days** is off by default. When enabled, the next report starts a local snapshot for the last paired device. The snapshot contains its Bluetooth address, the latest percentage for each part and the time that part reported it. Repeated readings at the same level within one minute share a timestamp. Turning this option off or switching to another device clears the snapshot.
- **Preferred audio codec** defaults to automatic selection. A codec choice applies only when the corresponding profile is available.

### Connecting and disconnecting

Pair your headphones once in Bluetooth settings. When no supported pair is
connected, use the tray's **Connect** action. When headphones are connected,
use **Disconnect** to end their Bluetooth connection, including audio.
If several pairs are available, pick one by name in the submenu. Only paired,
unblocked headphones with the expected Bluetooth service are eligible.
LibrePods sends one request to BlueZ and waits for its reply. If the other
device is busy, check Bluetooth settings before trying again.

### Choosing which headphones to control

With two or more supported pairs connected through BlueZ, select a pair
at the top of the window or under **Control headphones** in the tray.
Switching controls leaves audio routing to the desktop. LibrePods keeps
your selection when a second pair connects or reports a new battery level.
On startup it uses the last pair if available or asks you to choose.
If the selected pair disconnects, LibrePods switches to the sole remaining
pair or waits for your choice.

If a Bluetooth connection is up but the control link stalls, each attempt
times out after 15 seconds. **Retry controls** becomes available when
automatic retries run out. It retries the selected control link without
pairing again or changing audio output.

Hover over the tray icon to see the headphones connected through BlueZ.
LibrePods controls one pair at a time. Its current readings appear first,
marked **Active** when more than one pair is connected. Only the current
reading can change the number and charging indicator on the icon. Identical
names have matching numbered suffixes in the window and tray. These can
change as headphones connect or disconnect. Give each pair a distinct
alias in Bluetooth settings for a permanent label.

- **System** shows a battery percentage from another BlueZ source. This works
  even with battery sharing off.
- **Last reported** shows each part for five minutes from its own latest
  control report while that pair stays connected to BlueZ. A repeated
  percentage counts as a fresh report for that part. This temporary copy lives
  in memory and clears on disconnection, sleep or exit.
- **No battery report** means neither source has a reading for that pair.

### Nearby and saved battery readings

When the control link closes, LibrePods clears its live readings. Paired headphones can
still send battery levels over Bluetooth Low Energy. Each broadcast reading
expires after 30 seconds without an update for that component. For example, a
report from the right earbud alone does not renew the case's charging indicator.
This timeout only applies to broadcasts. Connected headphones may send a control
report only when the level changes.

After disconnection, **Last reported battery** appears only when no recent
Bluetooth broadcast is available. Each saved reading expires independently
after seven days. If LibrePods was closed, it removes expired entries on the
next start. Saved readings have no charging indicator and stay out of the tray
and BlueZ. A fresh broadcast replaces the card with current readings.

The pairing QR code contains private device keys. Open it only when transferring them to a trusted device.

## Troubleshooting

### Bluetooth connection retries

LibrePods retries a failed AirPods Bluetooth connection automatically. The
**Bluetooth retry attempts** setting controls how many retries are made after
the first connection attempt fails. Each new connection starts with a fresh
retry budget, and a successful connection clears the previous retry history.

### Audio profile and codec selection

The Qt client keeps an active A2DP stream and lets PipeWire negotiate the codec by default. It leaves an active headset microphone alone during calls. After reconnecting, it waits up to 30 seconds for the audio card and its profiles. Removing both buds pauses playback according to your ear detection setting and keeps the audio profile intact.

The first wear report after connecting establishes how many earbuds you are wearing. If you connect with one earbud already in, LibrePods leaves your player alone. Further reports with the same number of earbuds in your ears do not pause a player you manually restarted. Changing the ear detection setting cancels a pending automatic resume.

LibrePods checks each desktop player through MPRIS. A slow player can time out without blocking the others. Automatic resume requires a confirmed pause, the same player process, a paused track and the active AirPods output. If you manually start and pause playback again, a player that reports those changes stays paused.

Choose **Settings → Preferred audio codec** in the app. You can also close LibrePods and add this section to `~/.config/AirPodsTrayApp/AirPodsTrayApp.conf` before reopening it.

```ini
[audio]
preferredCodec=sbc_xq
```

Supported choices are `auto`, `aac`, `sbc_xq` and `sbc`. An explicit choice requires a matching profile in the audio server. If the profile is unavailable, LibrePods falls back to automatic selection. To inspect the current profiles, run `pactl list cards`.

### Media Controls (Play/Pause/Skip) Not Working

First check that your music player responds to a keyboard play/pause key. Then run `pactl info` to identify your audio server. A server name containing `PipeWire` means you should follow the PipeWire instructions.

#### PipeWire/WirePlumber (Recommended)

Check `wireplumber --version`. For WirePlumber 0.5 and later, create `~/.config/wireplumber/wireplumber.conf.d/51-bluez-avrcp.conf` with the following contents. Create the parent directory first if needed. Earlier releases use a different configuration format.

```conf
monitor.bluez.properties = {
  # Enable dummy AVRCP player for proper media control support
  # This is required for AirPods and other devices to send play/pause/skip commands
  bluez5.dummy-avrcp-player = true
}
```

Restart WirePlumber outside of a call. This may briefly interrupt audio.

```bash
systemctl --user restart wireplumber
```

Disconnect and reconnect your AirPods. To undo this change, remove the new file and restart WirePlumber again.

On AirPods Max, the Digital Crown may change volume while a press sends only `XF86AudioPause` (`KEY_PAUSECD`). If presses do nothing, install `playerctl` and check that `playerctl play-pause` toggles your current player. On COSMIC, open **Settings → Input Devices → Keyboard → Keyboard Shortcuts → Custom Shortcuts**, create a shortcut for `playerctl play-pause`, then press the Crown to record the key. Other desktops can bind the same command to `XF86AudioPause` in their keyboard settings.

> [!WARNING]
> Do NOT run `mpris-proxy` with WirePlumber - it will conflict and break media controls.

#### PulseAudio

If your distribution provides a PulseAudio `mpris-proxy` user service, enable and start it with the following command.

```bash
systemctl --user enable --now mpris-proxy
```

## Usage

Run `librepods` to open the Qt client. These options apply when starting a new instance.

| Option | Behavior |
|---|---|
| `--hide` or `--start-minimized` | Keep the initial window hidden. |
| `--no-tray-icon` | Skip the tray and its notifications. Closing the main window exits the app. |
| `--debug` | Print diagnostic output. |
| `--help` | Print the available startup options. |

If your desktop panel already shows battery and audio controls, launch
`librepods --no-tray-icon --hide` and bind `librepods-ctl show` to a panel button
or a keyboard shortcut. Starting `librepods` again also brings the window forward.
The saved **Start Hidden (Tray Only)** preference only applies when the tray is
enabled and available.

### Tray controls

- Left-click the tray icon to view battery status
- Right-click to access the control menu
  - Toggle Conversational Awareness
  - Switch between noise control modes
  - View battery levels
  - Control playback

## Quickshell and Waybar

In **Settings**, turn on **Share battery levels with desktop panels**. This
allows other apps in your desktop session to read the current battery levels,
charging state and connection status. The interface omits names, addresses,
keys and saved history. Sharing is off by default and works independently of
BlueZ battery sharing. Turning it off withdraws the service immediately.

Keep LibrePods running and make sure your desktop can find `librepods-ctl`
on `PATH`. The [examples](examples/) are also included in the Linux CI
artifact and installed under `share/librepods/examples`.

- **Quickshell** — Copy [LibrePods.qml](examples/LibrePods.qml) next to your
  bar's QML file and add `LibrePods {}` to its row. Set the `executable`
  property to an absolute path if needed. The ≈ prefix means nearby.
- **Waybar** — Merge the [custom module](examples/waybar.jsonc) into your
  configuration and add `"custom/librepods"` to a module list such as
  `modules-right`. Use `#custom-librepods.nearby` in your stylesheet to
  distinguish nearby readings.

Click either module to open LibrePods. **L**, **R**, **C** and **H** stand
for the left earbud, right earbud, case and headset. A plus sign indicates
charging. The tooltip shows the connection state. A nearby reading comes
from a paired device's broadcast and expires separately for each part.

```bash
librepods-ctl status
librepods-ctl status --json
librepods-ctl status --waybar --watch
```

Add `--watch` to any format for one line per change. It clears missing
readings and waits for LibrePods to restart or sharing to resume, without
polling. A one-time query exits with an error if sharing is unavailable.
Status queries never start the desktop app.

- `--json` returns `connected`, `nearby` and three fields per part. For
  example, `left_available`, `left_level`, `left_charging`. Unavailable
  levels are `-1`. A reading of `0` means empty.
- `--waybar` returns `text`, `tooltip` and `class` (`connected`, `nearby` or
  `disconnected`). The optional `percentage` uses the lower available
  earbud level or the headset level, falling back to the case alone.

For direct session D-Bus access, use the read-only properties `Connected`,
`Nearby` and `{Left,Right,Case,Headset}{Available,Level,Charging}`. Subscribe
to `org.freedesktop.DBus.Properties.PropertiesChanged` for changes. This
method returns the same fields as `status --json` in a D-Bus dictionary.

```bash
gdbus call --session --dest me.kavishdevar.librepods --object-path /battery \
    --method me.kavishdevar.librepods.Battery.GetBatteryInfo
```

## CLI Control

`librepods-ctl` is a small command-line tool that lets you access LibrePods from the terminal or via scripts, as long as the main application is running.

### Usage

```bash
librepods-ctl show
```

Install the desktop app and command-line tool together. Control commands use a private local socket in the current user’s runtime directory. Battery queries use the optional desktop session D-Bus service. Starting the app again asks the existing window to reopen. For noise controls, a successful exit means the requested mode was already selected or the complete command was queued for the current connection. The earphones report their actual mode separately. An invalid command, missing desktop session, disconnected earphones or rejected write returns a nonzero exit code.

### Commands

| Command | Description |
|---|---|
| `show` | Bring the window forward even when no earphones are connected |
| `status` | Print [battery status](#quickshell-and-waybar), optionally with `--json` or `--waybar` and `--watch` |
| `connect` | Ask BlueZ to connect the sole eligible pair when none is connected |
| `disconnect` | Ask BlueZ to disconnect the sole connected pair |
| `noise:off` | Disable noise control |
| `noise:anc` | Enable Active Noise Cancellation |
| `noise:transparency` | Enable Transparency mode |
| `noise:adaptive` | Enable Adaptive mode |
| `noise:cycle` | Switch between Noise Cancellation and Transparency |
| `noise:cycle <mode> <mode> [mode] [mode]` | Cycle through two to four distinct modes in your chosen order |

For `connect` and `disconnect`, exit code 0 means the request was queued.
Bluetooth settings show the actual connection state. If the list is being
refreshed, a request is pending or the target is ambiguous, the command
returns a nonzero status. Use the tray to choose among multiple pairs.
These shortcuts take no address or additional arguments.

### Example
```bash
# Enable ANC
librepods-ctl noise:anc

# Enable Transparency mode
librepods-ctl noise:transparency

# Cycle through ANC, Transparency and Adaptive with one keyboard shortcut
librepods-ctl noise:cycle anc transparency adaptive
```

To use one key, add a custom shortcut in your desktop keyboard settings and paste
the last command as the action. Choose from `anc`, `transparency`, `adaptive` and
`off`. Install the matching desktop app and CLI together.

The cycle starts from the last mode reported by the headphones on this connection.
If the current mode is outside your list, the first supported entry comes next.
LibrePods skips Adaptive on models known to lack it. When the headphones disable
Off, the cycle skips it too. The window and tray keep showing the last reported
mode and disable Off. A direct `noise:off` command then fails without sending a
request. LibrePods checks this preference again on each connection.

A cycle requires at least two available modes and a mode report on the current
connection. Pressing the key again before a new report requests the same mode.

In Adaptive mode the level slider starts at the midpoint until the headphones
report a value. A dash means the level is unknown. Drag and release, click the
midpoint, or use the arrow keys. An ellipsis after the number means LibrePods
has sent a request. If the headphones do not confirm it within a few seconds,
the last reported level returns. Reconnecting clears both values.

## Hearing Aid

On supported devices, the main app lets you turn the feature on or off.
The [adjustment tool](hearing-aid-adjustments.py) lets you review a profile
already on your headphones. It cannot test your hearing or recover a previous
audiogram. Keep a separate copy of your results before editing.

Install Python 3 and PyQt5. Keep [hearing_profile.py](hearing_profile.py)
beside the script. From the repository root, replace the example address with
the Bluetooth address of your paired headphones.

```bash
python3 linux/hearing-aid-adjustments.py 00:11:22:33:44:55
```

1. Check the device shown in the window. Opening the tool reads the current
   profile. If the read fails, the editor stays locked. Check the connection
   and select **Read again**.
2. In **Adjustments**, edit each ear independently. Adjusting the two
   amplification levels changes the balance. In **Audiogram**, enter
   existing results for each ear at the eight displayed frequencies.
   The editor accepts 0 to 100 dB HL, including decimals.
3. Select **Review changes** to compare the old and new values. **Cancel**
   keeps your edits locally. **Discard edits** restores the loaded values.
   Only **Save to device** can write the profile.
4. Before writing, the tool reads the headphones again. If their profile has
   changed, read it again and review your edits against the new values.
   A confirmed save requires both acknowledgement and matching readback.
   If verification fails, the device may already have applied the change.
   Check with **Read again** before trying another edit.

The tool leaves the other fields intact and does not log the profile.
An immediate readback cannot establish whether a particular firmware keeps
the values across a reconnect. To check that, close the tool, reconnect your
headphones and open it again.

### Test the editor without headphones

```bash
QT_QPA_PLATFORM=offscreen python3 -m unittest discover -s linux/tests -p 'test_hearing*.py'
```

These tests use simulated profiles and replies. They do not connect to Bluetooth.

### Firmware compatibility

> [!CAUTION]
> The following workaround changes the system Bluetooth identity for every device. Restarting Bluetooth disconnects keyboards, mice and audio devices. Have another way to control your computer and save the original configuration before proceeding. Normal Qt playback and battery controls do not need this change.

Some firmware checks the host DeviceID before allowing hearing aid adjustments. If this affects your device, the adjustment script may need the following temporary `DeviceID` value in the `[General]` section of `/etc/bluetooth/main.conf`. Keep only one active `DeviceID` line.

```
DeviceID = bluetooth:004C:0000:0000
```

Restart Bluetooth to apply the change.

```bash
sudo systemctl restart bluetooth
```

You may need to pair your headphones again. When finished, restore the original configuration and restart Bluetooth again.

### Troubleshooting

The script attempts to reconnect if the headphones disconnect. If the connection continues to drop, stop the script and restore your previous Bluetooth settings.

### Why a separate script?

The adjustment tool needs a Bluetooth socket addressed by PSM. The Qt client uses QBluetooth with service UUIDs.
