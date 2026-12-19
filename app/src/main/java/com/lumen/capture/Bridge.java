package com.lumen.capture;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Environment;
import android.os.Process;
import android.os.StatFs;
import android.provider.Settings;
import android.util.Log;
import android.webkit.JavascriptInterface;

import com.lumen.capture.studio.Exporter;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * The only door between the interface and the headset. The page never sends shell text:
 * it sends property names and values, which are checked here before use.
 */
final class Bridge {
    interface Ui {
        void run(String javascript);
        void requestMediaAccess();
        boolean hasMediaAccess();
        boolean hasPhotoAccess();
    }

    private static final Pattern NAME = Pattern.compile("debug\\.oculus\\.[A-Za-z0-9_.]{1,64}");
    private static final Pattern VALUE = Pattern.compile("[A-Za-z0-9_.,\\-]{0,64}");
    private static final Pattern SUFFIX = Pattern.compile("_(stab|edit)-[A-Za-z0-9_\\-]{1,48}");

    private final Context context;
    private final Ui ui;
    private final HeadsetLink link;
    private final ClipLibrary library;
    private final Recorder recorder;
    private final SharedPreferences store;
    // Separate queues so a long render never blocks the record button.
    private final ExecutorService commands = Executors.newSingleThreadExecutor();
    private final ExecutorService media = Executors.newSingleThreadExecutor();
    private final ExecutorService studio = Executors.newSingleThreadExecutor();
    private final AtomicBoolean cancelRender = new AtomicBoolean();

    Bridge(Context context, Ui ui) {
        this.context = context;
        this.ui = ui;
        this.link = new HeadsetLink(context);
        this.library = new ClipLibrary(context);
        this.recorder = new Recorder(link, context.getPackageCodePath());
        this.store = context.getSharedPreferences("lumen", Context.MODE_PRIVATE);
    }

    void shutdown() {
        cancelRender.set(true);
        commands.shutdownNow();
        media.shutdownNow();
        studio.shutdownNow();
        // Closing a wireless connection writes to the network, which Android forbids on the main thread.
        new Thread(link::drop).start();
    }

    @JavascriptInterface
    public String load() {
        return store.getString("state", "");
    }

    @JavascriptInterface
    public void save(String json) {
        if (json != null && json.length() < 500_000) store.edit().putString("state", json).apply();
    }

    @JavascriptInterface
    public void call(final int id, final String method, final String argsJson) {
        ExecutorService queue = method.equals("export") || method.equals("grabFrame") ? studio
                : method.equals("library") || method.equals("thumbnail") || method.equals("state")
                        || method.equals("photos") || method.equals("photoThumb") || method.equals("viewPhoto")
                        || method.equals("openSettings") ? media // never wait behind a slow connect
                : commands;
        if (method.equals("cancelExport")) {
            cancelRender.set(true);
            resolve(id, true, new JSONObject());
            return;
        }
        queue.execute(() -> {
            try {
                JSONObject args = new JSONObject(argsJson == null || argsJson.isEmpty() ? "{}" : argsJson);
                resolve(id, true, dispatch(method, args));
            } catch (Exception e) {
                Log.w("Lumen", method + " failed", e);
                String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                resolve(id, false, message);
            }
        });
    }

    private void resolve(int id, boolean ok, Object value) {
        String json = value instanceof String ? JSONObject.quote((String) value) : String.valueOf(value);
        ui.run("window.__lumenResolve(" + id + "," + ok + "," + json + ")");
    }

    private Object dispatch(String method, JSONObject args) throws Exception {
        switch (method) {
            case "state":
                return state();
            case "connect":
                link.connect(() -> ui.run("window.__lumenEvent('approval', {})"), 60000);
                return state();
            case "pair": {
                String code = args.getString("code");
                int port = args.optInt("port");
                if (!code.matches("\\d{6}")) throw new IllegalArgumentException("The pairing code is six digits");
                if (port < 0 || port > 65535) throw new IllegalArgumentException("That port is not valid");
                link.pair(code, port);
                return state();
            }
            case "disconnect":
                link.disable();
                return state();
            case "apply":
                return apply(args.getJSONArray("props"));
            case "read":
                return read(args.getJSONArray("names"));
            case "record":
                return record(args.getString("action"), args.optInt("delay"), args.optInt("duration"),
                        args.optBoolean("mic", true));
            case "screenshot":
                return args.optInt("count", 1) > 1
                        ? Edition.series(link, args.optInt("delay"), args.optInt("count"), args.optInt("interval"))
                        : Shots.take(link, args.optInt("delay"));
            case "shotStatus":
                return Shots.status(link);
            case "shotCancel":
                return Shots.cancel(link);
            case "photos":
                return library.photos();
            case "photoThumb":
                return library.photoThumbnail(args.getString("id"));
            case "viewPhoto":
                library.viewPhoto(args.getString("id"));
                return new JSONObject();
            case "grabFrame":
                return Edition.grabFrame(context, ClipLibrary.uri(Long.parseLong(args.getString("id"))),
                        args.optLong("timeMs"), args.getString("name").replace('/', '_'));
            case "openSettings":
                openSettings(args.getString("page"));
                return new JSONObject();
            case "mediaAccess":
                ui.requestMediaAccess();
                return new JSONObject();
            case "library":
                return library.list();
            case "thumbnail":
                return library.thumbnail(args.getString("id"));
            case "play":
                library.play(args.getString("id"));
                return new JSONObject();
            case "export":
                return export(args);
            default:
                throw new IllegalArgumentException("Unknown request: " + method);
        }
    }

