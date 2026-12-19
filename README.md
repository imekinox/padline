# Padline for Omarchy

Turn a spare Android phone into a Bluetooth multitouch touchpad for an [Omarchy](https://omarchy.org) desktop, with a status strip that follows your theme.

Padline is an independent project. It is not affiliated with or endorsed by Omarchy or 37signals.

[Changelog](CHANGELOG.md)

![Pinch and rotate in Bambu Studio from the phone](docs/showcase.gif)

![The strip and the spectrum](docs/strip.png)
![The pull-down list](docs/menu.png)

## What it does

- **A real touchpad:** the phone tells the computer where each finger is, and Linux treats it like a laptop's touchpad. Pointer, scrolling, pinch, rotation and three- and four-finger swipes all come from the system, so they work wherever the laptop's own touchpad does.
- **Haptic click:** a short vibration on every tap.
- **Status strip:** the active workspace, what is playing, volume, the computer's battery, date and time, in your Omarchy theme's colors and font. Switch themes and the phone follows.
- **AI usage:** a single row of thin meters along the bottom right shows the percentage used for each limit in Omarchy’s Agents widget. The bars turn yellow at 75% and red at 90%. More than four limits rotate in groups every 12 seconds. The whole surface still works as a touchpad.
- **Music from the strip:** tap to play or pause, swipe for the next or previous track, pull down for a list of your own (cliamp's favorites, for one).
- **Reactive surface:** a trail behind each finger, ripples where you tap, and the audio spectrum of what the computer is playing.

Padline needs Linux on the computer. The strip, the theme and the spectrum come from the small service in this repo, which is written for Omarchy (Hyprland).

The meters read local records from `$XDG_STATE_HOME/omarchy/agents/usage/` (normally `~/.local/state/omarchy/agents/usage/`). Omarchy refreshes them. Only the provider and limit labels and percentages go to the phone. Providers without percentage limits or disabled in the widget are skipped.

## Gestures

On the pad, whatever your desktop does with a touchpad. On Omarchy that is:

| Gesture | Action |
| --- | --- |
| One finger | Move the pointer |
| Tap | Click |
| Tap, then touch again and move | Drag |
| Two-finger tap, or a tap in the bottom-right corner | Right click |
| Three-finger tap | Middle click |
| Two fingers | Scroll |
| Pinch, or turn two fingers | Zoom, rotate (in apps that take touchpad gestures) |
| Three fingers sideways | Next or previous workspace |
| Three fingers up, down | The AI console, the Omarchy menu |
| Four fingers sideways | Take the window to the next workspace |

On the strip:

| Gesture | Action |
| --- | --- |
| Tap | Play or pause |
| Swipe right or left | Next or previous track |
| Double tap | Run your command (`~/.config/padline/double-tap`) |
| Pull down | Open your list (`~/.config/padline/menu`) |

## Install

### Phone

Needs Android 13 or later. Download `padline.apk` from the [releases page](https://github.com/imekinox/padline/releases) and open it, or with the phone on USB:

```bash
adb install padline.apk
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
   bluetoothctl disconnect <phone address>; bluetoothctl connect <phone address>
   ```

4. If it still does not connect, the computer is holding an old description of the phone. That happens after updating Padline from 1.0, after using another trackpad app on the same phone, and sometimes after the phone's Bluetooth restarts. Run:

   ```bash
   sudo host/padline-rediscover <phone address>
   ```

   and then the two commands of step 3. It restarts Bluetooth, so other devices drop for a few seconds.

### Updating from 1.1

The AI meters need both the new app and the updated desktop service. [Build the APK](#build) with the same signing key as your installed version. Connect the phone over USB and run these commands from the repository.

```bash
adb install -r build/padline.apk
install -Dm755 host/padline-status "$HOME/.local/bin/padline-status"
systemctl --user restart padline-status.service
```

### Updating from 1.0

Install the new APK, run `./install.sh` again, then step 4 above: the phone now describes itself as a touchpad, not a mouse.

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

The app registers with Android's `BluetoothHidDevice` API as a multitouch touchpad and a set of media keys. Bluetooth HID also carries reports from the computer to the device, and `padline-status` uses that: it writes workspace, battery, volume, media, theme colors, your list and spectrum frames to the phone's `hidraw` node, and reads your picks back from it. Nothing goes over the network.

Android can advertise a HID description of only about 250 bytes, so a report carries two contacts and further fingers follow in more reports of the same frame.

Android only lets an app act as a HID device while it is on screen, so the touchpad disconnects when you leave the app.

## Tested on

A Samsung Galaxy A05 (Android 14) with a ThinkPad T470 on Omarchy. Some phone makers disable the Bluetooth HID device role; on those the app says so.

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

Run `tools/signature.py` after changing the status collection in `Descriptor.java`.

## License

MIT. The app bundles JetBrains Mono Nerd Font under the SIL Open Font License; see `licenses/`.
