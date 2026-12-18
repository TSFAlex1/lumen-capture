package com.lumen.capture.studio;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.view.Surface;

import java.io.BufferedOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Re-encodes a clip with a chosen format, size, frame rate, bitrate and trim, optionally removing
 * shake (a first pass measures it). Audio is copied as it is, never re-encoded.
 */
public final class Exporter {
    public interface Progress {
        void update(int percent);
    }

    private static final int ANALYSIS_LONG_SIDE = 192;
    /** GIFs grow very fast, so they are capped in length and frame rate. */
    public static final int GIF_MAX_SECONDS = 20, GIF_MAX_FPS = 15;

    /** What to make. Zero means "same as the source" for size, frame rate and bitrate. */
    public static final class Options {
        public String format = "h264"; // h264, hevc, gif or m4a
        public int width, height, fps, bitrate;
        public boolean audio = true;
        public long startUs, endUs;    // endUs of zero means to the end
        public String stab = "off";
    }

    private final Context context;
    private final Uri source;
    private final Options options;
    private final AtomicBoolean cancelled;
    private final Progress progress;
    private int lastPercent = -1;

    public Exporter(Context context, Uri source, Options options, AtomicBoolean cancelled, Progress progress) {
        this.context = context;
        this.source = source;
        this.options = options;
        this.cancelled = cancelled;
        this.progress = progress;
    }

    private interface FrameSink {
        void frame(Gl gl, long timeUs) throws IOException;
    }

    public void run(ParcelFileDescriptor output) throws Exception {
        MediaFormat video = null, audio = null;
        MediaExtractor probe = open();
        try {
            for (int i = 0; i < probe.getTrackCount(); i++) {
                MediaFormat f = probe.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime.startsWith("video/") && video == null) video = f;
                else if (mime.startsWith("audio/") && audio == null) audio = f;
            }
        } finally {
            probe.release();
        }
        final long startUs = Math.max(0, options.startUs);
        long stopUs = options.endUs > startUs ? options.endUs : Long.MAX_VALUE;

        if (options.format.equals("m4a")) {
            if (audio == null) throw new IOException("This clip has no sound");
            writeAudioOnly(output, audio, startUs, stopUs);
            return;
        }
        if (video == null) throw new IOException("This file has no video track");

