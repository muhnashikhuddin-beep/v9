package com.kalender.falak;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;

public class PrayerAlarmScheduler {

    public static final String KEY_NOTIF_CONFIG = "prayer_notif_config_json";
    public static final int REQ_PRAYER_ALARM = 4101;

    private static final String[] KEYS = {"imsak", "subuh", "dzuhur", "ashar", "maghrib", "isya"};
    private static final String[] LABELS = {"Imsak", "Subuh", "Dzuhur", "Ashar", "Maghrib", "Isya'"};

    public static void cancelAlarm(Context context) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(context, PrayerAlarmReceiver.class);
            i.setAction(PrayerAlarmReceiver.ACTION_PRAYER_ALARM);
            PendingIntent pi = PendingIntent.getBroadcast(
                    context, REQ_PRAYER_ALARM, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.cancel(pi);
        } catch (Exception ignored) {
        }
    }

    public static void scheduleNextAlarm(Context context) {
        try {
            SharedPreferences prefs = context.getSharedPreferences(FalakWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE);
            String cfgRaw = prefs.getString(KEY_NOTIF_CONFIG, null);
            if (cfgRaw == null || cfgRaw.isEmpty()) {
                cancelAlarm(context);
                return;
            }
            JSONObject cfg = new JSONObject(cfgRaw);
            if (!cfg.optBoolean("enabled", false)) {
                cancelAlarm(context);
                return;
            }
            JSONObject prayersObj = cfg.optJSONObject("prayers");

            String rawPayload = prefs.getString(FalakWidgetProvider.KEY_PAYLOAD, null);
            String location = "Sarang, Rembang";
            double latDeg = -(6.0 + 44.0 / 60.0);
            double lonDeg = 111.0 + 40.0 / 60.0;
            int tz = 7;
            String zonaStr = "WIB";
            boolean isWis = false;
            int hijriCorr = 0;
            double hSubuh = -19.0;
            double hMaghrib = -(1.0 + 13.0 / 60.0);
            double hIsya = -18.0;
            int ihtSub = 120, ihtDzu = 120, ihtAsh = 120, ihtMag = 120, ihtIsy = 120;
            JSONArray daysArr = null;

            if (rawPayload != null && !rawPayload.isEmpty()) {
                try {
                    JSONObject j = new JSONObject(rawPayload);
                    location = j.optString("location", location);
                    latDeg = j.optDouble("latDeg", latDeg);
                    lonDeg = j.optDouble("lonDeg", lonDeg);
                    tz = j.optInt("tz", tz);
                    zonaStr = j.optString("zonaStr", tz == 7 ? "WIB" : (tz == 8 ? "WITA" : "WIT"));
                    isWis = "wis".equals(j.optString("mode", "zona"));
                    hijriCorr = j.optInt("hijriCorr", 0);
                    hSubuh = j.optDouble("hSubuh", hSubuh);
                    hMaghrib = j.optDouble("hMaghrib", hMaghrib);
                    hIsya = j.optDouble("hIsya", hIsya);
                    ihtSub = j.optInt("ihtSub", 120);
                    ihtDzu = j.optInt("ihtDzu", 120);
                    ihtAsh = j.optInt("ihtAsh", 120);
                    ihtMag = j.optInt("ihtMag", 120);
                    ihtIsy = j.optInt("ihtIsy", 120);
                    daysArr = j.optJSONArray("days");
                } catch (Exception ignored) {
                }
            }

            String unitLabel = isWis ? "WIS" : zonaStr;
            long nowMs = System.currentTimeMillis();
            long thresholdMs = nowMs + 5000L;

            long bestEpochMs = Long.MAX_VALUE;
            String bestKey = null;
            String bestLabel = null;
            String bestTimeStr = null;
            String bestToneId = "default";

            for (int dayOff = 0; dayOff <= 1; dayOff++) {
                Calendar cDay = FalakMiniCalc.getCalendarForTz(tz);
                if (dayOff != 0) cDay.add(Calendar.DAY_OF_MONTH, dayOff);
                int dY = cDay.get(Calendar.YEAR);
                int dM = cDay.get(Calendar.MONTH) + 1;
                int dD = cDay.get(Calendar.DAY_OF_MONTH);
                String iso = String.format(Locale.US, "%04d-%02d-%02d", dY, dM, dD);
                long dayStartMs = FalakMiniCalc.dayStartEpochMs(dY, dM, dD, tz);

                int[] secs = new int[6];
                String[] strs = new String[6];
                boolean matched = false;

                if (daysArr != null) {
                    for (int k = 0; k < daysArr.length(); k++) {
                        JSONObject dObj = daysArr.optJSONObject(k);
                        if (dObj != null && iso.equals(dObj.optString("dateIso", ""))) {
                            double korH = dObj.optDouble("korTotalHours", 0.0);
                            secs[0] = dObj.optInt("imsakSec", 0);
                            secs[1] = dObj.optInt("subuhSec", 0);
                            secs[2] = dObj.optInt("dzuhurSec", 0);
                            secs[3] = dObj.optInt("asharSec", 0);
                            secs[4] = dObj.optInt("maghribSec", 0);
                            secs[5] = dObj.optInt("isyaSec", 0);
                            strs[0] = dObj.optString("imsakStr", FalakMiniCalc.formatHHMM(secs[0], isWis, korH));
                            strs[1] = dObj.optString("subuhStr", FalakMiniCalc.formatHHMM(secs[1], isWis, korH));
                            strs[2] = dObj.optString("dzuhurStr", FalakMiniCalc.formatHHMM(secs[2], isWis, korH));
                            strs[3] = dObj.optString("asharStr", FalakMiniCalc.formatHHMM(secs[3], isWis, korH));
                            strs[4] = dObj.optString("maghribStr", FalakMiniCalc.formatHHMM(secs[4], isWis, korH));
                            strs[5] = dObj.optString("isyaStr", FalakMiniCalc.formatHHMM(secs[5], isWis, korH));
                            matched = (secs[2] > 0);
                            break;
                        }
                    }
                }

                if (!matched) {
                    FalakMiniCalc.DayData calc = FalakMiniCalc.computeForDate(
                            dY, dM, dD, latDeg, lonDeg, tz, hijriCorr,
                            hSubuh, hMaghrib, hIsya,
                            ihtSub, ihtDzu, ihtAsh, ihtMag, ihtIsy);
                    secs[0] = calc.imsakSec;
                    secs[1] = calc.subuhSec;
                    secs[2] = calc.dzuhurSec;
                    secs[3] = calc.asharSec;
                    secs[4] = calc.maghribSec;
                    secs[5] = calc.isyaSec;
                    for (int idx = 0; idx < 6; idx++) {
                        strs[idx] = FalakMiniCalc.formatHHMM(secs[idx], isWis, calc.korTotalHours);
                    }
                }

                for (int idx = 0; idx < 6; idx++) {
                    String pKey = KEYS[idx];
                    boolean isOn = true;
                    String toneId = "default";
                    if (prayersObj != null) {
                        JSONObject pCfg = prayersObj.optJSONObject(pKey);
                        if (pCfg != null) {
                            isOn = pCfg.optBoolean("on", true);
                            toneId = pCfg.optString("tone", "default");
                        }
                    }
                    if (!isOn) continue;
                    long epochMs = dayStartMs + secs[idx] * 1000L;
                    if (epochMs > thresholdMs && epochMs < bestEpochMs) {
                        bestEpochMs = epochMs;
                        bestKey = pKey;
                        bestLabel = LABELS[idx];
                        bestTimeStr = strs[idx] + " " + unitLabel;
                        bestToneId = toneId;
                    }
                }
            }

            if (bestKey == null || bestEpochMs == Long.MAX_VALUE) {
                cancelAlarm(context);
                return;
            }

            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;

            Intent intent = new Intent(context, PrayerAlarmReceiver.class);
            intent.setAction(PrayerAlarmReceiver.ACTION_PRAYER_ALARM);
            intent.putExtra("prayerKey", bestKey);
            intent.putExtra("prayerName", bestLabel);
            intent.putExtra("timeStr", bestTimeStr);
            intent.putExtra("location", location);
            intent.putExtra("toneId", bestToneId);

            PendingIntent pi = PendingIntent.getBroadcast(
                    context, REQ_PRAYER_ALARM, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, bestEpochMs, pi);
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, bestEpochMs, pi);
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, bestEpochMs, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, bestEpochMs, pi);
            }
        } catch (Exception ignored) {
        }
    }
}
