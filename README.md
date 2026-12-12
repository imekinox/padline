# Padline for Omarchy

Turn a spare Android phone into a Bluetooth trackpad for an [Omarchy](https://omarchy.org) desktop, with a status strip that follows your theme.

Padline is an independent project. It is not affiliated with or endorsed by Omarchy or 37signals.

![The status strip](docs/strip.png)
![A finger's trail](docs/trail.png)

## What it does

- **Trackpad:** the whole screen moves the pointer. The phone shows up as an ordinary Bluetooth mouse and keyboard, so the computer needs no driver.
- **Haptic click:** a short vibration on every click.
- **Status strip:** the active workspace, what is playing, the computer's battery and the time, in your Omarchy theme's colors and font. Switch themes and the phone follows.
- **Reactive surface:** a trail behind each finger, ripples where you click, and the audio spectrum of what the computer is playing.

The trackpad works with any computer that accepts a Bluetooth mouse. The strip, the theme and the spectrum need the small service in this repo, which is written for Omarchy (Hyprland).

## Gestures

| Gesture | Action |
| --- | --- |
| One finger | Move the pointer |
| Tap | Click |
| Tap, then touch again and move | Drag |
| Two-finger tap, a second finger tapped while one rests, or a tap in the bottom-right corner | Right click |
| Three-finger tap | Middle click |
| Two fingers up or down | Scroll |
| Tap the strip while something plays | Play or pause |
| Swipe the strip right or left | Next or previous track |
| Two fingers sideways | Focus the window to that side (`Super` + arrow) |
| Three or four fingers sideways | Next or previous workspace (`Super` + `Tab`, `Super` + `Shift` + `Tab`) |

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

The script asks for `sudo` once, for a udev rule that lets your user write to the phone. The audio spectrum needs `cava`.

### Pairing

1. Pair the phone and the computer over Bluetooth as you would any device.
2. Open Padline and pick the computer.
3. If it stays on "Connecting", run this once on the computer, with Padline open on the phone:

   ```bash
   bluetoothctl connect <the phone's Bluetooth address>
   ```

   The computer learned what the phone offers before Padline was running, and this makes it ask again.

If the computer was paired with the phone while a different trackpad or keyboard app was in use, remove the phone from the computer's Bluetooth devices and pair it again with Padline open. The computer keeps the old app's description of the phone, and would misread what Padline sends.

## Tuning

With the phone on USB:

```bash
adb shell am start -n io.github.imekinox.padline/.MainActivity --ei click_ms 65     # length of the click vibration
adb shell am start -n io.github.imekinox.padline/.MainActivity --ei brightness 45   # screen brightness, percent
```

Tap the screen to reconnect. Hold it for a moment while disconnected to pick a different computer. While the computer is asleep or out of range the screen dims to 10% and keeps trying to reconnect.

## How it works

The app registers with Android's `BluetoothHidDevice` API as a mouse and keyboard. Bluetooth HID also carries reports from the computer to the device, and `padline-status` uses that: it writes workspace, battery, media, theme colors and spectrum frames to the phone's `hidraw` node. Nothing goes over the network.

Android only lets an app act as a HID device while it is on screen, so the trackpad disconnects when you leave the app.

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

Run `tools/descriptor.py` after changing the HID descriptor in `MainActivity.java`.

## License

MIT. The app bundles JetBrains Mono Nerd Font under the SIL Open Font License; see `licenses/`.
