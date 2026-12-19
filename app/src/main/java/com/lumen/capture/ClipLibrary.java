package com.lumen.capture;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Size;

import com.lumen.capture.studio.Exporter;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/** The headset's recordings plus the copies this app exports. */
final class ClipLibrary {
    private static final String OUTPUT_DIR = "Movies/Lumen/";
    private static final int LIMIT = 40;

    private final Context context;

    ClipLibrary(Context context) {
        this.context = context;
    }

    static Uri uri(long id) {
        return ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id);
    }

    JSONArray list() throws JSONException {
        JSONArray clips = new JSONArray();
        String[] columns = {
            MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT, MediaStore.Video.Media.DATE_MODIFIED
        };
        String where = MediaStore.Video.Media.RELATIVE_PATH + " LIKE ? OR "
                + MediaStore.Video.Media.RELATIVE_PATH + " LIKE ?";
        String[] args = {"%VideoShots%", OUTPUT_DIR + "%"};
        try (Cursor c = context.getContentResolver().query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                columns, where, args, MediaStore.Video.Media.DATE_ADDED + " DESC")) {
            while (c != null && c.moveToNext() && clips.length() < LIMIT) {
                long id = c.getLong(0), added = c.getLong(2) * 1000, size = c.getLong(4);
                Details d = new Details(c.getLong(3), c.getInt(5), c.getInt(6));
                d.read(uri(id));
                JSONObject clip = new JSONObject();
                clip.put("id", String.valueOf(id));
                clip.put("name", c.getString(1));
                // Whichever is earlier: when the file appeared, or its last write minus its length.
                long written = c.getLong(7) * 1000 - d.durationMs;
                clip.put("startedMs", d.durationMs > 0 && written > 0 ? Math.min(added, written) : added);
                clip.put("durationMs", d.durationMs);
                clip.put("size", size);
                clip.put("width", d.width);
                clip.put("height", d.height);
                clip.put("bitrate", d.durationMs > 0 ? size * 8000 / d.durationMs : 0);
                clip.put("fps", d.fps);
                clips.put(clip);
            }
        }
        return clips;
    }

    /** The media index can lag behind a new file, so missing values are read from the file itself. */
    private final class Details {
        long durationMs;
        int width, height, fps;

        Details(long durationMs, int width, int height) {
            this.durationMs = durationMs;
            this.width = width;
            this.height = height;
        }

        void read(Uri clip) {
            MediaMetadataRetriever meta = new MediaMetadataRetriever();
            try {
                meta.setDataSource(context, clip);
                if (durationMs <= 0) durationMs = number(meta, MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (width <= 0) width = (int) number(meta, MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
                if (height <= 0) height = (int) number(meta, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                long frames = number(meta, MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT);
                if (durationMs > 0) fps = (int) Math.round(frames * 1000.0 / durationMs);
            } catch (Exception e) {
                // unreadable or still being written: show what the index had
            } finally {
                try {
                    meta.release();
                } catch (IOException ignored) {
                    // release() declares this from API 29
                }
            }
        }

        private long number(MediaMetadataRetriever meta, int key) {
            String value = meta.extractMetadata(key);
            return value == null ? 0 : Long.parseLong(value);
        }
    }

    String thumbnail(String id) throws IOException {
        return jpeg(context.getContentResolver().loadThumbnail(uri(Long.parseLong(id)), new Size(480, 270), null));
    }

    private static String jpeg(Bitmap bitmap) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out);
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }

    void play(String id) {
        context.startActivity(new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri(Long.parseLong(id)), "video/mp4")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private static Uri photoUri(String id) {
        return ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, Long.parseLong(id));
    }

    /** Headset screenshots and saved frames, newest first. */
    JSONArray photos() throws JSONException {
        JSONArray photos = new JSONArray();
        String[] columns = {
            MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.WIDTH, MediaStore.Images.Media.HEIGHT
        };
        String path = MediaStore.Images.Media.RELATIVE_PATH + " LIKE ?";
        String where = "(" + path + " OR " + path + ") AND " + MediaStore.Images.Media.MIME_TYPE + " != 'image/gif'";
        String[] args = {"%Screenshots%", "Pictures/Lumen/%"};
        try (Cursor c = context.getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                columns, where, args, MediaStore.Images.Media.DATE_ADDED + " DESC")) {
            while (c != null && c.moveToNext() && photos.length() < LIMIT) {
                photos.put(new JSONObject()
                        .put("id", String.valueOf(c.getLong(0)))
                        .put("name", c.getString(1))
                        .put("width", c.getInt(2))
                        .put("height", c.getInt(3)));
            }
        }
        return photos;
    }

    String photoThumbnail(String id) throws IOException {
        return jpeg(context.getContentResolver().loadThumbnail(photoUri(id), new Size(480, 270), null));
    }

    void viewPhoto(String id) {
        context.startActivity(new Intent(Intent.ACTION_VIEW)
                .setDataAndType(photoUri(id), "image/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    /** Writes a new file; the original is never touched. Returns where it went. */
    JSONObject export(String id, String sourceName, String suffix, Exporter.Options options,
                      AtomicBoolean cancelled, Exporter.Progress progress) throws Exception {
        String base = sourceName.replaceAll("\\.[A-Za-z0-9]+$", "");
        Uri collection;
        String folder, mime, extension;
        if (options.format.equals("m4a")) {
            collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
            folder = "Music/Lumen/";
            mime = "audio/mp4";
            extension = ".m4a";
        } else if (options.format.equals("gif")) {
            collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            folder = "Pictures/Lumen/";
            mime = "image/gif";
            extension = ".gif";
        } else {
            collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
            folder = OUTPUT_DIR;
            mime = "video/mp4";
            extension = ".mp4";
        }
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, base + suffix + extension);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, folder);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri target = resolver.insert(collection, values);
        if (target == null) throw new IOException("Could not create the output file");
        boolean done = false;
        try {
            try (ParcelFileDescriptor file = resolver.openFileDescriptor(target, "rw")) {
                new Exporter(context, uri(Long.parseLong(id)), options, cancelled, progress).run(file);
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(target, values, null, null);
            done = true;
            // The media store renames a duplicate, so report the name it actually used.
            String name = base + suffix + extension;
            try (Cursor c = resolver.query(target, new String[] {MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) name = c.getString(0);
            }
            return new JSONObject().put("name", name).put("folder", folder);
        } finally {
            if (!done) resolver.delete(target, null, null);
        }
    }
}
