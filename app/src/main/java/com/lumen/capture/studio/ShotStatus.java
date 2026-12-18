package com.lumen.capture.studio;

import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the newest file in the headset's recording folder says about recording. The camera app has
 * no status query, but it writes the video's length into the file header only when it finishes.
 */
public final class ShotStatus {
    /** A file still unfinished after this long without a write was abandoned, not being recorded. */
    private static final long STALE_SECONDS = 120;
    private static final Pattern STAMP = Pattern.compile("-(\\d{8}-\\d{6})(?:-\\d+)?\\.mp4$");

    public final String name;
    public final long size;
    public final boolean recording;
    public final long startedMs;

    private ShotStatus(String name, long size, boolean recording, long startedMs) {
        this.name = name;
        this.size = size;
        this.recording = recording;
        this.startedMs = startedMs;
    }

    /** Reads lines of name=, size=, mtime=, now= and head= (the first bytes in hex). */
    public static ShotStatus parse(String output, TimeZone zone) {
        String name = "", head = "";
        long size = 0, mtime = 0, now = 0;
        for (String line : output.split("\n")) {
            line = line.trim();
            int equals = line.indexOf('=');
            if (equals < 0) continue;
            String key = line.substring(0, equals), value = line.substring(equals + 1);
            if (key.equals("name")) name = value;
            else if (key.equals("head")) head = value;
            else if (key.equals("size")) size = number(value);
            else if (key.equals("mtime")) mtime = number(value);
            else if (key.equals("now")) now = number(value);
        }
        boolean recording = !name.isEmpty() && now - mtime < STALE_SECONDS && unfinished(head);
        long started = 0;
        Matcher stamp = STAMP.matcher(name);
        if (stamp.find()) {
            SimpleDateFormat format = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US);
            format.setTimeZone(zone);
            Date date = format.parse(stamp.group(1), new ParsePosition(0));
            if (date != null) started = date.getTime();
        }
        return new ShotStatus(name, size, recording, started);
    }

    private static long number(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * True while the camera app is still writing the file. It records in fragments, with the movie
     * box near the front, and on finishing wraps all of that into one large media box.
     */
    public static boolean unfinished(String hex) {
        byte[] head = new byte[hex.length() / 2];
        for (int i = 0; i < head.length; i++) {
            int high = Character.digit(hex.charAt(i * 2), 16), low = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (high < 0 || low < 0) return false;
            head[i] = (byte) (high * 16 + low);
        }
        int at = 0;
        while (at + 8 <= head.length) {
            long length = 0;
            for (int i = 0; i < 4; i++) length = length * 256 + (head[at + i] & 0xff);
            String type = "" + (char) head[at + 4] + (char) head[at + 5] + (char) head[at + 6] + (char) head[at + 7];
            if (type.equals("moov")) return true;
            if (type.equals("mdat")) {
                if (length == 0) return true;
                if (length != 8) return false; // a real media box: finished
            }
            if (length < 8) return false;
            if (length > head.length) return true; // no finished media box up front
            at += (int) length;
        }
        // Ran out without reaching the media box: the header is still being written.
        return true;
    }
}
