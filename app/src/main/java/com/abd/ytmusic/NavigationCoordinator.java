package com.abd.ytmusic;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.EditText;

import java.util.ArrayList;

/**
 * ⭐ NavigationCoordinator — v12.1 (Clear StatusText on Home)
 *
 * v12.1:
 *  - handleHomeScreen() تمسح statusText فوراً عند دخول الرئيسية
 *  - يحل مشكلة "النتائج: 36 (مباشر)" عند ضغط كبسولة الرائج
 */
public class NavigationCoordinator {

    private static final String TAG = "NavigationCoordinator";

    public interface Callbacks {
        NavigationState getNavState();
        SearchController getSearchController();
        CapsuleManager getCapsuleManager();
        UIManager getUIManager();
        SongListManager getSongListManager();
        FavoritesManager getFavoritesManager();
        DownloadsManager getDownloadsManager();
        ArrayList<SongItem> getSongs();
        ArrayList<SongItem> getTrendingSongs();
        boolean isCustomViewActive();
        String getCurrentViewType();
        void setIsCustomViewActive(boolean active);
        void setCurrentViewType(String viewType);

        void onOperationStarted();

        ArrayList<String[]> getRecentSeeds();

        void onHomeTasksStarted(int count);

        boolean hasHomeCacheData();
    }

    public interface ProgrammaticChangeNotifier {
        void setProgrammaticChange(boolean programmatic);
    }

    private final Activity activity;
    private final EditText searchInput;
    private final View countryFilterSection;
    private final Callbacks callbacks;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private ProgrammaticChangeNotifier programmaticNotifier;

    private boolean isApplyingNavState = false;
    private int programmaticDepth = 0;
    private boolean homeLoadedOnce = false;

    public NavigationCoordinator(Activity activity, EditText searchInput,
                                  View countryFilterSection, Callbacks callbacks) {
        this.activity = activity;
        this.searchInput = searchInput;
        this.countryFilterSection = countryFilterSection;
        this.callbacks = callbacks;
    }

    public void setProgrammaticNotifier(ProgrammaticChangeNotifier notifier) {
        this.programmaticNotifier = notifier;
    }

    public void applyNavigationState() {
        if (isApplyingNavState) {
            Log.w(TAG, "⚠️️ re-entry prevented");
            return;
        }
        isApplyingNavState = true;
        notifyProgrammatic(true);

        try {
            NavigationState navState = callbacks.getNavState();
            if (navState == null) {
                Log.e(TAG, "❌ navState is null!");
                return;
            }
            Log.d(TAG, "🎯 applyNavigationState: " + navState.describe());

            setSearchTextSafely(navState.getSearchInputText());

            if (countryFilterSection != null) {
                countryFilterSection.setVisibility(
                        navState.isRadioScreen() ? View.VISIBLE : View.GONE);
            }

            CapsuleManager capsuleManager = callbacks.getCapsuleManager();
            if (capsuleManager != null) {
                capsuleManager.setActiveCapsule(navState.getActiveCapsuleId());
            }

            routeToScreen(navState);

        } catch (Throwable t) {
            Log.e(TAG, "❌ applyNavigationState crash", t);
        } finally {
            notifyProgrammatic(false);
            isApplyingNavState = false;
        }
    }

    private void routeToScreen(NavigationState navState) {
        int screen = navState.getCurrentScreen();

        UIManager uiManager = callbacks.getUIManager();
        SearchController searchController = callbacks.getSearchController();
        SongListManager songListManager = callbacks.getSongListManager();

        switch (screen) {
            case NavigationState.SCREEN_HOME:
                handleHomeScreen();
                break;

            case NavigationState.SCREEN_CAPSULE:
                handleCapsuleScreen(navState, uiManager, searchController);
                break;

            case NavigationState.SCREEN_SEARCH:
                handleSearchScreen(navState, uiManager, searchController);
                break;

            case NavigationState.SCREEN_RADIO:
                handleRadioScreen(navState, uiManager, searchController);
                break;

            case NavigationState.SCREEN_FAVORITES:
                handleCustomScreen(SongListManager.VIEW_FAVORITES, "المفضلة",
                        callbacks.getFavoritesManager() != null
                                ? callbacks.getFavoritesManager().getFavorites()
                                : new ArrayList<>(),
                        songListManager);
                break;

            case NavigationState.SCREEN_HISTORY:
                handleCustomScreen(SongListManager.VIEW_HISTORY, "سجل الاستماع",
                        callbacks.getFavoritesManager() != null
                                ? callbacks.getFavoritesManager().getRecentlyPlayed()
                                : new ArrayList<>(),
                        songListManager);
                break;

            case NavigationState.SCREEN_DOWNLOADS:
                handleCustomScreen(SongListManager.VIEW_DOWNLOADS, "التنزيلات",
                        callbacks.getDownloadsManager() != null
                                ? callbacks.getDownloadsManager().getDownloadedSongs()
                                : new ArrayList<>(),
                        songListManager);
                break;

            case NavigationState.SCREEN_QUEUE:
                ArrayList<SongItem> queue = MusicService.userQueue != null
                        ? MusicService.userQueue
                        : new ArrayList<>();
                handleCustomScreen(SongListManager.VIEW_QUEUE, "قائمة الانتظار",
                        queue, songListManager);
                break;

            case NavigationState.SCREEN_TRENDING_FULL:
                handleCustomScreen(SongListManager.VIEW_TRENDING, "الأغاني الرائجة",
                        new ArrayList<>(callbacks.getTrendingSongs()),
                        songListManager);
                break;

            default:
                Log.w(TAG, "⚠️ Unknown screen: " + screen);
        }
    }

