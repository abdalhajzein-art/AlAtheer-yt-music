package com.abd.ytmusic;

import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import java.util.ArrayList;

/**
 * ⭐ PlayerStateManager — v3 (مُصحح)
 * v2: حذف recentlyPlayedContainer نهائياً
 * v3: توافق مع UIRenderer v3 + منع اختفاء المشغل عند مزامنة الخدمة
 */
public class PlayerStateManager {

    private static final String TAG = "PlayerStateManager";

    private final MainActivity activity;
    private final FavoritesManager favoritesManager;
    private final DownloadsManager downloadsManager;
    private final PlayerUIManager playerUIManager;
    private final PlayerController playerController;
    private final UIRenderer uiRenderer;

    // Views
    private final LinearLayout playerContainer;
    private final LinearLayout collapsedView;
    private final LinearLayout expandedView;
    private final ProgressBar playerProgress;
    private final ImageView miniPlayerImage;
    private final ImageView cdImage;
    private final TextView miniPlayerTitle;
    private final TextView miniPlayerArtist;
    private final TextView expandedTitle;
    private final TextView expandedArtist;
    private final ImageButton miniPlayPauseBtn;
    private final ImageButton expandedPlayPauseBtn;

    // Containers
    private final LinearLayout searchResultsContainer;
    private final LinearLayout trendingContainer;

    // حالة
    private SongItem currentPlayingSong = null;
    private boolean isPlaying = false;

    public interface SongProvider {
        ArrayList<SongItem> getSongs();
        ArrayList<SongItem> getRecentlyPlayedList();
        void setCurrentPlayingSong(SongItem song);
        void setIsPlaying(boolean playing);
        SongItem getCurrentPlayingSong();
        boolean isPlaying();
    }

    private SongProvider songProvider;
    private java.util.concurrent.ConcurrentHashMap<String, Integer> activeDownloadsProgress;

    public PlayerStateManager(MainActivity activity,
                              FavoritesManager favoritesManager,
                              DownloadsManager downloadsManager,
                              PlayerUIManager playerUIManager,
                              PlayerController playerController,
                              UIRenderer uiRenderer,
                              LinearLayout playerContainer,
                              LinearLayout collapsedView,
                              LinearLayout expandedView,
                              ProgressBar playerProgress,
                              ImageView miniPlayerImage,
                              ImageView cdImage,
                              TextView miniPlayerTitle,
                              TextView miniPlayerArtist,
                              TextView expandedTitle,
                              TextView expandedArtist,
                              ImageButton miniPlayPauseBtn,
                              ImageButton expandedPlayPauseBtn,
                              LinearLayout searchResultsContainer,
                              LinearLayout trendingContainer) {
        this.activity = activity;
        this.favoritesManager = favoritesManager;
        this.downloadsManager = downloadsManager;
        this.playerUIManager = playerUIManager;
        this.playerController = playerController;
        this.uiRenderer = uiRenderer;
        this.playerContainer = playerContainer;
        this.collapsedView = collapsedView;
        this.expandedView = expandedView;
        this.playerProgress = playerProgress;
        this.miniPlayerImage = miniPlayerImage;
        this.cdImage = cdImage;
        this.miniPlayerTitle = miniPlayerTitle;
        this.miniPlayerArtist = miniPlayerArtist;
        this.expandedTitle = expandedTitle;
        this.expandedArtist = expandedArtist;
        this.miniPlayPauseBtn = miniPlayPauseBtn;
        this.expandedPlayPauseBtn = expandedPlayPauseBtn;
        this.searchResultsContainer = searchResultsContainer;
        this.trendingContainer = trendingContainer;
    }

    public void setActiveDownloadsProgress(java.util.concurrent.ConcurrentHashMap<String, Integer> map) { this.activeDownloadsProgress = map; }

