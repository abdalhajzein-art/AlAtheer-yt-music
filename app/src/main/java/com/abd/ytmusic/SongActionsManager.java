package com.abd.ytmusic;

import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.ViewGroup;

import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ⭐ SongActionsManager — v3 (مُصحح)
 * v2: حذف recentlyPlayedManager + recentlyPlayedContainer نهائياً
 * v3: توافق مع UIRenderer v3 + مطابقة دقيقة لموقع الأغنية عبر VideoId
 */
public class SongActionsManager {

    private static final String TAG = "SongActionsManager";

    private final MainActivity activity;
    private final FavoritesManager favoritesManager;
    private final DownloadsManager downloadsManager;
    private final PlayerUIManager playerUIManager;
    private final PlayerController playerController;
    private final UIRenderer uiRenderer;
    private final SongListManager songListManager;
    private final ViewsInitializer views;
    private final ConcurrentHashMap<String, Integer> activeDownloadsProgress;

    private ArrayList<SongItem> songs;
    private ArrayList<SongItem> recentlyPlayedList;
    private SongItem currentPlayingSong;
    private boolean isCustomViewActive;
    private String currentViewType;
    private boolean isPlaying;
    private boolean isFetchingMix;

    private final android.widget.LinearLayout playerContainer;
    private final android.widget.LinearLayout collapsedView;
    private final android.widget.LinearLayout expandedView;
    private final android.widget.LinearLayout searchResultsContainer;
    private final android.widget.LinearLayout trendingContainer;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface StateProvider {
        ArrayList<SongItem> getSongs();
        ArrayList<SongItem> getRecentlyPlayedList();
        SongItem getCurrentPlayingSong();
        boolean isCustomViewActive();
        String getCurrentViewType();
        boolean isPlaying();
    }

    public interface StateUpdater {
        void setCurrentPlayingSong(SongItem song);
        void setIsPlaying(boolean playing);
    }

    private StateProvider stateProvider;
    private StateUpdater stateUpdater;

    public SongActionsManager(MainActivity activity,
                               FavoritesManager favoritesManager,
                               DownloadsManager downloadsManager,
                               PlayerUIManager playerUIManager,
                               PlayerController playerController,
                               UIRenderer uiRenderer,
                               SongListManager songListManager,
                               ViewsInitializer views,
                               ConcurrentHashMap<String, Integer> activeDownloadsProgress) {
        this.activity = activity;
        this.favoritesManager = favoritesManager;
        this.downloadsManager = downloadsManager;
        this.playerUIManager = playerUIManager;
        this.playerController = playerController;
        this.uiRenderer = uiRenderer;
        this.songListManager = songListManager;
        this.views = views;
        this.activeDownloadsProgress = activeDownloadsProgress;
        this.playerContainer = views.playerContainer;
        this.collapsedView = views.collapsedView;
        this.expandedView = views.expandedView;
        this.searchResultsContainer = views.searchResultsContainer;
        this.trendingContainer = views.trendingContainer;
    }

    public void setStateProvider(StateProvider p) { this.stateProvider = p; }
    public void setStateUpdater(StateUpdater u) { this.stateUpdater = u; }

    // ═══════════════════════════════════════════════════════════
    // ⭐ On Song Selected
    // ═══════════════════════════════════════════════════════════

    public void onSongSelected(SongItem song) {
        onSongSelected(song, -1L, false);
    }

    /** اختيار أغنية مع موضع بدء (ضيف غرفة يتلقى أغنية المضيف وسطها). */
    public void onSongSelected(SongItem song, long startAtMs) {
        onSongSelected(song, startAtMs, false);
    }