    /**
     * ⭐ v12.1: مسح statusText فوراً عند دخول الرئيسية
     * (يحل مشكلة بقاء "النتائج: 36 مباشر" بعد ضغط كبسولة الرائج)
     */
    private void handleHomeScreen() {
        callbacks.setIsCustomViewActive(false);
        callbacks.setCurrentViewType(SongListManager.VIEW_HOME);

        UIManager uiManager = callbacks.getUIManager();
        if (uiManager != null) {
            uiManager.clearStatusText();
        }

        boolean shouldClear = !homeLoadedOnce;
        mainHandler.post(() -> loadHomeContent(shouldClear));

        homeLoadedOnce = true;
    }

    private void handleCapsuleScreen(NavigationState navState,
                                     UIManager uiManager,
                                     SearchController searchController) {
        callbacks.setIsCustomViewActive(false);
        callbacks.setCurrentViewType(SongListManager.VIEW_HOME);

        if (searchController != null) {
            searchController.cancelHomeFetches();
        }

        if (uiManager != null) {
            uiManager.clearUIBeforeLoading(UIManager.ScreenMode.CAPSULE);
        }

        if (searchController != null) {
            callbacks.onOperationStarted();
            searchController.searchYouTubeOnlyInternal(navState.getCurrentQuery());
        }
    }

    private void handleSearchScreen(NavigationState navState,
                                    UIManager uiManager,
                                    SearchController searchController) {
        callbacks.setIsCustomViewActive(false);
        callbacks.setCurrentViewType(SongListManager.VIEW_SEARCH);

        if (searchController != null) {
            searchController.cancelHomeFetches();
        }

        if (uiManager != null) {
            uiManager.clearUIBeforeLoading(UIManager.ScreenMode.SEARCH);
        }

        if (searchController != null) {
            callbacks.onOperationStarted();
            searchController.search(navState.getCurrentQuery(), false,
                    navState.getSelectedCountryCode());
        }
    }

    private void handleRadioScreen(NavigationState navState,
                                   UIManager uiManager,
                                   SearchController searchController) {
        callbacks.setIsCustomViewActive(false);
        callbacks.setCurrentViewType(SongListManager.VIEW_HOME);

        if (searchController != null) {
            searchController.cancelHomeFetches();
        }

        if (uiManager != null) {
            uiManager.clearUIBeforeLoading(UIManager.ScreenMode.RADIO);
        }

        if (searchController != null) {
            callbacks.onOperationStarted();
            searchController.search(navState.getCurrentQuery(), true,
                    navState.getSelectedCountryCode());
        }
    }

    private void handleCustomScreen(String viewType, String title,
                                     ArrayList<SongItem> items,
                                     SongListManager songListManager) {
        callbacks.setIsCustomViewActive(true);
        callbacks.setCurrentViewType(viewType);

        SearchController searchController = callbacks.getSearchController();
        if (searchController != null) {
            searchController.cancelHomeFetches();
        }

        if (songListManager != null) {
            songListManager.showCustomList(title, items);
        }
    }

    public void loadHomeContent() {
        loadHomeContent(false);
    }

