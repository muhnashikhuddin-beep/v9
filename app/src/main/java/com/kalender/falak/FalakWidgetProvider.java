package com.kalender.falak;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class FalakWidgetProvider extends AppWidgetProvider {

    public static final String PREFS_NAME = "kalender_falak_widget_prefs";
    public static final String KEY_PAYLOAD = "widget_json_payload";
    public static final String ACTION_REFRESH = "com.kalender.falak.ACTION_REFRESH_WIDGET";
    public static final String EXTRA_OPEN_TAB = "open_tab";
    private static final ExecutorService BG_EXEC = Executors.newSingleThreadExecutor();

    public static void runInBackground(Runnable task) {
        if (task == null) return;
        try {
            BG_EXEC.execute(task);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        if (context == null || appWidgetManager == null || appWidgetIds == null) return;
        final Context appCtx = context.getApplicationContext();
        final int[] idsCopy = appWidgetIds.clone();
        final PendingResult pr = goAsync();
        runInBackground(() -> {
            try {
                AppWidgetManager mgr = AppWidgetManager.getInstance(appCtx);
                for (int appWidgetId : idsCopy) {
                    updateAppWidgetSafe(appCtx, mgr, appWidgetId);
                }
                ensureBackgroundSchedules(appCtx);
            } catch (Throwable ignored) {
            } finally {
                try { pr.finish(); } catch (Throwable ignored) {}
            }
        });
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager appWidgetManager, int appWidgetId, Bundle newOptions) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions);
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();
        runInBackground(() -> {
            try {
                updateAppWidgetSafe(appCtx, AppWidgetManager.getInstance(appCtx), appWidgetId);
                ensureBackgroundSchedules(appCtx);
            } catch (Throwable ignored) {
            }
        });
    }

    @Override
    public void onEnabled(Context context) {
        super.onEnabled(context);
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();
        runInBackground(() -> {
            updateAllWidgets(appCtx);
            ensureBackgroundSchedules(appCtx);
        });
    }

    @Override
    public void onDisabled(Context context) {
        super.onDisabled(context);
        try {
            cancelRefresh(context);
            FalakWidgetJobService.cancelWatchdog(context);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            super.onReceive(context, intent);
            String action = intent != null ? intent.getAction() : null;
            if (context != null && (ACTION_REFRESH.equals(action)
                    || Intent.ACTION_BOOT_COMPLETED.equals(action)
                    || "android.intent.action.QUICKBOOT_POWERON".equals(action)
                    || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                    || Intent.ACTION_USER_PRESENT.equals(action)
                    || Intent.ACTION_TIME_CHANGED.equals(action)
                    || Intent.ACTION_TIMEZONE_CHANGED.equals(action)
                    || Intent.ACTION_DATE_CHANGED.equals(action))) {
                final Context appCtx = context.getApplicationContext();
                final PendingResult pr = goAsync();
                runInBackground(() -> {
                    try {
                        updateAllWidgets(appCtx);
                        ensureBackgroundSchedules(appCtx);
                        PrayerAlarmScheduler.scheduleNextAlarm(appCtx);
                    } catch (Throwable ignored) {
                    } finally {
                        try { pr.finish(); } catch (Throwable ignored) {}
                    }
                });
            }
        } catch (Throwable ignored) {
        }
    }

    public static void ensureBackgroundSchedules(Context context) {
        try {
            FalakWidgetJobService.scheduleWatchdog(context);
        } catch (Throwable ignored) {
        }
    }

    public static void updateAllWidgetsAsync(Context context) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();
        runInBackground(() -> updateAllWidgets(appCtx));
    }

    public static void updateAllWidgets(Context context) {
        try {
            if (context == null) return;
            AppWidgetManager mgr = AppWidgetManager.getInstance(context);
            if (mgr == null) return;
            ComponentName cn = new ComponentName(context, FalakWidgetProvider.class);
            int[] ids = mgr.getAppWidgetIds(cn);
            if (ids != null && ids.length > 0) {
                for (int id : ids) {
                    updateAppWidgetSafe(context, mgr, id);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void updateAppWidgetSafe(Context context, AppWidgetManager mgr, int appWidgetId) {
        try {
            updateAppWidget(context, mgr, appWidgetId);
        } catch (Throwable ignored) {
        }
    }

    private static void scheduleExactRefreshAt(Context context, long triggerAtEpochMs) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(context, FalakWidgetProvider.class);
            i.setAction(ACTION_REFRESH);
            PendingIntent pi = PendingIntent.getBroadcast(
                    context, 1001, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            long minFuture = System.currentTimeMillis() + 5000L;
            long target = Math.max(minFuture, triggerAtEpochMs);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pi);
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pi);
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, target, pi);
            }
        } catch (Exception ignored) {
        }
    }

    private static void cancelRefresh(Context context) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(context, FalakWidgetProvider.class);
            i.setAction(ACTION_REFRESH);
            PendingIntent pi = PendingIntent.getBroadcast(
                    context, 1001, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.cancel(pi);
        } catch (Exception ignored) {
        }
    }

    private static JSONObject findDayInArray(JSONArray daysArr, String iso) {
        if (daysArr == null || iso == null) return null;
        for (int i = 0; i < daysArr.length(); i++) {
            JSONObject obj = daysArr.optJSONObject(i);
            if (obj != null && iso.equals(obj.optString("dateIso", ""))) {
                return obj;
            }
        }
        return null;
    }

    private static int parseHexColorSafe(String hex, int fallback) {
        if (hex == null || hex.isEmpty()) return fallback;
        try {
            return Color.parseColor(hex.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static int applyAlpha(int color, int alpha0to255) {
        int a = Math.max(0, Math.min(255, alpha0to255));
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color));
    }

    private static Bitmap buildWidgetBgBitmap(
            Context context, int widthDp, int heightDp,
            int bgColor, int opacityPct, int radiusDp,
            boolean borderOn, int borderColor, float borderWidthDp) {
        float density = Math.min(2.0f, context.getResources().getDisplayMetrics().density);
        int wPx = Math.max(120, Math.min(520, Math.round(Math.max(180, Math.min(360, widthDp)) * density)));
        int hPx = Math.max(80, Math.min(300, Math.round(Math.max(96, Math.min(220, heightDp)) * density)));

        Bitmap bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);

        float strokePx = borderOn ? Math.max(1f, borderWidthDp * density) : 0f;
        float halfStroke = strokePx * 0.5f;
        float rPx = Math.max(0f, radiusDp * density);

        RectF rect = new RectF(halfStroke, halfStroke, wPx - halfStroke, hPx - halfStroke);

        int alpha255 = Math.round((Math.max(0, Math.min(100, opacityPct)) / 100f) * 255f);
        Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(applyAlpha(bgColor, alpha255));
        canvas.drawRoundRect(rect, rPx, rPx, fillPaint);

        if (borderOn && strokePx > 0f) {
            Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(strokePx);
            strokePaint.setColor(applyAlpha(borderColor, 200));
            canvas.drawRoundRect(rect, rPx, rPx, strokePaint);
        }
        return bmp;
    }

    static void updateAppWidget(Context context, AppWidgetManager mgr, int appWidgetId) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String raw = prefs.getString(KEY_PAYLOAD, null);

        String location = "Sarang, Rembang";
        double latDeg = -(6.0 + 44.0 / 60.0);
        double lonDeg = 111.0 + 40.0 / 60.0;
        int tz = 7;
        String zonaStr = "WIB";
        boolean isWis = false;
        double korTotalHours = 0.0;
        int hijriCorr = 0;

        double hSubuh = -19.0;
        double hMaghrib = -(1.0 + 13.0 / 60.0);
        double hIsya = -18.0;
        int ihtSub = 120, ihtDzu = 120, ihtAsh = 120, ihtMag = 120, ihtIsy = 120;

        String agendaTitle = "";
        String agendaTime = "";
        String agendaDayLabel = "";
        String agendaDateIso = "";
        JSONArray upcomingAgendasArr = null;
        JSONArray daysArr = null;
        JSONObject rootJson = null;
        JSONObject styleObj = null;

        if (raw != null && !raw.isEmpty()) {
            try {
                rootJson = new JSONObject(raw);
                location = rootJson.optString("location", location);
                latDeg = rootJson.optDouble("latDeg", latDeg);
                lonDeg = rootJson.optDouble("lonDeg", lonDeg);
                tz = rootJson.optInt("tz", tz);
                zonaStr = rootJson.optString("zonaStr", tz == 7 ? "WIB" : (tz == 8 ? "WITA" : "WIT"));
                isWis = "wis".equals(rootJson.optString("mode", "zona"));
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

                agendaTitle = rootJson.optString("nearestAgendaTitle", "");
                agendaTime = rootJson.optString("nearestAgendaTime", "");
                agendaDayLabel = rootJson.optString("nearestAgendaDayLabel", "");
                agendaDateIso = rootJson.optString("nearestAgendaDateIso", "");
                upcomingAgendasArr = rootJson.optJSONArray("upcomingAgendas");
                daysArr = rootJson.optJSONArray("days");
                styleObj = rootJson.optJSONObject("widgetStyle");
            } catch (Exception ignored) {
            }
        }

        int bgColor = Color.parseColor("#0A261E");
        int opacityPct = 78;
        int radiusDp = 20;
        boolean borderOn = true;
        int borderColor = Color.parseColor("#EAC676");
        float borderWidthDp = 1.5f;
        String fontScaleStr = "normal";
        int primaryTextColor = Color.parseColor("#FFFFFF");
        int accentTextColor = Color.parseColor("#FDE68A");
        int secondaryTextColor = Color.parseColor("#D6EEE5");
        String layoutStyle = "columns";
        String dateFormat = "full";
        boolean showLocation = true;
        String prayer5Mode = "auto";
        String agendaMode = "always";
        int agendaCount = 1;
        boolean showDivider = true;
        boolean showRefresh = true;

        if (styleObj != null) {
            bgColor = parseHexColorSafe(styleObj.optString("bgColor", "#0A261E"), bgColor);
            opacityPct = styleObj.optInt("opacity", 78);
            radiusDp = styleObj.optInt("radius", 20);
            borderOn = styleObj.optBoolean("borderOn", true);
            borderColor = parseHexColorSafe(styleObj.optString("borderColor", "#EAC676"), borderColor);
            try {
                borderWidthDp = Float.parseFloat(styleObj.optString("borderWidth", "1.5"));
            } catch (Exception ignored) {
                borderWidthDp = 1.5f;
            }
            fontScaleStr = styleObj.optString("fontScale", "normal");
            primaryTextColor = parseHexColorSafe(styleObj.optString("primaryText", "#FFFFFF"), primaryTextColor);
            accentTextColor = parseHexColorSafe(styleObj.optString("accentText", "#FDE68A"), accentTextColor);
            secondaryTextColor = parseHexColorSafe(styleObj.optString("secondaryText", "#D6EEE5"), secondaryTextColor);
            layoutStyle = styleObj.optString("layoutStyle", "columns");
            dateFormat = styleObj.optString("dateFormat", "full");
            showLocation = styleObj.optBoolean("showLocation", true);
            prayer5Mode = styleObj.optString("prayer5Mode", "auto");
            agendaMode = styleObj.optString("agendaMode", "always");
            agendaCount = Math.max(1, Math.min(5, styleObj.optInt("agendaCount", 1)));
            showDivider = styleObj.optBoolean("showDivider", true);
            showRefresh = styleObj.optBoolean("showRefresh", true);
        }

        float scale = "small".equals(fontScaleStr) ? 0.86f : ("large".equals(fontScaleStr) ? 1.14f : 1.0f);
        String unitLabel = isWis ? "WIS" : zonaStr;

        Calendar mkNow = FalakMiniCalc.getCalendarForTz(tz);
        int tY = mkNow.get(Calendar.YEAR);
        int tM = mkNow.get(Calendar.MONTH) + 1;
        int tD = mkNow.get(Calendar.DAY_OF_MONTH);
        String todayIso = String.format(Locale.US, "%04d-%02d-%02d", tY, tM, tD);
        long todayStartMs = FalakMiniCalc.dayStartEpochMs(tY, tM, tD, tz);

        Calendar mkTom = FalakMiniCalc.getCalendarForTz(tz);
        mkTom.add(Calendar.DAY_OF_MONTH, 1);
        int tomY = mkTom.get(Calendar.YEAR);
        int tomM = mkTom.get(Calendar.MONTH) + 1;
        int tomD = mkTom.get(Calendar.DAY_OF_MONTH);
        String tomIso = String.format(Locale.US, "%04d-%02d-%02d", tomY, tomM, tomD);
        long tomStartMs = FalakMiniCalc.dayStartEpochMs(tomY, tomM, tomD, tz);

        String hijriStr = null;
        String masehiStr = null;
        int[] prayerSecs = new int[5];
        String[] prayerStrs = new String[5];
        boolean usedSyncedToday = false;

        JSONObject syncedToday = findDayInArray(daysArr, todayIso);
        if (syncedToday == null && rootJson != null && todayIso.equals(rootJson.optString("dateIso", ""))) {
            syncedToday = rootJson;
        }
        if (syncedToday != null) {
            korTotalHours = syncedToday.optDouble("korTotalHours", korTotalHours);
            hijriStr = syncedToday.optString("hijriStr", null);
            masehiStr = syncedToday.optString("masehiStr", null);
            prayerSecs[0] = syncedToday.optInt("subuhSec", 0);
            prayerSecs[1] = syncedToday.optInt("dzuhurSec", 0);
            prayerSecs[2] = syncedToday.optInt("asharSec", 0);
            prayerSecs[3] = syncedToday.optInt("maghribSec", 0);
            prayerSecs[4] = syncedToday.optInt("isyaSec", 0);
            prayerStrs[0] = syncedToday.optString("subuhStr", FalakMiniCalc.formatHHMM(prayerSecs[0], isWis, korTotalHours));
            prayerStrs[1] = syncedToday.optString("dzuhurStr", FalakMiniCalc.formatHHMM(prayerSecs[1], isWis, korTotalHours));
            prayerStrs[2] = syncedToday.optString("asharStr", FalakMiniCalc.formatHHMM(prayerSecs[2], isWis, korTotalHours));
            prayerStrs[3] = syncedToday.optString("maghribStr", FalakMiniCalc.formatHHMM(prayerSecs[3], isWis, korTotalHours));
            prayerStrs[4] = syncedToday.optString("isyaStr", FalakMiniCalc.formatHHMM(prayerSecs[4], isWis, korTotalHours));
            usedSyncedToday = (prayerSecs[1] > 0);
        }

        if (!usedSyncedToday) {
            FalakMiniCalc.DayData calc = FalakMiniCalc.computeForDate(
                    tY, tM, tD, latDeg, lonDeg, tz, hijriCorr,
                    hSubuh, hMaghrib, hIsya,
                    ihtSub, ihtDzu, ihtAsh, ihtMag, ihtIsy);
            hijriStr = calc.hijriStr;
            masehiStr = calc.masehiStr;
            korTotalHours = calc.korTotalHours;
            prayerSecs[0] = calc.subuhSec;
            prayerSecs[1] = calc.dzuhurSec;
            prayerSecs[2] = calc.asharSec;
            prayerSecs[3] = calc.maghribSec;
            prayerSecs[4] = calc.isyaSec;
            for (int i = 0; i < 5; i++) {
                prayerStrs[i] = FalakMiniCalc.formatHHMM(prayerSecs[i], isWis, korTotalHours);
            }
        }

        int tomSubuhSec;
        String tomSubuhStr;
        JSONObject syncedTom = findDayInArray(daysArr, tomIso);
        if (syncedTom != null && syncedTom.optInt("subuhSec", 0) > 0) {
            double tomKor = syncedTom.optDouble("korTotalHours", korTotalHours);
            tomSubuhSec = syncedTom.optInt("subuhSec", prayerSecs[0]);
            tomSubuhStr = syncedTom.optString("subuhStr", FalakMiniCalc.formatHHMM(tomSubuhSec, isWis, tomKor));
        } else {
            FalakMiniCalc.DayData calcTom = FalakMiniCalc.computeForDate(
                    tomY, tomM, tomD, latDeg, lonDeg, tz, hijriCorr,
                    hSubuh, hMaghrib, hIsya,
                    ihtSub, ihtDzu, ihtAsh, ihtMag, ihtIsy);
            tomSubuhSec = calcTom.subuhSec;
            tomSubuhStr = FalakMiniCalc.formatHHMM(tomSubuhSec, isWis, calcTom.korTotalHours);
        }

        long nowEpochMs = System.currentTimeMillis();
        String[] namesUpper = {"SUBUH", "DZUHUR", "ASHAR", "MAGHRIB", "ISYA'"};
        int nextIdx = -1;
        long nextPrayerEpochMs = 0L;

        for (int i = 0; i < 5; i++) {
            long candEpochMs = todayStartMs + prayerSecs[i] * 1000L;
            if (candEpochMs > nowEpochMs) {
                nextIdx = i;
                nextPrayerEpochMs = candEpochMs;
                break;
            }
        }

        String nextHeader;
        if (nextIdx == -1) {
            nextPrayerEpochMs = tomStartMs + tomSubuhSec * 1000L;
            nextHeader = "MENUJU SUBUH BESOK • " + tomSubuhStr;
        } else {
            nextHeader = "MENUJU " + namesUpper[nextIdx] + " • " + prayerStrs[nextIdx];
        }

        Bundle opts = mgr.getAppWidgetOptions(appWidgetId);
        int maxH = opts != null ? opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110) : 110;
        int minH = opts != null ? opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110) : 110;
        int minW = opts != null ? opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250) : 250;
        int effH = maxH > 0 ? maxH : minH;

        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_falak);

        try {
            Bitmap bgBmp = buildWidgetBgBitmap(context, Math.max(250, minW), Math.max(100, effH),
                    bgColor, opacityPct, radiusDp, borderOn, borderColor, borderWidthDp);
            if (bgBmp != null) {
                views.setImageViewBitmap(R.id.ivWidgetBg, bgBmp);
            }
        } catch (Throwable ignored) {
        }

        String tzIdToUse;
        String fmt12;
        String fmt24;
        if (isWis) {
            int wisOffsetMin = (int) Math.round((tz - korTotalHours) * 60.0);
            String sign = wisOffsetMin >= 0 ? "+" : "-";
            int absMin = Math.abs(wisOffsetMin);
            int offH = Math.min(23, absMin / 60);
            int offM = absMin % 60;
            tzIdToUse = String.format(Locale.US, "GMT%s%02d:%02d", sign, offH, offM);
            fmt12 = "hh:mm";
            fmt24 = "hh:mm";
        } else {
            tzIdToUse = (tz == 7) ? "Asia/Jakarta"
                    : (tz == 8 ? "Asia/Makassar"
                    : (tz == 9 ? "Asia/Jayapura" : String.format(Locale.US, "GMT%+03d:00", tz)));
            fmt12 = "HH:mm";
            fmt24 = "HH:mm";
        }

        views.setString(R.id.tcWidgetClock, "setTimeZone", tzIdToUse);
        views.setCharSequence(R.id.tcWidgetClock, "setFormat12Hour", fmt12);
        views.setCharSequence(R.id.tcWidgetClock, "setFormat24Hour", fmt24);
        views.setTextViewText(R.id.tvWidgetZone, unitLabel);

        views.setString(R.id.tcWidgetClockCentered, "setTimeZone", tzIdToUse);
        views.setCharSequence(R.id.tcWidgetClockCentered, "setFormat12Hour", fmt12);
        views.setCharSequence(R.id.tcWidgetClockCentered, "setFormat24Hour", fmt24);
        views.setTextViewText(R.id.tvWidgetZoneCentered, unitLabel);

        long remainingMs = Math.max(0L, nextPrayerEpochMs - nowEpochMs);
        long baseElapsed = SystemClock.elapsedRealtime() + remainingMs;

        views.setTextViewText(R.id.tvWidgetNextHeader, nextHeader);
        views.setChronometerCountDown(R.id.chrWidgetCountdown, true);
        views.setChronometer(R.id.chrWidgetCountdown, baseElapsed, "-%s", true);

        views.setTextViewText(R.id.tvWidgetNextHeaderCentered, nextHeader);
        views.setChronometerCountDown(R.id.chrWidgetCountdownCentered, true);
        views.setChronometer(R.id.chrWidgetCountdownCentered, baseElapsed, "-%s", true);

        if ("centered".equals(layoutStyle)) {
            views.setViewVisibility(R.id.boxTopColumns, View.GONE);
            views.setViewVisibility(R.id.boxTopCentered, View.VISIBLE);
        } else {
            views.setViewVisibility(R.id.boxTopColumns, View.VISIBLE);
            views.setViewVisibility(R.id.boxTopCentered, View.GONE);
        }

        long nextTransitionMs = Math.min(nextPrayerEpochMs + 1000L, tomStartMs + 2000L);
        scheduleExactRefreshAt(context, nextTransitionMs);

        views.setTextColor(R.id.tcWidgetClock, primaryTextColor);
        views.setTextColor(R.id.tcWidgetClockCentered, primaryTextColor);
        views.setTextColor(R.id.tvWidgetZone, accentTextColor);
        views.setTextColor(R.id.tvWidgetZoneCentered, accentTextColor);
        views.setTextColor(R.id.tvWidgetNextHeader, secondaryTextColor);
        views.setTextColor(R.id.tvWidgetNextHeaderCentered, secondaryTextColor);
        views.setTextColor(R.id.chrWidgetCountdown, accentTextColor);
        views.setTextColor(R.id.chrWidgetCountdownCentered, accentTextColor);

        views.setTextColor(R.id.tvWidgetLocation, primaryTextColor);
        views.setTextColor(R.id.tvWidgetDateCombined, secondaryTextColor);

        views.setTextColor(R.id.tvWSubuhLbl, secondaryTextColor);
        views.setTextColor(R.id.tvWDzuhurLbl, secondaryTextColor);
        views.setTextColor(R.id.tvWAsharLbl, secondaryTextColor);
        views.setTextColor(R.id.tvWMaghribLbl, secondaryTextColor);
        views.setTextColor(R.id.tvWIsyaLbl, secondaryTextColor);

        views.setTextColor(R.id.tvWSubuh, primaryTextColor);
        views.setTextColor(R.id.tvWDzuhur, primaryTextColor);
        views.setTextColor(R.id.tvWAshar, primaryTextColor);
        views.setTextColor(R.id.tvWMaghrib, primaryTextColor);
        views.setTextColor(R.id.tvWIsya, primaryTextColor);

        views.setTextColor(R.id.tvWidgetAgendaText, primaryTextColor);
        views.setTextColor(R.id.tvWidgetAgendaTag, accentTextColor);
        views.setTextColor(R.id.tvWidgetAgendaText2, primaryTextColor);
        views.setTextColor(R.id.tvWidgetAgendaTag2, accentTextColor);
        views.setTextColor(R.id.tvWidgetAgendaText3, primaryTextColor);
        views.setTextColor(R.id.tvWidgetAgendaTag3, accentTextColor);
        views.setTextColor(R.id.tvWidgetAgendaText4, primaryTextColor);
        views.setTextColor(R.id.tvWidgetAgendaTag4, accentTextColor);
        views.setTextColor(R.id.tvWidgetAgendaText5, primaryTextColor);
        views.setTextColor(R.id.tvWidgetAgendaTag5, accentTextColor);
        views.setTextColor(R.id.btnWidgetRefresh, accentTextColor);

        views.setTextViewTextSize(R.id.tcWidgetClock, TypedValue.COMPLEX_UNIT_SP, 34f * scale);
        views.setTextViewTextSize(R.id.tcWidgetClockCentered, TypedValue.COMPLEX_UNIT_SP, 34f * scale);
        views.setTextViewTextSize(R.id.tvWidgetZone, TypedValue.COMPLEX_UNIT_SP, 11.5f * scale);
        views.setTextViewTextSize(R.id.tvWidgetZoneCentered, TypedValue.COMPLEX_UNIT_SP, 11.5f * scale);
        views.setTextViewTextSize(R.id.tvWidgetNextHeader, TypedValue.COMPLEX_UNIT_SP, 10f * scale);
        views.setTextViewTextSize(R.id.tvWidgetNextHeaderCentered, TypedValue.COMPLEX_UNIT_SP, 10.5f * scale);
        views.setTextViewTextSize(R.id.chrWidgetCountdown, TypedValue.COMPLEX_UNIT_SP, 23f * scale);
        views.setTextViewTextSize(R.id.chrWidgetCountdownCentered, TypedValue.COMPLEX_UNIT_SP, 14f * scale);
        views.setTextViewTextSize(R.id.tvWidgetLocation, TypedValue.COMPLEX_UNIT_SP, 10.5f * scale);
        views.setTextViewTextSize(R.id.tvWidgetDateCombined, TypedValue.COMPLEX_UNIT_SP, 10f * scale);
        views.setTextViewTextSize(R.id.tvWSubuh, TypedValue.COMPLEX_UNIT_SP, 11f * scale);
        views.setTextViewTextSize(R.id.tvWDzuhur, TypedValue.COMPLEX_UNIT_SP, 11f * scale);
        views.setTextViewTextSize(R.id.tvWAshar, TypedValue.COMPLEX_UNIT_SP, 11f * scale);
        views.setTextViewTextSize(R.id.tvWMaghrib, TypedValue.COMPLEX_UNIT_SP, 11f * scale);
        views.setTextViewTextSize(R.id.tvWIsya, TypedValue.COMPLEX_UNIT_SP, 11f * scale);
        views.setTextViewTextSize(R.id.tvWidgetAgendaText, TypedValue.COMPLEX_UNIT_SP, 10.5f * scale);
        views.setTextViewTextSize(R.id.tvWidgetAgendaText2, TypedValue.COMPLEX_UNIT_SP, 10.5f * scale);
        views.setTextViewTextSize(R.id.tvWidgetAgendaText3, TypedValue.COMPLEX_UNIT_SP, 10.5f * scale);
        views.setTextViewTextSize(R.id.tvWidgetAgendaText4, TypedValue.COMPLEX_UNIT_SP, 10.5f * scale);
        views.setTextViewTextSize(R.id.tvWidgetAgendaText5, TypedValue.COMPLEX_UNIT_SP, 10.5f * scale);

        views.setInt(R.id.vWidgetDivider, "setBackgroundColor", applyAlpha(borderColor, 110));
        views.setViewVisibility(R.id.vWidgetDivider, showDivider ? View.VISIBLE : View.GONE);

        views.setTextViewText(R.id.tvWSubuh, prayerStrs[0]);
        views.setTextViewText(R.id.tvWDzuhur, prayerStrs[1]);
        views.setTextViewText(R.id.tvWAshar, prayerStrs[2]);
        views.setTextViewText(R.id.tvWMaghrib, prayerStrs[3]);
        views.setTextViewText(R.id.tvWIsya, prayerStrs[4]);

        views.setTextViewText(R.id.tvWidgetLocation, location);
        views.setViewVisibility(R.id.ivWidgetPin, showLocation ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.tvWidgetLocation, showLocation ? View.VISIBLE : View.GONE);

        String shortM = FalakMiniCalc.shortenMasehi(masehiStr);
        String shortH = FalakMiniCalc.shortenHijri(hijriStr);
        String combinedDate;
        if ("hijri".equals(dateFormat)) {
            combinedDate = shortH;
        } else if ("masehi".equals(dateFormat)) {
            combinedDate = shortM;
        } else {
            combinedDate = shortM + " • " + shortH;
        }
        views.setTextViewText(R.id.tvWidgetDateCombined, combinedDate);

        boolean hideDateBySetting = "hide".equals(dateFormat);
        boolean hideDateByWidth = (minW > 0 && minW < 210 && showLocation);
        views.setViewVisibility(R.id.tvWidgetDateCombined, (hideDateBySetting || hideDateByWidth) ? View.GONE : View.VISIBLE);
        views.setViewVisibility(R.id.boxWidgetMetaRow, (!showLocation && hideDateBySetting) ? View.GONE : View.VISIBLE);

        String[] validTitles = new String[5];
        String[] validTags = new String[5];
        int validAgendaCount = 0;

        if (upcomingAgendasArr != null) {
            for (int k = 0; k < upcomingAgendasArr.length() && validAgendaCount < 5; k++) {
                JSONObject agObj = upcomingAgendasArr.optJSONObject(k);
                if (agObj == null) continue;
                String t = agObj.optString("title", "").trim();
                String tm = agObj.optString("time", "").trim();
                String dIso = agObj.optString("dateIso", "").trim();
                String dLbl = agObj.optString("dayLabel", "").trim();
                if (!t.isEmpty() && (dIso.isEmpty() || dIso.compareTo(todayIso) >= 0)) {
                    validTitles[validAgendaCount] = !tm.isEmpty() ? (tm + " • " + t) : t;
                    validTags[validAgendaCount] = dLbl;
                    validAgendaCount++;
                }
            }
        }
        if (validAgendaCount == 0 && agendaTitle != null && !agendaTitle.isEmpty()
                && (agendaDateIso == null || agendaDateIso.isEmpty() || agendaDateIso.compareTo(todayIso) >= 0)) {
            validTitles[0] = (agendaTime != null && !agendaTime.isEmpty())
                    ? (agendaTime + " • " + agendaTitle)
                    : agendaTitle;
            validTags[0] = agendaDayLabel != null ? agendaDayLabel : "";
            validAgendaCount = 1;
        }

        boolean agendaStillValid = (validAgendaCount > 0);
        if (agendaStillValid) {
            views.setTextViewText(R.id.tvWidgetAgendaText, validTitles[0]);
            views.setTextViewText(R.id.tvWidgetAgendaTag, validTags[0]);
        } else {
            views.setTextViewText(R.id.tvWidgetAgendaText, "Belum ada agenda terdekat");
            views.setTextViewText(R.id.tvWidgetAgendaTag, "");
        }

        views.setViewVisibility(R.id.btnWidgetRefresh, showRefresh ? View.VISIBLE : View.GONE);

        boolean showPrayer5;
        if ("show".equals(prayer5Mode)) {
            showPrayer5 = true;
        } else if ("hide".equals(prayer5Mode)) {
            showPrayer5 = false;
        } else {
            showPrayer5 = (effH >= 150);
        }

        boolean showAgendaBox;
        if ("hide".equals(agendaMode)) {
            showAgendaBox = false;
        } else if ("if_any".equals(agendaMode)) {
            showAgendaBox = agendaStillValid;
        } else {
            showAgendaBox = !(effH > 0 && effH < 88);
        }

        views.setViewVisibility(R.id.boxWidgetPrayerRow5, showPrayer5 ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.boxWidgetAgenda, showAgendaBox ? View.VISIBLE : View.GONE);

        int[] extraBoxIds = {R.id.boxWidgetAgenda2, R.id.boxWidgetAgenda3, R.id.boxWidgetAgenda4, R.id.boxWidgetAgenda5};
        int[] extraTxtIds = {R.id.tvWidgetAgendaText2, R.id.tvWidgetAgendaText3, R.id.tvWidgetAgendaText4, R.id.tvWidgetAgendaText5};
        int[] extraTagIds = {R.id.tvWidgetAgendaTag2, R.id.tvWidgetAgendaTag3, R.id.tvWidgetAgendaTag4, R.id.tvWidgetAgendaTag5};
        int[] extraReqCodes = {2012, 2013, 2014, 2015};
        int targetRows = Math.min(agendaCount, validAgendaCount);

        for (int idx = 0; idx < 4; idx++) {
            int rowSlot = idx + 1;
            if (showAgendaBox && rowSlot < targetRows && validTitles[rowSlot] != null) {
                views.setTextViewText(extraTxtIds[idx], validTitles[rowSlot]);
                views.setTextViewText(extraTagIds[idx], validTags[rowSlot] != null ? validTags[rowSlot] : "");
                views.setViewVisibility(extraBoxIds[idx], View.VISIBLE);
                views.setOnClickPendingIntent(extraBoxIds[idx], makeOpenTabIntent(context, "agenda", extraReqCodes[idx]));
            } else {
                views.setViewVisibility(extraBoxIds[idx], View.GONE);
            }
        }

        views.setOnClickPendingIntent(R.id.widgetRoot, makeOpenTabIntent(context, "kalender", 2001));
        views.setOnClickPendingIntent(R.id.boxWidgetClock, makeOpenTabIntent(context, "kalender", 2002));
        views.setOnClickPendingIntent(R.id.boxWidgetClockCentered, makeOpenTabIntent(context, "kalender", 2007));
        views.setOnClickPendingIntent(R.id.boxWidgetPrayer, makeOpenTabIntent(context, "sholat", 2003));
        views.setOnClickPendingIntent(R.id.boxWidgetPrayerCentered, makeOpenTabIntent(context, "sholat", 2008));
        views.setOnClickPendingIntent(R.id.boxWidgetPrayerRow5, makeOpenTabIntent(context, "sholat", 2006));
        views.setOnClickPendingIntent(R.id.boxWidgetAgenda, makeOpenTabIntent(context, "agenda", 2004));

        Intent refreshIntent = new Intent(context, FalakWidgetProvider.class);
        refreshIntent.setAction(ACTION_REFRESH);
        PendingIntent refreshPi = PendingIntent.getBroadcast(
                context, 2005, refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.btnWidgetRefresh, refreshPi);

        mgr.updateAppWidget(appWidgetId, views);
    }

    private static PendingIntent makeOpenTabIntent(Context context, String tabId, int reqCode) {
        Intent i = new Intent(context, MainActivity.class);
        i.putExtra(EXTRA_OPEN_TAB, tabId);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(
                context, reqCode, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
