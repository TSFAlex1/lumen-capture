package com.lumen.capture;

import android.os.Process;
import android.os.SystemClock;

import com.lumen.capture.studio.ShotStatus;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.TimeZone;
import java.util.function.Predicate;

/**
 * Starts and stops the headset camera app's own recording, and checks the result: a request only
 * counts once a video file has appeared, and a stop once that file is complete.
 */
final class Recorder {
    private static final String DIR = "/sdcard/Oculus/VideoShots";
    private static final String SERVICE = "am startservice -n com.oculus.metacam/.capture.CaptureService -a ";
    private static final String START = SERVICE + "START_INTERNAL_CAPTURE_TO_DISK";
    private static final String STOP = SERVICE + "STOP_INTERNAL_CAPTURE_TO_DISK";
    private static final String TICKET = "debug.lumen.ticket";
    private static final String STATUS = "cd " + DIR + " 2>/dev/null"
            + " && f=$(ls -t | grep \"\\.mp4$\" | head -n 1) && [ -n \"$f\" ]"
            + " && { echo \"name=$f\"; stat -c \"size=%s\" \"$f\"; stat -c \"mtime=%Y\" \"$f\"; echo \"now=$(date +%s)\";"
            + " echo \"head=$(od -An -v -tx1 -N 96 \"$f\" | tr -d \" \\n\")\"; }; true";

    private final HeadsetLink link;

    Recorder(HeadsetLink link) {
        this.link = link;
    }

    private ShotStatus read() throws Exception {
        return ShotStatus.parse(link.shell(STATUS), TimeZone.getDefault());
    }

    private ShotStatus await(Predicate<ShotStatus> wanted, long timeoutMs) throws Exception {
        long end = SystemClock.elapsedRealtime() + timeoutMs;
        while (SystemClock.elapsedRealtime() < end) {
            Thread.sleep(500);
            ShotStatus status = read();
            if (wanted.test(status)) return status;
        }
        return null;
    }

    private static JSONObject json(ShotStatus status) throws JSONException {
        JSONObject out = new JSONObject().put("recording", status.recording);
        if (status.name.isEmpty()) return out;
        return out.put("name", status.name).put("size", status.size).put("startedMs", status.startedMs);
    }

    JSONObject status() throws Exception {
        return json(read());
    }

    private static String newTicket() {
        return Long.toString(System.currentTimeMillis()) + Process.myPid();
    }

    /** True in the headset shell until a later start or stop takes over. */
    private static String stillMine(String ticket) {
        return "[ \"$(getprop " + TICKET + ")\" = " + ticket + " ]";
    }

    /** Stops after a while, but only if the file being written is still the one this timer started with. */
    private static String stopAfter(String ticket, int seconds) {
        String newest = "$(ls -t " + DIR + " | head -n 1)";
        return "sleep 3; n=" + newest + "; sleep " + (seconds - 3) + "; "
                + stillMine(ticket) + " && [ \"" + newest + "\" = \"$n\" ] && " + STOP;
    }

    /**
     * Timers run in the headset's own shell, so they keep working while a game is in front. The
     * shell exits at once, so the job is detached: the ignored hang-up is inherited by the child, and
     * setsid moves it out of the closing session.
     */
    private static String detached(String job) {
        return "trap '' HUP; setsid sh -c '" + job + "' </dev/null >/dev/null 2>&1 &";
    }

    JSONObject start(int delay, int duration) throws Exception {
        delay = Math.max(0, Math.min(60, delay));
        duration = duration <= 0 ? 0 : Math.max(5, Math.min(7200, duration));
        ShotStatus before = read();
        if (before.recording) return json(before).put("already", true);
        String ticket = newTicket();
        String claim = "setprop " + TICKET + " " + ticket + "; ";

        if (delay > 0) {
            String job = "sleep " + delay + "; " + stillMine(ticket) + " || exit; " + START + "; ";
            if (duration > 0) job += stopAfter(ticket, duration);
            link.shell(claim + detached(job));
            return new JSONObject().put("recording", false).put("scheduled", true);
        }

        String reply = link.shell(claim + START + " 2>&1");
        if (reply.contains("Error")) throw new IllegalStateException("The camera app refused: " + reply.trim());
        // A new video file is the proof that recording began.
        ShotStatus now = await(s -> !s.name.isEmpty() && !s.name.equals(before.name), 8000);
        if (now == null) {
            link.shell(STOP); // never leave a recording running that the app is not showing
            throw new IllegalStateException("The headset did not start recording. Check free space and battery, then try again");
        }
        if (duration > 0) link.shell(detached(stopAfter(ticket, duration)));
        return json(now).put("recording", true);
    }

    JSONObject stop() throws Exception {
        link.shell("setprop " + TICKET + " " + newTicket()); // cancels any countdown or timer
        ShotStatus before = read();
        if (!before.recording) {
            link.shell(STOP);
            return new JSONObject().put("recording", false);
        }
        // The camera app drops a stop that follows its start too closely.
        long age = System.currentTimeMillis() - before.startedMs;
        if (age >= 0 && age < 2500) Thread.sleep(2500 - age);
        for (int attempt = 0; attempt < 3; attempt++) {
            link.shell(STOP);
            ShotStatus done = await(s -> !s.recording, 6000);
            if (done != null) return json(done).put("saved", before.name);
        }
        throw new IllegalStateException("The headset is still recording. Stop it from the Quest toolbar");
    }
}