    public void setSongProvider(SongProvider provider) {
        this.songProvider = provider;
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Sync with MusicService
    // ═══════════════════════════════════════════════════════════

    public void applyStaticStateFromService() {
        int playbackState = MusicService.playbackStateStatic;

        Log.d(TAG, "🔄 Static state: title='" + MusicService.currentTitle
            + "', playing=" + MusicService.isPlayingStatic
            + ", playbackState=" + playbackState);

        if (playbackState == androidx.media3.common.Player.STATE_IDLE) {
            clearPlayerUI();
            return;
        }

        SongItem serviceSong = MusicService.currentSongStatic;

        if (serviceSong == null) {
            String title = MusicService.currentTitle;
            if (title == null || title.isEmpty()) {
                clearPlayerUI();
                return;
            }
            serviceSong = findSongByTitle(title);

            // ⭐ حماية: إنشاء عنصر افتراضي آمن لتجنب إخفاء المشغل إذا لم تُوجد الأغنية في الكاش المحتفظ به
            if (serviceSong == null) {
                serviceSong = new SongItem("", title, "يوتيوب", "", "0:00", "", false, SongItem.SOURCE_YOUTUBE);
            }
        }

        applyServiceState(serviceSong, MusicService.isPlayingStatic);
    }

    public void syncPlayerStateFromService() {
        try {
            Intent intent = new Intent(activity, MusicService.class);
            intent.setAction(MusicService.ACTION_GET_STATE);
            startForegroundOrService(intent);
        } catch (Exception e) {
            Log.e(TAG, "Failed to request state", e);
        }
    }

    private void startForegroundOrService(Intent intent) {
        try {
            String action = intent.getAction();
            if (MusicService.ACTION_GET_STATE.equals(action)
                || MusicService.ACTION_ADD_TO_QUEUE.equals(action)) {
                activity.startService(intent);
            } else {
                ContextCompat.startForegroundService(activity, intent);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to start service: " + e.getMessage());
        }
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Apply Service State
    // ═══════════════════════════════════════════════════════════

    public void applyServiceState(SongItem song, boolean playing) {
        if (song == null) return;

        this.currentPlayingSong = song;
        this.isPlaying = playing;

        if (songProvider != null) {
            songProvider.setCurrentPlayingSong(song);
            songProvider.setIsPlaying(playing);
        }

        playerContainer.setVisibility(View.VISIBLE);
        if (playerProgress != null) playerProgress.setVisibility(View.VISIBLE);

        miniPlayerTitle.setText(song.getTitle());
        if (miniPlayerArtist != null) miniPlayerArtist.setText(song.getChannel());
        expandedTitle.setText(song.getTitle());
        expandedArtist.setText(song.getChannel());

        uiRenderer.applyThumbnailToView(miniPlayerImage, song);
        uiRenderer.applyThumbnailToView(cdImage, song);

        if (playing) {
            miniPlayPauseBtn.setImageDrawable(AppIcons.pause(activity));
            expandedPlayPauseBtn.setImageDrawable(AppIcons.pause(activity));
            if (playerController.isExpanded()) playerController.startCdGlow();
        } else {
            miniPlayPauseBtn.setImageDrawable(AppIcons.play(activity));
            expandedPlayPauseBtn.setImageDrawable(AppIcons.play(activity));
            playerController.stopCdGlow();
        }

        playerUIManager.updateFavoriteButton(favoritesManager.isFavorite(song.getVideoId()));
        playerUIManager.updateDownloadButton(song, downloadsManager, activeDownloadsProgress != null ? activeDownloadsProgress : new java.util.concurrent.ConcurrentHashMap<>());

        boolean isLive = song.isLive() || song.isRadio();
        playerUIManager.applyLiveState(isLive);
        playerController.setLive(isLive);

        uiRenderer.updateAllPlayingStates(
                searchResultsContainer, trendingContainer,
                song.getTitle()
        );
    }

    public void clearPlayerUI() {
        this.isPlaying = false;
        this.currentPlayingSong = null;

        if (songProvider != null) {
            songProvider.setCurrentPlayingSong(null);
            songProvider.setIsPlaying(false);
        }

        playerContainer.setVisibility(View.GONE);
        playerController.stopCdRotation();
        playerController.stopCdGlow();
        uiRenderer.updateAllPlayingStates(searchResultsContainer, trendingContainer, null);
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Find Song
    // ═══════════════════════════════════════════════════════════

    public SongItem findSongByTitle(String title) {
        if (title == null || title.isEmpty()) return null;

        if (MusicService.playlist != null) {
            for (SongItem item : MusicService.playlist) {
                if (title.equals(item.getTitle())) return item;
            }
        }

        if (songProvider != null) {
            ArrayList<SongItem> songs = songProvider.getSongs();
            if (songs != null) {
                for (SongItem item : songs) {
                    if (title.equals(item.getTitle())) return item;
                }
            }

            ArrayList<SongItem> recent = songProvider.getRecentlyPlayedList();
            if (recent != null) {
                for (SongItem item : recent) {
                    if (title.equals(item.getTitle())) return item;
                }
            }
        }

        ArrayList<SongItem> favorites = favoritesManager.getFavorites();
        if (favorites != null) {
            for (SongItem item : favorites) {
                if (title.equals(item.getTitle())) return item;
            }
        }

        return null;
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Getters
    // ═══════════════════════════════════════════════════════════

    public SongItem getCurrentPlayingSong() {
        return currentPlayingSong;
    }

    public boolean isPlaying() {
        return isPlaying;
    }

    public void setPlaying(boolean playing) {
        this.isPlaying = playing;
        if (songProvider != null) songProvider.setIsPlaying(playing);
    }
}