    /** اختيار أغنية بموضع بدء ووضع "جهّز متوقفاً" (المرحلة 1 لمزامنة الغرف). */
    public void onSongSelected(SongItem song, long startAtMs, boolean startPaused) {
        if (stateProvider == null || song == null) return;

        SongItem current = stateProvider.getCurrentPlayingSong();
        if (current != null && current.getVideoId() != null && current.getVideoId().equals(song.getVideoId())) {
            if (!playerController.isExpanded() && playerContainer.getVisibility() == android.view.View.VISIBLE) {
                playerController.expand();
            }
            return;
        }

        playerUIManager.resetProgress();
        if (stateUpdater != null) stateUpdater.setCurrentPlayingSong(song);

        String songId = song.getVideoId();
        ArrayList<SongItem> recentList = stateProvider.getRecentlyPlayedList();
        removeFromListById(recentList, songId);
        recentList.add(0, song);
        favoritesManager.saveRecentlyPlayed(recentList);

        playerContainer.setVisibility(android.view.View.VISIBLE);

        if (!playerController.isExpanded()) {
            int collapsedHeight = (int) (74 * activity.getResources().getDisplayMetrics().density);
            ViewGroup.LayoutParams params = playerContainer.getLayoutParams();
            if (params.height != collapsedHeight) {
                params.height = collapsedHeight;
                playerContainer.setLayoutParams(params);
                collapsedView.setVisibility(android.view.View.VISIBLE);
                collapsedView.setAlpha(1f);
                expandedView.setVisibility(android.view.View.GONE);
                expandedView.setAlpha(1f);
                if (views.playerProgress != null) views.playerProgress.setVisibility(android.view.View.VISIBLE);
            }
        }

        views.miniPlayerTitle.setText(song.getTitle());
        if (views.miniPlayerArtist != null) views.miniPlayerArtist.setText(song.getChannel());

        uiRenderer.applyThumbnailToView(views.miniPlayerImage, song);
        views.miniPlayPauseBtn.setImageDrawable(AppIcons.pause(activity));

        views.expandedTitle.setText(song.getTitle());
        views.expandedArtist.setText(song.getChannel());
        uiRenderer.applyThumbnailToView(views.cdImage, song);

        playerUIManager.updateFavoriteButton(favoritesManager.isFavorite(song.getVideoId()));
        playerUIManager.updateDownloadButton(song, downloadsManager, activeDownloadsProgress);

        boolean isLive = song.isLive() || song.isRadio();
        playerUIManager.applyLiveState(isLive);
        playerController.setLive(isLive);

        boolean fromQueue = stateProvider.isCustomViewActive()
                && SongListManager.VIEW_QUEUE.equals(stateProvider.getCurrentViewType());

        if (fromQueue) {
            ArrayList<SongItem> playbackList = new ArrayList<>(MusicService.playlist);
            playSongStream(song, -1, playbackList, true, startAtMs, startPaused);
        } else {
            ArrayList<SongItem> playbackList = new ArrayList<>(stateProvider.getSongs());
            
            // ⭐ تعديل: جلب رقم العنصر الدقيق بالبحث عن VideoId لتجنب تشغيل أول عنصر بالخطأ
            int index = 0;
            if (songId != null) {
                for (int i = 0; i < playbackList.size(); i++) {
                    if (songId.equals(playbackList.get(i).getVideoId())) {
                        index = i;
                        break;
                    }
                }
            }
            playSongStream(song, index, playbackList, false, startAtMs, startPaused);
        }

        uiRenderer.updateAllPlayingStates(searchResultsContainer, trendingContainer, song.getTitle());
    }

    private void playSongStream(SongItem song, int selectedIndex, ArrayList<SongItem> playbackList,
                                boolean fromQueue, long startAtMs, boolean startPaused) {
        Intent serviceIntent = new Intent(activity, MusicService.class);
        serviceIntent.putExtra("song_item", song);
        serviceIntent.putExtra("currentIndex", selectedIndex);
        serviceIntent.putExtra("index", selectedIndex);
        serviceIntent.putExtra("playlist_songs", playbackList);
        serviceIntent.putExtra("from_user_queue", fromQueue);
        if (startAtMs > 0) {
            serviceIntent.putExtra("target_position", (int) Math.min((long) Integer.MAX_VALUE - 1, startAtMs));
        }
        if (startPaused) {
            serviceIntent.putExtra("start_paused", true);
        }
        startForegroundOrService(serviceIntent);
        if (stateUpdater != null) stateUpdater.setIsPlaying(true);
    }

