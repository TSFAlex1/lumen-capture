package com.lumen.capture;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.provider.Settings;
import android.util.Log;

import com.lumen.capture.adb.AdbClient;
import com.lumen.capture.adb.AdbKey;
import com.lumen.capture.adb.Pairing;

import java.io.File;
import java.io.IOException;
import java.net.NetworkInterface;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Keeps one ADB connection to the headset itself.
 * It uses wireless debugging, found by mDNS, after being paired once with the code from the
 * headset's settings. The classic port 5555 still works if a computer opened it.
 */
final class HeadsetLink {
    private static final String TAG = "Lumen";
    private static final String CONNECT = "_adb-tls-connect._tcp";
    private static final String PAIRING = "_adb-tls-pairing._tcp";

    private interface Attempt {
        void run(int port) throws Exception;
    }

    private final Context context;
    private volatile AdbClient client; // volatile: status reads must not wait for a slow connect

    HeadsetLink(Context context) {
        this.context = context;
    }

    boolean isConnected() {
        return client != null;
    }

    String transport() {
        AdbClient current = client;
        return current == null ? "" : current.isTls() ? "Wireless debugging" : "ADB port 5555";
    }

    boolean canSelfEnable() {
        return context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Returns quietly on success, throws with a readable reason otherwise. */
    synchronized void connect(AdbClient.Listener listener, int approvalTimeoutMs) throws Exception {
        if (client != null) {
            try {
                client.shell("echo ok");
                return;
            } catch (IOException stale) {
                drop();
            }
        }
        AdbKey key = key();
        try {
            adopt(AdbClient.connect(5555, key, listener, approvalTimeoutMs));
            return;
        } catch (Exception e) {
            Log.i(TAG, "Port 5555 unavailable: " + e.getMessage());
        }
        boolean self = canSelfEnable();
        if (self) {
            boolean wasOff = Settings.Global.getInt(context.getContentResolver(), "adb_wifi_enabled", 0) != 1;
            Settings.Global.putInt(context.getContentResolver(), "adb_wifi_enabled", 1);
            // Android may ask to allow wireless debugging on this network, but only when turning it on.
            if (wasOff && listener != null) listener.onApprovalNeeded();
        }
        try {
            connectWireless(key, listener, approvalTimeoutMs, self ? 20000 : 6000);
        } catch (IOException e) {
            throw new IOException(self
                    ? "Wireless debugging did not answer. Check Wi-Fi is on, allow any network prompt and try again."
                    : "Not set up yet. Open Setup and pair Lumen with the headset.", e);
        }
    }

    /**
     * Pairs with the code shown under Wireless debugging, then connects. A port of 0 means
     * find the pairing window over mDNS.
     */
    synchronized void pair(String code, int port) throws Exception {
        AdbKey key = key();
        if (port > 0) {
            Pairing.pair("127.0.0.1", port, code, key);
        } else {
            discover(PAIRING, 8000, found -> Pairing.pair("127.0.0.1", found, code, key),
                    "Couldn't find the pairing window. Keep \"Pair device with pairing code\" open,"
                            + " or type the port it shows.");
        }
        drop();
        try {
            connectWireless(key, null, 4000, 15000);
        } catch (IOException e) {
            throw new IOException("Paired, but the connection did not open yet. Press Connect.", e);
        }
    }

    private AdbKey key() throws Exception {
        return AdbKey.loadOrCreate(new File(context.getFilesDir(), "adbkey.pk8"));
    }

    void connectWireless(AdbKey key, AdbClient.Listener listener, int approvalTimeoutMs, int searchMs)
            throws Exception {
        discover(CONNECT, searchMs, port -> adopt(AdbClient.connect(port, key, listener, approvalTimeoutMs)),
                "Wireless debugging did not answer");
    }

    /** Tries each port this headset advertises for a service until one works. */
    private void discover(String service, int timeoutMs, Attempt attempt, String notFound) throws Exception {
        NsdManager nsd = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        final LinkedBlockingQueue<NsdServiceInfo> found = new LinkedBlockingQueue<>();
        NsdManager.DiscoveryListener discovery = new NsdManager.DiscoveryListener() {
            @Override public void onServiceFound(NsdServiceInfo info) { found.offer(info); }
            @Override public void onServiceLost(NsdServiceInfo info) { }
            @Override public void onDiscoveryStarted(String type) { }
            @Override public void onDiscoveryStopped(String type) { }
            @Override public void onStartDiscoveryFailed(String type, int code) { Log.w(TAG, "mDNS start failed " + code); }
            @Override public void onStopDiscoveryFailed(String type, int code) { }
        };
        nsd.discoverServices(service, NsdManager.PROTOCOL_DNS_SD, discovery);
        Exception last = null;
        try {
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (System.currentTimeMillis() < deadline) {
                NsdServiceInfo info = found.poll(500, TimeUnit.MILLISECONDS);
                if (info == null) continue;
                int port = resolveOwnPort(nsd, info);
                if (port <= 0) continue;
                try {
                    attempt.run(port);
                    return;
                } catch (Exception e) {
                    Log.i(TAG, service + " on " + port + " failed: " + e.getMessage());
                    last = e;
                }
            }
        } finally {
            nsd.stopServiceDiscovery(discovery);
        }
        // A real refusal (such as a wrong code) says more than "not found".
        if (last != null) throw last;
        throw new IOException(notFound);
    }

    /** The advertised port, or -1 when it belongs to another device on the network. */
    @SuppressWarnings("deprecation")
    private int resolveOwnPort(NsdManager nsd, NsdServiceInfo info) throws Exception {
        final LinkedBlockingQueue<NsdServiceInfo> resolved = new LinkedBlockingQueue<>();
        final NsdServiceInfo failed = new NsdServiceInfo();
        nsd.resolveService(info, new NsdManager.ResolveListener() {
            @Override public void onResolveFailed(NsdServiceInfo i, int code) { resolved.offer(failed); }
            @Override public void onServiceResolved(NsdServiceInfo i) { resolved.offer(i); }
        });
        NsdServiceInfo value = resolved.poll(4, TimeUnit.SECONDS);
        if (value == null || value.getHost() == null) return -1;
        return NetworkInterface.getByInetAddress(value.getHost()) == null ? -1 : value.getPort();
    }

    private void adopt(AdbClient connected) throws IOException {
        client = connected;
        // Lets the app re-open the connection after a reboot without a computer, and read recordings.
        if (!canSelfEnable()) {
            String self = "pm grant " + context.getPackageName() + " android.permission.";
            client.shell(self + "WRITE_SECURE_SETTINGS; " + self + "READ_MEDIA_VIDEO");
        }
    }

    synchronized String shell(String command) throws Exception {
        if (client == null) connect(null, 4000);
        try {
            return client.shell(command);
        } catch (IOException e) {
            drop();
            throw e;
        }
    }

    synchronized void drop() {
        if (client != null) {
            client.close();
            client = null;
        }
    }

    /** Closes the link and turns wireless debugging back off. */
    synchronized void disable() {
        if (client != null) {
            try {
                client.service("usb:"); // closes the network port, as "adb usb" does
            } catch (IOException ignored) {
                // adbd restarts, so the stream may drop before it replies
            }
        }
        drop();
        if (canSelfEnable()) Settings.Global.putInt(context.getContentResolver(), "adb_wifi_enabled", 0);
    }
}
