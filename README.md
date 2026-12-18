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
- **Recording you can trust:** Start succeeds only when a video file exists, Stop only when it is complete.
- **Countdown and auto-stop** that keep working while you play.
- **Export** to MP4 (H.264 or H.265), GIF or sound only, with resize, crop, trim, frame rate and bitrate.
- **Stabilisation** done after recording, so it costs nothing while you play.
- **Private:** no accounts, no analytics, nothing leaves the headset.

## Screenshots

| Presets | Export |
|---|---|
| <img src="docs/screenshots/presets.png" alt="Presets page"> | <img src="docs/screenshots/export.png" alt="Export settings"> |
| **Camera** | **Library** |
| <img src="docs/screenshots/camera.png" alt="Camera page"> | <img src="docs/screenshots/library.png" alt="Clip library"> |

<sub>Screenshots are rendered from the app's interface with sample data.</sub>

## Install

You need a computer **once**, with `adb` ([Android platform-tools](https://developer.android.com/tools/releases/platform-tools) or Meta Quest Developer Hub).

1. Turn on **Developer Mode** in the Meta Horizon phone app.
2. Plug the headset into the computer and accept the USB debugging prompt inside the headset.
3. Download `Lumen.apk` and `install.ps1` from the [latest release](https://github.com/TSFAlex1/lumen-capture/releases/latest) into the same folder.

**Windows** (PowerShell, in that folder):

```powershell
powershell -ExecutionPolicy Bypass -File .\install.ps1
```

**macOS and Linux:**

```sh
adb install -r Lumen.apk
adb shell pm grant com.lumen.capture android.permission.WRITE_SECURE_SETTINGS
adb shell pm grant com.lumen.capture android.permission.READ_MEDIA_VIDEO
adb tcpip 5555
```

4. Open **Lumen Capture** from the app library (under *Unknown sources*). When asked to allow debugging, tick **Always allow** and accept.

> [!NOTE]
> Installing only the APK (for example with a store-style sideloader) is not enough. Lumen needs the permissions and connection set up above.

## Using it

1. Pick a preset and press **Apply to headset**.
2. Press **Record**, open your game, and come back to press **Stop**. You can also stop from the Quest toolbar.
3. Press **Export** on the clip.

Recordings include game sound **and your microphone**.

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

On a Quest 3: recording, stopping, countdown with auto-stop, 1080p at 30 and 60 fps, and every export format.

**Not yet confirmed on a headset:** the other sizes and frame rates, recorded eye, camera distance, the performance settings, and Quest 3S. [Reports are welcome](https://github.com/TSFAlex1/lumen-capture/issues).

- Settings marked **Meta documented** are in Meta's developer documentation. **Community** ones are unofficial and may do nothing on your system version.
- The Library shows what you asked for next to what each file actually is.
- **Camera distance** is a wider field of view, not a moved camera. It can change what you see in the headset too.
- Recording and screenshots use unofficial commands of the headset's camera app, so a system update could break them.

## Troubleshooting

| Problem | Try |
|---|---|
| Not connected after a restart | Keep Wi-Fi on and press **Connect**. If that fails, run the install step again. |
| Settings reset after a restart | The headset clears them. Press **Apply**, or turn on *Re-apply my settings* in Setup. |
| "The headset did not start recording" | Check free space and battery. Some apps block recording. |
| A setting "did not stick" | Your system version may not allow it. The Advanced page shows which one. |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | You have a copy signed with a different key (for example your own build). Uninstall it first; this removes your saved presets. |

## Security

Lumen controls the headset through Android's debugging service, which is powerful. Installing opens port **5555** on your Wi-Fi until the next restart, and reconnecting turns wireless debugging on. Only keys you have approved can connect. **Avoid public Wi-Fi**, or use *Disconnect* in Setup to close both.

The app itself only opens a connection to `127.0.0.1` (the headset). See [how it works](docs/HOW-IT-WORKS.md).

## Build from source

Needs the Android SDK (API 34) and JDK 17 or newer. Set `ANDROID_HOME`, or put `sdk.dir` in `local.properties`.

```sh
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
pwsh tools/test.ps1           # logic tests; needs Node.js and a JDK, no headset
```

To preview the interface on a computer, serve `app/src/main/assets/ui` with any local web server. Nothing there touches a headset.

See [CONTRIBUTING.md](CONTRIBUTING.md) to help out and [CHANGELOG.md](CHANGELOG.md) for what changed.

## License

[MIT](LICENSE). Lumen Capture is an independent project, not affiliated with or endorsed by Meta or Beat Games. Meta Quest and Beat Saber are trademarks of their owners.
