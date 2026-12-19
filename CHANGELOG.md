# Changelog

## 1.4

- Screenshots page with an optional 3, 5 or 10 second countdown, and a gallery of your screenshots.
- Star clips and show only your favourites.
- [Lumen Capture Pro](https://tsfalex.itch.io/lumen-capture-pro) is a separate paid edition: burst and timed screenshots, save a frame as a photo, export all new clips, colour themes. Its source is not in this repository.
- The free edition mentions Pro in a few quiet places. The line on Home can be closed for good.
- Fixed a crash when the app closed while connected over wireless debugging.

## 1.3.1

### Changed
- Live stabilisation can be set from Home.
- "Force upright" is now called sideways tilt levelling (Full), and the Always Upright preset is Side Level. It never affected looking up or down, and the headset camera has no setting that does.

## 1.3

### Added
- Record without your microphone: a switch on Home and beside Record. It applies to recordings started from Lumen; those clips are H.265.
- Force upright, with lighter horizon levelling options.
- Live stabilisation: the Quest camera's own Low, Medium and High, applied while recording.
- Aim the recorded view up or down.
- Timestamp overlay.
- Always Upright and Ultra Wide presets.

### Changed
- Camera distance now goes to 250% (was 100%), and manual field of view to 80 degrees (was 70).

### Fixed
- The prompt about debugging no longer appears when wireless debugging is already on.

### Not possible
- Microphone and game volume. The headset only lets root change them.

## 1.2

### Added
- Set up without a computer: pair with the code from Wireless debugging on the Setup page.
- After pairing, Lumen grants its own permissions and reconnects over wireless debugging.

### Fixed
- Opening settings no longer waits for a connection attempt to finish.

## 1.1

### Fixed
- Recording saved no video. Lumen now uses a camera-app command that works, and confirms the file exists and is complete.
- A setting the headset refused no longer blocks recording.

### Added
- Export settings: MP4 (H.264 / H.265), GIF, sound only; resolution, shape, frame rate, bitrate, sound, stabilisation and trim.
- One-press export presets.
- Latest recording on the Home page.
- Recording started or stopped from the Quest toolbar shows in Lumen.

## 1.0

First version: presets, video, camera and performance settings, clip library and stabilisation.
