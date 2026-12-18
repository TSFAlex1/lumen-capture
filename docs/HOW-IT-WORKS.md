# How it works

Lumen is a small native Android app with no third-party libraries. The interface is a local web page in a WebView.

```
 Interface (assets/ui)
        │  named requests only, never shell text
 Bridge ── Recorder ── HeadsetLink ── AdbClient ──► headset debugging service (127.0.0.1)
    │
    └── ClipLibrary ── Exporter ── MediaCodec + OpenGL ──► MP4 / GIF / M4A
```

## Connection

Ordinary apps cannot change recording settings, but the headset's shell can. Lumen includes a minimal ADB client and connects to the headset from the headset: on port 5555 if a computer opened it, otherwise through Android's wireless debugging (found with mDNS, over TLS). The page can only send property names under `debug.oculus.*` and simple values, which are validated in `Bridge.java`.

## Pairing

Wireless debugging only accepts keys it knows. "Pair device with pairing code" is how Lumen's key gets added without a computer (`Pairing.java`):

1. Lumen opens a TLS 1.3 connection to the pairing port.
2. Both sides run SPAKE2, using the six digits plus keying material exported from that TLS session as the password (`Spake2.java`).
3. With the resulting key they swap encrypted identities, and the headset remembers Lumen's public key.

Android gives apps no way to export TLS keying material, so `Tls13.java` is a small TLS client used only for pairing. Once connected, Lumen grants itself the two permissions it needs.

## Recording

Lumen asks the headset's camera app to start and stop with `START_INTERNAL_CAPTURE_TO_DISK` and `STOP_INTERNAL_CAPTURE_TO_DISK`. Neither sends a reply, so Lumen checks the result on disk:

- **Started:** a new file appears in `Oculus/VideoShots`.
- **Still recording:** the camera app writes a fragmented MP4, with the movie box near the front.
- **Finished:** everything has been wrapped into one large media box with its length filled in.

The `debug.oculus.enableVideoCapture` property did not start a recording on the system version this was developed against.

Countdown and auto-stop run as a small job in the headset's shell, so they work while a game is in front. A "ticket" property cancels older jobs.

## Camera app settings

These were read from the Quest camera app (`com.oculus.metacam`) and are unofficial.

| Lumen setting | Where it goes |
|---|---|
| Sideways tilt: Full | `debug.oculus.capture.always_up=1` |
| Sideways tilt: Light / Strong | `debug.oculus.capture.roll_angle_stabil_params=10,0` / `30,0` |
| Live stabilisation Low / Medium / High | `debug.oculus.capture.rotation_3_dof_stabil_params=50,3,3,6` / `15,2,4,10` / `6,1.5,6,17.5` |
| Timestamp | `debug.oculus.capture.timestampoverlay=1` |

The live stabilisation numbers are the ones the camera app uses for its own three levels. The `10` and `30` for sideways levelling are Lumen's choice: the app's always-up switch uses 180 in the same place. The meaning of the second number is not known, so Lumen keeps it at 0 as the app does.

There is no up and down (pitch) lock. With the headset tilted downward on a Quest 3, none of the values tried for the second roll number changed the height of the picture, and recordings carry no head angle that could be used afterwards.

`START_INTERNAL_CAPTURE_TO_DISK` always records game sound and microphone together. To leave the microphone out, Lumen instead calls `startCapturingToDisk(includeMic = false, ...)` on the camera service's binder, from the headset's shell (`MicFreeStart`, run with `app_process`). The camera app then opens no microphone input at all. Such recordings come out as H.265, and are stopped the same way as any other.

That call is part of the camera app's private interface, so a headset update can break it. Lumen only keeps the recording if the camera app logs that the microphone was left out, and never falls back to recording with it.

Volumes are camera app preferences that only root can write (`oculuspreferences` refuses the shell user). Android's own microphone mute (`AudioManager.setMicrophoneMute`) does not work for this: the voice is still in the recording.

## Export

`Exporter` decodes a clip into an OpenGL texture, then draws each frame into the encoder, scaling and cropping as asked. Audio is copied without re-encoding. GIFs use a per-frame median-cut palette with dithering (`Gif.java`).

## Stabilisation

A first pass tracks motion between small greyscale copies of the frames (`Motion.java`). The path is smoothed, and each frame is redrawn with the difference removed and a slight zoom to hide the edges.
