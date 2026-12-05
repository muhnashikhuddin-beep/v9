package com.kalender.falak;

import android.content.Context;
import android.database.Cursor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class PrayerSoundPlayer {

    private static final String SOUNDS_DIR = "custom_sounds";
    private static final long MAX_AUDIO_BYTES = 25L * 1024L * 1024L;
    private static final Object PLAYER_LOCK = new Object();
    private static final AtomicInteger PLAY_GEN = new AtomicInteger(0);
    private static final ExecutorService AUDIO_EXEC = Executors.newSingleThreadExecutor();
    private static MediaPlayer activePlayer = null;

    public static File getSoundsDir(Context context) {
        File dir = new File(context.getFilesDir(), SOUNDS_DIR);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    public static String listCustomTonesJson(Context context) {
        JSONArray arr = new JSONArray();
        try {
            File dir = getSoundsDir(context);
            File[] files = dir.listFiles();
            if (files != null) {
                Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
                for (File f : files) {
                    if (f.isFile() && f.length() > 0) {
                        JSONObject o = new JSONObject();
                        o.put("id", "custom:" + f.getName());
                        o.put("fileName", f.getName());
                        o.put("label", f.getName());
                        arr.put(o);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return arr.toString();
    }

    public static String importToneFromUri(Context context, Uri uri) {
        if (uri == null || context == null) return null;
        try {
            String rawName = null;
            try (Cursor cursor = context.getContentResolver().query(uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0) rawName = cursor.getString(idx);
                }
            } catch (Throwable ignored) {
            }
            if (rawName == null || rawName.trim().isEmpty()) {
                rawName = "nada_" + System.currentTimeMillis() + ".mp3";
            }
            String safeName = rawName.replaceAll("[^a-zA-Z0-9._ -]", "_").trim();
            if (safeName.isEmpty()) safeName = "nada_" + System.currentTimeMillis() + ".mp3";
            if (!safeName.contains(".")) safeName = safeName + ".mp3";

            File out = new File(getSoundsDir(context), safeName);
            long totalRead = 0L;
            try (InputStream is = context.getContentResolver().openInputStream(uri);
                 FileOutputStream fos = new FileOutputStream(out)) {
                if (is == null) return null;
                byte[] buf = new byte[16384];
                int n;
                while ((n = is.read(buf)) > 0) {
                    totalRead += n;
                    if (totalRead > MAX_AUDIO_BYTES) {
                        break;
                    }
                    fos.write(buf, 0, n);
                }
                fos.flush();
            }
            if (totalRead <= 0L || totalRead > MAX_AUDIO_BYTES) {
                try { out.delete(); } catch (Throwable ignored) {}
                return null;
            }
            return safeName;
        } catch (Throwable e) {
            return null;
        }
    }

    public static boolean deleteCustomTone(Context context, String fileName) {
        if (fileName == null || fileName.trim().isEmpty()) return false;
        try {
            String clean = new File(fileName).getName();
            File f = new File(getSoundsDir(context), clean);
            return f.exists() && f.delete();
        } catch (Throwable e) {
            return false;
        }
    }

    private static void releasePlayerSafe(MediaPlayer mp) {
        if (mp == null) return;
        try {
            if (mp.isPlaying()) mp.stop();
        } catch (Throwable ignored) {
        }
        try {
            mp.reset();
        } catch (Throwable ignored) {
        }
        try {
            mp.release();
        } catch (Throwable ignored) {
        }
    }

    public static void stop() {
        PLAY_GEN.incrementAndGet();
        final MediaPlayer old;
        synchronized (PLAYER_LOCK) {
            old = activePlayer;
            activePlayer = null;
        }
        if (old != null) {
            AUDIO_EXEC.execute(() -> releasePlayerSafe(old));
        }
    }

    private static void vibrateBrief(Context context) {
        try {
            Vibrator v = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(600, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                v.vibrate(600);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void playTone(Context context, String toneId, boolean isPreview) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();
        final int myGen = PLAY_GEN.incrementAndGet();

        final MediaPlayer prev;
        synchronized (PLAYER_LOCK) {
            prev = activePlayer;
            activePlayer = null;
        }

        AUDIO_EXEC.execute(() -> {
            if (prev != null) {
                releasePlayerSafe(prev);
            }
            if (PLAY_GEN.get() != myGen) return;

            if ("silent".equals(toneId)) {
                if (!isPreview) vibrateBrief(appCtx);
                return;
            }

            MediaPlayer mp = null;
            try {
                mp = new MediaPlayer();
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build();
                mp.setAudioAttributes(attrs);

                boolean sourceSet = false;
                if (toneId != null && toneId.startsWith("custom:")) {
                    String clean = new File(toneId.substring(7)).getName();
                    File f = new File(getSoundsDir(appCtx), clean);
                    if (f.exists() && f.isFile() && f.length() > 0) {
                        mp.setDataSource(f.getAbsolutePath());
                        sourceSet = true;
                    }
                }

                if (!sourceSet) {
                    Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                    if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
                    if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
                    if (uri != null) {
                        mp.setDataSource(appCtx, uri);
                        sourceSet = true;
                    }
                }

                if (!sourceSet) {
                    releasePlayerSafe(mp);
                    if (!isPreview) vibrateBrief(appCtx);
                    return;
                }

                final MediaPlayer finalMp = mp;
                synchronized (PLAYER_LOCK) {
                    if (PLAY_GEN.get() != myGen) {
                        releasePlayerSafe(finalMp);
                        return;
                    }
                    activePlayer = finalMp;
                }

                finalMp.setLooping(false);
                finalMp.setOnPreparedListener(player -> {
                    if (PLAY_GEN.get() != myGen) {
                        AUDIO_EXEC.execute(() -> releasePlayerSafe(player));
                        return;
                    }
                    try {
                        player.start();
                    } catch (Throwable ignored) {
                        stop();
                    }
                });
                finalMp.setOnCompletionListener(player -> {
                    if (PLAY_GEN.get() == myGen) {
                        stop();
                    }
                });
                finalMp.setOnErrorListener((player, what, extra) -> {
                    if (PLAY_GEN.get() == myGen) {
                        stop();
                    } else {
                        AUDIO_EXEC.execute(() -> releasePlayerSafe(player));
                    }
                    return true;
                });
                finalMp.prepareAsync();
            } catch (Throwable e) {
                if (mp != null) releasePlayerSafe(mp);
                synchronized (PLAYER_LOCK) {
                    if (activePlayer == mp) activePlayer = null;
                }
                if (!isPreview) vibrateBrief(appCtx);
            }
        });
    }
}
