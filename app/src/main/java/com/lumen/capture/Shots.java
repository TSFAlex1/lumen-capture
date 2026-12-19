package com.lumen.capture;

import android.os.SystemClock;

import org.json.JSONException;
import org.json.JSONObject;

/** Screenshots through the headset camera app, now or after a countdown. */
final class Shots {
    static final String DIR = "/sdcard/Oculus/Screenshots";
    static final String TAKE = "am startservice -n com.oculus.metacam/.capture.CaptureService -a TAKE_SCREENSHOT";
    private static final String TICKET = "debug.lumen.shot";

    private Shots() {}

    private static int count(HeadsetLink link) throws Exception {
        String reply = link.shell("ls " + DIR + " 2>/dev/null | wc -l").trim();
        return reply.matches("\\d+") ? Integer.parseInt(reply) : 0;
    }

    /** How many screenshots the headset holds, so the interface can confirm that new ones appeared. */
    static JSONObject status(HeadsetLink link) throws Exception {
        return new JSONObject().put("count", count(link));
    }

    /**
     * Runs {@code job} in the headset shell, where it keeps going while a game is in front. The job
     * starts by defining {@code mine}, which fails once a later request or a cancel takes over.
     */
    static JSONObject schedule(HeadsetLink link, String job) throws Exception {
        int before = count(link);
        String ticket = Recorder.newTicket();
        String mine = "mine() { [ \"$(getprop " + TICKET + ")\" = " + ticket + " ]; }; ";
        link.shell("setprop " + TICKET + " " + ticket + "; " + Recorder.detached(mine + job));
        return scheduled(before);
    }

    private static JSONObject scheduled(int before) throws JSONException {
        return new JSONObject().put("scheduled", true).put("before", before);
    }

    static JSONObject take(HeadsetLink link, int delay) throws Exception {
        delay = Math.max(0, Math.min(60, delay));
        if (delay > 0) return schedule(link, "sleep " + delay + "; mine && " + TAKE);

        int before = count(link);
        String reply = link.shell("setprop " + TICKET + " " + Recorder.newTicket() + "; " + TAKE + " 2>&1");
        if (reply.contains("Error")) throw new IllegalStateException("This headset did not accept the screenshot request");
        // A new file is the proof that it worked.
        long end = SystemClock.elapsedRealtime() + 6000;
        while (SystemClock.elapsedRealtime() < end) {
            Thread.sleep(500);
            if (count(link) > before) return new JSONObject().put("saved", true);
        }
        throw new IllegalStateException("The headset did not save a screenshot");
    }

    static JSONObject cancel(HeadsetLink link) throws Exception {
        link.shell("setprop " + TICKET + " " + Recorder.newTicket());
        return new JSONObject();
    }
}
