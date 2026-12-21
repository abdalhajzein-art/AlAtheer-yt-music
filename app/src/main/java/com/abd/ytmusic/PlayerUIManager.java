package com.abd.ytmusic;

import android.content.Context;
import android.graphics.Color;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.concurrent.ConcurrentHashMap;

public class PlayerUIManager {

    private static final int COLOR_FILTER_GRAY = Color.parseColor("#8B8B9E");
    private static final int COLOR_FILTER_ACCENT = Color.parseColor("#6C63FF");
    private static final int COLOR_FILTER_PINK = Color.parseColor("#FF4D6D");
    private static final int COLOR_FILTER_NONE = Color.parseColor("#F5F5F7");

    private final Context context;
    private final ImageButton expandedFavoriteBtn;
    private final ImageButton expandedDownloadBtn;
    private final SeekBar expandedSeekBar;
    private final TextView expandedCurrentTime;
    private final TextView expandedTotalTime;
    private final ProgressBar playerProgress;

    // ⭐ كاش تغيّر لأيقونة المفضلة
    private boolean lastFavState = false;
    private boolean lastFavKnown = false;

    public PlayerUIManager(Context context, ImageButton favBtn, ImageButton downloadBtn,
                           SeekBar seekBar, TextView currentTime, TextView totalTime,
                           ProgressBar playerProgress) {
        this.context = context;
        this.expandedFavoriteBtn = favBtn;
        this.expandedDownloadBtn = downloadBtn;
        this.expandedSeekBar = seekBar;
        this.expandedCurrentTime = currentTime;
        this.expandedTotalTime = totalTime;
        this.playerProgress = playerProgress;
    }

    public void resetProgress() {
        if (expandedSeekBar != null) {
            expandedSeekBar.setProgress(0);
            expandedSeekBar.setVisibility(View.VISIBLE);
            expandedSeekBar.setEnabled(true);
        }
        if (expandedCurrentTime != null) expandedCurrentTime.setText("0:00");
        if (expandedTotalTime != null) expandedTotalTime.setText("0:00");
        if (playerProgress != null) {
            playerProgress.setProgress(0);
            playerProgress.setVisibility(View.VISIBLE);
        }
    }

    public void applyLiveState(boolean isLive) {
        if (expandedSeekBar != null) {
            expandedSeekBar.setVisibility(isLive ? View.INVISIBLE : View.VISIBLE);
            expandedSeekBar.setEnabled(!isLive);
        }
        if (expandedCurrentTime != null) expandedCurrentTime.setText(isLive ? "🔴 مباشر" : "0:00");
        if (expandedTotalTime != null) expandedTotalTime.setText(isLive ? "" : "0:00");
        if (playerProgress != null) playerProgress.setVisibility(isLive ? View.GONE : View.VISIBLE);
    }

    public void updateFavoriteButton(boolean isFav) {
        if (expandedFavoriteBtn == null) return;
        if (lastFavKnown && isFav == lastFavState) return;
        lastFavKnown = true;
        lastFavState = isFav;

        expandedFavoriteBtn.setImageDrawable(AppIcons.favorite(context, isFav));
        expandedFavoriteBtn.setColorFilter(isFav ? COLOR_FILTER_PINK : COLOR_FILTER_GRAY);
    }

    public void updateDownloadButton(SongItem currentSong, DownloadsManager downloadsManager,
                                     ConcurrentHashMap<String, Integer> activeDownloads) {
        if (expandedDownloadBtn == null || currentSong == null) return;
        String videoId = currentSong.getVideoId();
        boolean isDownloaded = downloadsManager.isDownloaded(videoId);
        Integer progress = activeDownloads.get(videoId);

        if (progress != null) {
            expandedDownloadBtn.setImageDrawable(AppIcons.close(context));
            expandedDownloadBtn.setColorFilter(COLOR_FILTER_PINK);
        } else if (isDownloaded) {
            expandedDownloadBtn.setImageDrawable(AppIcons.delete(context));
            expandedDownloadBtn.setColorFilter(COLOR_FILTER_ACCENT);
        } else {
            expandedDownloadBtn.setImageDrawable(AppIcons.download(context));
            expandedDownloadBtn.setColorFilter(COLOR_FILTER_NONE);
        }
    }

    /**
     * ⭐ تنسيق يدوي بـ StringBuilder — String.format بطيء (تحليل قالب + locale)
     * وتُنادى مرتين كل 1.5 ثانية من مستقبِل التوقيت. الناتج مطابق حرفياً
     * للصيغة القديمة "%d:%02d" (الدقائق بدون حشو، الثواني بحشو صفرين)
     */
    public static String formatTime(int ms) {
        if (ms <= 0) return "0:00";
        int totalSeconds = ms / 1000;
        int minutes = totalSeconds / 60;
        int seconds = totalSeconds % 60;

        StringBuilder sb = new StringBuilder(6);
        sb.append(minutes).append(':');
        if (seconds < 10) sb.append('0');
        sb.append(seconds);
        return sb.toString();
    }
}