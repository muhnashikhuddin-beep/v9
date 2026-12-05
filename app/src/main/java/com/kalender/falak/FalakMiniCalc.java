package com.kalender.falak;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

public class FalakMiniCalc {

    private static final double D2R = Math.PI / 180.0;
    private static final double R2D = 180.0 / Math.PI;

    private static final String[] HARI = {"Ahad", "Senin", "Selasa", "Rabu", "Kamis", "Jum'at", "Sabtu"};
    private static final String[] PASARAN = {"Legi", "Pahing", "Pon", "Wage", "Kliwon"};
    private static final String[] BLN_SHORT = {"", "Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des"};
    private static final String[] BLN_HIJRI = {
            "", "Muharram", "Shafar", "Rabi'ul Awwal", "Rabi'ul Akhir",
            "Jumadil Ula", "Jumadil Akhirah", "Rajab", "Sya'ban",
            "Ramadhan", "Syawal", "Dzulqa'dah", "Dzulhijjah"
    };

    public static class DayData {
        public String dateIso;
        public String masehiStr;
        public String masehiShortStr;
        public String hijriStr;
        public double korTotalHours;
        public int imsakSec;
        public int subuhSec;
        public int dzuhurSec;
        public int asharSec;
        public int maghribSec;
        public int isyaSec;
    }

    private static double sinD(double d) { return Math.sin(d * D2R); }
    private static double cosD(double d) { return Math.cos(d * D2R); }
    private static double tanD(double d) { return Math.tan(d * D2R); }
    private static double asinD(double x) { return Math.asin(Math.max(-1.0, Math.min(1.0, x))) * R2D; }

    public static TimeZone getTimeZoneForOffset(int tz) {
        if (tz == 7) return TimeZone.getTimeZone("GMT+07:00");
        if (tz == 8) return TimeZone.getTimeZone("GMT+08:00");
        if (tz == 9) return TimeZone.getTimeZone("GMT+09:00");
        return TimeZone.getTimeZone(String.format(Locale.US, "GMT%+03d:00", tz));
    }

    public static Calendar getCalendarForTz(int tz) {
        return Calendar.getInstance(getTimeZoneForOffset(tz));
    }

    public static long dayStartEpochMs(int gY, int gM, int gD, int tz) {
        Calendar cal = Calendar.getInstance(getTimeZoneForOffset(tz));
        cal.set(Calendar.YEAR, gY);
        cal.set(Calendar.MONTH, gM - 1);
        cal.set(Calendar.DAY_OF_MONTH, gD);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    public static long gregToJD(int y, int m, int d) {
        int a = (14 - m) / 12;
        int y2 = y + 4800 - a;
        int m2 = m + 12 * a - 3;
        return d + (153 * m2 + 2) / 5 + 365L * y2 + y2 / 4 - y2 / 100 + y2 / 400 - 32045;
    }

    public static String getTodayIso() {
        return getDateIsoOffset(7, 0);
    }

    public static String getDateIsoOffset(int tz, int offsetDays) {
        Calendar cal = getCalendarForTz(tz);
        if (offsetDays != 0) cal.add(Calendar.DAY_OF_MONTH, offsetDays);
        return String.format(Locale.US, "%04d-%02d-%02d",
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH));
    }

    private static String tabularHijriStr(long jdInt) {
        long l = jdInt - 1948440 + 10632;
        long n = (l - 1) / 10631;
        l = l - 10631 * n + 354;
        long j = ((10985 - l) / 5316) * ((50 * l) / 17719) + (l / 5670) * ((43 * l) / 15238);
        l = l - ((30 - j) / 15) * ((17719 * j) / 50) - (j / 16) * ((15238 * j) / 43) + 29;
        int hm = (int) ((24 * l) / 709);
        int hd = (int) (l - (709 * hm) / 24);
        int hy = (int) (30 * n + j - 30);
        if (hm < 1) hm = 1;
        if (hm > 12) hm = 12;
        return hd + " " + BLN_HIJRI[hm] + " " + hy + " H";
    }

    private static double sudutWaktuPM(double hDeg, double pDeg, double dDeg) {
        double den = cosD(pDeg) * cosD(dDeg);
        double term1 = Math.abs(den) > 1e-12 ? (sinD(hDeg) / den) : 0.0;
        double cosT = Math.max(-1.0, Math.min(1.0, term1 - tanD(pDeg) * tanD(dDeg)));
        return (Math.acos(cosT) * R2D) / 15.0;
    }

    public static DayData computeToday(
            double latDeg, double lonDeg, int tz, int hijriCorr,
            double hSubuh, double hMaghrib, double hIsya,
            int ihtSub, int ihtDzu, int ihtAsh, int ihtMag, int ihtIsy) {
        return computeOffset(0, latDeg, lonDeg, tz, hijriCorr,
                hSubuh, hMaghrib, hIsya, ihtSub, ihtDzu, ihtAsh, ihtMag, ihtIsy);
    }

