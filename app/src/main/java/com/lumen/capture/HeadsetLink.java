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

import java.io.File;
import java.io.IOException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Keeps one ADB connection to the headset itself.
 * First choice is the classic port (opened once from a computer). After a reboot it turns
 * wireless debugging on itself and finds the random TLS port over mDNS.
 */
final class HeadsetLink {
    private static final String TAG = "Lumen";
    private static final String SERVICE = "_adb-tls-connect._tcp";

    private final Context context;
    private AdbClient client;

    HeadsetLink(Context context) {
        this.context = context;
    }

    synchronized boolean isConnected() {
        return client != null;
    }

    synchronized String transport() {
        return client == null ? "" : client.isTls() ? "Wireless debugging" : "ADB port 5555";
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
        AdbKey key = AdbKey.loadOrCreate(new File(context.getFilesDir(), "adbkey.pk8"));
        Exception classic;
        try {
            adopt(AdbClient.connect(5555, key, listener, approvalTimeoutMs));
            return;
        } catch (Exception e) {
            classic = e;
            Log.i(TAG, "Port 5555 unavailable: " + e.getMessage());
        }
        if (!canSelfEnable()) {
            throw new IOException("Not set up yet. Connect the headset to a computer and run the install script once."
                    + " (" + classic.getMessage() + ")");
        }
        Settings.Global.putInt(context.getContentResolver(), "adb_wifi_enabled", 1);
        // Android may ask to allow wireless debugging on this network.
        if (listener != null) listener.onApprovalNeeded();
        connectWireless(key, listener, approvalTimeoutMs);
    }

    void connectWireless(AdbKey key, AdbClient.Listener listener, int approvalTimeoutMs) throws Exception {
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
        nsd.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, discovery);
        Exception last = null;
        try {
            long deadline = System.currentTimeMillis() + 20000;
            while (System.currentTimeMillis() < deadline) {
                NsdServiceInfo info = found.poll(1, TimeUnit.SECONDS);
                if (info == null) continue;
                int port = resolvePort(nsd, info);
                if (port <= 0) continue;
                try {
                    adopt(AdbClient.connect(port, key, listener, approvalTimeoutMs));
                    return;
                } catch (Exception e) {
                    last = e; // may be another device on the network
                }
            }
        } finally {
            nsd.stopServiceDiscovery(discovery);
        }
        throw new IOException("Wireless debugging did not answer. Check Wi-Fi is on, allow any network prompt and try again,"
                + " or run the install script."
                + (last == null ? "" : " (" + last.getMessage() + ")"));
    }

    @SuppressWarnings("deprecation")
    private int resolvePort(NsdManager nsd, NsdServiceInfo info) throws InterruptedException {
        final LinkedBlockingQueue<Integer> port = new LinkedBlockingQueue<>();
        nsd.resolveService(info, new NsdManager.ResolveListener() {
            @Override public void onResolveFailed(NsdServiceInfo i, int code) { port.offer(-1); }
            @Override public void onServiceResolved(NsdServiceInfo i) { port.offer(i.getPort()); }
        });
        Integer value = port.poll(4, TimeUnit.SECONDS);
        return value == null ? -1 : value;
    }

    private void adopt(AdbClient connected) throws IOException {
        client = connected;
        // Lets the app re-open the connection after a reboot without a computer.
        if (!canSelfEnable()) {
            client.shell("pm grant " + context.getPackageName() + " android.permission.WRITE_SECURE_SETTINGS");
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
