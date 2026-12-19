package com.lumen.capture;

import android.content.Context;
import android.net.Uri;

import org.json.JSONObject;

/** The free edition. The Pro tools are not part of this build. */
final class Edition {
    static final boolean PRO = false;

    private Edition() {}

    static JSONObject series(HeadsetLink link, int delay, int count, int interval) {
        throw new IllegalStateException("Burst and timed shots are part of Lumen Pro");
    }

    static JSONObject grabFrame(Context context, Uri clip, long timeMs, String name) {
        throw new IllegalStateException("Saving a frame is part of Lumen Pro");
    }
}