        final int width = video.getInteger(MediaFormat.KEY_WIDTH);
        final int height = video.getInteger(MediaFormat.KEY_HEIGHT);
        long durationUs = video.containsKey(MediaFormat.KEY_DURATION) ? video.getLong(MediaFormat.KEY_DURATION) : 0;
        int bitrate = 20_000_000, rotation = 0, frames = 0;
        MediaMetadataRetriever meta = new MediaMetadataRetriever();
        try {
            meta.setDataSource(context, source);
            bitrate = parse(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE), bitrate);
            rotation = parse(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION), 0);
            frames = parse(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT), 0);
        } finally {
            meta.release();
        }
        final double sourceFps = frames > 1 && durationUs > 0 ? frames * 1e6 / durationUs : 30;
        final boolean gif = options.format.equals("gif");
        if (gif) stopUs = Math.min(stopUs, startUs + GIF_MAX_SECONDS * 1_000_000L);
        final long endUs = stopUs;
        final long total = Math.max(1, Math.min(endUs, durationUs > 0 ? durationUs : endUs) - startUs);

        int wantedFps = options.fps;
        if (gif) wantedFps = wantedFps > 0 ? Math.min(wantedFps, GIF_MAX_FPS) : GIF_MAX_FPS;
        final double fps = wantedFps > 0 && wantedFps < sourceFps - 0.5 ? wantedFps : sourceFps;

        // Pass 1, only for stabilisation: motion between frames, on a small copy of the picture.
        Motion.Step[] fix = null;
        float steadyZoom = 1;
        final boolean steady = !options.stab.equals("off");
        if (steady) {
            Motion.Profile profile = Motion.Profile.of(options.stab);
            final int smallW = width >= height ? ANALYSIS_LONG_SIDE : Math.max(96, ANALYSIS_LONG_SIDE * width / height);
            final int smallH = width >= height ? Math.max(96, ANALYSIS_LONG_SIDE * height / width) : ANALYSIS_LONG_SIDE;
            final List<Motion.Step> steps = new ArrayList<>();
            final byte[][] previous = new byte[1][];
            Gl analyse = new Gl(null, smallW, smallH);
            try {
                decode(analyse, startUs, endUs, (gl, timeUs) -> {
                    gl.draw(0, 0, 0, 1, smallW, smallH, smallW, smallH);
                    byte[] gray = gl.readGray(smallW, smallH);
                    steps.add(previous[0] == null
                            ? new Motion.Step(0, 0, 0)
                            : Motion.estimate(previous[0], gray, smallW, smallH));
                    previous[0] = gray;
                    report((int) Math.min(49, (timeUs - startUs) * 50 / total));
                });
            } finally {
                analyse.release();
            }
            if (steps.size() < 2) throw new IOException("The clip is too short to stabilise");
            double sx = width / (double) smallW, sy = height / (double) smallH;
            Motion.Step[] scaled = new Motion.Step[steps.size()];
            for (int i = 0; i < scaled.length; i++) {
                Motion.Step s = steps.get(i);
                scaled[i] = new Motion.Step(s.dx * sx, s.dy * sy, s.angle);
            }
            fix = Motion.corrections(scaled, sourceFps, width, height, profile);
            steadyZoom = (float) profile.zoom();
        }

        // Pass 2: redraw each kept frame, filling the output picture and cropping what overflows.
        boolean turned = rotation % 180 != 0;
        final int wantedW = turned ? options.height : options.width, wantedH = turned ? options.width : options.height;
        final int outW = wantedW > 0 && wantedH > 0 ? wantedW : width;
        final int outH = wantedW > 0 && wantedH > 0 ? wantedH : height;
        final float zoom = (float) (steadyZoom * Math.max(outW / (double) width, outH / (double) height));
        final Motion.Step[] corrections = fix;
        final int[] seen = {0};
        final long[] slot = {-1};
        final boolean drop = fps < sourceFps;
        final int base = steady ? 50 : 0, span = steady ? 49 : 99;

        MediaCodec encoder = null;
        MediaMuxer muxer = null;
        Gl render = null;
        try {
            Writer writer = null;
            Gif animation = null;
            OutputStream stream = null;
            if (gif) {
                stream = new BufferedOutputStream(new FileOutputStream(output.getFileDescriptor()), 1 << 16);
                animation = new Gif(stream, outW, outH);
                render = new Gl(null, outW, outH);
            } else {
                String mime = options.format.equals("hevc")
                        ? MediaFormat.MIMETYPE_VIDEO_HEVC : MediaFormat.MIMETYPE_VIDEO_AVC;
                MediaFormat target = MediaFormat.createVideoFormat(mime, outW, outH);
                target.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                target.setInteger(MediaFormat.KEY_BIT_RATE, options.bitrate > 0 ? options.bitrate : bitrate);
                target.setInteger(MediaFormat.KEY_FRAME_RATE, (int) Math.max(1, Math.round(fps)));
                target.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
                encoder = MediaCodec.createEncoderByType(mime);
                Surface input;
                try {
                    encoder.configure(target, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                    input = encoder.createInputSurface();
                    encoder.start();
                } catch (RuntimeException e) {
                    throw new IOException("This headset can't encode " + outW + "×" + outH + " in that format");
                }
                muxer = new MediaMuxer(output.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                muxer.setOrientationHint(rotation);
                writer = new Writer(encoder, muxer, options.audio ? audio : null);
                render = new Gl(input, outW, outH);
            }
            final Writer frameWriter = writer;
            final Gif gifWriter = animation;
            final int[] written = {0};
            decode(render, startUs, endUs, (gl, timeUs) -> {
                int index = seen[0]++;
                if (drop) {
                    // Keep the first frame that falls in each output time slot.
                    long now = (long) ((timeUs - startUs) * fps / 1e6 + 0.25);
                    if (now <= slot[0]) return;
                    slot[0] = now;
                }
                Motion.Step c = corrections == null ? null : corrections[Math.min(index, corrections.length - 1)];
                gl.draw(c == null ? 0 : (float) c.dx, c == null ? 0 : (float) c.dy, c == null ? 0 : (float) c.angle,
                        zoom, width, height, outW, outH);
                if (gifWriter != null) {
                    int n = written[0];
                    gifWriter.add(gl.readRgb(outW, outH),
                            (int) (Math.round((n + 1) * 100 / fps) - Math.round(n * 100 / fps)));
                } else {
                    frameWriter.drain(false);
                    gl.submit((timeUs - startUs) * 1000);
                }
                written[0]++;
                report(base + (int) Math.min(span, (timeUs - startUs) * span / total));
            });
            if (written[0] == 0) throw new IOException("The trim leaves no video");
            if (animation != null) {
                animation.finish();
            } else {
                encoder.signalEndOfInputStream();
                writer.drain(true);
                if (!writer.started) throw new IOException("The encoder produced no video");
                if (writer.hasAudio()) copyAudio(muxer, writer.audioTrack, startUs, endUs);
                muxer.stop();
            }
            report(100);
        } finally {
            if (render != null) render.release();
            if (muxer != null) muxer.release();
            if (encoder != null) encoder.release();
        }
    }

    private void writeAudioOnly(ParcelFileDescriptor output, MediaFormat audio, long startUs, long endUs)
            throws IOException {
        MediaMuxer muxer = new MediaMuxer(output.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        try {
            int track = muxer.addTrack(audio);
            muxer.start();
            copyAudio(muxer, track, startUs, endUs);
            muxer.stop();
            report(100);
        } finally {
            muxer.release();
        }
    }

    private static int parse(String value, int fallback) {
        try {
            return value == null ? fallback : Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void report(int percent) {
        if (percent != lastPercent) {
            lastPercent = percent;
            progress.update(percent);
        }
    }

    private MediaExtractor open() throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        extractor.setDataSource(context, source, null);
        return extractor;
    }

    private void checkCancelled() throws IOException {
        if (cancelled.get()) throw new IOException("Cancelled");
    }

    private void decode(Gl gl, long startUs, long endUs, FrameSink sink) throws Exception {
        MediaExtractor extractor = open();
        MediaCodec decoder = null;
        try {
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount() && format == null; i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                if (f.getString(MediaFormat.KEY_MIME).startsWith("video/")) {
                    extractor.selectTrack(i);
                    format = f;
                }
            }
            if (format == null) throw new IOException("This file has no video track");
            // Keep frames unrotated; the muxer carries the orientation hint.
            format.setInteger(MediaFormat.KEY_ROTATION, 0);
            decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            decoder.configure(format, gl.decoderSurface, null, 0);
            decoder.start();
            if (startUs > 0) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            long lastProgress = System.currentTimeMillis();
            while (true) {
                checkCancelled();
                if (!inputDone) {
                    int in = decoder.dequeueInputBuffer(5000);
                    if (in >= 0) {
                        int size = extractor.readSampleData(decoder.getInputBuffer(in), 0);
                        if (size < 0) {
                            decoder.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            decoder.queueInputBuffer(in, 0, size, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                int out = decoder.dequeueOutputBuffer(info, 5000);
                if (out >= 0) {
                    lastProgress = System.currentTimeMillis();
                    if (info.size > 0 && info.presentationTimeUs >= endUs) return;
                    boolean picture = info.size > 0 && info.presentationTimeUs >= startUs;
                    decoder.releaseOutputBuffer(out, picture);
                    if (picture) {
                        gl.awaitFrame();
                        sink.frame(gl, info.presentationTimeUs);
                    }
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return;
                } else if (System.currentTimeMillis() - lastProgress > 15000) {
                    throw new IOException("The video decoder stalled");
                }
            }
        } finally {
            if (decoder != null) decoder.release();
            extractor.release();
        }
    }

    private void copyAudio(MediaMuxer muxer, int track, long startUs, long endUs) throws IOException {
        MediaExtractor extractor = open();
        try {
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                if (extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).startsWith("audio/")) {
                    extractor.selectTrack(i);
                    break;
                }
            }
            if (startUs > 0) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            ByteBuffer buffer = ByteBuffer.allocate(1 << 20);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (true) {
                checkCancelled();
                int size = extractor.readSampleData(buffer, 0);
                long time = extractor.getSampleTime();
                if (size < 0 || time >= endUs) return;
                if (time < startUs) {
                    extractor.advance();
                    continue;
                }
                int flags = (extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                        ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                info.set(0, size, time - startUs, flags);
                muxer.writeSampleData(track, buffer, info);
                extractor.advance();
            }
        } finally {
            extractor.release();
        }
    }

    /** Moves encoder output into the MP4. */
    private static final class Writer {
        private final MediaCodec encoder;
        private final MediaMuxer muxer;
        private final MediaFormat audio;
        private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        private int videoTrack;
        int audioTrack;
        boolean started;

        Writer(MediaCodec encoder, MediaMuxer muxer, MediaFormat audio) {
            this.encoder = encoder;
            this.muxer = muxer;
            this.audio = audio;
        }

        boolean hasAudio() {
            return audio != null;
        }

        void drain(boolean toEnd) throws IOException {
            long deadline = System.currentTimeMillis() + 15000;
            while (true) {
                int index = encoder.dequeueOutputBuffer(info, toEnd ? 10000 : 0);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    videoTrack = muxer.addTrack(encoder.getOutputFormat());
                    if (audio != null) audioTrack = muxer.addTrack(audio);
                    muxer.start();
                    started = true;
                } else if (index >= 0) {
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0;
                    if (info.size > 0 && started) {
                        muxer.writeSampleData(videoTrack, encoder.getOutputBuffer(index), info);
                    }
                    encoder.releaseOutputBuffer(index, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return;
                } else if (!toEnd) {
                    return;
                } else if (System.currentTimeMillis() > deadline) {
                    throw new IOException("The video encoder stalled");
                }
            }
        }
    }

    /** An EGL context that draws decoded frames, either off screen or into the encoder. */
    private static final class Gl implements SurfaceTexture.OnFrameAvailableListener {
        private static final String VERTEX =
                "attribute vec2 aPos; attribute vec2 aTex; uniform mat4 uTex; uniform vec2 uSize;"
                + "uniform vec2 uOut; uniform vec2 uShift; uniform float uAngle; uniform float uZoom; varying vec2 vTex;"
                + "void main() {"
                // Positions are in picture pixels, y down, so rotation keeps its aspect.
                + "  vec2 p = aPos * uSize * 0.5; float c = cos(uAngle), s = sin(uAngle);"
                + "  p = (vec2(c * p.x - s * p.y, s * p.x + c * p.y) + uShift) * uZoom;"
                + "  gl_Position = vec4(p.x / (uOut.x * 0.5), -p.y / (uOut.y * 0.5), 0.0, 1.0);"
                + "  vTex = (uTex * vec4(aTex, 0.0, 1.0)).xy;"
                + "}";
        private static final String FRAGMENT =
                "#extension GL_OES_EGL_image_external : require\n"
                + "precision mediump float; varying vec2 vTex; uniform samplerExternalOES uFrame;"
                + "void main() { gl_FragColor = texture2D(uFrame, vTex); }";

        private final EGLDisplay display;
        private final EGLContext context;
        private final EGLSurface surface;
        private final SurfaceTexture texture;
        private final HandlerThread callbacks;
        private final Semaphore frames = new Semaphore(0);
        private final float[] texMatrix = new float[16];
        private final int program;
        private final FloatBuffer quad;
        final Surface decoderSurface;
        private final Surface target;

        Gl(Surface target, int width, int height) {
            this.target = target;
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] version = new int[2];
            check(EGL14.eglInitialize(display, version, 0, version, 1), "eglInitialize");
            int[] attributes = {
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, target == null ? EGL14.EGL_PBUFFER_BIT : EGL14.EGL_WINDOW_BIT,
                // EGL_RECORDABLE_ANDROID
                target == null ? EGL14.EGL_NONE : 0x3142, 1,
                EGL14.EGL_NONE
            };
            EGLConfig[] configs = new EGLConfig[1];
            int[] count = new int[1];
            check(EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) && count[0] > 0, "eglChooseConfig");
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                    new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            surface = target == null
                    ? EGL14.eglCreatePbufferSurface(display, configs[0],
                            new int[] {EGL14.EGL_WIDTH, width, EGL14.EGL_HEIGHT, height, EGL14.EGL_NONE}, 0)
                    : EGL14.eglCreateWindowSurface(display, configs[0], target, new int[] {EGL14.EGL_NONE}, 0);
            check(surface != null && surface != EGL14.EGL_NO_SURFACE, "eglCreateSurface");
            check(EGL14.eglMakeCurrent(display, surface, surface, context), "eglMakeCurrent");

            program = GLES20.glCreateProgram();
            GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER, VERTEX));
            GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT));
            GLES20.glLinkProgram(program);
            int[] linked = new int[1];
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0);
            check(linked[0] != 0, "glLinkProgram");

            // x, y in clip space (y down) and the matching texture coordinate (y up).
            float[] vertices = {-1, -1, 0, 1, 1, -1, 1, 1, -1, 1, 0, 0, 1, 1, 1, 0};
            quad = ByteBuffer.allocateDirect(vertices.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            quad.put(vertices);

            int[] names = new int[1];
            GLES20.glGenTextures(1, names, 0);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, names[0]);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

            callbacks = new HandlerThread("lumen-frames");
            callbacks.start();
            texture = new SurfaceTexture(names[0]);
            texture.setOnFrameAvailableListener(this, new Handler(callbacks.getLooper()));
            decoderSurface = new Surface(texture);
        }

        private static int shader(int type, String source) {
            int shader = GLES20.glCreateShader(type);
            GLES20.glShaderSource(shader, source);
            GLES20.glCompileShader(shader);
            int[] ok = new int[1];
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, ok, 0);
            check(ok[0] != 0, "shader: " + GLES20.glGetShaderInfoLog(shader));
            return shader;
        }

        private static void check(boolean ok, String what) {
            if (!ok) throw new IllegalStateException("Graphics error at " + what);
        }

        @Override
        public void onFrameAvailable(SurfaceTexture st) {
            frames.release();
        }

        void awaitFrame() throws IOException {
            try {
                if (!frames.tryAcquire(5, TimeUnit.SECONDS)) throw new IOException("A video frame never arrived");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted");
            }
            texture.updateTexImage();
            texture.getTransformMatrix(texMatrix);
        }

        void draw(float dx, float dy, float angle, float zoom, int width, int height, int outW, int outH) {
            GLES20.glViewport(0, 0, outW, outH);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            GLES20.glUseProgram(program);
            int position = GLES20.glGetAttribLocation(program, "aPos");
            int coordinate = GLES20.glGetAttribLocation(program, "aTex");
            quad.position(0);
            GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 16, quad);
            GLES20.glEnableVertexAttribArray(position);
            quad.position(2);
            GLES20.glVertexAttribPointer(coordinate, 2, GLES20.GL_FLOAT, false, 16, quad);
            GLES20.glEnableVertexAttribArray(coordinate);
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uTex"), 1, false, texMatrix, 0);
            GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "uSize"), width, height);
            GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "uOut"), outW, outH);
            GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "uShift"), dx, dy);
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uAngle"), angle);
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uZoom"), zoom);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        }

        /** Reads the frame back as brightness, top row first. */
        byte[] readGray(int width, int height) {
            ByteBuffer rgba = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder());
            GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, rgba);
            byte[] gray = new byte[width * height];
            for (int y = 0; y < height; y++) {
                int row = (height - 1 - y) * width * 4; // GL rows start at the bottom
                for (int x = 0; x < width; x++) {
                    int p = row + x * 4;
                    gray[y * width + x] = (byte) (((rgba.get(p) & 0xff) * 77 + (rgba.get(p + 1) & 0xff) * 150
                            + (rgba.get(p + 2) & 0xff) * 29) >> 8);
                }
            }
            return gray;
        }

        /** Reads the frame back as 0xRRGGBB pixels, top row first. */
        int[] readRgb(int width, int height) {
            ByteBuffer rgba = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder());
            GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, rgba);
            int[] pixels = new int[width * height];
            for (int y = 0; y < height; y++) {
                int row = (height - 1 - y) * width * 4;
                for (int x = 0; x < width; x++) {
                    int p = row + x * 4;
                    pixels[y * width + x] = (rgba.get(p) & 0xff) << 16 | (rgba.get(p + 1) & 0xff) << 8 | (rgba.get(p + 2) & 0xff);
                }
            }
            return pixels;
        }

        void submit(long timeNs) {
            EGLExt.eglPresentationTimeANDROID(display, surface, timeNs);
            check(EGL14.eglSwapBuffers(display, surface), "eglSwapBuffers");
        }

        void release() {
            decoderSurface.release();
            texture.release();
            callbacks.quitSafely();
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(display, surface);
            EGL14.eglDestroyContext(display, context);
            EGL14.eglReleaseThread();
            if (target != null) target.release();
        }
    }
}