    private void removeFromListById(ArrayList<SongItem> list, String videoId) {
        if (list == null || videoId == null) return;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).getVideoId().equals(videoId)) { list.remove(i); return; }
        }
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Download
    // ═══════════════════════════════════════════════════════════

    public void startDownload(SongItem song) {
        activeDownloadsProgress.put(song.getVideoId(), 0);
        playerUIManager.updateDownloadButton(stateProvider.getCurrentPlayingSong(), downloadsManager, activeDownloadsProgress);
        uiRenderer.updateCardProgress(searchResultsContainer, trendingContainer, song.getVideoId(), 0);

        downloadsManager.downloadSong(song, new DownloadsManager.DownloadListener() {
            @Override public void onProgress(int progress) {
                activeDownloadsProgress.put(song.getVideoId(), progress);
                playerUIManager.updateDownloadButton(stateProvider.getCurrentPlayingSong(), downloadsManager, activeDownloadsProgress);
                uiRenderer.updateCardProgress(searchResultsContainer, trendingContainer, song.getVideoId(), progress);
            }
            @Override public void onSuccess(SongItem downloadedSong) {
                activeDownloadsProgress.remove(song.getVideoId());
                playerUIManager.updateDownloadButton(stateProvider.getCurrentPlayingSong(), downloadsManager, activeDownloadsProgress);
                uiRenderer.updateCardProgress(searchResultsContainer, trendingContainer, song.getVideoId(), 100);
            }
            @Override public void onError(String errorMsg) {
                activeDownloadsProgress.remove(song.getVideoId());
                playerUIManager.updateDownloadButton(stateProvider.getCurrentPlayingSong(), downloadsManager, activeDownloadsProgress);
                uiRenderer.updateCardProgress(searchResultsContainer, trendingContainer, song.getVideoId(), -1);
            }
        });
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Handle Option
    // ═══════════════════════════════════════════════════════════

    public void handleOptionClick(SongItem song, String viewType) {
        String targetId = song.getVideoId();

        if (SongListManager.VIEW_DOWNLOADS.equals(viewType)) {
            downloadsManager.deleteDownloadedSong(song);
            songListManager.reloadCurrentCustomViewList();
            songListManager.updateUI();
        } else if (SongListManager.VIEW_QUEUE.equals(viewType)) {
            if (MusicService.userQueue != null) {
                for (int i = MusicService.userQueue.size() - 1; i >= 0; i--) {
                    if (MusicService.userQueue.get(i).getVideoId().equals(targetId)) {
                        MusicService.userQueue.remove(i);
                        break;
                    }
                }
            }
            songListManager.reloadCurrentCustomViewList();
            songListManager.updateUI();
        } else if (SongListManager.VIEW_FAVORITES.equals(viewType)) {
            favoritesManager.removeFavoriteByVideoId(targetId);
            songListManager.reloadCurrentCustomViewList();
            songListManager.updateUI();
        } else if (SongListManager.VIEW_HISTORY.equals(viewType)) {
            favoritesManager.removeFromRecentlyPlayed(targetId);
            ArrayList<SongItem> recentList = stateProvider.getRecentlyPlayedList();
            recentList.clear();
            recentList.addAll(favoritesManager.getRecentlyPlayed());
            ArrayList<SongItem> songs = stateProvider.getSongs();
            songs.clear();
            songs.addAll(recentList);
            songListManager.updateUI();
        }
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Mix
    // ═══════════════════════════════════════════════════════════

    public void fetchAndPlayMix(String seedTitle) {
        if (isFetchingMix || seedTitle == null || seedTitle.isEmpty()) return;
        isFetchingMix = true;

        String query = seedTitle;
        if (seedTitle.contains("-")) query = seedTitle.split("-")[0].trim();
        else if (seedTitle.contains("|")) query = seedTitle.split("\\|")[0].trim();

        final String finalSeed = seedTitle;

        YouTubeExtractorHelper.searchYouTube(query + " mix", false, new YouTubeExtractorHelper.SearchCallback() {
            @Override public void onSuccess(ArrayList<SongItem> results) {
                isFetchingMix = false;
                if (results == null || results.isEmpty()) return;
                ArrayList<SongItem> mixList = new ArrayList<>();
                for (SongItem item : results) if (!item.getTitle().equals(finalSeed)) mixList.add(item);
                if (mixList.isEmpty()) mixList.addAll(results);
                playMixPlaylist(mixList.get(0), mixList);
            }
            @Override public void onError(Exception e) { isFetchingMix = false; }
        });
    }

    private void playMixPlaylist(SongItem firstSong, ArrayList<SongItem> mixList) {
        if (stateUpdater != null) stateUpdater.setCurrentPlayingSong(firstSong);

        views.miniPlayerTitle.setText(firstSong.getTitle());
        if (views.miniPlayerArtist != null) views.miniPlayerArtist.setText(firstSong.getChannel());
        uiRenderer.applyThumbnailToView(views.miniPlayerImage, firstSong);
        views.expandedTitle.setText(firstSong.getTitle());
        views.expandedArtist.setText(firstSong.getChannel());
        uiRenderer.applyThumbnailToView(views.cdImage, firstSong);

        views.miniPlayPauseBtn.setImageDrawable(AppIcons.pause(activity));
        views.expandedPlayPauseBtn.setImageDrawable(AppIcons.pause(activity));

        playerUIManager.updateFavoriteButton(favoritesManager.isFavorite(firstSong.getVideoId()));
        playerUIManager.updateDownloadButton(firstSong, downloadsManager, activeDownloadsProgress);

        boolean isLive = firstSong.isLive() || firstSong.isRadio();
        playerUIManager.applyLiveState(isLive);
        playerController.setLive(isLive);

        Intent serviceIntent = new Intent(activity, MusicService.class);
        serviceIntent.putExtra("song_item", firstSong);
        serviceIntent.putExtra("currentIndex", 0);
        serviceIntent.putExtra("index", 0);
        serviceIntent.putExtra("playlist_songs", mixList);
        serviceIntent.putExtra("from_mix", true);
        startForegroundOrService(serviceIntent);
        if (stateUpdater != null) stateUpdater.setIsPlaying(true);
        uiRenderer.updateAllPlayingStates(searchResultsContainer, trendingContainer,
                firstSong.getTitle());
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
}
