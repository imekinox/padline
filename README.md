<img align="right" width="96" src="docs/padline.svg" alt="Padline">

# Padline for Omarchy

Turn a spare Android phone into a Bluetooth multitouch trackpad for [Omarchy](https://omarchy.org). **Swipe with three fingers to switch workspaces. Use four to bring the active window with you.**

[Download APK](https://github.com/imekinox/padline/releases/latest) · [Install](#install) · [Gestures](#gestures) · [Compatibility](#compatibility) · [Changelog](CHANGELOG.md)

![Pinching and rotating a model in Bambu Studio with Padline](docs/showcase.gif)

## Gestures

Padline sends the position of each finger over Bluetooth. Linux recognizes the phone as a touchpad, so the same gestures you use on a laptop work here. Hyprland decides what a swipe does. Individual apps decide how to handle zoom and rotation.

### Workspaces and windows

Start on the main pad, below the status strip. These are Omarchy’s default bindings.

| Swipe | Action |
| --- | --- |
| Three fingers ← | Switch to the previous workspace |
| Three fingers → | Switch to the next workspace |
| Three fingers ↑ | Toggle the AI console |
| Three fingers ↓ | Open the Omarchy menu |
| Four fingers ← | Move the active window to the previous workspace and follow it |
| Four fingers → | Move the active window to the next workspace and follow it |
| Four fingers ↓ | Toggle fullscreen for the active window |

**Try it:** Open a terminal on workspace 1. Swipe right with three fingers to visit workspace 2. The terminal stays on 1. Swipe left to return, focus the terminal, then swipe right with four fingers. Now you and the terminal are both on 2.

If your gestures differ, check `/usr/share/omarchy/default/hypr/gestures.lua` and your personal overrides in `~/.config/hypr/input.lua`. You can change the bindings on the desktop without rebuilding Padline. Those changes can also affect other touchpads.

### Pointer and touch

| Gesture | Action |
| --- | --- |
| Move one finger | Move the pointer |
| Tap | Click with haptic feedback |
| Tap, then touch again and move | Drag |
| Tap with two fingers or tap the bottom-right corner | Right-click |
| Tap with three fingers | Middle-click |
| Slide two fingers | Scroll |
| Pinch or spread two fingers | Zoom in supported apps |
| Rotate two fingers | Rotate in supported apps |

### Music and shortcuts

When a track title appears, start these gestures on the **top strip**.

| Gesture | Action |
| --- | --- |
| Tap | Play or pause |
| Swipe right → | Next track |
| Swipe left ← | Previous track |
| Double-tap | Run your [custom command](#your-own-commands) |
| Pull down | Open your [custom menu](#your-own-commands) if configured |

## Desktop integration

The desktop service sends the current workspace, music, volume, computer battery and theme colors to the phone. The strip shows the phone’s date and time and follows your Omarchy theme. The pad shows finger trails, tap ripples and a mirrored audio spectrum.

![Status strip and audio spectrum](docs/strip.png)

**AI usage.** Thin meters along the bottom right show how much of each provider limit you have used. They turn yellow at 75% and red at 90%. More than four limits rotate in groups every 12 seconds. You can still use the entire area for gestures.

The service reads local records from Omarchy’s Agents widget in `$XDG_STATE_HOME/omarchy/agents/usage/` (normally `~/.local/state/omarchy/agents/usage/`). For AI usage, only provider names, limit labels and percentages go to the phone. Disabled providers and providers without percentage limits are skipped. Omarchy refreshes the data.

<details>
<summary>See the pull-down menu</summary>

![Music favorites in the pull-down menu](docs/menu.png)

</details>

## Compatibility

You need Android 13 or later with the Bluetooth HID device role enabled by the manufacturer. The desktop service targets Omarchy with Hyprland. Keep Padline in the foreground while using it.

| Phone | Android | Computer | Desktop | Result |
| --- | --- | --- | --- | --- |
| Samsung Galaxy A05 | 14 | ThinkPad T470 | Omarchy / Hyprland | Working |

Tried another phone? [Report compatibility](https://github.com/imekinox/padline/issues/new?template=compatibility.yml) to help expand this table.

## Install

### Phone

Download `padline.apk` from the [releases page](https://github.com/imekinox/padline/releases) and open it, or with the phone on USB:

```bash
adb install -r padline.apk
```

### Computer

```bash
git clone https://github.com/imekinox/padline && cd padline
./install.sh
```

The script asks for `sudo` once, for a udev rule that lets your user write to the phone. The audio spectrum needs `cava`, and instant volume updates need `pactl`.

### Pairing

1. Pair the phone and the computer over Bluetooth as you would any device.
2. Open Padline and pick the computer.
3. If it stays on "Connecting", the computer does not yet know the phone is a touchpad. With Padline open on the phone, run on the computer:

   ```bash
   bluetoothctl devices Paired
   phone=AA:BB:CC:DD:EE:FF  # Replace with your phone’s address
   bluetoothctl disconnect "$phone"
   bluetoothctl connect "$phone"
   ```

4. If it still does not connect, the computer may be holding an old description of the phone. That happens after updating Padline from 1.0, after using another trackpad app on the same phone, and sometimes after the phone's Bluetooth restarts. Run:

   ```bash
   sudo host/padline-rediscover "$phone"
   ```

   This restarts Bluetooth and briefly disconnects other devices. Repeat the disconnect and connect commands in step 3.

### Updating from 1.1

Update both the app and the desktop service for AI meters. Install the [release APK](https://github.com/imekinox/padline/releases/latest) on your phone. If you built the previous version yourself, [rebuild](#build) with the same signing key and run `adb install -r build/padline.apk`.

Run these commands from the updated repository on the computer.

```bash
install -Dm755 host/padline-status "$HOME/.local/bin/padline-status"
systemctl --user restart padline-status.service
```

### Updating from 1.0

Install the new APK and run `./install.sh` again. Follow steps 3 and 4 under [Pairing](#pairing) so Linux recognizes the new multitouch descriptor.

## Your own commands

- `~/.config/padline/double-tap`: a shell command, run when you double tap the strip.
- `~/.config/padline/menu`: an executable that prints one entry per line, `label<TAB>shell command`, up to fifteen. The phone shows the labels when you pull the strip down, and picking one runs its command. `host/examples/cliamp-favorites` lists cliamp's favorites and plays the one you pick.

## Tuning

With the phone on USB:

```bash
adb shell am start -n io.github.imekinox.padline/.MainActivity --ei click_ms 65     # length of the click vibration
adb shell am start -n io.github.imekinox.padline/.MainActivity --ei brightness 45   # screen brightness, percent
```

Scroll direction, tap-to-click and pointer speed are your desktop's touchpad settings.

Tap the screen to reconnect. Hold it for a moment while disconnected to pick a different computer. While the computer is asleep or out of range the screen dims to 10% and keeps trying to reconnect.

## How it works

Padline uses Android’s `BluetoothHidDevice` API to register as a multitouch touchpad with media keys. Each input report carries two contacts. Additional reports for the same frame carry the remaining fingers.

On Linux, `padline-status` writes status updates to the phone’s `hidraw` node and reads menu selections back. The connection between the phone and computer uses Bluetooth alone.

### Troubleshooting

- **The pointer works but the strip is empty.** Check `systemctl --user status padline-status.service` and `journalctl --user -u padline-status.service -n 30`.
- **No AI meters.** Check that Omarchy’s Agents widget shows a percentage limit and that both halves of Padline are up to date.
- **The phone disconnects when you switch apps.** Android requires Padline to stay in the foreground.
- **Bluetooth HID is unavailable.** Some manufacturers disable the device role. Padline reports this on startup.

To uninstall, run `./uninstall.sh` on the computer and remove Padline from the phone.

## Stand

A printable tilted stand for the Galaxy A05, in `stand/`:

![The stand, in print orientation](docs/stand.png)

| File | What |
| --- | --- |
| `base_a05.stl` | The stand, already oriented for printing (about 150 × 94 × 53 mm) |
| `feet_tpu_x4.stl` | Four TPU feet, 60 × 12 × 3.8 mm |
| `base_a05_PETG_P1S.3mf`, `feet_tpu_x4_P1S.3mf` | The same parts sliced for a Bambu Lab P1S, 0.2 mm layers |

It is sized for the A05; other phones need their own.

## Build

`build.sh` builds the APK with the Android SDK command-line tools and JDK 11 or 17, without Gradle:

```bash
ANDROID_SDK=~/Android/Sdk ./build.sh
```

Run the desktop service tests with `python3 -B -m unittest discover -s tests -v`.

Run `tools/signature.py` after changing the status collection in `Descriptor.java`.

## License

[MIT](LICENSE). The app bundles JetBrains Mono Nerd Font under the SIL Open Font License; see `licenses/`.

Padline is an independent project. It is not affiliated with or endorsed by Omarchy or 37signals.
