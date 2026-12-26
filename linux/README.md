# LibrePods on Linux

A new rewrite is being worked upon. Please look at the list of features in the root README to see what's supported in the new version. 

The rewrite can be found in the `linux/rust` branch [here](https://github.com/kavishdevar/librepods/tree/linux/rust/linux-rust). Follow the development in [PR #241](https://github.com/kavishdevar/librepods/pull/241). 


## Installation

### GitHub Releases

The app is ready to download as an AppImage or an executable. You can download the latest pre-release from the [GitHub releases](https://github.com/kavishdevar/librepods/releases?q="linux-v0").

### Nightly Builds (recommended)

You can also try the latest build of the new version from the [GitHub Actions artifacts](https://github.com/kavishdevar/librepods/actions/workflows/ci-linux-rust.yml). On the latest successful workflow run, download the **librepods-x86_64.AppImage** or **librepods** binary from **Artifacts**.


![new version screenshot](https://github.com/user-attachments/assets/86b3c871-89a8-4e49-861a-5119de1e1d28)

<details>
  <summary>README for the old version</summary>

# LibrePods Linux

![screenshot](imgs/main-app.png)

A native Linux application to control your AirPods, with support for:

- Noise Control modes (Off, Transparency, Adaptive, Noise Cancellation)
- Conversational Awareness
- Battery monitoring
- Auto play/pause on ear detection
- Hearing Aid features
   - Supports adjusting hearing aid- amplification, balance, tone, ambient noise reduction, own voice amplification, and conversation boost
   - Supports setting the values for left and right hearing aids (this is not a hearing test! you need to have an audiogram to set the values)
- Seamless handoff between Android and Linux

## Prerequisites

1. For Android handoff only, your phone's Bluetooth MAC address (Settings > About Device)
2. Qt6 packages

   ```bash
   # For Arch Linux / EndeavourOS
   sudo pacman -S qt6-base qt6-connectivity qt6-multimedia-ffmpeg qt6-multimedia

   # For Debian
   sudo apt-get install qt6-base-dev qt6-declarative-dev qt6-connectivity-dev qt6-multimedia-dev qt6-tools-dev qt6-tools-dev-tools \
        qml6-module-qtquick-controls qml6-module-qtqml-workerscript qml6-module-qtquick-templates \
        qml6-module-qtquick-window qml6-module-qtquick-layouts

    # For Fedora
    sudo dnf install qt6-qtbase-devel qt6-qtconnectivity-devel \
        qt6-qtmultimedia-devel qt6-qtdeclarative-devel
   ```
3. OpenSSL development headers

    ```bash
    # On Arch Linux / EndevaourOS, these are included in the OpenSSL package, so you might already have them installed.
    sudo pacman -S openssl
    
    # For Debian / Ubuntu
    sudo apt-get install libssl-dev
    
    # For Fedora
    sudo dnf install openssl-devel
    ```
4. Libpulse development headers

    ```bash
    # On Arch Linux / EndevaourOS, these are included in the libpulse package, so you might already have them installed.
    sudo pacman -S libpulse

    # For Debian / Ubuntu
    sudo apt-get install libpulse-dev

    # For Fedora
    sudo dnf install pulseaudio-libs-devel
    ```
5. Cmake

    ```bash
    # For Arch Linux / EndeavourOS
    sudo pacman -S cmake

    # For Debian / Ubuntu
    sudo apt-get install cmake

    # For Fedora
    sudo dnf install cmake
    ```

## Setup

1. Build the application:

   ```bash
   mkdir build
   cd build
   cmake ..
   make -j $(nproc)
   ctest --output-on-failure
   ```

   The Qt tests cover accessory reports, audio routing, conversational volume, retries and local control without Bluetooth hardware or a display. Install `dbus-run-session` before configuring to also test BlueZ battery providers, service discovery and browser playback on a private D-Bus session. Use `cmake -DBUILD_TESTING=OFF ..` for a build without Qt Test.

   To test the actual window, install the Qt Quick Controls, Templates, Window, Layouts
   and QML WorkerScript runtime modules. Configure with
   `cmake -DLIBREPODS_TEST_WINDOW=ON ..`, rebuild and run `ctest --output-on-failure`.
   The optional test uses a temporary profile, offscreen display and private D-Bus session.

2. Run the application:

   ```bash
   ./librepods
   ```

## Qt desktop settings

- **Start Hidden (Tray Only)** keeps the window closed on startup when a system tray is available. The `--hide` flag always requests hidden startup.
- **Use theme color for tray battery** follows the desktop text color and uses a contrasting green for charging when the palette permits. Leave it off for white numbers on a dark panel. The bolt follows the percentage shown, usually the lower earbud. If both earbuds show the same level, both must be charging. The case is shown only when no earbud or headset reading is available.
- **Share battery level with BlueZ** is off by default. When enabled, LibrePods uses the system battery provider API for connected AirPods without a native battery reading. Desktops can show the Max headset level or the lower available earbud level. The case is excluded. If BlueZ lacks the API or rejects registration, the LibrePods window and tray still work. No system Bluetooth configuration changes are required.
- **Preferred audio codec** defaults to automatic selection. A codec choice applies only when the corresponding profile is available.

The pairing QR code contains private device keys. Open it only when transferring them to a trusted device.

## Troubleshooting

### Bluetooth connection retries

LibrePods retries a failed AirPods Bluetooth connection automatically. The
**Bluetooth Retry Attempts** setting controls how many retries are made after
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

If tap gestures on your AirPods aren't working for media control, you need to enable AVRCP support. The solution depends on your audio stack:

#### PipeWire/WirePlumber (Recommended)

Create `~/.config/wireplumber/wireplumber.conf.d/51-bluez-avrcp.conf`:

```conf
monitor.bluez.properties = {
  # Enable dummy AVRCP player for proper media control support
  # This is required for AirPods and other devices to send play/pause/skip commands
  bluez5.dummy-avrcp-player = true
}
```

Then restart WirePlumber:

```bash
systemctl --user restart wireplumber
```

Disconnect and reconnect your AirPods so the new AVRCP settings take effect.

On AirPods Max, the Digital Crown may change volume while a press sends only `XF86AudioPause` (`KEY_PAUSECD`). If presses do nothing, install `playerctl` and check that `playerctl play-pause` toggles your current player. On COSMIC, open **Settings → Input Devices → Keyboard → Keyboard Shortcuts → Custom Shortcuts**, create a shortcut for `playerctl play-pause`, then press the Crown to record the key. Other desktops can bind the same command to `XF86AudioPause` in their keyboard settings.

> [!WARNING]
> Do NOT run `mpris-proxy` with WirePlumber - it will conflict and break media controls.

#### PulseAudio

If you're using PulseAudio instead of PipeWire, enable and start `mpris-proxy`:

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


## CLI Control

`librepods-ctl` is a small command-line tool that lets you access LibrePods from the terminal or via scripts, as long as the main application is running.

### Usage
```bash
librepods-ctl
```

Install the desktop app and command-line tool together. Both use a private local socket in the current user’s runtime directory. Starting the app again asks the existing window to reopen. For noise controls, a successful exit means the requested mode was already selected or the complete command was queued for the current connection. The earphones report their actual mode separately. An invalid command, missing desktop session, disconnected earphones or rejected write returns a nonzero exit code.

### Commands

| Command | Description |
|---|---|
| `show` | Bring the window forward even when no earphones are connected |
| `noise:off` | Disable noise control |
| `noise:anc` | Enable Active Noise Cancellation |
| `noise:transparency` | Enable Transparency mode |
| `noise:adaptive` | Enable Adaptive mode |
| `noise:cycle` | Switch between Noise Cancellation and Transparency |
| `noise:cycle <mode> <mode> [mode] [mode]` | Cycle through two to four distinct modes in your chosen order |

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
LibrePods skips Adaptive on models known to lack it. The command fails if fewer
than two choices remain or if the headphones have yet to report their mode after
reconnecting. Pressing the key again before a new report requests the same mode.


## Hearing Aid

To use hearing aid features, you need to have an audiogram. To enable/disable hearing aid, you can use the toggle in the main app. But, to adjust the settings and set the audiogram, you need to use a different script which is located in this folder as `hearing_aid.py`. You can run it with:

```bash
python3 hearing_aid.py
```

The script will load the current settings from the AirPods and allow you to adjust them. You can set the audiogram by providing the values for 8 frequencies (250Hz, 500Hz, 1kHz, 2kHz, 3kHz, 4kHz, 6kHz, 8kHz) for both left and right ears. There are also options to adjust amplification, balance, tone, ambient noise reduction, own voice amplification, and conversation boost.

AirPods check for the DeviceID characteristic to see if the connected device is an Apple device and only then allow hearing aid features. To set the DeviceID characteristic, you need to add this line to your bluetooth configuration file (usually located at `/etc/bluetooth/main.conf`):

```
DeviceID = bluetooth:004C:0000:0000
```

Then, restart the bluetooth service:

```bash
sudo systemctl restart bluetooth
```

Here, you might need to re-pair your AirPods because they seem to cache this info.

### Troubleshooting

It is possible that the AirPods disconnect after a short period of time and play the disconnect sound. This is likely due to the AirPods expecting some information from an Apple device. Since I have not implemented everything that an Apple device does, the AirPods may disconnect. You don't need to reconnect them manually; the script will handle reconnection automatically for hearing aid features. So, once you are done setting the hearing aid features, change back the `DeviceID` to whatever it was before.

### Why a separate script?

Because I discovered that QBluetooth doesn't support connecting to a socket with its PSM, only a UUID can be used. I could add a dependency on BlueZ, but then having two bluetooth interfaces seems unnecessary. So, I decided to use a separate script for hearing aid features. In the future, QBluetooth will be replaced with BlueZ native calls, and then everything will be in one application.

</details>
