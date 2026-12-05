package com.kalender.falak;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;

public class FalakLiveNotifService extends Service {

    public static final String KEY_LIVE_NOTIF_ENABLED = "live_notif_enabled";
    public static final String ACTION_START = "com.kalender.falak.ACTION_LIVE_NOTIF_START";
    public static final String ACTION_STOP = "com.kalender.falak.ACTION_LIVE_NOTIF_STOP";
    public static final String ACTION_REFRESH = "com.kalender.falak.ACTION_LIVE_NOTIF_REFRESH";
    private static final String CHANNEL_ID = "kalender_falak_live_status_v1";
    private static final int NOTIF_ID = 4301;

    private static volatile boolean running = false;
    private Handler handler;
    private boolean screenReceiverRegistered = false;

    private final BroadcastReceiver screenOnReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (handler != null) {
                handler.removeCallbacks(tickRunnable);
                handler.post(tickRunnable);
            }
        }
    };

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!running || !isEnabled(FalakLiveNotifService.this)) {
                stopSelfSafe();
                return;
            }
            try {
                Notification notif = buildLiveNotification(FalakLiveNotifService.this);
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null && notif != null) {
                    nm.notify(NOTIF_ID, notif);
                }
            } catch (Throwable ignored) {
            }
            long delayMs = isScreenInteractive() ? 1000L : 30000L;
            if (handler != null) {
                handler.removeCallbacks(this);
                handler.postDelayed(this, delayMs);
            }
        }
    };

    public static boolean isEnabled(Context context) {
        if (context == null) return false;
        try {
            SharedPreferences prefs = context.getSharedPreferences(FalakWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE);
            return prefs.getBoolean(KEY_LIVE_NOTIF_ENABLED, false);
        } catch (Throwable e) {
            return false;
        }
    }

    public static void setEnabled(Context context, boolean enabled) {
        if (context == null) return;
        try {
            SharedPreferences prefs = context.getSharedPreferences(FalakWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE);
            prefs.edit().putBoolean(KEY_LIVE_NOTIF_ENABLED, enabled).apply();
        } catch (Throwable ignored) {
        }
    }

    public static void startOrUpdate(Context context) {
        if (context == null || !isEnabled(context)) return;
        try {
            Intent i = new Intent(context.getApplicationContext(), FalakLiveNotifService.class);
            i.setAction(ACTION_START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.getApplicationContext().startForegroundService(i);
            } else {
                context.getApplicationContext().startService(i);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void refreshIfRunning(Context context) {
        if (context == null || !running || !isEnabled(context)) return;
        try {
            Notification notif = buildLiveNotification(context.getApplicationContext());
            NotificationManager nm = (NotificationManager) context.getApplicationContext().getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && notif != null) {
                nm.notify(NOTIF_ID, notif);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void stopNow(Context context) {
        if (context == null) return;
        setEnabled(context, false);
        try {
            Intent i = new Intent(context.getApplicationContext(), FalakLiveNotifService.class);
            context.getApplicationContext().stopService(i);
        } catch (Throwable ignored) {
        }
        try {
            NotificationManager nm = (NotificationManager) context.getApplicationContext().getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_ID);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        handler = new Handler(Looper.getMainLooper());
        try {
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(screenOnReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(screenOnReceiver, filter);
            }
            screenReceiverRegistered = true;
        } catch (Throwable ignored) {
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;

        if (ACTION_STOP.equals(action) || !isEnabled(this)) {
            setEnabled(this, false);
            stopSelfSafe();
            return START_NOT_STICKY;
        }

        try {
            ensureChannel(this);
            Notification notif = buildLiveNotification(this);
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, notif);
            }
            running = true;
            if (handler != null) {
                handler.removeCallbacks(tickRunnable);
                handler.postDelayed(tickRunnable, 1000L);
            }
            return START_STICKY;
        } catch (Throwable e) {
            stopSelfSafe();
            return START_NOT_STICKY;
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        if (handler != null) {
            handler.removeCallbacks(tickRunnable);
        }
        if (screenReceiverRegistered) {
            try {
                unregisterReceiver(screenOnReceiver);
            } catch (Throwable ignored) {
            }
            screenReceiverRegistered = false;
        }
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_ID);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void stopSelfSafe() {
        running = false;
        if (handler != null) {
            handler.removeCallbacks(tickRunnable);
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } else {
                stopForeground(true);
            }
        } catch (Throwable ignored) {
        }
        try {
            stopSelf();
        } catch (Throwable ignored) {
        }
    }

    private boolean isScreenInteractive() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Throwable e) {
            return true;
        }
    }

    private static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    "Status Jam & Waktu Sholat",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Menampilkan jam WIS/WIB dan hitung mundur sholat berikutnya secara langsung di bilah notifikasi");
            ch.setSound(null, null);
            ch.enableVibration(false);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        } catch (Throwable ignored) {
        }
    }

    private static String formatHHMMSS(int sec, boolean isWis, double korTotalHours) {
        if (isWis) {
            int wisSec = (int) Math.round(sec - korTotalHours * 3600.0);
            int mod12 = 12 * 3600;
            int sNorm = ((wisSec % mod12) + mod12) % mod12;
            int h12 = sNorm / 3600;
            if (h12 == 0) h12 = 12;
            int m12 = (sNorm % 3600) / 60;
            int sc12 = sNorm % 60;
            return String.format(Locale.US, "%02d:%02d:%02d", h12, m12, sc12);
        }
        int sNorm = ((sec % 86400) + 86400) % 86400;
        int hh = sNorm / 3600;
        int mm = (sNorm % 3600) / 60;
        int sc = sNorm % 60;
        return String.format(Locale.US, "%02d:%02d:%02d", hh, mm, sc);
    }

    private static Notification buildLiveNotification(Context context) {
        ensureChannel(context);

        SharedPreferences prefs = context.getSharedPreferences(FalakWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE);
        String raw = prefs.getString(FalakWidgetProvider.KEY_PAYLOAD, null);

        String location = "Sarang, Rembang";
        double latDeg = -(6.0 + 44.0 / 60.0);
        double lonDeg = 111.0 + 40.0 / 60.0;
        int tz = 7;
        String zonaStr = "WIB";
        double korTotalHours = 0.0;
        int hijriCorr = 0;
        double hSubuh = -19.0;
        double hMaghrib = -(1.0 + 13.0 / 60.0);
        double hIsya = -18.0;
        int ihtSub = 120, ihtDzu = 120, ihtAsh = 120, ihtMag = 120, ihtIsy = 120;
        JSONArray daysArr = null;
        JSONObject rootJson = null;

        if (raw != null && !raw.isEmpty()) {
            try {
                rootJson = new JSONObject(raw);
                location = rootJson.optString("location", location);
                latDeg = rootJson.optDouble("latDeg", latDeg);
                lonDeg = rootJson.optDouble("lonDeg", lonDeg);
                tz = rootJson.optInt("tz", tz);
                zonaStr = rootJson.optString("zonaStr", tz == 7 ? "WIB" : (tz == 8 ? "WITA" : "WIT"));
                korTotalHours = rootJson.optDouble("korTotalHours", 0.0);
                hijriCorr = rootJson.optInt("hijriCorr", 0);
                hSubuh = rootJson.optDouble("hSubuh", hSubuh);
                hMaghrib = rootJson.optDouble("hMaghrib", hMaghrib);
                hIsya = rootJson.optDouble("hIsya", hIsya);
                ihtSub = rootJson.optInt("ihtSub", 120);
                ihtDzu = rootJson.optInt("ihtDzu", 120);
                ihtAsh = rootJson.optInt("ihtAsh", 120);
                ihtMag = rootJson.optInt("ihtMag", 120);
                ihtIsy = rootJson.optInt("ihtIsy", 120);
                daysArr = rootJson.optJSONArray("days");
            } catch (Throwable ignored) {
            }
        }

        Calendar mkNow = FalakMiniCalc.getCalendarForTz(tz);
        int tY = mkNow.get(Calendar.YEAR);
        int tM = mkNow.get(Calendar.MONTH) + 1;
        int tD = mkNow.get(Calendar.DAY_OF_MONTH);
        int nowSec = mkNow.get(Calendar.HOUR_OF_DAY) * 3600
                + mkNow.get(Calendar.MINUTE) * 60
                + mkNow.get(Calendar.SECOND);
        String todayIso = String.format(Locale.US, "%04d-%02d-%02d", tY, tM, tD);
        long todayStartMs = FalakMiniCalc.dayStartEpochMs(tY, tM, tD, tz);

        Calendar mkTom = FalakMiniCalc.getCalendarForTz(tz);
        mkTom.add(Calendar.DAY_OF_MONTH, 1);
        int tomY = mkTom.get(Calendar.YEAR);
        int tomM = mkTom.get(Calendar.MONTH) + 1;
        int tomD = mkTom.get(Calendar.DAY_OF_MONTH);
        String tomIso = String.format(Locale.US, "%04d-%02d-%02d", tomY, tomM, tomD);
        long tomStartMs = FalakMiniCalc.dayStartEpochMs(tomY, tomM, tomD, tz);

        int[] prayerSecs = new int[5];
        boolean usedSynced = false;

        if (daysArr != null) {
            for (int i = 0; i < daysArr.length(); i++) {
                JSONObject obj = daysArr.optJSONObject(i);
                if (obj != null && todayIso.equals(obj.optString("dateIso", ""))) {
                    korTotalHours = obj.optDouble("korTotalHours", korTotalHours);
                    prayerSecs[0] = obj.optInt("subuhSec", 0);
                    prayerSecs[1] = obj.optInt("dzuhurSec", 0);
                    prayerSecs[2] = obj.optInt("asharSec", 0);
                    prayerSecs[3] = obj.optInt("maghribSec", 0);
                    prayerSecs[4] = obj.optInt("isyaSec", 0);
                    usedSynced = (prayerSecs[1] > 0);
                    break;
                }
            }
        }
        if (!usedSynced && rootJson != null && todayIso.equals(rootJson.optString("dateIso", ""))) {
            prayerSecs[0] = rootJson.optInt("subuhSec", 0);
            prayerSecs[1] = rootJson.optInt("dzuhurSec", 0);
            prayerSecs[2] = rootJson.optInt("asharSec", 0);
            prayerSecs[3] = rootJson.optInt("maghribSec", 0);
            prayerSecs[4] = rootJson.optInt("isyaSec", 0);
            usedSynced = (prayerSecs[1] > 0);
        }
        if (!usedSynced) {
            FalakMiniCalc.DayData calc = FalakMiniCalc.computeForDate(
                    tY, tM, tD, latDeg, lonDeg, tz, hijriCorr,
                    hSubuh, hMaghrib, hIsya,
                    ihtSub, ihtDzu, ihtAsh, ihtMag, ihtIsy);
            korTotalHours = calc.korTotalHours;
            prayerSecs[0] = calc.subuhSec;
            prayerSecs[1] = calc.dzuhurSec;
            prayerSecs[2] = calc.asharSec;
            prayerSecs[3] = calc.maghribSec;
            prayerSecs[4] = calc.isyaSec;
        }

        int tomSubuhSec = prayerSecs[0];
        boolean usedTom = false;
        if (daysArr != null) {
            for (int i = 0; i < daysArr.length(); i++) {
                JSONObject obj = daysArr.optJSONObject(i);
                if (obj != null && tomIso.equals(obj.optString("dateIso", "")) && obj.optInt("subuhSec", 0) > 0) {
                    tomSubuhSec = obj.optInt("subuhSec", prayerSecs[0]);
                    usedTom = true;
                    break;
                }
            }
        }
        if (!usedTom) {
            FalakMiniCalc.DayData calcTom = FalakMiniCalc.computeForDate(
                    tomY, tomM, tomD, latDeg, lonDeg, tz, hijriCorr,
                    hSubuh, hMaghrib, hIsya,
                    ihtSub, ihtDzu, ihtAsh, ihtMag, ihtIsy);
            tomSubuhSec = calcTom.subuhSec;
        }

        long nowEpochMs = System.currentTimeMillis();
        String[] names = {"Subuh", "Dzuhur", "Ashar", "Maghrib", "Isya'"};
        String nextName = "Subuh";
        long nextEpochMs = tomStartMs + tomSubuhSec * 1000L;
        for (int i = 0; i < 5; i++) {
            long cand = todayStartMs + prayerSecs[i] * 1000L;
            if (cand > nowEpochMs) {
                nextName = names[i];
                nextEpochMs = cand;
                break;
            }
        }

        long remTotalSec = Math.max(0L, (nextEpochMs - nowEpochMs) / 1000L);
        long remH = remTotalSec / 3600L;
        long remM = (remTotalSec % 3600L) / 60L;
        String remStr = String.format(Locale.US, "-%02d:%02d", remH, remM);

        String localClockStr = formatHHMMSS(nowSec, false, korTotalHours) + " " + zonaStr;
        String wisClockStr = formatHHMMSS(nowSec, true, korTotalHours) + " WIS";

        Intent openIntent = new Intent(context, MainActivity.class);
        openIntent.putExtra(FalakWidgetProvider.EXTRA_OPEN_TAB, "sholat");
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPi = PendingIntent.getActivity(
                context, 4302, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(context, FalakLiveNotifService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(
                context, 4303, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(context, CHANNEL_ID)
                : new Notification.Builder(context);

        b.setSmallIcon(R.drawable.ic_cal_gold)
                .setSubText(localClockStr)
                .setContentTitle("Kalender Falak • " + location)
                .setContentText(wisClockStr + " | " + nextName + " " + remStr)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setContentIntent(openPi)
                .addAction(0, "Matikan", stopPi);

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            b.setPriority(Notification.PRIORITY_LOW);
        }

        return b.build();
    }
}
