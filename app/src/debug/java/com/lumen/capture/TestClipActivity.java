package com.lumen.capture;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.os.Bundle;
import android.util.Log;
import android.view.Surface;

import com.lumen.capture.studio.Motion;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.Random;

/** am start -n com.lumen.capture/.TestClipActivity [--es measure /path/to/clip.mp4] */
public final class TestClipActivity extends Activity {
    private static final int W = 1280, H = 720, FRAMES = 90, FPS = 30;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        final String measure = getIntent().getStringExtra("measure");
        new Thread(() -> {
            try {
                if (getIntent().hasExtra("wireless")) wireless();
                else if (measure != null) measure(measure);
                else make(new File(getExternalFilesDir(null), "shaky.mp4"));
            } catch (Exception e) {
                Log.e("LumenTest", "failed", e);
            }
            runOnUiThread(this::finish);
        }).start();
    }

    /** Exercises mDNS discovery and the TLS transport without trying port 5555 first. */
    private void wireless() throws Exception {
        HeadsetLink link = new HeadsetLink(getApplicationContext());
        com.lumen.capture.adb.AdbKey key = com.lumen.capture.adb.AdbKey.loadOrCreate(new File(getFilesDir(), "adbkey.pk8"));
        link.connectWireless(key, null, 8000, 8000);
        Log.i("LumenTest", "wireless transport=" + link.transport() + " reply=" + link.shell("id -un").trim());
        link.drop();
    }

    private void measure(String path) throws Exception {
        MediaMetadataRetriever meta = new MediaMetadataRetriever();
        meta.setDataSource(path);
        int count = Integer.parseInt(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT));
        String audio = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO);
        byte[] previous = null;
        double[][] motion = new double[count][];
        int darkEdge = 0;
        for (int i = 0; i < count; i++) {
            Bitmap small = Bitmap.createScaledBitmap(meta.getFrameAtIndex(i), 192, 108, true);
            byte[] gray = new byte[192 * 108];
            for (int y = 0; y < 108; y++) {
                for (int x = 0; x < 192; x++) {
                    int c = small.getPixel(x, y);
                    gray[y * 192 + x] = (byte) ((Color.red(c) * 77 + Color.green(c) * 150 + Color.blue(c) * 29) >> 8);
                    if ((x == 0 || y == 0 || x == 191 || y == 107) && (gray[y * 192 + x] & 0xff) < 8) darkEdge++;
                }
            }
            if (previous != null) {
                Motion.Step s = Motion.estimate(previous, gray, 192, 108);
                motion[i] = new double[] {s.dx, s.dy};
            }
            previous = gray;
        }
        meta.release();
        // Jitter: how much the frame-to-frame motion changes from one frame to the next.
        double sum = 0;
        for (int i = 2; i < count; i++) {
            sum += Math.pow(motion[i][0] - motion[i - 1][0], 2) + Math.pow(motion[i][1] - motion[i - 1][1], 2);
        }
        Log.i("LumenTest", "frames=" + count + " audio=" + audio + " darkEdgePixels=" + darkEdge
                + " jitter=" + Math.sqrt(sum / Math.max(1, count - 2)) + " " + path);
    }

    private void make(File file) throws Exception {
        MediaFormat video = MediaFormat.createVideoFormat("video/avc", W, H);
        video.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        video.setInteger(MediaFormat.KEY_BIT_RATE, 8_000_000);
        video.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
        video.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        MediaFormat audio = MediaFormat.createAudioFormat("audio/mp4a-latm", 44100, 1);
        audio.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        audio.setInteger(MediaFormat.KEY_BIT_RATE, 96000);
        audio.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 4096);

        MediaCodec ve = MediaCodec.createEncoderByType("video/avc");
        ve.configure(video, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        Surface surface = ve.createInputSurface();
        ve.start();
        MediaCodec ae = MediaCodec.createEncoderByType("audio/mp4a-latm");
        ae.configure(audio, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        ae.start();

        MediaMuxer muxer = new MediaMuxer(file.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        Track v = new Track(ve), a = new Track(ae);
        Random random = new Random(3);
        Paint paint = new Paint();
        Bitmap scene = Bitmap.createBitmap(W + 200, H + 200, Bitmap.Config.ARGB_8888);
        Canvas painter = new Canvas(scene);
        painter.drawColor(Color.rgb(70, 70, 90));
        for (int i = 0; i < 500; i++) {
            paint.setColor(Color.rgb(40 + random.nextInt(215), 40 + random.nextInt(215), 40 + random.nextInt(215)));
            float x = random.nextInt(W + 200), y = random.nextInt(H + 200);
            painter.drawRect(x, y, x + 15 + random.nextInt(90), y + 15 + random.nextInt(90), paint);
        }
        int audioSamples = 0, totalSamples = 44100 * FRAMES / FPS;
        for (int i = 0; i < FRAMES; i++) {
            Canvas canvas = surface.lockHardwareCanvas();
            canvas.drawBitmap(scene, -100 + random.nextInt(49) - 24, -100 + random.nextInt(33) - 16, null);
            surface.unlockCanvasAndPost(canvas);
            Thread.sleep(1000 / FPS); // surface frames are timestamped as they arrive
            while (audioSamples < totalSamples && audioSamples <= (long) (i + 1) * 44100 / FPS) {
                int index = ae.dequeueInputBuffer(10000);
                if (index < 0) break;
                ByteBuffer in = ae.getInputBuffer(index);
                in.clear();
                for (int s = 0; s < 1024; s++) in.putShort((short) (Math.sin((audioSamples + s) * 0.06) * 4000));
                ae.queueInputBuffer(index, 0, 2048, audioSamples * 1_000_000L / 44100, 0);
                audioSamples += 1024;
            }
            drain(muxer, v, a, false);
        }
        ve.signalEndOfInputStream();
        int index = ae.dequeueInputBuffer(100000);
        if (index >= 0) ae.queueInputBuffer(index, 0, 0, audioSamples * 1_000_000L / 44100, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
        drain(muxer, v, a, true);
        muxer.stop();
        muxer.release();
        ve.release();
        ae.release();
        Log.i("LumenTest", "made " + file);
    }

    private static final class Track {
        final MediaCodec codec;
        int index = -1;
        boolean done;

        Track(MediaCodec codec) {
            this.codec = codec;
        }
    }

    private boolean started;
    private int written;

    private void drain(MediaMuxer muxer, Track v, Track a, boolean toEnd) {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long deadline = System.currentTimeMillis() + 10000;
        do {
            for (Track t : new Track[] {v, a}) {
                // Hold output until both formats are known and the muxer is running.
                if (t.done || (t.index >= 0 && !started)) continue;
                int out = t.codec.dequeueOutputBuffer(info, 5000);
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    t.index = muxer.addTrack(t.codec.getOutputFormat());
                    if (v.index >= 0 && a.index >= 0) {
                        muxer.start();
                        started = true;
                    }
                } else if (out >= 0) {
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && started) {
                        // Surface frames carry uptime timestamps; restart them at zero like a real recording.
                        if (t == v) info.presentationTimeUs = written++ * 1_000_000L / FPS;
                        muxer.writeSampleData(t.index, t.codec.getOutputBuffer(out), info);
                    }
                    t.codec.releaseOutputBuffer(out, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) t.done = true;
                }
            }
        } while (toEnd && !(v.done && a.done) && System.currentTimeMillis() < deadline);
    }
}
