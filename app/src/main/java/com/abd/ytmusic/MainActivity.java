package com.abd.ytmusic;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * ⭐ MainActivity — v16.5 (Cross-Section Deduplication & UI Refresh Sync)
 *
 * v16.5:
 *  - المزامنة الكاملة مع SearchController v16.0 لضمان خلو الواجهة الرئيسية
 *    من الكروت المكررة عبر القطاعات والأقسام المختلفة.
 *  - تنظيف واستعادة الذاكرة العالمية للهويات عند المسح أو التحديث.
 */
public class MainActivity extends AppCompatActivity
        implements SearchController.SearchListener, PlaybackReceiverManager.Callback {

    private static final String TAG = "YT_MUSIC";
    private static final int MAX_TRENDING_RETRIES = 3;
    private static final int REQ_NOTIFICATIONS = 101;

    private static final String PREFS_PLAYBACK = "playback_prefs";
    private static final String KEY_LAST_PLAYED_VIDEO_ID = "last_played_video_id";
    private static final String KEY_LAST_PLAYED_TITLE = "last_played_title";
    private static final String KEY_RECENT_SEEDS = "recent_seeds_json";
    private static final int MAX_RECENT_SEEDS = 5;
    private static final String SEEDS_ENTRY_SEP = "###";
    private static final String SEEDS_FIELD_SEP = "\\|\\|\\|";

    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();

    private ArrayList<SongItem> songs = new ArrayList<>();
    private ArrayList<SongItem> recentlyPlayedList = new ArrayList<>();
    private ArrayList<SongItem> trendingSongs = new ArrayList<>();
    private ArrayList<SongItem> newSongsList = new ArrayList<>();
    private ArrayList<SongItem> suggestionsList = new ArrayList<>();
    private String suggestionsTitle = "💡 مختار لك";

    private ArrayList<SongItem> artistSuggestionsList = new ArrayList<>();
    private String artistSuggestionsTitle = "";

    private FavoritesManager favoritesManager;
    private DownloadsManager downloadsManager;
    private final ConcurrentHashMap<String, Integer> activeDownloadsProgress = new ConcurrentHashMap<>();
    private SongItem currentPlayingSong = null;

    private SharedPreferences playbackPrefs;
    private SwipeRefreshLayout swipeRefreshLayout;

    private boolean isCustomViewActive = false;
    private String currentViewType = SongListManager.VIEW_HOME;
    private int currentOffset = 0;
    private boolean isLoadingMore = false;
    private boolean hasMoreData = true;
    private boolean isPlaying = false;
    private boolean isUserSeeking = false;
    private boolean isActivityResumed = false;
    private boolean exitConfirmShown = false;

    private int trendingRetryCount = 0;
    private int lastAppliedGeneration = 0;
    private int pendingHomeTasks = 0;

    private Boolean lastLiveState = null;
    private int lastTotalMs = -1;
    private int lastMiniProgress = -1;
    private String lastCurrentTimeText = "";
    private String lastTotalTimeText = "";

    private NavigationState navState;
    private PlayerController playerController;
    private PlayerUIManager playerUIManager;
    private SearchController searchController;
    private UIRenderer uiRenderer;
    private CountryManager countryManager;
    private PlaybackReceiverManager receiverManager;
    private UIManager uiManager;
    private PlayerStateManager playerStateManager;
    private SongListManager songListManager;
    private CapsuleManager capsuleManager;
    private ViewsInitializer views;
    private SidebarManager sidebarManager;
    private ClickListenersSetup clickListenersSetup;
    private SongActionsManager songActionsManager;
    private NavigationCoordinator navigationCoordinator;
    private PaletteColorHelper paletteColorHelper;
    private volatile boolean isApplyingRemoteRoomSync = false;
    private SearchHistoryManager searchHistoryManager;
    // ── مزامنة الغرف ──
    private long lastHostAnchorPublishAt = 0L;   // خنق مراسي المضيف أثناء التشغيل
    private Runnable guestPreparedPoller = null; // يكمل تحضير الضيف فور جاهزية مشغله

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable refreshTimeoutRunnable = this::stopSwipeRefreshing;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        final java.io.File crashFile = new java.io.File(
                getApplicationContext().getExternalFilesDir(null), "crash.txt");
        final Thread.UncaughtExceptionHandler defaultHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                if (crashFile.exists() && crashFile.length() > 128 * 1024) {
                    crashFile.delete();
                }
                java.io.PrintWriter pw = new java.io.PrintWriter(
                        new java.io.FileWriter(crashFile, true));
                pw.println("\n=== CRASH " + new java.util.Date() + " ===");
                pw.println("Device: " + Build.MODEL + " | Android "
                        + Build.VERSION.SDK_INT + " | Thread: " + t.getName());
                e.printStackTrace(pw);
                pw.close();
            } catch (Exception ignored) {}
            if (defaultHandler != null) {
                defaultHandler.uncaughtException(t, e);
            } else {
                android.os.Process.killProcess(android.os.Process.myPid());
                System.exit(10);
            }
        });

        setContentView(R.layout.activity_main);

        setupWindow();
        requestNotificationPermission();

        favoritesManager = new FavoritesManager(this);
        downloadsManager = new DownloadsManager(this);
        navState = new NavigationState();
        playbackPrefs = getSharedPreferences(PREFS_PLAYBACK, MODE_PRIVATE);

        views = new ViewsInitializer(this);
        initManagers();
        setupSwipeRefresh();
        setupOnBackPressedDispatcher();

        sidebarManager = new SidebarManager(this, views.sidebarBtn,
                new SidebarManager.SidebarActionCallback() {
            @Override
            public void onSidebarAction(int actionId) {
                switch (actionId) {
                    case 1: navState.goToCustomScreen(NavigationState.SCREEN_QUEUE); break;
                    case 2: navState.goToCustomScreen(NavigationState.SCREEN_FAVORITES); break;
                    case 3: navState.goToCustomScreen(NavigationState.SCREEN_HISTORY); break;
                    case 4: navState.goToCustomScreen(NavigationState.SCREEN_DOWNLOADS); break;
                }
                if (navigationCoordinator != null) navigationCoordinator.applyNavigationState();
            }

            @Override
            public void onClearHistory() {
                if (views.clearHistoryButton != null) views.clearHistoryButton.performClick();
            }
        });

        if (countryManager != null) {
            countryManager.initialize();
            String savedCountry = countryManager.getSelectedCountryCode();
            if (savedCountry != null && !savedCountry.isEmpty()) {
                navState.setSelectedCountryCode(savedCountry);
            }
        }

        setupCapsules();
        setupScrollListener();
        views.setupCustomIcons(playerUIManager, downloadsManager,
                activeDownloadsProgress, currentPlayingSong);

        receiverManager.register();
        if (navigationCoordinator != null) navigationCoordinator.applyNavigationState();
    }

    private void setupSwipeRefresh() {
        swipeRefreshLayout = findViewById(R.id.swipeRefreshLayout);
        if (swipeRefreshLayout != null) {
            swipeRefreshLayout.setColorSchemeColors(Color.parseColor("#6C63FF"), Color.parseColor("#FF4D6D"));
            swipeRefreshLayout.setProgressBackgroundColorSchemeColor(Color.parseColor("#1C1C26"));
            swipeRefreshLayout.setOnRefreshListener(() -> {
                Log.d(TAG, "🔄 Swipe refresh triggered");

                mainHandler.removeCallbacks(refreshTimeoutRunnable);
                mainHandler.postDelayed(refreshTimeoutRunnable, 6000);

                if (navState.isHomeScreen() && !navState.isRadioScreen()) {
                    if (searchController != null) searchController.cancelHomeFetches();

                    searchController.forceRefreshHome();
                    ArrayList<String[]> seeds = loadRecentSeeds();
                    if (!seeds.isEmpty()) {
                        mainHandler.postDelayed(
                                () -> searchController.fetchHomeArtistSuggestionsFromSeeds(seeds),
                                400);
                    }
                } else if (navState.isSearchScreen()) {
                    String query = navState.getCurrentQuery();
                    if (query != null && !query.isEmpty()) {
                        YouTubeExtractorHelper.resetSearchState(query);
                        searchController.search(query, false, null);
                    } else {
                        stopSwipeRefreshing();
                    }
                } else if (navState.isRadioScreen()) {
                    searchController.search(navState.getCurrentQuery(), true, navState.getSelectedCountryCode());
                } else if (isCustomViewActive) {
                    songListManager.reloadCurrentCustomViewList();
                    stopSwipeRefreshing();
                } else {
                    stopSwipeRefreshing();
                }
            });
        }
        setupHorizontalScrollInterception();
    }

    private void stopSwipeRefreshing() {
        mainHandler.removeCallbacks(refreshTimeoutRunnable);
        pendingHomeTasks = 0;
        if (swipeRefreshLayout != null && swipeRefreshLayout.isRefreshing()) {
            swipeRefreshLayout.setRefreshing(false);
        }
        if (uiManager != null) {
            uiManager.hideProgressBar();
        }
    }

    private void setupHorizontalScrollInterception() {
        if (swipeRefreshLayout == null || views == null) return;

        View.OnTouchListener touchListener = (v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN || event.getAction() == MotionEvent.ACTION_MOVE) {
                if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
            } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(false);
            }
            return false;
        };

        if (views.artistSuggestionsContainer != null
                && views.artistSuggestionsContainer.getParent() instanceof View) {
            ((View) views.artistSuggestionsContainer.getParent()).setOnTouchListener(touchListener);
        }
        if (views.trendingContainer != null && views.trendingContainer.getParent() instanceof View) {
            ((View) views.trendingContainer.getParent()).setOnTouchListener(touchListener);
        }
        if (views.newSongsContainer != null && views.newSongsContainer.getParent() instanceof View) {
            ((View) views.newSongsContainer.getParent()).setOnTouchListener(touchListener);
        }
        if (views.suggestionsContainer != null && views.suggestionsContainer.getParent() instanceof View) {
            ((View) views.suggestionsContainer.getParent()).setOnTouchListener(touchListener);
        }
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ SharedPreferences
    // ═══════════════════════════════════════════════════════════

    private String getLastPlayedVideoId() {
        if (playbackPrefs == null) return null;
        String id = playbackPrefs.getString(KEY_LAST_PLAYED_VIDEO_ID, null);
        return (id == null || id.isEmpty()) ? null : id;
    }

    private String getLastPlayedTitle() {
        if (playbackPrefs == null) return null;
        String t = playbackPrefs.getString(KEY_LAST_PLAYED_TITLE, null);
        return (t == null || t.isEmpty()) ? null : t;
    }

    private void saveLastPlayed(SongItem song) {
        if (song == null || playbackPrefs == null) return;

        if (song.isRadio()) return;

        String id = song.getVideoId();
        if (id == null || id.isEmpty()) return;
        String title = song.getTitle();
        if (title == null) title = "";
        if (title.length() > 60) title = title.substring(0, 57) + "...";

        final String finalTitle = title;
        ioExecutor.execute(() -> {
            playbackPrefs.edit()
                    .putString(KEY_LAST_PLAYED_VIDEO_ID, id)
                    .putString(KEY_LAST_PLAYED_TITLE, finalTitle)
                    .apply();

            addToRecentSeedsInternal(id, finalTitle);

            mainHandler.post(() -> {
                ArrayList<String[]> seeds = loadRecentSeeds();
                if (!seeds.isEmpty() && searchController != null) {
                    searchController.refreshHomeArtistSuggestionsFromSeeds(seeds);
                }
            });
        });
    }

    private void addToRecentSeedsInternal(String videoId, String title) {
        if (playbackPrefs == null || videoId == null) return;
        ArrayList<String[]> seeds = loadRecentSeeds();
        String newArtist = extractArtistForTitle(title);

        for (int i = seeds.size() - 1; i >= 0; i--) {
            String[] entry = seeds.get(i);
            if (entry[0].equals(videoId)) {
                seeds.remove(i);
                continue;
            }
            if (newArtist != null && !newArtist.isEmpty()) {
                String oldArtist = extractArtistForTitle(entry[1]);
                if (newArtist.equalsIgnoreCase(oldArtist)) {
                    seeds.remove(i);
                }
            }
        }

        seeds.add(0, new String[]{videoId, title});

        while (seeds.size() > MAX_RECENT_SEEDS) {
            seeds.remove(seeds.size() - 1);
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < seeds.size(); i++) {
            if (i > 0) sb.append(SEEDS_ENTRY_SEP);
            sb.append(seeds.get(i)[0]).append("|||").append(seeds.get(i)[1]);
        }
        playbackPrefs.edit().putString(KEY_RECENT_SEEDS, sb.toString()).apply();
    }

    public ArrayList<String[]> loadRecentSeeds() {
        ArrayList<String[]> list = new ArrayList<>();
        if (playbackPrefs == null) return list;
        String raw = playbackPrefs.getString(KEY_RECENT_SEEDS, "");
        if (raw == null || raw.isEmpty()) return list;
        String[] entries = raw.split(SEEDS_ENTRY_SEP);
        for (String entry : entries) {
            String[] parts = entry.split(SEEDS_FIELD_SEP, 2);
            if (parts.length == 2 && !parts[0].isEmpty()) {
                list.add(new String[]{parts[0], parts[1]});
            }
        }
        return list;
    }

    private void clearPlaybackPrefs() {
        if (playbackPrefs != null) {
            ioExecutor.execute(() -> playbackPrefs.edit()
                    .remove(KEY_LAST_PLAYED_VIDEO_ID)
                    .remove(KEY_LAST_PLAYED_TITLE)
                    .remove(KEY_RECENT_SEEDS)
                    .apply());
        }
    }

    private void hideKeyboard() {
        View view = getCurrentFocus();
        if (view != null) {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
            view.clearFocus();
        }
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ initManagers
    // ═══════════════════════════════════════════════════════════

    private void initManagers() {
        uiManager = new UIManager(this,
                views.searchResultsContainer,
                views.mainListSection,
                views.mainListTitle,
                views.artistSuggestionsSection,
                views.artistSuggestionsContainer,
                views.suggestionsSection,
                views.suggestionsContainer,
                views.trendingSection,
                views.trendingContainer,
                views.newSongsSection,
                views.newSongsContainer,
                views.progressBar,
                views.statusText);

        playerController = new PlayerController(this, views.playerContainer, views.playerProgress,
                views.collapsedView, views.expandedView, views.cdImage, views.cdGlow);
        playerController.setupGestures();
        paletteColorHelper = new PaletteColorHelper();
        searchHistoryManager = new SearchHistoryManager(this);

        playerController.setOnExpandListener(new PlayerController.OnExpandListener() {
            @Override public void onExpanded() {
                playerController.setPlaying(isPlaying);
                if (views.bottomNavContainer != null) views.bottomNavContainer.setVisibility(View.GONE);
                if (currentPlayingSong != null) {
                    paletteColorHelper.applyDynamicGradient(MainActivity.this, currentPlayingSong.getThumbnailUrl(), views.expandedView);
                }
            }
            @Override public void onCollapsed() {
                if (views.bottomNavContainer != null) views.bottomNavContainer.setVisibility(View.VISIBLE);
            }
            @Override public void onSwipeDown() { stopMusicAndHidePlayer(); }
        });

        playerController.setOnSwipeSkipListener(new PlayerController.OnSwipeSkipListener() {
            @Override public void onSwipeNext() {
                startService(new Intent(MainActivity.this, MusicService.class).setAction(MusicService.ACTION_NEXT));
            }
            @Override public void onSwipePrev() {
                startService(new Intent(MainActivity.this, MusicService.class).setAction(MusicService.ACTION_PREV));
            }
        });

        setupProFeaturesAndBottomNav();

        playerUIManager = new PlayerUIManager(this,
                views.expandedFavoriteBtn,
                views.expandedDownloadBtn,
                views.expandedSeekBar,
                views.expandedCurrentTime,
                views.expandedTotalTime,
                views.playerProgress);

        searchController = new SearchController(this);

        uiRenderer = new UIRenderer(this, favoritesManager, downloadsManager, activeDownloadsProgress);
        uiRenderer.setCardClickListener(createCardClickListener());

        receiverManager = new PlaybackReceiverManager(this, this);

        playerStateManager = new PlayerStateManager(this,
                favoritesManager, downloadsManager, playerUIManager, playerController, uiRenderer,
                views.playerContainer, views.collapsedView, views.expandedView, views.playerProgress,
                views.miniPlayerImage, views.cdImage,
                views.miniPlayerTitle, views.miniPlayerArtist,
                views.expandedTitle, views.expandedArtist,
                views.miniPlayPauseBtn, views.expandedPlayPauseBtn,
                views.searchResultsContainer, views.trendingContainer);
        playerStateManager.setActiveDownloadsProgress(activeDownloadsProgress);
        playerStateManager.setSongProvider(new PlayerStateManager.SongProvider() {
            @Override public ArrayList<SongItem> getSongs() { return songs; }
            @Override public ArrayList<SongItem> getRecentlyPlayedList() { return recentlyPlayedList; }
            @Override public void setCurrentPlayingSong(SongItem song) { currentPlayingSong = song; }
            @Override public void setIsPlaying(boolean playing) { isPlaying = playing; }
            @Override public SongItem getCurrentPlayingSong() { return currentPlayingSong; }
            @Override public boolean isPlaying() { return isPlaying; }
        });

        songListManager = new SongListManager(this, uiRenderer, uiManager,
                favoritesManager, downloadsManager,
                views.artistSuggestionsContainer,
                views.artistSuggestionsSection,
                views.artistSuggestionsTitle,
                views.suggestionsContainer, views.suggestionsSection,
                views.suggestionsTitle,
                views.trendingContainer, views.trendingSection,
                views.newSongsContainer, views.newSongsSection,
                views.mainListSection, views.searchResultsContainer,
                views.mainListTitle, views.statusText, views.progressBar);

        songListManager.setStateProvider(new SongListManager.StateProvider() {
            @Override public ArrayList<SongItem> getSongs() { return songs; }
            @Override public ArrayList<SongItem> getRecentlyPlayedList() { return recentlyPlayedList; }
            @Override public ArrayList<SongItem> getTrendingSongs() { return trendingSongs; }
            @Override public String getCurrentViewType() { return currentViewType; }
            @Override public boolean isCustomViewActive() { return isCustomViewActive; }
            @Override public boolean isRadioScreen() { return navState.isRadioScreen(); }
            @Override public boolean isHomeScreen() { return navState.isHomeScreen(); }
            @Override public String getCurrentQuery() { return navState.getCurrentQuery(); }
            @Override public boolean isOnlyLive() { return navState.isOnlyLive(); }
            @Override public int getCurrentOffset() { return currentOffset; }
            @Override public boolean isLoadingMore() { return isLoadingMore; }
            @Override public boolean hasMoreData() { return hasMoreData; }
            @Override public SongItem getCurrentPlayingSong() { return currentPlayingSong; }
            @Override public ArrayList<SongItem> getNewSongs() { return newSongsList; }
            @Override public ArrayList<SongItem> getSuggestions() { return suggestionsList; }
            @Override public String getSuggestionsTitle() { return suggestionsTitle; }
            @Override public ArrayList<SongItem> getArtistSuggestions() { return artistSuggestionsList; }
            @Override public String getArtistSuggestionsTitle() { return artistSuggestionsTitle; }
        });
        songListManager.setStateUpdater(new SongListManager.StateUpdater() {
            @Override public void setSongs(ArrayList<SongItem> s) { songs = s; }
            @Override public void setCurrentOffset(int offset) { currentOffset = offset; }
            @Override public void setLoadingMore(boolean loading) { isLoadingMore = loading; }
            @Override public void setHasMoreData(boolean hasMore) { hasMoreData = hasMore; }
            @Override public void setIsCustomViewActive(boolean active) { isCustomViewActive = active; }
            @Override public void setCurrentViewType(String viewType) { currentViewType = viewType; }
        });

        songActionsManager = new SongActionsManager(this,
                favoritesManager, downloadsManager, playerUIManager, playerController, uiRenderer,
                songListManager, views, activeDownloadsProgress);
        songActionsManager.setStateProvider(new SongActionsManager.StateProvider() {
            @Override public ArrayList<SongItem> getSongs() { return songs; }
            @Override public ArrayList<SongItem> getRecentlyPlayedList() { return recentlyPlayedList; }
            @Override public SongItem getCurrentPlayingSong() { return currentPlayingSong; }
            @Override public boolean isCustomViewActive() { return isCustomViewActive; }
            @Override public String getCurrentViewType() { return currentViewType; }
            @Override public boolean isPlaying() { return isPlaying; }
        });
        songActionsManager.setStateUpdater(new SongActionsManager.StateUpdater() {
            @Override public void setCurrentPlayingSong(SongItem song) { currentPlayingSong = song; }
            @Override public void setIsPlaying(boolean playing) { isPlaying = playing; }
        });

        countryManager = new CountryManager(this, views.countryFilterSpinner, countryCode -> {
            navState.setSelectedCountryCode(countryCode);
            if (navState.isRadioScreen()) {
                uiManager.clearUIBeforeLoading(UIManager.ScreenMode.RADIO);
                searchController.search(navState.getCurrentQuery(), true, countryCode);
            }
        });

        navigationCoordinator = new NavigationCoordinator(this,
                views.searchInput, views.countryFilterSection,
                new NavigationCoordinator.Callbacks() {
            @Override public NavigationState getNavState() { return navState; }
            @Override public SearchController getSearchController() { return searchController; }
            @Override public CapsuleManager getCapsuleManager() { return capsuleManager; }
            @Override public UIManager getUIManager() { return uiManager; }
            @Override public SongListManager getSongListManager() { return songListManager; }
            @Override public FavoritesManager getFavoritesManager() { return favoritesManager; }
            @Override public DownloadsManager getDownloadsManager() { return downloadsManager; }
            @Override public ArrayList<SongItem> getSongs() { return songs; }
            @Override public ArrayList<SongItem> getTrendingSongs() { return trendingSongs; }
            @Override public boolean isCustomViewActive() { return isCustomViewActive; }
            @Override public String getCurrentViewType() { return currentViewType; }
            @Override public void setIsCustomViewActive(boolean active) { isCustomViewActive = active; }
            @Override public void setCurrentViewType(String viewType) { currentViewType = viewType; }
            @Override public ArrayList<String[]> getRecentSeeds() { return MainActivity.this.loadRecentSeeds(); }
            @Override public boolean hasHomeCacheData() { return searchController.hasHomeCache(); }

            @Override
            public void onHomeTasksStarted(int count) {
                pendingHomeTasks = count;
                uiManager.showProgressBar();
            }

            @Override
            public void onOperationStarted() {
                lastAppliedGeneration = searchController.getCurrentGeneration() + 1;
            }
        });

        clickListenersSetup = new ClickListenersSetup(this, views, new ClickListenersSetup.Callbacks() {
            @Override public boolean isPlaying() { return isPlaying; }
            @Override public boolean isCustomViewActive() { return isCustomViewActive; }
            @Override public String getCurrentViewType() { return currentViewType; }
            @Override public String getSelectedCountryCode() { return navState.getSelectedCountryCode(); }
            @Override public void setUserSeeking(boolean seeking) { isUserSeeking = seeking; }
            @Override public void resetProgress() { playerUIManager.resetProgress(); }
            @Override public SongItem getCurrentPlayingSong() { return currentPlayingSong; }
            @Override public void startForegroundOrService(Intent intent) { MainActivity.this.startForegroundOrService(intent); }

            @Override
            public void onSearchTextChanged(String query) {
                if (searchHistoryManager != null && query != null && query.trim().length() >= 3) {
                    searchHistoryManager.addQuery(query.trim());
                }
                lastAppliedGeneration = searchController.getCurrentGeneration() + 1;

                if (searchController != null) searchController.cancelHomeFetches();

                YouTubeExtractorHelper.resetSearchState(navState.getCurrentQuery());
                navState.goToSearch(query);
                isCustomViewActive = false;
                currentViewType = SongListManager.VIEW_SEARCH;
                uiManager.clearUIBeforeLoading(UIManager.ScreenMode.SEARCH);
                searchController.search(query, false, null);
            }

            @Override
            public void onSearchCleared() {
                hideKeyboard();
                lastAppliedGeneration = searchController.getCurrentGeneration() + 1;

                if (searchController != null) searchController.cancelHomeFetches();

                isCustomViewActive = false;
                navState.goHome();
                if (navigationCoordinator != null) {
                    navigationCoordinator.loadHomeContent(false);
                }
                checkAndFetchArtistSuggestionsIfEmpty();
            }

            @Override public void onCollapsePlayer() { playerController.collapse(); }
            @Override public void onClosePlayer() { stopMusicAndHidePlayer(); }

            @Override
            public void onTrendingSeeAll() {
                navState.goToCustomScreen(NavigationState.SCREEN_TRENDING_FULL);
                if (navigationCoordinator != null) navigationCoordinator.applyNavigationState();
            }

            @Override
            public void onClearHistory() {
                if (searchController != null) searchController.cancelHomeFetches();

                recentlyPlayedList.clear();
                favoritesManager.clearHistory();

                artistSuggestionsList.clear();
                artistSuggestionsTitle = "";
                suggestionsList.clear();
                suggestionsTitle = "💡 مختار لك";

                clearPlaybackPrefs();

                if (searchController != null) {
                    searchController.clearAllHomeCaches();
                }

                if (isCustomViewActive && SongListManager.VIEW_HISTORY.equals(currentViewType)) {
                    songs.clear();
                }
                songListManager.forceRefresh();

                if (navState.isHomeScreen() && !navState.isRadioScreen()
                        && navigationCoordinator != null) {
                    navigationCoordinator.loadHomeContent(false);
                }

                Toast.makeText(MainActivity.this, "تم مسح سجل الاستماع", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onPlayPause() {
                // ضيف بوضع الاستماع فقط: حتى زر التشغيل/الإيقاف ليس له — التحكم مع المضيف
                if (guardGuestControl()) return;
                Intent intent = new Intent(MainActivity.this, MusicService.class);
                intent.setAction(isPlaying ? MusicService.ACTION_PAUSE : MusicService.ACTION_PLAY);
                startForegroundOrService(intent);
                // نشر/طلب لحظي: كان الإيقاف والتشغيل لا يصلان للغرفة إلا بعد
                // نبضة قلب المضيف التالية (حتى 6 ثوانٍ تأخير)
                if (RoomSyncManager.get().isInRoom()) {
                    RoomSyncManager.get().publishStateNow(null, !isPlaying, null);
                }
            }
            @Override public void onNext() {
                if (RoomSyncManager.get().isInRoom() && !RoomSyncManager.get().isHost()) {
                    // الضيف يتبع قائمة المضيف فقط — لا تقديم محلي تخميني
                    if (RoomSyncManager.get().canControlPlayback()) RoomSyncManager.get().requestNext();
                    else Toast.makeText(MainActivity.this, "أنت في وضع الاستماع فقط", Toast.LENGTH_SHORT).show();
                    return;
                }
                startForegroundOrService(new Intent(MainActivity.this, MusicService.class)
                        .setAction(MusicService.ACTION_NEXT));
            }
            @Override public void onPrev() {
                if (RoomSyncManager.get().isInRoom() && !RoomSyncManager.get().isHost()) {
                    if (RoomSyncManager.get().canControlPlayback()) RoomSyncManager.get().requestPrev();
                    else Toast.makeText(MainActivity.this, "أنت في وضع الاستماع فقط", Toast.LENGTH_SHORT).show();
                    return;
                }
                startForegroundOrService(new Intent(MainActivity.this, MusicService.class)
                        .setAction(MusicService.ACTION_PREV));
            }
            @Override
            public void onUserSeek(int positionMs) {
                // بوابة صلاحية: التمرير للمضيف/الضيف المتحكم فقط
                if (RoomSyncManager.get().isInRoom() && !RoomSyncManager.get().canControlPlayback()) {
                    Toast.makeText(MainActivity.this,
                            "أنت في وضع الاستماع فقط — التحكم بالتمرير للمضيف", Toast.LENGTH_SHORT).show();
                    return;
                }
                startForegroundOrService(new Intent(MainActivity.this, MusicService.class)
                        .setAction(MusicService.ACTION_SEEK)
                        .putExtra("position", positionMs));
                if (RoomSyncManager.get().isInRoom()) {
                    // نشر/طلب لحظي بالموضع الجديد (كان التمرير لا يُنشر أبداً)
                    RoomSyncManager.get().publishStateNow(null, null, (long) positionMs);
                }
            }
            @Override
            public void onFavoriteToggle() {
                if (currentPlayingSong != null) {
                    favoritesManager.toggleFavorite(currentPlayingSong);
                    playerUIManager.updateFavoriteButton(
                            favoritesManager.isFavorite(currentPlayingSong.getVideoId()));
                    if (isCustomViewActive && SongListManager.VIEW_FAVORITES.equals(currentViewType)) {
                        songs.clear();
                        songs.addAll(favoritesManager.getFavorites());
                        songListManager.updateUI();
                    }
                }
            }
            @Override
            public void onDownloadToggle() {
                if (currentPlayingSong == null) return;
                String videoId = currentPlayingSong.getVideoId();
                if (downloadsManager.isDownloaded(videoId)) {
                    boolean deleted = downloadsManager.deleteDownloadedSong(currentPlayingSong);
                    if (deleted) {
                        playerUIManager.updateDownloadButton(currentPlayingSong,
                                downloadsManager, activeDownloadsProgress);
                        uiRenderer.updateCardProgress(views.searchResultsContainer,
                                views.trendingContainer, videoId, -1);
                        if (isCustomViewActive && SongListManager.VIEW_DOWNLOADS.equals(currentViewType)) {
                            songListManager.reloadCurrentCustomViewList();
                            songListManager.updateUI();
                        }
                        Toast.makeText(MainActivity.this, getString(R.string.msg_removed_from_downloads), Toast.LENGTH_SHORT).show();
                    }
                    return;
                }

                if (downloadsManager.isDownloading(videoId)) {
                    downloadsManager.cancelDownload(videoId);
                    activeDownloadsProgress.remove(videoId);
                    playerUIManager.updateDownloadButton(currentPlayingSong,
                            downloadsManager, activeDownloadsProgress);
                    uiRenderer.updateCardProgress(views.searchResultsContainer,
                            views.trendingContainer, videoId, -1);
                } else {
                    songActionsManager.startDownload(currentPlayingSong);
                }
            }
        });

        navigationCoordinator.setProgrammaticNotifier(programmatic -> {
            if (clickListenersSetup != null) {
                clickListenersSetup.setProgrammaticSearchChange(programmatic);
            }
        });
    }

    private UIRenderer.CardClickListener createCardClickListener() {
        return new UIRenderer.CardClickListener() {
            @Override public void onCardClick(SongItem song) {
                if (!RoomSyncManager.get().canControlPlayback()) {
                    Toast.makeText(MainActivity.this, "أنت في وضع الاستماع فقط — اطلب صلاحية التحكم من المضيف", Toast.LENGTH_SHORT).show();
                    return;
                }
                songActionsManager.onSongSelected(song);
            }
            @Override public void onCardLongClick(View view, SongItem song) {
                uiRenderer.showSongOptionsMenu(view, song, isCustomViewActive);
            }
            @Override public void onOptionClick(View view, SongItem song, String viewType) {
                songActionsManager.handleOptionClick(song, viewType);
            }
            @Override
            public void onQueueRemove(SongItem song) {
                Intent intent = new Intent(MainActivity.this, MusicService.class);
                intent.setAction(MusicService.ACTION_ADD_TO_QUEUE);
                intent.putExtra("song_item", song);
                startForegroundOrService(intent);
                Toast.makeText(MainActivity.this, getString(R.string.msg_added_to_queue), Toast.LENGTH_SHORT).show();
            }
            @Override
            public void onFavoriteToggle(SongItem song) {
                favoritesManager.toggleFavorite(song);
                if (isCustomViewActive) songListManager.reloadCurrentCustomViewList();
                songListManager.updateUI();
            }
            @Override
            public void onDownloadToggle(View view, SongItem song) {
                songActionsManager.startDownload(song);
            }
            @Override
            public void onDownloadCancel(SongItem song) {
                downloadsManager.cancelDownload(song.getVideoId());
                activeDownloadsProgress.remove(song.getVideoId());
                playerUIManager.updateDownloadButton(currentPlayingSong,
                        downloadsManager, activeDownloadsProgress);
                uiRenderer.updateCardProgress(views.searchResultsContainer,
                        views.trendingContainer, song.getVideoId(), -1);
                Toast.makeText(MainActivity.this, getString(R.string.msg_download_cancelled), Toast.LENGTH_SHORT).show();
            }
            @Override
            public void onDownloadDelete(SongItem song) {
                if (song == null) return;
                boolean deleted = downloadsManager.deleteDownloadedSong(song);
                if (deleted) {
                    playerUIManager.updateDownloadButton(currentPlayingSong,
                            downloadsManager, activeDownloadsProgress);
                    uiRenderer.updateCardProgress(views.searchResultsContainer,
                            views.trendingContainer, song.getVideoId(), -1);
                    if (isCustomViewActive && SongListManager.VIEW_DOWNLOADS.equals(currentViewType)) {
                        songListManager.reloadCurrentCustomViewList();
                        songListManager.updateUI();
                    }
                    Toast.makeText(MainActivity.this, getString(R.string.msg_removed_from_downloads), Toast.LENGTH_SHORT).show();
                }
            }
        };
    }

    @Override
    public void onSearchStart() {
        ShimmerHelper.showListSkeleton(this, views.searchResultsContainer, 5);
        if (navState.isHomeScreen() && !navState.isRadioScreen()) return;
        uiManager.showProgressBar();
    }

    @Override
    public void onSearchComplete(ArrayList<SongItem> results, boolean onlyLive,
                                  String query, int generation) {
        ShimmerHelper.clear();
        boolean isHomeQuery = isHomeSection(query);

        if (!isHomeQuery) {
            if (generation < lastAppliedGeneration) {
                stopSwipeRefreshing();
                return;
            }
            lastAppliedGeneration = generation;
            uiManager.hideProgressBar();
            stopSwipeRefreshing();
        } else {
            decrementPendingIfHome(query);
        }

        if (isHomeQuery) {
            handleHomeSection(results, onlyLive, query);
        } else {
            handleGeneralSection(results, onlyLive, query);
        }
    }

    @Override
    public void onSearchError(String message, int generation) {
        ShimmerHelper.clear();
        decrementPendingIfHome(null);

        if (!navState.isHomeScreen() || navState.isRadioScreen()) {
            uiManager.hideProgressBar();
            stopSwipeRefreshing();
        }

        applySearchError(message);
    }

    private void decrementPendingIfHome(String query) {
        boolean isHome = (query != null && isHomeSection(query))
                || (navState.isHomeScreen() && !navState.isRadioScreen());

        if (isHome && pendingHomeTasks > 0) {
            pendingHomeTasks--;
            if (pendingHomeTasks == 0) {
                stopSwipeRefreshing();
            }
        }
    }

    private boolean isHomeSection(String query) {
        return SearchController.QUERY_HOME_TRENDING.equals(query)
                || SearchController.QUERY_HOME_NEW_2026.equals(query)
                || SearchController.QUERY_HOME_SUGGESTIONS.equals(query)
                || SearchController.QUERY_HOME_ARTIST.equals(query);
    }

    private void handleHomeSection(ArrayList<SongItem> results, boolean onlyLive, String query) {
        if (views != null && views.statusText != null && navState.isHomeScreen()) {
            views.statusText.setText("");
            views.statusText.setVisibility(View.GONE);
        }

        if (SearchController.QUERY_HOME_TRENDING.equals(query)) {
            handleHomeTrending(results);
        } else if (SearchController.QUERY_HOME_NEW_2026.equals(query)) {
            handleHomeNewSongs(results);
        } else if (SearchController.QUERY_HOME_SUGGESTIONS.equals(query)) {
            handleHomeSuggestions(results);
        } else if (SearchController.QUERY_HOME_ARTIST.equals(query)) {
            handleArtistSuggestions(results);
        }
    }

    private void handleHomeTrending(ArrayList<SongItem> results) {
        if (results != null && results.size() < 3
                && trendingRetryCount < MAX_TRENDING_RETRIES) {
            trendingRetryCount++;
            mainHandler.postDelayed(() -> {
                if (navigationCoordinator != null) navigationCoordinator.loadHomeContent();
            }, 2000);
            return;
        }
        if (results != null && results.size() >= 3) trendingRetryCount = 0;

        trendingSongs.clear();
        if (results != null) trendingSongs.addAll(results);

        if (navState.isHomeScreen() && !navState.isRadioScreen()) {
            currentViewType = SongListManager.VIEW_HOME;
            songListManager.updateUI();
        }
    }

    private void handleHomeNewSongs(ArrayList<SongItem> results) {
        newSongsList.clear();
        if (results != null) newSongsList.addAll(results);
        if (navState.isHomeScreen() && !navState.isRadioScreen()) {
            songListManager.updateUI();
        }
        preloadThumbnails(newSongsList, 5);
    }

    private void handleHomeSuggestions(ArrayList<SongItem> results) {
        suggestionsList.clear();
        if (results != null) suggestionsList.addAll(results);

        suggestionsTitle = "💡 مختار لك";

        if (navState.isHomeScreen() && !navState.isRadioScreen()) {
            songListManager.updateUI();
        }
        preloadThumbnails(suggestionsList, 5);
    }

    private void handleArtistSuggestions(ArrayList<SongItem> results) {
        artistSuggestionsList.clear();
        if (results != null) artistSuggestionsList.addAll(results);

        if (artistSuggestionsList.isEmpty()) {
            artistSuggestionsTitle = "";
            if (views != null && views.artistSuggestionsSection != null) {
                views.artistSuggestionsSection.setVisibility(View.GONE);
            }
            if (navState.isHomeScreen() && !navState.isRadioScreen()) {
                songListManager.updateUI();
            }
            return;
        }

        ArrayList<String[]> seeds = loadRecentSeeds();
        StringBuilder artistsSb = new StringBuilder();
        int shown = 0;
        for (String[] seed : seeds) {
            String artist = extractArtistForTitle(seed[1]);
            if (artist != null && !artist.isEmpty()
                    && artistsSb.indexOf(artist) < 0) {
                if (shown > 0) artistsSb.append("، ");
                artistsSb.append(artist);
                shown++;
                if (shown >= 3) break;
            }
        }

        if (shown > 0) {
            artistSuggestionsTitle = "🎵 لأنك استمعت لـ " + artistsSb;
        } else {
            artistSuggestionsTitle = "";
        }

        if (views != null && views.artistSuggestionsSection != null) {
            views.artistSuggestionsSection.setVisibility(View.VISIBLE);
        }

        if (navState.isHomeScreen() && !navState.isRadioScreen()) {
            if (songListManager != null) {
                songListManager.forceRefresh();
            }
        }
        preloadThumbnails(artistSuggestionsList, 5);
    }

    private String extractArtistForTitle(String title) {
        if (title == null) return null;
        title = title.trim();
        if (title.isEmpty()) return null;

        int dashIdx = title.indexOf(" - ");
        if (dashIdx > 0) title = title.substring(0, dashIdx).trim();

        int pipeIdx = title.indexOf(" | ");
        if (pipeIdx > 0) title = title.substring(0, pipeIdx).trim();

        int colonIdx = title.indexOf(" : ");
        if (colonIdx > 0) title = title.substring(0, colonIdx).trim();

        if (title.contains(" x ")) title = title.split(" x ")[0].trim();
        if (title.contains(" X ")) title = title.split(" X ")[0].trim();
        if (title.contains(" feat ")) title = title.split(" feat ")[0].trim();
        if (title.contains(" Feat ")) title = title.split(" Feat ")[0].trim();

        if (title.length() > 30) return title.substring(0, 30).trim();
        return title;
    }

    private void handleGeneralSection(ArrayList<SongItem> results, boolean onlyLive, String query) {
        if (navState.isSearchScreen()) {
            currentViewType = SongListManager.VIEW_SEARCH;
        } else if (navState.isRadioScreen()) {
            currentViewType = SongListManager.VIEW_HOME;
        }

        currentOffset = results != null ? results.size() : 0;
        hasMoreData = !onlyLive;
        isLoadingMore = false;

        songs.clear();
        if (results != null) songs.addAll(results);

        String title = navState.isRadioScreen() ? "راديو الأثير"
                : navState.isSearchScreen() ? "نتائج البحث" : "المقترحات";
        views.mainListTitle.setText(title);
        songListManager.updateUI();

        if (views != null && views.statusText != null) {
            views.statusText.setVisibility(View.VISIBLE);
            views.statusText.setText("النتائج: " + songs.size() + (onlyLive ? " (مباشر)" : ""));
        }

        if (songs.isEmpty()) {
            uiManager.showEmptyState(views.searchResultsContainer,
                    "لا توجد نتائج مطابقة لبحثك");
        }
        preloadThumbnails(songs, 5);
    }

    private void preloadThumbnails(ArrayList<SongItem> list, int limit) {
        if (list == null) return;
        int count = Math.min(limit, list.size());
        for (int i = 0; i < count; i++) {
            String url = list.get(i).getThumbnailUrl();
            if (url != null && !url.isEmpty()) ImageLoader.preload(url);
        }
    }

    private void applySearchError(String message) {
        if (navState.isHomeScreen() && !navState.isRadioScreen()
                && trendingRetryCount < MAX_TRENDING_RETRIES) {
            trendingRetryCount++;
            mainHandler.postDelayed(() -> {
                if (navigationCoordinator != null) navigationCoordinator.loadHomeContent();
            }, 2000);
            return;
        }

        if (navState.isHomeScreen() && !navState.isRadioScreen()) {
            return;
        }

        songs.clear();
        songListManager.updateUI();
        if (views != null && views.statusText != null) {
            views.statusText.setVisibility(View.VISIBLE);
            views.statusText.setText(message);
        }
        uiManager.showEmptyState(views.searchResultsContainer, message);
    }

    @Override
    public void onTimeUpdate(int current, int total, boolean isLive) {
        // ── مزامنة الغرف: هذا البث يعمل فقط أثناء التشغيل الفعلي ──
        if (RoomSyncManager.get().isHost()) {
            // المرحلة 2 + مرساة دورية كل ثانيتين: موضع حقيقي مضبوط
            long nowWall = System.currentTimeMillis();
            if (nowWall - lastHostAnchorPublishAt >= 2000L) {
                lastHostAnchorPublishAt = nowWall;
                RoomSyncManager.get().publishStateNow(null, Boolean.TRUE, (long) current);
            }
        } else if (RoomSyncManager.get().isInRoom() && RoomSyncManager.get().isGuestAwaitingSong()
                && MusicService.isPreparedStatic) {
            // الضيف جهّز أغنية المضيف: أكمل (بحث دقيق + تشغيل/توقف حسب الحالة)
            applyGuestActions(RoomSyncManager.get().onGuestPlayerPrepared());
        }

        if ((isPlaying || current > 0) && views.playerContainer.getVisibility() != View.VISIBLE) {
            views.playerContainer.setVisibility(View.VISIBLE);
        }

        boolean liveNow = isLive || total <= 0;

        if (lastLiveState == null || lastLiveState != liveNow) {
            lastLiveState = liveNow;
            playerController.setLive(liveNow);
            playerUIManager.applyLiveState(liveNow);
        }

        if (liveNow) return;

        if (views.expandedSeekBar != null) {
            views.expandedSeekBar.setVisibility(View.VISIBLE);
            views.expandedSeekBar.setEnabled(true);
        }

        if (total != lastTotalMs) {
            lastTotalMs = total;
            if (views.expandedSeekBar != null) views.expandedSeekBar.setMax(total);
        }

        if (!isUserSeeking && views.expandedSeekBar != null) {
            views.expandedSeekBar.setProgress(current);
        }

        if (views.expandedCurrentTime != null) {
            String curText = PlayerUIManager.formatTime(current);
            if (!curText.equals(lastCurrentTimeText)) {
                views.expandedCurrentTime.setText(curText);
                lastCurrentTimeText = curText;
            }
        }
        if (views.expandedTotalTime != null) {
            String totText = PlayerUIManager.formatTime(total);
            if (!totText.equals(lastTotalTimeText)) {
                views.expandedTotalTime.setText(totText);
                lastTotalTimeText = totText;
            }
        }

        if (views.playerProgress != null && total > 0 && !playerController.isExpanded()) {
            views.playerProgress.setVisibility(View.VISIBLE);
            int miniProgress = (int) ((current * 100L) / total);
            if (miniProgress != lastMiniProgress) {
                views.playerProgress.setProgress(miniProgress);
                lastMiniProgress = miniProgress;
            }
        }
    }

    @Override
    public void onStopped() {
        isPlaying = false;
        currentPlayingSong = null;
        resetPlayerUIAfterStop();

        // Keep activity task intact when playback stops from notification.
    }

    @Override
    public void onSongChanged(String title, String thumb) {
        playerUIManager.resetProgress();
        resetTimeCaches();
        views.miniPlayerTitle.setText(title);
        views.expandedTitle.setText(title);
        if (paletteColorHelper != null) {
            paletteColorHelper.applyDynamicGradient(this, thumb, views.expandedView);
        }
        if (RoomSyncManager.get().isInRoom()) {
            if (!isApplyingRemoteRoomSync) {
                // نشر مرحلي (المرحلة 1): أغنية جديدة متوقفة عند 0 — الضيوف
                // يجهزونها بالتوازي مع استخراج صوت المضيف وبلا صوت، ثم تعلَن
                // "مشغلة" فقط عند بدء التشغيل الفعلي (خطاف onTimeUpdate)
                SongItem pushSong = currentPlayingSong != null ? currentPlayingSong : MusicService.currentSongStatic;
                RoomSyncManager.get().publishStateNow(pushSong, Boolean.FALSE, 0L);
            }
            // الضيف انحرف عن أغنية المضيف (تقديم محلي قديم)؟ أعد المزامنة فوراً
            if (!RoomSyncManager.get().isHost() && !isApplyingRemoteRoomSync) {
                RoomSyncManager.RoomState rs = RoomSyncManager.get().getCurrentState();
                SongItem playing = currentPlayingSong != null ? currentPlayingSong : MusicService.currentSongStatic;
                if (rs != null && rs.videoId != null && !rs.videoId.isEmpty()
                        && playing != null && !rs.videoId.equals(playing.getVideoId())) {
                    isApplyingRemoteRoomSync = true;
                    long target = RoomSyncManager.get().computeTargetPositionMs(rs);
                    songActionsManager.onSongSelected(toRemoteSongItem(rs), rs.isLive ? -1L : target);
                    mainHandler.postDelayed(() -> isApplyingRemoteRoomSync = false, 2500L);
                }
            }
        }

        SongItem serviceSong = MusicService.currentSongStatic;
        String matchId = (serviceSong != null && serviceSong.getVideoId() != null
                && !serviceSong.getVideoId().isEmpty()) ? serviceSong.getVideoId() : null;

        boolean found = matchSongInLists(title, matchId);

        boolean isOnHomeScreen = navState.isHomeScreen() && !navState.isRadioScreen();

        if (found && currentPlayingSong != null && isOnHomeScreen) {
            searchController.fetchHomeGenericSuggestions();
        }

        if (isCustomViewActive && SongListManager.VIEW_HISTORY.equals(currentViewType)
                && currentPlayingSong != null) {
            songs.clear();
            songs.addAll(recentlyPlayedList);
            songListManager.updateUI();
        }

        updatePlayerUIForSong(thumb);
    }

    private boolean matchSongInLists(String title, String matchId) {
        for (SongItem item : songs) {
            if (songMatches(item, title, matchId)) {
                applyMatchedSong(item);
                return true;
            }
        }
        if (MusicService.playlist != null) {
            for (SongItem item : MusicService.playlist) {
                if (songMatches(item, title, matchId)) {
                    applyMatchedSong(item);
                    return true;
                }
            }
        }
        if (MusicService.currentSongStatic != null && songMatches(MusicService.currentSongStatic, title, matchId)) {
            applyMatchedSong(MusicService.currentSongStatic);
            return true;
        }
        return false;
    }

    private void applyMatchedSong(SongItem item) {
        currentPlayingSong = item;
        views.expandedArtist.setText(item.getChannel());
        if (views.miniPlayerArtist != null) views.miniPlayerArtist.setText(item.getChannel());

        playerUIManager.updateFavoriteButton(favoritesManager.isFavorite(item.getVideoId()));
        playerUIManager.updateDownloadButton(currentPlayingSong, downloadsManager, activeDownloadsProgress);

        boolean isLive = item.isLive() || item.isRadio();
        playerUIManager.applyLiveState(isLive);
        playerController.setLive(isLive);
        lastLiveState = isLive;

        String itemId = item.getVideoId();
        removeFromListById(recentlyPlayedList, itemId);
        recentlyPlayedList.add(0, item);

        final ArrayList<SongItem> recentSnapshot = new ArrayList<>(recentlyPlayedList);
        ioExecutor.execute(() -> favoritesManager.saveRecentlyPlayed(recentSnapshot));
        saveLastPlayed(item);
    }

    private void updatePlayerUIForSong(String thumb) {
        isPlaying = true;
        views.miniPlayPauseBtn.setImageDrawable(AppIcons.pause(this));
        views.expandedPlayPauseBtn.setImageDrawable(AppIcons.pause(this));

        if (currentPlayingSong != null) {
            uiRenderer.applyThumbnailToView(views.miniPlayerImage, currentPlayingSong);
            uiRenderer.applyThumbnailToView(views.cdImage, currentPlayingSong);
        } else {
            ImageLoader.load(views.miniPlayerImage, thumb);
            ImageLoader.load(views.cdImage, thumb);
        }

        uiRenderer.updateAllPlayingStates(views.searchResultsContainer, views.trendingContainer,
                currentPlayingSong != null ? currentPlayingSong.getTitle() : null);
        if (playerController.isExpanded()) playerController.startCdGlow();
    }

    @Override
    public void onPlaybackStateChanged(boolean isPlaying) {
        this.isPlaying = isPlaying;
        if (isPlaying) {
            views.miniPlayPauseBtn.setImageDrawable(AppIcons.pause(this));
            views.expandedPlayPauseBtn.setImageDrawable(AppIcons.pause(this));
        } else {
            views.miniPlayPauseBtn.setImageDrawable(AppIcons.play(this));
            views.expandedPlayPauseBtn.setImageDrawable(AppIcons.play(this));
        }
        playerController.setPlaying(isPlaying);
    }

    @Override
    public void onRequestMix(String seedTitle) {
        // الميكس قرار المستقل/المضيف فقط — ضيف الاستماع يتبع قائمة المضيف
        if (guardGuestControl()) return;
        songActionsManager.fetchAndPlayMix(seedTitle);
    }

    private void checkAndFetchArtistSuggestionsIfEmpty() {
        ArrayList<String[]> seeds = loadRecentSeeds();
        if (!seeds.isEmpty() && artistSuggestionsList.isEmpty() && searchController != null) {
            searchController.fetchHomeArtistSuggestionsFromSeeds(seeds);
        }
    }

    private void setupOnBackPressedDispatcher() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                hideKeyboard();

                if (playerController != null && playerController.isExpanded()) {
                    playerController.collapse();
                    return;
                }

                if (views != null && views.searchInput != null && views.searchInput.getText().length() > 0) {
                    if (clickListenersSetup != null) clickListenersSetup.setProgrammaticSearchChange(true);
                    views.searchInput.setText("");
                    if (clickListenersSetup != null) clickListenersSetup.setProgrammaticSearchChange(false);

                    if (searchController != null) searchController.cancelHomeFetches();

                    if (views.countryFilterSection != null) {
                        views.countryFilterSection.setVisibility(View.GONE);
                    }

                    if (uiManager != null) uiManager.clearStatusText();

                    isCustomViewActive = false;
                    navState.goHome();
                    if (navigationCoordinator != null) {
                        navigationCoordinator.loadHomeContent(false);
                    }
                    checkAndFetchArtistSuggestionsIfEmpty();
                    return;
                }

                if ((navState != null && !navState.isHomeScreen()) || isCustomViewActive) {
                    if (searchController != null) searchController.cancelHomeFetches();

                    if (views != null && views.countryFilterSection != null) {
                        views.countryFilterSection.setVisibility(View.GONE);
                    }

                    if (uiManager != null) uiManager.clearStatusText();

                    isCustomViewActive = false;
                    navState.goHome();
                    if (navigationCoordinator != null) {
                        navigationCoordinator.loadHomeContent(false);
                    }
                    checkAndFetchArtistSuggestionsIfEmpty();
                    return;
                }

                if (navState != null && !CapsuleManager.CAPSULE_TRENDING.equals(navState.getActiveCapsuleId())) {
                    if (searchController != null) searchController.cancelHomeFetches();

                    if (views != null && views.countryFilterSection != null) {
                        views.countryFilterSection.setVisibility(View.GONE);
                    }

                    if (uiManager != null) uiManager.clearStatusText();

                    if (capsuleManager != null) {
                        capsuleManager.setActiveCapsule(CapsuleManager.CAPSULE_TRENDING);
                    }

                    navState.goHome();
                    isCustomViewActive = false;

                    if (navigationCoordinator != null) {
                        navigationCoordinator.loadHomeContentRefreshHome();
                    }
                    checkAndFetchArtistSuggestionsIfEmpty();
                    return;
                }

                boolean isActuallyPlaying = MusicService.isPlayingStatic || isPlaying;
                if (isActuallyPlaying) {
                    if (exitConfirmShown) {
                        moveTaskToBack(true);
                    } else {
                        exitConfirmShown = true;
                        Toast.makeText(MainActivity.this, "اضغط مرة أخرى للخروج (سيبقى الصوت يعمل بالخلفية)", Toast.LENGTH_SHORT).show();
                        mainHandler.postDelayed(() -> exitConfirmShown = false, 2000);
                    }
                } else {
                    Intent serviceIntent = new Intent(MainActivity.this, MusicService.class);
                    stopService(serviceIntent);
                    finish();
                }
            }
        });
    }

    private void setupCapsules() {
        if (views.capsulesContainer == null) return;

        capsuleManager = new CapsuleManager(this, views.capsulesContainer);
        capsuleManager.setOnCapsuleSelected(capsule -> {
            capsuleManager.setActiveCapsule(capsule.getId());
            navState.goToCapsule(capsule.getId(), capsule.getQuery(), capsule.isLive());
            if (navigationCoordinator != null) navigationCoordinator.applyNavigationState();
        });
        capsuleManager.build();
    }

    private void setupScrollListener() {
        if (views.searchResultsContainer == null) return;

        views.searchResultsContainer.post(() -> {
            View parent = (View) views.searchResultsContainer.getParent();
            while (parent != null) {
                String className = parent.getClass().getName();
                if (parent instanceof android.widget.ScrollView
                        || parent instanceof androidx.core.widget.NestedScrollView
                        || parent instanceof androidx.recyclerview.widget.RecyclerView
                        || className.contains("ScrollView")
                        || className.contains("RecyclerView")) {
                    break;
                }
                parent = (parent.getParent() instanceof View)
                        ? (View) parent.getParent() : null;
            }
            if (parent == null) return;

            final View parentScrollView = parent;
            final android.view.ViewTreeObserver.OnScrollChangedListener listener = () -> {
                if (navState.isHomeScreen() && !navState.isRadioScreen()) return;

                if (!isLoadingMore && hasMoreData && !songs.isEmpty()
                        && currentOffset > 0 && !isCustomViewActive) {
                    int scrollY = parentScrollView.getScrollY();
                    int height = parentScrollView.getHeight();
                    int contentHeight = views.searchResultsContainer.getMeasuredHeight();
                    if (contentHeight <= 0) return;
                    if (scrollY + height >= contentHeight - 400) loadMoreSongs();
                }
            };
            parentScrollView.getViewTreeObserver().addOnScrollChangedListener(listener);
        });
    }

    private void loadMoreSongs() {
        if (navState.isHomeScreen() && !navState.isRadioScreen()) return;
        if (isLoadingMore || !hasMoreData || isCustomViewActive) return;

        isLoadingMore = true;
        mainHandler.post(() -> {
            if (views != null && views.statusText != null) {
                views.statusText.setVisibility(View.VISIBLE);
                views.statusText.setText("جاري تحميل المزيد...");
            }
            uiManager.showProgressBar();
        });

        String cleanQuery = navState.getCurrentQuery();
        if (cleanQuery != null) cleanQuery = cleanQuery.trim();
        final String finalQuery = cleanQuery;

        YouTubeExtractorHelper.searchYouTubeMore(finalQuery,
                new YouTubeExtractorHelper.SearchCallback() {
            @Override
            public void onSuccess(ArrayList<SongItem> results) {
                uiManager.hideProgressBar();
                isLoadingMore = false;

                if (results == null || results.isEmpty()) {
                    hasMoreData = false;
                    if (views != null && views.statusText != null) {
                        views.statusText.setVisibility(View.VISIBLE);
                        views.statusText.setText("النتائج: " + songs.size() + " (النهاية)");
                    }
                    return;
                }

                songs.addAll(results);
                currentOffset += results.size();
                songListManager.appendSongsToUI(results);
                if (views != null && views.statusText != null) {
                    views.statusText.setVisibility(View.VISIBLE);
                    views.statusText.setText("النتائج: " + songs.size());
                }
            }

            @Override
            public void onError(Exception e) {
                uiManager.hideProgressBar();
                isLoadingMore = false;
            }
        });
    }

    private void setupWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            Window window = getWindow();
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.setStatusBarColor(Color.parseColor("#0A0A0F"));
            window.setNavigationBarColor(Color.parseColor("#0A0A0F"));

            WindowInsetsControllerCompat controller =
                    new WindowInsetsControllerCompat(window, window.getDecorView());
            controller.setAppearanceLightStatusBars(false);
            controller.setAppearanceLightNavigationBars(false);
        }
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                        new String[]{android.Manifest.permission.POST_NOTIFICATIONS},
                        REQ_NOTIFICATIONS);
            }
        }
    }

    private void startForegroundOrService(Intent intent) {
        try {
            String action = intent.getAction();
            if (MusicService.ACTION_GET_STATE.equals(action)
                    || MusicService.ACTION_ADD_TO_QUEUE.equals(action)) {
                startService(intent);
            } else {
                ContextCompat.startForegroundService(this, intent);
            }
        } catch (IllegalStateException e) {
            Log.e(TAG, "Foreground service start not allowed: " + e.getMessage());
        } catch (Exception e) {
            Log.e(TAG, "Failed to start service: " + e.getMessage());
        }
    }

    private boolean songMatches(SongItem item, String title, String videoId) {
        if (item == null) return false;
        if (videoId != null && !videoId.isEmpty()) {
            return item.getVideoId() != null && item.getVideoId().equals(videoId);
        }
        return item.getTitle() != null && item.getTitle().equals(title);
    }

    private void resetPlayerUIAfterStop() {
        playerUIManager.resetProgress();
        resetTimeCaches();

        if (playerController.isExpanded()) playerController.collapse();
        views.playerContainer.setVisibility(View.GONE);
        views.collapsedView.setVisibility(View.VISIBLE);
        views.collapsedView.setAlpha(1f);
        views.expandedView.setVisibility(View.GONE);
        views.expandedView.setAlpha(1f);
        if (views.playerProgress != null) views.playerProgress.setVisibility(View.VISIBLE);
        playerController.stopCdRotation();
        playerController.stopCdGlow();
        uiRenderer.updateAllPlayingStates(views.searchResultsContainer,
                views.trendingContainer, null);
    }

    private void resetTimeCaches() {
        lastLiveState = null;
        lastTotalMs = -1;
        lastMiniProgress = -1;
        lastCurrentTimeText = "";
        lastTotalTimeText = "";
    }

    private void stopMusicAndHidePlayer() {
        Intent intent = new Intent(MainActivity.this, MusicService.class);
        stopService(intent);
        isPlaying = false;
        currentPlayingSong = null;
        // المضيف أغلق المشغّل كلياً: "لا أغنية في الغرفة" — ينطفئ مشغّل
        // الضيوف أيضاً (خدمة + واجهة) بدل بقائه معلقاً على الأغنية السابقة
        if (RoomSyncManager.get().isInRoom() && RoomSyncManager.get().isHost()) {
            RoomSyncManager.get().publishHostPlayerCleared();
        }
        resetPlayerUIAfterStop();
    }

    private void removeFromListById(ArrayList<SongItem> list, String videoId) {
        if (list == null || videoId == null) return;
        for (int i = list.size() - 1; i >= 0; i--) {
            String id = list.get(i).getVideoId();
            if (id != null && id.equals(videoId)) { list.remove(i); return; }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        isActivityResumed = true;
        playerStateManager.applyStaticStateFromService();
        playerStateManager.syncPlayerStateFromService();
        // فحص التحديث من GitHub Releases عند فتح التطبيق (مضبوط داخلياً:
        // مرة كل 4 ساعات كحد أقصى، تنزيل صامت، ثم استئذان للتثبيت)
        UpdaterManager.get(this).onAppOpened(this);
    }

    @Override
    protected void onPause() {
        super.onPause();
        isActivityResumed = false;
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_MODERATE) {
            ImageLoader.trimCache();
            if (searchController != null) searchController.trimCache();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        mainHandler.removeCallbacksAndMessages(null);
        if (clickListenersSetup != null) clickListenersSetup.release();
        if (receiverManager != null) receiverManager.unregister();
        if (playerController != null) playerController.release();
        if (uiRenderer != null) uiRenderer.stopPlayingAnimation();
        if (capsuleManager != null) capsuleManager.cleanup();
        if (downloadsManager != null) downloadsManager.shutdown();
        if (paletteColorHelper != null) paletteColorHelper.release();
        ShimmerHelper.clear();

        if (isFinishing() || isDestroyed()) {
            ImageLoader.clearCache();
            if (searchController != null) searchController.clearCache();
        }

        boolean isServicePlaying = MusicService.isPlayingStatic || isPlaying;
        if (!isServicePlaying) {
            Intent serviceIntent = new Intent(MainActivity.this, MusicService.class);
            serviceIntent.setPackage(getPackageName());
            stopService(serviceIntent);
        }

        ioExecutor.shutdown();
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Pro Features: Lyrics, Draggable Queue, EQ/Timer, Playlists & Floating Bottom Nav
    // ═══════════════════════════════════════════════════════════

    private void setupProFeaturesAndBottomNav() {
        // Lyrics Sheet (synced LRC + tap-to-seek)
        if (views.expandedLyricsBtn != null) {
            views.expandedLyricsBtn.setOnClickListener(v -> {
                String t = MusicService.currentTitle != null ? MusicService.currentTitle : "";
                String a = MusicService.currentArtist != null ? MusicService.currentArtist : "";
                if (t.isEmpty()) {
                    Toast.makeText(this, "شغّل أغنية أولاً لعرض كلماتها", Toast.LENGTH_SHORT).show();
                    return;
                }
                new LyricsSheetDialog(this, t, a, posMs -> {
                    if (guardGuestControl()) return;
                    Intent seekIntent = new Intent(MainActivity.this, MusicService.class)
                            .setAction(MusicService.ACTION_SEEK)
                            .putExtra("position", (int) posMs);
                    startService(seekIntent);
                }).show();
            });
        }

        // Draggable Queue Sheet
        if (views.expandedQueueBtn != null) {
            views.expandedQueueBtn.setOnClickListener(v ->
                    new QueueBottomSheetDialog(this, (song, list, index) -> {
                        if (guardGuestControl()) return;
                        if (songActionsManager != null) songActionsManager.onSongSelected(song);
                    }).show()
            );
        }

        // Audio Equalizer, Bass Boost, Playback Speed & Sleep Timer Sheet
        if (views.expandedEqBtn != null) {
            views.expandedEqBtn.setOnClickListener(v ->
                    new AudioToolsDialog(this, new AudioToolsDialog.Callback() {
                        @Override
                        public void onSpeedSelected(float speed) {
                            Intent i = new Intent(MainActivity.this, MusicService.class)
                                    .setAction(MusicService.ACTION_SET_SPEED)
                                    .putExtra("speed", speed);
                            startService(i);
                            updateActiveToolsBadge();
                        }

                        @Override
                        public void onSleepTimerChanged(int minutes) {
                            AudioEffectsManager fx = AudioEffectsManager.get(MainActivity.this);
                            if (minutes == -1) {
                                fx.setStopAfterCurrentTrack(true);
                                updateActiveToolsBadge();
                                return;
                            }
                            fx.setStopAfterCurrentTrack(false);
                            fx.startSleepTimer(minutes, new AudioEffectsManager.SleepTimerListener() {
                                @Override
                                public void onTick(long remainingMs) {
                                    updateActiveToolsBadge();
                                }

                                @Override
                                public void onFinished() {
                                    updateActiveToolsBadge();
                                    startService(new Intent(MainActivity.this, MusicService.class)
                                            .setAction(MusicService.ACTION_PAUSE));
                                    Toast.makeText(MainActivity.this, "توقف التشغيل بواسطة مؤقت النوم", Toast.LENGTH_LONG).show();
                                }
                            });
                            updateActiveToolsBadge();
                        }
                    }).show()
            );
        }

        // Add Current Song to Custom Playlist Sheet
        if (views.expandedPlaylistBtn != null) {
            views.expandedPlaylistBtn.setOnClickListener(v -> {
                SongItem target = currentPlayingSong != null ? currentPlayingSong : MusicService.currentSongStatic;
                if (target == null) {
                    Toast.makeText(this, "شغّل أغنية أولاً لإضافتها إلى قائمة", Toast.LENGTH_SHORT).show();
                    return;
                }
                new PlaylistsDialog(this, target, null).show();
            });
        }

        // Search History Chips on Focus
        if (views.searchInput != null && views.searchHistoryScroll != null) {
            views.searchInput.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus && views.searchInput.getText().toString().trim().isEmpty()) {
                    refreshSearchHistoryChips();
                } else {
                    views.searchHistoryScroll.setVisibility(View.GONE);
                }
            });
        }

        // Floating Bottom Navigation Bar
        if (views.bottomNavHome != null) {
            views.bottomNavHome.setOnClickListener(v -> {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                setActiveNavTab(0);
                boolean hadSearch = false;
                if (views.searchInput != null) {
                    hadSearch = !views.searchInput.getText().toString().trim().isEmpty();
                    views.searchInput.clearFocus();
                    if (hadSearch) {
                        if (clickListenersSetup != null) clickListenersSetup.setProgrammaticSearchChange(true);
                        views.searchInput.setText("");
                        if (clickListenersSetup != null) clickListenersSetup.setProgrammaticSearchChange(false);
                    }
                }
                if (views.searchHistoryScroll != null) views.searchHistoryScroll.setVisibility(View.GONE);
                if (views.statusText != null) views.statusText.setVisibility(View.GONE);
                android.widget.ScrollView sv = findViewById(R.id.mainScrollView);
                if (sv != null) sv.smoothScrollTo(0, 0);
                isCustomViewActive = false;
                currentViewType = SongListManager.VIEW_HOME;
                if (navState != null) navState.goHome();
                if (navigationCoordinator != null) {
                    navigationCoordinator.applyNavigationState();
                }
            });
        }

        if (views.bottomNavExplore != null) {
            views.bottomNavExplore.setOnClickListener(v -> {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                setActiveNavTab(1);
                new ExploreHubDialog(this, searchHistoryManager, new ExploreHubDialog.Callback() {
                    @Override
                    public void onSelectQuery(String query) {
                        if (searchHistoryManager != null) searchHistoryManager.addQuery(query);
                        if (views.searchInput != null) {
                            views.searchInput.setText(query);
                            views.searchInput.setSelection(query.length());
                        }
                    }

                    @Override
                    public void onOpenRadio() {
                        if (capsuleManager != null) {
                            Toast.makeText(MainActivity.this, "اختر كبسولة راديو الأثير من الأعلى", Toast.LENGTH_SHORT).show();
                        }
                    }
                }).show();
            });
        }

        if (views.bottomNavRooms != null) {
            views.bottomNavRooms.setOnClickListener(v -> {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                setActiveNavTab(2);
                new RoomsHubDialog(this).show();
            });
        }

        if (views.bottomNavLibrary != null) {
            views.bottomNavLibrary.setOnClickListener(v -> {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                setActiveNavTab(3);
                showLibrarySheet();
            });
        }

        RoomSyncManager.get().setListener(new RoomSyncManager.RoomStateListener() {
            @Override
            public void onRoomMembersChanged(int count, String joinedName, String leftName) {
                if (joinedName != null) {
                    Toast.makeText(MainActivity.this, "انضم " + joinedName + " إلى الغرفة (" + count + ")", Toast.LENGTH_SHORT).show();
                } else if (leftName != null) {
                    Toast.makeText(MainActivity.this, "غادر أحد الضيوف الغرفة (" + count + ")", Toast.LENGTH_SHORT).show();
                }
                updateActiveToolsBadge();
            }

            @Override
            public void onRoomStateUpdated(RoomSyncManager.RoomState state) {
                updateActiveToolsBadge();
                if (RoomSyncManager.get().isHost()) return; // المضيف مصدر الحقيقة — لا يطبق إلا أوامر طلبات الضيوف
                if (state == null) return;
                // videoId الفارغ = "أغلق المضيف المشغّل" (تقرره النواة) —
                // والحالات الفارغة قبل أول أغنية لا تحدث شيئاً
                applyGuestActions(RoomSyncManager.get().computeGuestDecisions(state));
            }

            @Override
            public void onRoomDeletedOrClosed(String message) {
                updateActiveToolsBadge();
                stopGuestSyncPoller();
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
            }

            @Override
            public void onSyncError(String message) {
                // silent transient retry
            }

            @Override
            public void onHostAnchorStale() {
                // مرساة المضيف متأخرة جداً (مات أو انقطع): إيقاف احترازي —
                // كان الضيف يبقى عازفاً إلى الأبد على حالة متجمدة
                stopGuestSyncPoller();
                startService(new Intent(MainActivity.this, MusicService.class)
                        .setAction(MusicService.ACTION_PAUSE)
                        .putExtra("room_sync", true));
                Toast.makeText(MainActivity.this,
                        "انقطع بث المضيف — أوقفنا التشغيل مؤقتاً وسنكمل عند عودته",
                        Toast.LENGTH_LONG).show();
            }

            @Override
            public void onRoomControlPermissionsChanged(boolean allowed, boolean changed) {
                // حدث إداري شفاف: لا مساس بالتشغيل ولا بالتموضع — إشعار فقط
                updateActiveToolsBadge();
                if (changed) {
                    Toast.makeText(MainActivity.this, allowed
                            ? "منحك المضيف صلاحية التحكم 🎛️"
                            : "سحب المضيف صلاحية التحكم — عدت لوضع الاستماع",
                            Toast.LENGTH_LONG).show();
                }
            }
        });

        // المضيف يطبق طلبات الضيوف المسموح لهم بالتحكم عبر نفس مسارات أفعال المستخدم
        RoomSyncManager.get().setHostCommandApplier(new RoomSyncManager.HostCommandApplier() {
            @Override
            public void applySong(String videoId, String title, String artist, String thumb,
                                  String audioUrl, boolean isLive) {
                // المضيف يستخرج نسخته الخاصة — رابط الضيف مقيد بـIP الضيف غالباً
                SongItem s = new SongItem(videoId, title, artist, thumb, "",
                        isLive ? audioUrl : "", isLive);
                if (songActionsManager != null) songActionsManager.onSongSelected(s);
            }
            @Override public void applyPlay() {
                startForegroundOrService(new Intent(MainActivity.this, MusicService.class)
                        .setAction(MusicService.ACTION_PLAY));
            }
            @Override public void applyPause() {
                startForegroundOrService(new Intent(MainActivity.this, MusicService.class)
                        .setAction(MusicService.ACTION_PAUSE));
            }
            @Override public void applySeek(long positionMs) {
                startForegroundOrService(new Intent(MainActivity.this, MusicService.class)
                        .setAction(MusicService.ACTION_SEEK)
                        .putExtra("position", (int) Math.min(Integer.MAX_VALUE - 1, Math.max(0L, positionMs))));
            }
            @Override public void applyNext() {
                startForegroundOrService(new Intent(MainActivity.this, MusicService.class)
                        .setAction(MusicService.ACTION_NEXT));
            }
            @Override public void applyPrev() {
                startForegroundOrService(new Intent(MainActivity.this, MusicService.class)
                        .setAction(MusicService.ACTION_PREV));
            }
        });

        updateActiveToolsBadge();
    }

    /** بوابة ضيف الاستماع فقط: يعيد true إذا كان الفعل محجوباً (مع رسالة للمستخدم). */
    private boolean guardGuestControl() {
        if (RoomSyncManager.get().isInRoom() && !RoomSyncManager.get().canControlPlayback()) {
            Toast.makeText(this, "أنت في وضع الاستماع فقط — اطلب صلاحية التحكم من المضيف", Toast.LENGTH_SHORT).show();
            return true;
        }
        return false;
    }

    /**
     * بناء أغنية قابلة للتشغيل المحلي من حالة الغرفة:
     * روابط googlevideo الصوتية مقيدة بعنوان IP المستخرِج عادة، فيستخرج الضيف
     * نسخته الخاصة من videoId ولا يستخدم رابط المضيف إلا كخيار أخير عند فشله.
     */
    private SongItem toRemoteSongItem(RoomSyncManager.RoomState st) {
        SongItem song = st.toSongItem();
        MusicService.roomHostAudioUrlFallback = null;
        if (!st.isLive && song.getAudioUrl() != null && !song.getAudioUrl().isEmpty()) {
            MusicService.roomHostAudioUrlFallback = song.getAudioUrl();
            song = new SongItem(song.getVideoId(), song.getTitle(), song.getChannel(),
                    song.getThumbnailUrl(), "", "", st.isLive);
        }
        return song;
    }

    /** تنفيذ قرارات نواة المزامنة الصادرة عن حالة الغرفة (خيط رئيسي). */
    private void applyGuestActions(List<RoomSyncCore.GuestAction> actions) {
        if (actions == null || actions.isEmpty()) return;
        for (RoomSyncCore.GuestAction a : actions) {
            switch (a.type) {
                case SWITCH_SONG_PAUSED: {
                    RoomSyncManager.RoomState st = RoomSyncManager.get().getCurrentState();
                    if (st == null) break;
                    isApplyingRemoteRoomSync = true;
                    // المرحلة 1: جهّز أغنية المضيف عند الموضع المستهدف متوقفة —
                    // التحضير يجرى بالتوازي وبلا صوت حتى إعلان التشغيل
                    if (songActionsManager != null) {
                        songActionsManager.onSongSelected(toRemoteSongItem(st),
                                st.isLive ? -1L : Math.max(0L, a.seekToMs), true);
                    }
                    mainHandler.postDelayed(() -> isApplyingRemoteRoomSync = false, 2500L);
                    startGuestSyncPoller();
                    break;
                }
                case PLAY:
                    // room_sync: إعفاء فعل المزامنة نفسه من بوابة ضيف الاستماع
                    startService(new Intent(MainActivity.this, MusicService.class)
                            .setAction(MusicService.ACTION_PLAY)
                            .putExtra("room_sync", true));
                    break;
                case PAUSE:
                    startService(new Intent(MainActivity.this, MusicService.class)
                            .setAction(MusicService.ACTION_PAUSE)
                            .putExtra("room_sync", true));
                    break;
                case CLOSE_PLAYER:
                    // المضيف أغلق مشغّله: انطفئ كلياً كما انطفأ عنده — خدمة
                    // وواجهة، لا تبقى الأغنية معلقة في مشغّل متوقف
                    isApplyingRemoteRoomSync = true;
                    stopGuestSyncPoller();
                    stopMusicAndHidePlayer();
                    mainHandler.postDelayed(() -> isApplyingRemoteRoomSync = false, 2500L);
                    break;
                case SEEK:
                    if (MusicService.isPreparedStatic) {
                        startService(new Intent(MainActivity.this, MusicService.class)
                                .setAction(MusicService.ACTION_SEEK)
                                .putExtra("position", (int) Math.min(Integer.MAX_VALUE - 1, Math.max(0L, a.seekToMs)))
                                .putExtra("room_sync", true));
                    }
                    break;
            }
        }
    }

    /**
     * استقصاء جاهزية مشغل الضيف أثناء "التحضير المتوقف": حالما يصبح جاهزاً
     * (انتهى الاستخراج) تُستكمل المزامنة فوراً (بحث دقيق + تشغيل/توقف)
     * دون انتظار مرساة المضيف التالية.
     */
    private void startGuestSyncPoller() {
        stopGuestSyncPoller();
        guestPreparedPoller = new Runnable() {
            @Override
            public void run() {
                guestPreparedPoller = null;
                if (!RoomSyncManager.get().isInRoom() || RoomSyncManager.get().isHost()) return;
                if (!RoomSyncManager.get().isGuestAwaitingSong()) return;
                if (MusicService.isPreparedStatic) {
                    // هبوط دقيق: جلب حالة طازجة من الخادم لحظة الجاهزية —
                    // لا يهبط الضيف على استنباط قديم ثم يقفز بعده
                    applyGuestActions(RoomSyncManager.get().onGuestPlayerPreparedFresh());
                }
                if (RoomSyncManager.get().isGuestAwaitingSong()) {
                    guestPreparedPoller = this;
                    mainHandler.postDelayed(this, 400L);
                }
            }
        };
        mainHandler.postDelayed(guestPreparedPoller, 400L);
    }

    private void stopGuestSyncPoller() {
        if (guestPreparedPoller != null) {
            mainHandler.removeCallbacks(guestPreparedPoller);
            guestPreparedPoller = null;
        }
    }

    private void refreshSearchHistoryChips() {
        if (searchHistoryManager == null || views.searchHistoryScroll == null || views.searchHistoryContainer == null) return;
        java.util.List<String> all = searchHistoryManager.getAll();
        if (all.isEmpty()) {
            views.searchHistoryScroll.setVisibility(View.GONE);
            return;
        }
        searchHistoryManager.renderChips(this, views.searchHistoryContainer, query -> {
            if (views.searchInput != null) {
                views.searchInput.setText(query);
                views.searchInput.setSelection(query.length());
            }
            views.searchHistoryScroll.setVisibility(View.GONE);
        });
        views.searchHistoryScroll.setVisibility(View.VISIBLE);
    }

    private void updateActiveToolsBadge() {
        if (views.activeToolsStatusBadge == null) return;
        StringBuilder sb = new StringBuilder();
        float sp = MusicService.currentPlaybackSpeed;
        if (Math.abs(sp - 1.0f) > 0.01f) {
            sb.append("سرعة ").append(sp).append("x");
        }
        AudioEffectsManager fxBadge = AudioEffectsManager.get(this);
        if (fxBadge.isStopAfterCurrentTrack()) {
            if (sb.length() > 0) sb.append(" • ");
            sb.append("مؤقت: نهاية الأغنية");
        } else {
            long rem = fxBadge.getRemainingSleepMs();
            if (rem > 0) {
                if (sb.length() > 0) sb.append(" • ");
                long mins = (rem + 59_999L) / 60_000L;
                sb.append("مؤقت ").append(mins).append("د");
            }
        }
        if (RoomSyncManager.get().isInRoom() && RoomSyncManager.get().getCurrentState() != null) {
            if (sb.length() > 0) sb.append(" • ");
            RoomSyncManager.RoomState rs = RoomSyncManager.get().getCurrentState();
            sb.append("غرفة: ").append(rs.name).append(" (").append(rs.members.size()).append(")");
        }
        if (sb.length() > 0) {
            views.activeToolsStatusBadge.setText(sb.toString());
            views.activeToolsStatusBadge.setVisibility(View.VISIBLE);
        } else {
            views.activeToolsStatusBadge.setVisibility(View.GONE);
        }
    }

    private void setActiveNavTab(int tab) {
        int activeText = android.graphics.Color.parseColor("#F5F5F7");
        int inactiveText = android.graphics.Color.parseColor("#8B8B9E");
        android.view.View[] containers = {views.bottomNavHome, views.bottomNavExplore, views.bottomNavRooms, views.bottomNavLibrary};
        android.widget.ImageView[] icons = {views.bottomNavHomeIcon, views.bottomNavExploreIcon, views.bottomNavRoomsIcon, views.bottomNavLibraryIcon};
        android.widget.TextView[] labels = {views.bottomNavHomeLabel, views.bottomNavExploreLabel, views.bottomNavRoomsLabel, views.bottomNavLibraryLabel};
        for (int i = 0; i < 4; i++) {
            boolean active = (i == tab);
            if (containers[i] != null) {
                containers[i].setBackgroundResource(active ? R.drawable.bg_bottom_nav_active : 0);
            }
            if (icons[i] != null) icons[i].setColorFilter(active ? activeText : inactiveText);
            if (labels[i] != null) {
                labels[i].setTextColor(active ? activeText : inactiveText);
                labels[i].setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            }
        }
    }

    private void showLibrarySheet() {
        int favCount = favoritesManager != null ? favoritesManager.getFavorites().size() : 0;
        int dlCount = downloadsManager != null ? downloadsManager.getDownloadedSongs().size() : 0;
        int histCount = recentlyPlayedList != null ? recentlyPlayedList.size() : 0;
        int plCount = PlaylistsManager.get(this).getAll().size();

        new LibraryHubDialog(this, favCount, dlCount, histCount, plCount, new LibraryHubDialog.Callback() {
            @Override
            public void onOpenFavorites() {
                if (songListManager != null) {
                    currentViewType = SongListManager.VIEW_FAVORITES;
                    isCustomViewActive = true;
                    songListManager.showCustomList("المفضلة", favoritesManager.getFavorites());
                }
            }

            @Override
            public void onOpenDownloads() {
                if (songListManager != null) {
                    currentViewType = SongListManager.VIEW_DOWNLOADS;
                    isCustomViewActive = true;
                    songListManager.showCustomList("التحميلات", downloadsManager.getDownloadedSongs());
                }
            }

            @Override
            public void onOpenHistory() {
                if (songListManager != null) {
                    currentViewType = SongListManager.VIEW_HISTORY;
                    isCustomViewActive = true;
                    songListManager.showCustomList("سجل الاستماع", new ArrayList<>(recentlyPlayedList));
                }
            }

            @Override
            public void onOpenPlaylists() {
                new PlaylistsDialog(MainActivity.this, null, (song, allSongs) -> {
                    if (guardGuestControl()) return;
                    if (songActionsManager != null) {
                        songActionsManager.onSongSelected(song);
                    }
                }).show();
            }
        }).show();
    }
}