    public void loadHomeContent(boolean clearFirst) {
        Log.d(TAG, "🏠 loadHomeContent (clearFirst=" + clearFirst + ")");

        callbacks.setIsCustomViewActive(false);
        callbacks.setCurrentViewType(SongListManager.VIEW_HOME);

        CapsuleManager capsuleManager = callbacks.getCapsuleManager();
        if (capsuleManager != null) {
            capsuleManager.setActiveCapsule(CapsuleManager.CAPSULE_TRENDING);
        }

        SearchController searchController = callbacks.getSearchController();
        if (searchController == null) {
            Log.e(TAG, "❌ searchController is null!");
            return;
        }

        ArrayList<String[]> seeds = callbacks.getRecentSeeds();
        boolean hasSeeds = (seeds != null && !seeds.isEmpty());

        if (!clearFirst && callbacks.hasHomeCacheData()) {
            if (callbacks.getUIManager() != null) {
                callbacks.getUIManager().hideProgressBar();
            }
            if (callbacks.getSongListManager() != null) {
                callbacks.getSongListManager().updateUI();
            }

            if (hasSeeds) {
                final ArrayList<String[]> seedsCopy = new ArrayList<>(seeds);
                mainHandler.postDelayed(
                        () -> searchController.refreshHomeArtistSuggestionsFromSeeds(seedsCopy),
                        100);
            }
            return;
        }

        UIManager uiManager = callbacks.getUIManager();
        if (clearFirst && uiManager != null) {
            uiManager.clearUIBeforeLoading(UIManager.ScreenMode.HOME);
        }

        int tasksCount = hasSeeds ? 4 : 3;

        callbacks.onOperationStarted();
        callbacks.onHomeTasksStarted(tasksCount);

        Log.d(TAG, "🏠 loadHomeContent: tasks=" + tasksCount
                + ", seeds=" + (seeds != null ? seeds.size() : 0));

        if (clearFirst) {
            searchController.forceRefreshHome();

            if (hasSeeds) {
                final ArrayList<String[]> seedsCopy = new ArrayList<>(seeds);
                mainHandler.postDelayed(
                        () -> searchController.fetchHomeArtistSuggestionsFromSeeds(seedsCopy),
                        400);
            }
        } else {
            searchController.fetchHomeTrending();
            mainHandler.postDelayed(searchController::fetchHomeNewSongs, 100);
            mainHandler.postDelayed(searchController::fetchHomeGenericSuggestions, 200);

            if (hasSeeds) {
                final ArrayList<String[]> seedsCopy = new ArrayList<>(seeds);
                mainHandler.postDelayed(
                        () -> searchController.fetchHomeArtistSuggestionsFromSeeds(seedsCopy),
                        300);
            }
        }
    }

    public void loadHomeContentRefreshHome() {
        Log.d(TAG, "🏠 loadHomeContentRefreshHome (force essentials)");

        callbacks.setIsCustomViewActive(false);
        callbacks.setCurrentViewType(SongListManager.VIEW_HOME);

        CapsuleManager capsuleManager = callbacks.getCapsuleManager();
        if (capsuleManager != null) {
            capsuleManager.setActiveCapsule(CapsuleManager.CAPSULE_TRENDING);
        }

        SearchController searchController = callbacks.getSearchController();
        if (searchController == null) {
            Log.e(TAG, "❌ searchController is null!");
            return;
        }

        searchController.clearHomeEssentialsCache();

        ArrayList<String[]> seeds = callbacks.getRecentSeeds();
        boolean hasSeeds = (seeds != null && !seeds.isEmpty());

        int tasksCount = hasSeeds ? 3 : 2;

        callbacks.onOperationStarted();
        callbacks.onHomeTasksStarted(tasksCount);

        Log.d(TAG, "🏠 loadHomeContentRefreshHome: tasks=" + tasksCount
                + ", seeds=" + (seeds != null ? seeds.size() : 0));

        searchController.fetchHomeTrending();
        mainHandler.postDelayed(searchController::fetchHomeGenericSuggestions, 100);

        if (hasSeeds) {
            final ArrayList<String[]> seedsCopy = new ArrayList<>(seeds);
            mainHandler.postDelayed(
                    () -> searchController.fetchHomeArtistSuggestionsFromSeeds(seedsCopy),
                    200);
        }
    }

    private void setSearchTextSafely(String rawText) {
        if (searchInput == null) return;

        String expected = (rawText == null) ? "" : rawText;
        CharSequence cs = searchInput.getText();
        String current = (cs == null) ? "" : cs.toString();

        if (current.equals(expected)) return;

        searchInput.setText(expected);
        if (expected.length() > 0) {
            searchInput.setSelection(expected.length());
        }
    }

    private void notifyProgrammatic(boolean start) {
        if (start) {
            programmaticDepth++;
        } else {
            programmaticDepth = Math.max(0, programmaticDepth - 1);
        }
        if (programmaticNotifier != null) {
            programmaticNotifier.setProgrammaticChange(programmaticDepth > 0);
        }
    }
}