    public static DayData computeOffset(
            int offsetDays,
            double latDeg, double lonDeg, int tz, int hijriCorr,
            double hSubuh, double hMaghrib, double hIsya,
            int ihtSub, int ihtDzu, int ihtAsh, int ihtMag, int ihtIsy) {
        Calendar cal = getCalendarForTz(tz);
        if (offsetDays != 0) cal.add(Calendar.DAY_OF_MONTH, offsetDays);
        return computeForDate(
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH),
                latDeg, lonDeg, tz, hijriCorr,
                hSubuh, hMaghrib, hIsya,
                ihtSub, ihtDzu, ihtAsh, ihtMag, ihtIsy);
    }

    public static DayData computeForDate(
            int gY, int gM, int gD,
            double latDeg, double lonDeg, int tz, int hijriCorr,
            double hSubuh, double hMaghrib, double hIsya,
            int ihtSub, int ihtDzu, int ihtAsh, int ihtMag, int ihtIsy) {

        long jdDay = gregToJD(gY, gM, gD);
        double jdUTMidday = (jdDay - 0.5) + ((12.0 - tz) / 24.0);
        double T = (jdUTMidday - 2451545.0) / 36525.0;

        double L0 = ((280.46646 + T * (36000.76983 + 0.0003032 * T)) % 360.0 + 360.0) % 360.0;
        double M = ((357.52911 + T * (35999.05029 - 0.0001537 * T)) % 360.0 + 360.0) % 360.0;
        double eOrb = 0.016708634 - T * (0.000042037 + 0.0000001267 * T);
        double C = sinD(M) * (1.914602 - T * (0.004817 + 0.000014 * T))
                + sinD(2 * M) * (0.019993 - 0.000101 * T)
                + sinD(3 * M) * 0.000289;
        double trueLon = ((L0 + C) % 360.0 + 360.0) % 360.0;
        double omega = 125.04 - 1934.136 * T;
        double appLon = ((trueLon - 0.00569 - 0.00478 * sinD(omega)) % 360.0 + 360.0) % 360.0;
        double eps0 = 23.0 + (26.0 + (21.448 - T * (46.8150 + T * (0.00059 - T * 0.001813))) / 60.0) / 60.0;
        double eps = eps0 + 0.00256 * cosD(omega);
        double D_deg = asinD(sinD(eps) * sinD(appLon));

        double yVar = Math.pow(tanD(eps / 2.0), 2);
        double eotRad = yVar * sinD(2 * L0)
                - 2 * eOrb * sinD(M)
                + 4 * eOrb * yVar * sinD(M) * cosD(2 * L0)
                - 0.5 * yVar * yVar * sinD(4 * L0)
                - 1.25 * eOrb * eOrb * sinD(2 * M);
        double eotHours = ((eotRad * R2D) * 4.0) / 60.0;

        double lonDaerah = tz * 15.0;
        double korBujurHours = (lonDaerah - lonDeg) / 15.0;
        double korTotalHours = -eotHours + korBujurHours;
        double mpHours = 12.0 + korTotalHours;

        double cotAshar = tanD(Math.abs(latDeg - D_deg)) + 1.0;
        double hAshar = Math.atan(1.0 / cotAshar) * R2D;

        double tSubuhPagi = 12.0 - sudutWaktuPM(hSubuh, latDeg, D_deg);
        double tAsharPM = sudutWaktuPM(hAshar, latDeg, D_deg);
        double tMaghribPM = sudutWaktuPM(hMaghrib, latDeg, D_deg);
        double tIsyaPM = sudutWaktuPM(hIsya, latDeg, D_deg);

        int dow = (int) (((jdDay + 1) % 7 + 7) % 7);
        int pas = (int) (((jdDay % 5) + 5) % 5);

        DayData out = new DayData();
        out.dateIso = String.format(Locale.US, "%04d-%02d-%02d", gY, gM, gD);
        out.masehiStr = HARI[dow] + " " + PASARAN[pas] + ", " + gD + " " + BLN_SHORT[gM] + " " + gY;
        out.masehiShortStr = HARI[dow] + " " + PASARAN[pas] + ", " + gD + " " + BLN_SHORT[gM];
        out.hijriStr = tabularHijriStr(jdDay + hijriCorr);
        out.korTotalHours = korTotalHours;

        int wIstRaw = (int) Math.round(mpHours * 3600.0);
        out.subuhSec = (int) Math.round((tSubuhPagi + korTotalHours) * 3600.0) + ihtSub;
        out.imsakSec = out.subuhSec - 600;
        out.dzuhurSec = wIstRaw + ihtDzu;
        out.asharSec = wIstRaw + (int) Math.round(tAsharPM * 3600.0) + ihtAsh;
        out.maghribSec = wIstRaw + (int) Math.round(tMaghribPM * 3600.0) + ihtMag;
        out.isyaSec = wIstRaw + (int) Math.round(tIsyaPM * 3600.0) + ihtIsy;
        return out;
    }

    public static String formatHHMM(int sec, boolean isWis, double korTotalHours) {
        if (isWis) {
            int wisSec = (int) Math.round(sec - korTotalHours * 3600.0);
            int mod12 = 12 * 3600;
            int sNorm = ((wisSec % mod12) + mod12) % mod12;
            int h12 = sNorm / 3600;
            if (h12 == 0) h12 = 12;
            int m12 = (sNorm % 3600) / 60;
            return String.format(Locale.US, "%02d:%02d", h12, m12);
        }
        int sNorm = ((sec % 86400) + 86400) % 86400;
        int hh = sNorm / 3600;
        int mm = (sNorm % 3600) / 60;
        return String.format(Locale.US, "%02d:%02d", hh, mm);
    }

    public static String shortenMasehi(String masehiStr) {
        if (masehiStr == null) return "";
        return masehiStr.replaceAll("\\s+\\d{4}(\\s+M)?$", "").trim();
    }

    public static String shortenHijri(String hijriStr) {
        if (hijriStr == null) return "";
        return hijriStr
                .replace("Jumadil Akhirah", "Jum. Akhirah")
                .replace("Jumadil Ula", "Jum. Ula")
                .replace("Rabi'ul Awwal", "Rab. Awwal")
                .replace("Rabi'ul Akhir", "Rab. Akhir");
    }
}