    private void openSettings(String page) {
        if (page.equals("developer")) {
            // Android's own developer page has Wireless debugging; Meta's panel does not link to it.
            try {
                context.startActivity(new Intent()
                        .setClassName("com.android.settings",
                                "com.android.settings.Settings$DevelopmentSettingsDashboardActivity")
                        .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (ActivityNotFoundException | SecurityException e) {
                Log.w("Lumen", "Developer page unavailable", e);
            }
        }
        String action = page.equals("developer") ? Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
                : page.equals("wifi") ? Settings.ACTION_WIFI_SETTINGS : Settings.ACTION_SETTINGS;
        context.startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private JSONObject state() throws JSONException {
        StatFs stat = new StatFs(Environment.getExternalStorageDirectory().getPath());
        return new JSONObject()
                .put("connected", link.isConnected())
                .put("transport", link.transport())
                .put("selfEnable", link.canSelfEnable())
                .put("mediaAccess", ui.hasMediaAccess())
                .put("photoAccess", ui.hasPhotoAccess())
                .put("pro", Edition.PRO)
                .put("model", Build.MODEL)
                .put("freeBytes", stat.getAvailableBytes())
                .put("totalBytes", stat.getTotalBytes());
    }

    private static void check(String name, String value) {
        if (!NAME.matcher(name).matches() || !VALUE.matcher(value).matches()) {
            throw new IllegalArgumentException("Rejected property: " + name);
        }
        if (name.equals("debug.oculus.guardian_pause")) {
            throw new IllegalArgumentException("Lumen will not pause the Guardian boundary");
        }
    }

    /** Sets each property, then reads it back so the interface can show what really stuck. */
    private JSONArray apply(JSONArray props) throws Exception {
        List<String[]> wanted = new ArrayList<>();
        StringBuilder script = new StringBuilder();
        for (int i = 0; i < props.length(); i++) {
            JSONArray pair = props.getJSONArray(i);
            String name = pair.getString(0), value = pair.getString(1);
            check(name, value);
            wanted.add(new String[] {name, value});
            script.append("setprop ").append(name).append(" '").append(value).append("';");
        }
        for (String[] p : wanted) script.append("echo \"=$(getprop ").append(p[0]).append(")\";");
        String[] lines = link.shell(script.toString()).split("\n");
        List<String> values = new ArrayList<>();
        for (String line : lines) {
            if (line.startsWith("=")) values.add(line.substring(1).trim());
        }
        JSONArray result = new JSONArray();
        for (int i = 0; i < wanted.size(); i++) {
            String got = i < values.size() ? values.get(i) : null;
            result.put(new JSONObject()
                    .put("name", wanted.get(i)[0])
                    .put("want", wanted.get(i)[1])
                    .put("got", got == null ? JSONObject.NULL : got)
                    .put("ok", wanted.get(i)[1].equals(got)));
        }
        return result;
    }

    private JSONObject read(JSONArray names) throws Exception {
        StringBuilder script = new StringBuilder();
        for (int i = 0; i < names.length(); i++) {
            String name = names.getString(i);
            check(name, "");
            script.append("echo \"=$(getprop ").append(name).append(")\";");
        }
        String[] lines = link.shell(script.toString()).split("\n");
        JSONObject out = new JSONObject();
        int i = 0;
        for (String line : lines) {
            if (line.startsWith("=") && i < names.length()) out.put(names.getString(i++), line.substring(1).trim());
        }
        return out;
    }

    private JSONObject record(String action, int delay, int duration, boolean mic) throws Exception {
        switch (action) {
            case "start": return recorder.start(delay, duration, mic);
            case "stop": return recorder.stop();
            case "status": return recorder.status();
            default: throw new IllegalArgumentException("Unknown record action");
        }
    }

    private static int bounded(int value, int min, int max) {
        return value == 0 ? 0 : Math.max(min, Math.min(max, value));
    }

    private JSONObject export(JSONObject args) throws Exception {
        final String id = args.getString("id");
        String suffix = args.getString("suffix");
        if (!SUFFIX.matcher(suffix).matches()) throw new IllegalArgumentException("Bad file name");
        Exporter.Options options = new Exporter.Options();
        options.format = args.getString("format");
        if (!options.format.matches("h264|hevc|gif|m4a")) throw new IllegalArgumentException("Unknown format");
        options.width = bounded(args.optInt("width"), 64, 4096) / 2 * 2;
        options.height = bounded(args.optInt("height"), 64, 4096) / 2 * 2;
        options.fps = bounded(args.optInt("fps"), 1, 120);
        options.bitrate = bounded(args.optInt("bitrate"), 500_000, 150_000_000);
        options.audio = args.optBoolean("audio", true);
        options.startUs = Math.max(0, args.optLong("startMs")) * 1000;
        options.endUs = Math.max(0, args.optLong("endMs")) * 1000;
        options.stab = args.optString("stab", "off");
        if (!options.stab.matches("off|low|medium|high")) throw new IllegalArgumentException("Unknown strength");
        cancelRender.set(false);
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        return library.export(id, args.getString("name"), suffix, options, cancelRender,
                percent -> ui.run("window.__lumenEvent('render', {id:" + JSONObject.quote(id) + ",percent:" + percent + "})"));
    }
}
