package com.lumen.capture;

import android.Manifest;
import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

public final class MainActivity extends Activity implements Bridge.Ui {
    private static final String HOME = "file:///android_asset/ui/index.html";

    private WebView web;
    private Bridge bridge;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(8, 9, 15));
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowContentAccess(false);
        settings.setTextZoom(100);
        web.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        // The bridge must only ever be visible to the bundled page.
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !HOME.equals(request.getUrl().toString());
            }
        });
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true);
        }
        bridge = new Bridge(getApplicationContext(), this);
        web.addJavascriptInterface(bridge, "LumenNative");
        setContentView(web);
        web.loadUrl(HOME);
    }

    @Override
    public void run(final String javascript) {
        runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript(javascript, null);
        });
    }

    private static String mediaPermission() {
        return Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_VIDEO
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    @Override
    public boolean hasMediaAccess() {
        return checkSelfPermission(mediaPermission()) == PackageManager.PERMISSION_GRANTED;
    }

    private static String photoPermission() {
        return Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_IMAGES
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    @Override
    public boolean hasPhotoAccess() {
        return checkSelfPermission(photoPermission()) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void requestMediaAccess() {
        runOnUiThread(() -> requestPermissions(new String[] {mediaPermission(), photoPermission()}, 1));
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        run("window.__lumenEvent('resume', {})");
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        run("window.__lumenEvent && window.__lumenEvent('resume', {})");
    }

    @Override
    protected void onPause() {
        // Stop drawing and polling while a game is in front.
        run("window.__lumenEvent && window.__lumenEvent('pause', {})");
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        bridge.shutdown();
        web.destroy();
        web = null;
        super.onDestroy();
    }
}
