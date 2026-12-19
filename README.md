<div align="center">

<img src="docs/logo.svg" width="96" alt="Lumen Capture logo">

# Lumen Capture

**A recording studio for Meta Quest 3 and 3S, running on the headset itself.**

Set up the recorder, pick a preset, press record, then export in the format you want.

[![Build](https://github.com/TSFAlex1/lumen-capture/actions/workflows/build.yml/badge.svg)](https://github.com/TSFAlex1/lumen-capture/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/TSFAlex1/lumen-capture)](https://github.com/TSFAlex1/lumen-capture/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-8b7bff)](LICENSE)
![Platform: Quest 3 | 3S](https://img.shields.io/badge/platform-Quest%203%20%7C%203S-3fd8ff)

**[Download the latest release](https://github.com/TSFAlex1/lumen-capture/releases/latest)**

<img src="docs/screenshots/home.png" width="860" alt="Lumen Capture home screen">

</div>

## Features

- **One-press presets** for Balanced, Performance, Quality, Beat Saber and more, plus your own.
- **Deep settings**, sorted into Video, Camera and Performance pages.
- **Record without your microphone**, game sound only.
- **Screenshots** with an optional countdown, and a gallery of them.
- **Favourites:** star clips and show only those.
- **Sideways tilt levelling**, so the horizon stays flat when you tip your head, plus the Quest camera's own live stabilisation.
- **Camera distance** up to 250%, and aim up or down.
- **Recording you can trust:** Start succeeds only when a video file exists, Stop only when it is complete.
- **Countdown and auto-stop** that keep working while you play.
- **Export** to MP4 (H.264 or H.265), GIF or sound only, with resize, crop, trim, frame rate and bitrate.
- **Stabilisation** done after recording, so it costs nothing while you play.
- **Private:** no accounts, no analytics, nothing leaves the headset.

## Lumen Capture Pro

Everything above is free. [Lumen Capture Pro](https://tsfalex.itch.io/lumen-capture-pro) costs $2.99 once and adds burst and timed screenshots, saving a frame from a clip as a photo, exporting all new clips at once, and colour themes. It installs over the free app and keeps your settings and pairing. The free app mentions it in a few places; the line on Home can be closed for good. Pro's source is not part of this repository.

## Screenshots

| Presets | Export |
|---|---|
| <img src="docs/screenshots/presets.png" alt="Presets page"> | <img src="docs/screenshots/export.png" alt="Export settings"> |
| **Camera** | **Library** |
| <img src="docs/screenshots/camera.png" alt="Camera page"> | <img src="docs/screenshots/library.png" alt="Clip library"> |

<sub>Screenshots are rendered from the app's interface with sample data.</sub>

## Install

No computer is needed.

1. Turn on **Developer Mode** in the Meta Horizon phone app.
2. In the headset's browser, download `Lumen.apk` from the [latest release](https://github.com/TSFAlex1/lumen-capture/releases/latest).
3. Install it with a file manager that can install APKs.
4. Open **Lumen Capture** (under *Unknown sources*) and go to **Setup**:
   1. Press **Open developer settings** and scroll to **Wireless debugging**. Switch it on and allow your Wi-Fi network.
   2. Choose **Pair device with pairing code** and leave that window open next to Lumen.
   3. Type the six digits into Lumen and press **Pair**.

You do this once. After a restart, keep Wi-Fi on and open Lumen: it switches wireless debugging back on and reconnects.

<details>
<summary><b>Install from a computer instead</b></summary>

With `adb` ([Android platform-tools](https://developer.android.com/tools/releases/platform-tools) or Meta Quest Developer Hub), plug in the headset, accept the USB debugging prompt, and put `Lumen.apk` and `install.ps1` from the release in one folder.

**Windows** (PowerShell, in that folder):

```powershell
powershell -ExecutionPolicy Bypass -File .\install.ps1
```

**macOS and Linux:**

```sh
adb install -r Lumen.apk
adb shell pm grant com.lumen.capture android.permission.WRITE_SECURE_SETTINGS
adb shell pm grant com.lumen.capture android.permission.READ_MEDIA_VIDEO
adb shell pm grant com.lumen.capture android.permission.READ_MEDIA_IMAGES
adb tcpip 5555
```

Then open Lumen. When asked to allow debugging, tick **Always allow** and accept.

</details>

## Using it

1. Pick a preset and press **Apply to headset**.
2. Press **Record**, open your game, and come back to press **Stop**. You can also stop from the Quest toolbar.
3. Press **Export** on the clip.

Recordings include game sound **and your microphone**, mixed into one sound track. To leave your voice out, turn **Microphone** off on Home, or press **Mic on** beside Record, before you start. It applies to recordings started from Lumen, not from the headset's own camera button, and party chat is unaffected. Clips recorded this way are H.265 (HEVC) at a lower bitrate; export to MP4 H.264 if something won't open them. Lumen can't change microphone or game volume. To drop all sound, export with sound off.

### Presets

| Preset | File | Stabilise | Camera |
|---|---|---|---|
| Balanced | 1080p, 36 fps, 20 Mbps | Low | Normal |
| Performance | 720p, 30 fps, 10 Mbps, 72 Hz | Off | Normal |
| Quality | 1440p, 60 fps, 40 Mbps | Low | Normal |
| Beat Saber | 1080p, 60 fps, 30 Mbps, 90 Hz | Low | A little back |
| Cinematic | 1440p, 24 fps, 50 Mbps | High | Slightly back |
| Shorts & Reels | 1080×1920, 60 fps, 30 Mbps | Medium | Slightly back |
| 4K Showcase | 3840×2160, 30 fps, 60 Mbps | Low | Normal |
| Smooth 120 | 1080p, 60 fps, 40 Mbps, 120 Hz | Low | Normal |
| Mixed Reality | 1080p, 36 fps, 25 Mbps, 72 Hz | Low | Normal |
| Side Level | 1080p, 36 fps, 25 Mbps | Off, live Medium | Normal, full side levelling |
| Ultra Wide | 1080p, 60 fps, 40 Mbps | Low | Very far back |
| 3D Stereo | 3840×1920, 36 fps, 50 Mbps | Off | Normal |
| Square Post | 1440×1440, 30 fps, 20 Mbps | Low | Normal |
| Long Session | 720p, 30 fps, 6 Mbps | Off | Normal |
| Headset Default | clears every override | Off | Normal |

### Export

| Setting | Choices |
|---|---|
| Format | MP4 H.264, MP4 H.265, GIF, sound only (M4A) |
| Resolution | Original, 1440p, 1080p, 720p, 480p (never upscaled) |
| Shape | Original, 16:9, 9:16, square (cropped from the middle) |
| Frame rate | Original, 60, 30, 24 |
| Bitrate | Auto, 6 to 80 Mbps |
| Also | Keep or remove sound, stabilise, trim start and end |

Video goes to `Movies/Lumen`, GIFs to `Pictures/Lumen` and sound to `Music/Lumen`. The original is never changed. GIFs are silent, at most 20 seconds and 15 fps. Export while you're not in a game.

## What has been tested

On a Quest 3: recording, stopping, countdown with auto-stop, screenshots with and without a countdown, 1080p at 30 and 60 fps, and every export format.

Pairing with a code was tested end to end on an Android 16 emulator, and the wireless connection on a Quest 3.

**Not yet confirmed on a headset:** typing the pairing code on a Quest, installing without a computer, the other sizes and frame rates, recorded eye, camera distance, the performance settings, and Quest 3S. In 1.3, recording without the microphone was confirmed by listening on a Quest 3. The camera app's log also confirmed force upright, horizon levelling, live stabilisation and the timestamp during real recordings on a Quest 3. How they look while you move your head has not been judged, and camera distance past 100% and aim have not been checked. [Reports are welcome](https://github.com/TSFAlex1/lumen-capture/issues).

- Settings marked **Meta documented** are in Meta's developer documentation. **Community** ones are unofficial and may do nothing on your system version.
- The Library shows what you asked for next to what each file actually is.
- **Camera distance** is a wider field of view, not a moved camera. It can change what you see in the headset too. Past 100% the edges stretch, and the headset may stop short of what you asked for.
- Recording and screenshots use unofficial commands of the headset's camera app, so a system update could break them.

## Troubleshooting

| Problem | Try |
|---|---|
| Not connected after a restart | Keep Wi-Fi on and press **Connect**. If that fails, pair again in Setup. |
| "Couldn't find the pairing window" | Keep the pairing window open while you press **Pair**, or type the port it shows next to the code. |
| "That code did not match" | The code changes each time the window opens. Use the one on screen now. |
| Settings reset after a restart | The headset clears them. Press **Apply**, or turn on *Re-apply my settings* in Setup. |
| "The headset did not start recording" | Check free space and battery. Some apps block recording. |
| A setting "did not stick" | Your system version may not allow it. The Advanced page shows which one. |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | You have a copy signed with a different key (for example your own build). Uninstall it first; this removes your saved presets. |

## Security

Lumen controls the headset through Android's debugging service, which is powerful. Pairing lets Lumen use **wireless debugging**, and it stays switched on so Lumen can reconnect. Only paired or approved devices can connect. The computer install also opens port **5555** until the next restart. **Avoid public Wi-Fi**, or use *Disconnect* in Setup to close both.

The app only connects to `127.0.0.1` (the headset itself) and uses local network discovery to find the port. It collects nothing. See [how it works](docs/HOW-IT-WORKS.md).

## Build from source

Needs the Android SDK (API 34) and JDK 17 or newer. Set `ANDROID_HOME`, or put `sdk.dir` in `local.properties`.

```sh
./gradlew assembleFreeRelease # app/build/outputs/apk/free/release/app-free-release.apk
pwsh tools/test.ps1           # logic tests; needs Node.js and a JDK, no headset
```

To preview the interface on a computer, copy `app/src/main/assets/ui` to a temporary folder, add `app/src/free/assets/ui/edition.js` to it, and serve that folder with any local web server. Nothing there touches a headset.

See [CONTRIBUTING.md](CONTRIBUTING.md) to help out and [CHANGELOG.md](CHANGELOG.md) for what changed.

## License

[MIT](LICENSE). Lumen Capture is an independent project, not affiliated with or endorsed by Meta or Beat Games. Meta Quest and Beat Saber are trademarks of their owners.
