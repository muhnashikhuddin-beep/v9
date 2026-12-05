package com.kalender.falak;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final int REQ_LOCATION = 101;
    private static final int REQ_FILE_CHOOSER = 102;
    private static final int REQ_PICK_TONE = 103;
    private static final int REQ_POST_NOTIF = 104;

    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;
    private String pendingGeoOrigin;
    private GeolocationPermissions.Callback pendingGeoCallback;
    private String pendingOpenTab = null;
    private boolean pageLoaded = false;
    private volatile boolean pickingExternalFile = false;
    private Object backInvokedCallback = null;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        handleStopSoundExtra(getIntent());
        pendingOpenTab = extractTabFromIntent(getIntent());

        final Context appCtx = getApplicationContext();
        FalakWidgetProvider.runInBackground(() -> {
            FalakWidgetProvider.ensureBackgroundSchedules(appCtx);
            PrayerAlarmScheduler.scheduleNextAlarm(appCtx);
        });

        webView = new WebView(this);
        setContentView(webView);

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setGeolocationEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        ws.setAllowFileAccessFromFileURLs(true);
        ws.setAllowUniversalAccessFromFileURLs(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setSupportZoom(false);
        ws.setBuiltInZoomControls(false);

        webView.addJavascriptInterface(new WebAppBridge(this, webView), "AndroidWidgetBridge");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request != null ? request.getUrl() : null;
                if (uri != null) {
                    String scheme = uri.getScheme();
                    if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                        try {
                            Intent i = new Intent(Intent.ACTION_VIEW, uri);
                            startActivity(i);
                            return true;
                        } catch (Throwable ignored) {
                        }
                    }
                }
                return false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                pageLoaded = true;
                dispatchPendingOpenTab();
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                if (hasLocationPermission()) {
                    callback.invoke(origin, true, false);
                } else {
                    pendingGeoOrigin = origin;
                    pendingGeoCallback = callback;
                    requestPermissions(new String[]{
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                    }, REQ_LOCATION);
                }
            }

            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> filePathCallback, FileChooserParams fileChooserParams) {
                if (MainActivity.this.filePathCallback != null) {
                    MainActivity.this.filePathCallback.onReceiveValue(null);
                }
                MainActivity.this.filePathCallback = filePathCallback;
                try {
                    pickingExternalFile = true;
                    Intent intent = fileChooserParams.createIntent();
                    startActivityForResult(intent, REQ_FILE_CHOOSER);
                    return true;
                } catch (Throwable e) {
                    pickingExternalFile = false;
                    MainActivity.this.filePathCallback = null;
                    return false;
                }
            }
        });

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            OnBackInvokedCallback cb = new OnBackInvokedCallback() {
                @Override
                public void onBackInvoked() {
                    handleBackAction();
                }
            };
            backInvokedCallback = cb;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    cb);
        }

        webView.loadUrl("file:///android_asset/index.html");
    }

    @Override
    protected void onResume() {
        super.onResume();
        pickingExternalFile = false;
        try {
            boolean liveOn = FalakLiveNotifService.isEnabled(this);
            if (liveOn) {
                FalakLiveNotifService.startOrUpdate(this);
            }
            if (pageLoaded && webView != null) {
                final boolean finalLive = liveOn;
                webView.post(() -> {
                    if (!isActivityAlive() || webView == null) return;
                    try {
                        webView.evaluateJavascript(
                                "if (window.__onNativeLiveNotifChanged) { window.__onNativeLiveNotifChanged(" + finalLive + "); }",
                                null);
                    } catch (Throwable ignored) {
                    }
                });
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleStopSoundExtra(intent);
        pendingOpenTab = extractTabFromIntent(intent);
        dispatchPendingOpenTab();
    }

    private void handleStopSoundExtra(Intent intent) {
        if (intent != null && intent.getBooleanExtra("stop_prayer_sound", false)) {
            PrayerSoundPlayer.stop();
        }
    }

    private String extractTabFromIntent(Intent intent) {
        if (intent == null) return null;
        String tab = intent.getStringExtra(FalakWidgetProvider.EXTRA_OPEN_TAB);
        if (tab != null && !tab.trim().isEmpty()) {
            return tab.trim();
        }
        return null;
    }

    private boolean isActivityAlive() {
        return !isFinishing() && !isDestroyed();
    }

    private void dispatchPendingOpenTab() {
        if (!pageLoaded || webView == null || pendingOpenTab == null || !isActivityAlive()) return;
        final String target = pendingOpenTab;
        pendingOpenTab = null;
        webView.post(() -> {
            if (!isActivityAlive() || webView == null) return;
            try {
                webView.evaluateJavascript(
                        "if (window.__androidOpenTab) { window.__androidOpenTab(" + JSONObject.quote(target) + "); }",
                        null);
            } catch (Throwable ignored) {
            }
        });
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public void launchTonePicker() {
        runOnUiThread(() -> {
            if (!isActivityAlive()) return;
            try {
                pickingExternalFile = true;
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("audio/*");
                startActivityForResult(intent, REQ_PICK_TONE);
            } catch (Throwable ignored) {
                pickingExternalFile = false;
            }
        });
    }

    public void ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runOnUiThread(() -> {
                if (!isActivityAlive()) return;
                try {
                    if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_POST_NOTIF);
                    }
                } catch (Throwable ignored) {
                }
            });
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_LOCATION && pendingGeoCallback != null) {
            boolean granted = false;
            if (grantResults != null) {
                for (int r : grantResults) {
                    if (r == PackageManager.PERMISSION_GRANTED) {
                        granted = true;
                        break;
                    }
                }
            }
            try {
                pendingGeoCallback.invoke(pendingGeoOrigin, granted, false);
            } catch (Throwable ignored) {
            }
            pendingGeoCallback = null;
            pendingGeoOrigin = null;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        pickingExternalFile = false;
        if (requestCode == REQ_FILE_CHOOSER && filePathCallback != null) {
            Uri[] results = null;
            if (resultCode == RESULT_OK && data != null) {
                String dataStr = data.getDataString();
                if (dataStr != null) {
                    results = new Uri[]{Uri.parse(dataStr)};
                }
            }
            try {
                filePathCallback.onReceiveValue(results);
            } catch (Throwable ignored) {
            }
            filePathCallback = null;
        } else if (requestCode == REQ_PICK_TONE && resultCode == RESULT_OK && data != null) {
            final Uri uri = data.getData();
            if (uri != null) {
                final Context appCtx = getApplicationContext();
                FalakWidgetProvider.runInBackground(() -> {
                    String savedName = PrayerSoundPlayer.importToneFromUri(appCtx, uri);
                    String listJson = PrayerSoundPlayer.listCustomTonesJson(appCtx);
                    final String label = savedName != null ? savedName : "";
                    runOnUiThread(() -> {
                        if (!isActivityAlive() || webView == null) return;
                        try {
                            webView.evaluateJavascript(
                                    "if (window.__onNativeToneAdded) { window.__onNativeToneAdded("
                                            + JSONObject.quote(listJson) + ", " + JSONObject.quote(label) + "); }",
                                    null);
                        } catch (Throwable ignored) {
                        }
                    });
                });
            }
        }
    }

    private void showNativeExitConfirmDialog() {
        if (!isActivityAlive()) return;
        try {
            new AlertDialog.Builder(this)
                    .setTitle("Konfirmasi Keluar")
                    .setMessage("Apakah Anda yakin ingin keluar dari aplikasi Kalender Falak?")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Ya, Keluar", (dialog, which) -> finish())
                    .show();
        } catch (Throwable ignored) {
        }
    }

    private void handleBackAction() {
        if (!isActivityAlive()) return;
        if (webView != null && pageLoaded) {
            try {
                webView.evaluateJavascript("(window.__androidHandleBack ? window.__androidHandleBack() : 'EXIT')", value -> {
                    if (!isActivityAlive()) return;
                    if (value == null || !value.contains("HANDLED")) {
                        showNativeExitConfirmDialog();
                    }
                });
            } catch (Throwable ignored) {
                showNativeExitConfirmDialog();
            }
        } else {
            showNativeExitConfirmDialog();
        }
    }

    @Override
    public void onBackPressed() {
        handleBackAction();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (pickingExternalFile) return;
        final Context appCtx = getApplicationContext();
        FalakWidgetProvider.runInBackground(() -> {
            FalakWidgetProvider.updateAllWidgets(appCtx);
            FalakWidgetProvider.ensureBackgroundSchedules(appCtx);
            PrayerAlarmScheduler.scheduleNextAlarm(appCtx);
        });
    }

    @Override
    protected void onDestroy() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backInvokedCallback instanceof OnBackInvokedCallback) {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) backInvokedCallback);
                backInvokedCallback = null;
            }
        } catch (Throwable ignored) {
        }

        PrayerSoundPlayer.stop();

        if (webView != null) {
            try {
                webView.stopLoading();
                webView.removeJavascriptInterface("AndroidWidgetBridge");
                webView.setWebChromeClient(null);
                webView.setWebViewClient(new WebViewClient());
                ViewParent parent = webView.getParent();
                if (parent instanceof ViewGroup) {
                    ((ViewGroup) parent).removeView(webView);
                }
                webView.removeAllViews();
                webView.destroy();
            } catch (Throwable ignored) {
            }
            webView = null;
        }
        super.onDestroy();
    }

    private static String cleanAdmin(String raw) {
        if (raw == null) return "";
        return raw.replaceFirst("(?i)^(Desa|Kelurahan|Kel\\.|Ds\\.|Kecamatan|Kec\\.|Kabupaten|Kab\\.)\\s+", "").trim();
    }

    public static class WebAppBridge {
        private final MainActivity activityRef;
        private final Context context;
        private final WebView webViewRef;

        public WebAppBridge(MainActivity act, WebView wv) {
            this.activityRef = act;
            this.context = act.getApplicationContext();
            this.webViewRef = wv;
        }

        @JavascriptInterface
        public void exitApp() {
            try {
                if (activityRef != null && activityRef.isActivityAlive()) {
                    activityRef.runOnUiThread(() -> {
                        if (activityRef.isActivityAlive()) activityRef.finish();
                    });
                }
            } catch (Throwable ignored) {
            }
        }

        @JavascriptInterface
        public void updateWidgetData(final String jsonPayload) {
            if (jsonPayload == null || jsonPayload.isEmpty()) return;
            FalakWidgetProvider.runInBackground(() -> {
                try {
                    SharedPreferences prefs = context.getSharedPreferences(FalakWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE);
                    prefs.edit().putString(FalakWidgetProvider.KEY_PAYLOAD, jsonPayload).apply();
                    FalakWidgetProvider.updateAllWidgets(context);
                    PrayerAlarmScheduler.scheduleNextAlarm(context);
                    FalakLiveNotifService.refreshIfRunning(context);
                } catch (Throwable ignored) {
                }
            });
        }

        @JavascriptInterface
        public void updatePrayerNotifConfig(final String jsonConfig) {
            if (jsonConfig == null || jsonConfig.isEmpty()) return;
            FalakWidgetProvider.runInBackground(() -> {
                try {
                    SharedPreferences prefs = context.getSharedPreferences(FalakWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE);
                    prefs.edit().putString(PrayerAlarmScheduler.KEY_NOTIF_CONFIG, jsonConfig).apply();
                    PrayerAlarmScheduler.scheduleNextAlarm(context);
                } catch (Throwable ignored) {
                }
            });
        }

        @JavascriptInterface
        public void updateLiveNotifEnabled(final boolean enabled) {
            try {
                FalakLiveNotifService.setEnabled(context, enabled);
                if (enabled) {
                    if (activityRef != null) {
                        activityRef.ensureNotificationPermission();
                        activityRef.runOnUiThread(() -> {
                            if (activityRef.isActivityAlive()) {
                                FalakLiveNotifService.startOrUpdate(activityRef);
                            }
                        });
                    } else {
                        FalakLiveNotifService.startOrUpdate(context);
                    }
                } else {
                    FalakLiveNotifService.stopNow(context);
                }
            } catch (Throwable ignored) {
            }
        }

        @JavascriptInterface
        public boolean isLiveNotifEnabled() {
            try {
                return FalakLiveNotifService.isEnabled(context);
            } catch (Throwable ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public void requestNotifPermission() {
            try {
                if (activityRef != null) {
                    activityRef.ensureNotificationPermission();
                }
            } catch (Throwable ignored) {
            }
        }

        @JavascriptInterface
        public void pickCustomTone() {
            try {
                if (activityRef != null) {
                    activityRef.launchTonePicker();
                }
            } catch (Throwable ignored) {
            }
        }

        @JavascriptInterface
        public String getCustomTonesJson() {
            try {
                return PrayerSoundPlayer.listCustomTonesJson(context);
            } catch (Throwable ignored) {
                return "[]";
            }
        }

        @JavascriptInterface
        public boolean deleteCustomTone(String fileName) {
            try {
                return PrayerSoundPlayer.deleteCustomTone(context, fileName);
            } catch (Throwable ignored) {
                return false;
            }
        }

        @JavascriptInterface
        public void previewTone(String toneId) {
            try {
                PrayerSoundPlayer.playTone(context, toneId, true);
            } catch (Throwable ignored) {
            }
        }

        @JavascriptInterface
        public void stopTonePreview() {
            try {
                PrayerSoundPlayer.stop();
            } catch (Throwable ignored) {
            }
        }

        @JavascriptInterface
        public void requestReverseGeocode(final double lat, final double lon) {
            FalakWidgetProvider.runInBackground(() -> {
                try {
                    if (!Geocoder.isPresent()) return;
                    Geocoder geocoder = new Geocoder(context, new Locale("id", "ID"));
                    @SuppressWarnings("deprecation")
                    List<Address> list = geocoder.getFromLocation(lat, lon, 1);
                    if (list == null || list.isEmpty()) return;
                    Address addr = list.get(0);
                    String desa = cleanAdmin(addr.getSubLocality());
                    String kec = cleanAdmin(addr.getLocality());
                    if (kec.isEmpty()) kec = cleanAdmin(addr.getSubAdminArea());
                    if (desa.isEmpty()) desa = cleanAdmin(addr.getFeatureName());

                    String label;
                    if (!desa.isEmpty() && !kec.isEmpty() && !desa.equalsIgnoreCase(kec)) {
                        label = desa + ", " + kec;
                    } else if (!desa.isEmpty()) {
                        label = desa;
                    } else {
                        label = kec;
                    }
                    if (!label.isEmpty() && activityRef != null && activityRef.isActivityAlive() && webViewRef != null) {
                        final String finalLabel = label;
                        activityRef.runOnUiThread(() -> {
                            if (!activityRef.isActivityAlive() || activityRef.webView == null) return;
                            try {
                                activityRef.webView.evaluateJavascript(
                                        "if (window.__onNativeVillageResolved) { window.__onNativeVillageResolved(" + JSONObject.quote(finalLabel) + "); }",
                                        null);
                            } catch (Throwable ignored) {
                            }
                        });
                    }
                } catch (Throwable ignored) {
                }
            });
        }

        @JavascriptInterface
        public boolean saveTextFile(String filename, String content, String mimeType) {
            try {
                byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.Downloads.DISPLAY_NAME, filename);
                    cv.put(MediaStore.Downloads.MIME_TYPE, mimeType != null ? mimeType : "text/plain");
                    cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    Uri uri = context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    if (uri != null) {
                        try (OutputStream os = context.getContentResolver().openOutputStream(uri)) {
                            if (os != null) {
                                os.write(bytes);
                                os.flush();
                                return true;
                            }
                        }
                    }
                } else {
                    File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    if (!dir.exists()) dir.mkdirs();
                    File out = new File(dir, filename);
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        fos.write(bytes);
                        fos.flush();
                        return true;
                    }
                }
            } catch (Throwable e) {
                return false;
            }
            return false;
        }
    }
}
