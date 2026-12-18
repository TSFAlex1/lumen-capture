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

## Export

`Exporter` decodes a clip into an OpenGL texture, then draws each frame into the encoder, scaling and cropping as asked. Audio is copied without re-encoding. GIFs use a per-frame median-cut palette with dithering (`Gif.java`).

## Stabilisation

A first pass tracks motion between small greyscale copies of the frames (`Motion.java`). The path is smoothed, and each frame is redrawn with the difference removed and a slight zoom to hide the edges.
