package com.abd.ytmusic;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.os.Handler;
import android.os.Looper;

/**
 * Manages real Android Equalizer, BassBoost, and Sleep Timer state.
 * Safe against devices that restrict audio effects sessions.
 */
public class AudioEffectsManager {

    private static final String PREFS = "yt_music_audio_fx";
    private static final String KEY_BASS = "bass_strength";
    private static final String KEY_PRESET = "eq_preset";
    private static final String KEY_BAND_PREFIX = "eq_band_";

    public interface SleepTimerListener {
        void onTick(long remainingMs);
        void onFinished();
    }

    private static AudioEffectsManager instance;
    private final SharedPreferences prefs;
    private Equalizer equalizer;
    private BassBoost bassBoost;
    private int attachedSessionId = -1;

    private final Handler timerHandler = new Handler(Looper.getMainLooper());
    private long sleepEndMs = 0L;
    private volatile boolean stopAfterCurrentTrack = false;
    private Runnable timerTick;
    private SleepTimerListener timerListener;

    private AudioEffectsManager(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized AudioEffectsManager get(Context context) {
        if (instance == null) {
            instance = new AudioEffectsManager(context);
        }
        return instance;
    }

    public synchronized void attachToSession(int audioSessionId) {
        if (audioSessionId <= 0 || audioSessionId == attachedSessionId) return;
        releaseEffects();
        try {
            equalizer = new Equalizer(0, audioSessionId);
            equalizer.setEnabled(true);
            short bands = equalizer.getNumberOfBands();
            for (short b = 0; b < bands; b++) {
                int saved = prefs.getInt(KEY_BAND_PREFIX + b, 0);
                short[] range = equalizer.getBandLevelRange();
                short clamped = (short) Math.max(range[0], Math.min(range[1], saved));
                equalizer.setBandLevel(b, clamped);
            }
        } catch (Throwable ignored) {
            equalizer = null;
        }
        try {
            bassBoost = new BassBoost(0, audioSessionId);
            if (bassBoost.getStrengthSupported()) {
                bassBoost.setEnabled(true);
                short strength = (short) prefs.getInt(KEY_BASS, 0);
                bassBoost.setStrength(strength);
            }
        } catch (Throwable ignored) {
            bassBoost = null;
        }
        attachedSessionId = audioSessionId;
    }

    public int getBandCount() {
        if (equalizer != null) {
            try { return Math.min(5, equalizer.getNumberOfBands()); } catch (Throwable ignored) {}
        }
        return 5;
    }

    public String getBandLabel(int band) {
        if (equalizer != null) {
            try {
                int hz = equalizer.getCenterFreq((short) band) / 1000;
                if (hz >= 1000) return (hz / 1000) + "kHz";
                return hz + "Hz";
            } catch (Throwable ignored) {}
        }
        String[] fallback = {"60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz"};
        return band < fallback.length ? fallback[band] : "";
    }

    public int getBandLevel(int band) {
        return prefs.getInt(KEY_BAND_PREFIX + band, 0);
    }

    public short getMinLevel() {
        if (equalizer != null) {
            try { return equalizer.getBandLevelRange()[0]; } catch (Throwable ignored) {}
        }
        return -1500;
    }

    public short getMaxLevel() {
        if (equalizer != null) {
            try { return equalizer.getBandLevelRange()[1]; } catch (Throwable ignored) {}
        }
        return 1500;
    }

    public void setBandLevel(int band, int level) {
        prefs.edit().putInt(KEY_BAND_PREFIX + band, level).apply();
        if (equalizer != null) {
            try {
                short[] range = equalizer.getBandLevelRange();
                short clamped = (short) Math.max(range[0], Math.min(range[1], level));
                equalizer.setBandLevel((short) band, clamped);
            } catch (Throwable ignored) {}
        }
    }

    public void applyPreset(int presetIndex) {
        prefs.edit().putInt(KEY_PRESET, presetIndex).apply();
        int[][] presets = {
                {0, 0, 0, 0, 0},           // عادي
                {700, 450, 0, 100, 200},   // باص قوي
                {-200, 100, 500, 400, 100},// غناء
                {250, 350, 100, 250, 400}, // بوب
                {500, 250, -150, 300, 500},// روك
                {350, 200, 0, 150, 300},   // كلاسيك
                {250, 150, 250, 200, 350}, // جاز
        };
        if (presetIndex < 0 || presetIndex >= presets.length) return;
        int[] vals = presets[presetIndex];
        for (int i = 0; i < vals.length; i++) {
            setBandLevel(i, vals[i]);
        }
    }

    public int getSavedPreset() {
        return prefs.getInt(KEY_PRESET, 0);
    }

    public int getBassStrength() {
        return prefs.getInt(KEY_BASS, 0);
    }

    public void setBassStrength(int strength) {
        int clamped = Math.max(0, Math.min(1000, strength));
        prefs.edit().putInt(KEY_BASS, clamped).apply();
        if (bassBoost != null) {
            try {
                bassBoost.setEnabled(clamped > 0);
                bassBoost.setStrength((short) clamped);
            } catch (Throwable ignored) {}
        }
    }

    public void startSleepTimer(int minutes, SleepTimerListener listener) {
        cancelSleepTimer();
        this.timerListener = listener;
        stopAfterCurrentTrack = false;
        if (minutes <= 0) return;
        sleepEndMs = System.currentTimeMillis() + minutes * 60_000L;
        timerTick = new Runnable() {
            @Override
            public void run() {
                long rem = sleepEndMs - System.currentTimeMillis();
                if (rem <= 0) {
                    sleepEndMs = 0L;
                    if (timerListener != null) timerListener.onFinished();
                } else {
                    if (timerListener != null) timerListener.onTick(rem);
                    timerHandler.postDelayed(this, 1000);
                }
            }
        };
        timerHandler.post(timerTick);
    }

    public void cancelSleepTimer() {
        if (timerTick != null) {
            timerHandler.removeCallbacks(timerTick);
            timerTick = null;
        }
        sleepEndMs = 0L;
    }

    public void setStopAfterCurrentTrack(boolean enabled) {
        if (enabled) cancelSleepTimer();
        this.stopAfterCurrentTrack = enabled;
    }

    public boolean isStopAfterCurrentTrack() {
        return stopAfterCurrentTrack;
    }

    public long getRemainingSleepMs() {
        if (sleepEndMs <= 0L) return 0L;
        return Math.max(0L, sleepEndMs - System.currentTimeMillis());
    }

    public void releaseEffects() {
        try { if (equalizer != null) equalizer.release(); } catch (Throwable ignored) {}
        try { if (bassBoost != null) bassBoost.release(); } catch (Throwable ignored) {}
        equalizer = null;
        bassBoost = null;
        attachedSessionId = -1;
    }
}
