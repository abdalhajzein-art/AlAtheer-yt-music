package com.abd.ytmusic;

import android.app.Activity;
import android.util.Log;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * ⭐ SongListManager — v14 (Fixed Artist Section Hide)
 *
 * v14: تعديل renderArtistSuggestionsSection
 *      - إخفاء القسم + العنوان معاً لو أي شرط ناقص
 *      - مسح العنوان لو القائمة فاضية
 */
public class SongListManager {

    private static final String TAG = "SongListManager";

    public static final String VIEW_HOME = "home";
    public static final String VIEW_SEARCH = "search";
    public static final String VIEW_QUEUE = "queue";
    public static final String VIEW_FAVORITES = "favorites";
    public static final String VIEW_HISTORY = "history";
    public static final String VIEW_DOWNLOADS = "downloads";
    public static final String VIEW_TRENDING = "trending_full";

    private static final int TRENDING_PREVIEW_LIMIT = 6;
    private static final int NEW_SONGS_PREVIEW_LIMIT = 10;
    private static final int SUGGESTIONS_PREVIEW_LIMIT = 6;
    private static final int ARTIST_SUGGESTIONS_PREVIEW_LIMIT = 6;

    private final Activity activity;
    private final UIRenderer uiRenderer;
    private final UIManager uiManager;
    private final FavoritesManager favoritesManager;
    private final DownloadsManager downloadsManager;

    // ⭐ v13: قسم "لأنك استمعت"
    private final LinearLayout artistSuggestionsContainer;
    private final LinearLayout artistSuggestionsSection;
    private final TextView artistSuggestionsTitleView;

    // قسم "مختار لك"
    private final LinearLayout suggestionsContainer;
    private final LinearLayout suggestionsSection;
    private final TextView suggestionsTitleView;

    private final LinearLayout trendingContainer;
    private final LinearLayout trendingSection;

    private final LinearLayout newSongsContainer;
    private final LinearLayout newSongsSection;

    private final LinearLayout mainListSection;
    private final LinearLayout searchResultsContainer;
    private final TextView mainListTitle;
    private final TextView statusText;
    private final ProgressBar progressBar;

    private String currentViewType = VIEW_HOME;
    private boolean isCustomViewActive = false;
    private int currentOffset = 0;
    private boolean isLoadingMore = false;
    private boolean hasMoreData = true;

    private String lastFingerprint = null;

    public interface StateProvider {
        ArrayList<SongItem> getSongs();
        ArrayList<SongItem> getRecentlyPlayedList();
        ArrayList<SongItem> getTrendingSongs();
        String getCurrentViewType();
        boolean isCustomViewActive();
        boolean isRadioScreen();
        boolean isHomeScreen();
        String getCurrentQuery();
        boolean isOnlyLive();
        int getCurrentOffset();
        boolean isLoadingMore();
        boolean hasMoreData();
        SongItem getCurrentPlayingSong();
        ArrayList<SongItem> getNewSongs();
        ArrayList<SongItem> getSuggestions();
        String getSuggestionsTitle();
        ArrayList<SongItem> getArtistSuggestions();
        String getArtistSuggestionsTitle();
    }

    public interface StateUpdater {
        void setSongs(ArrayList<SongItem> songs);
        void setCurrentOffset(int offset);
        void setLoadingMore(boolean loading);
        void setHasMoreData(boolean hasMore);
        void setIsCustomViewActive(boolean active);
        void setCurrentViewType(String viewType);
    }

    private StateProvider stateProvider;
    private StateUpdater stateUpdater;

    public SongListManager(Activity activity,
                           UIRenderer uiRenderer,
                           UIManager uiManager,
                           FavoritesManager favoritesManager,
                           DownloadsManager downloadsManager,
                           LinearLayout artistSuggestionsContainer,
                           LinearLayout artistSuggestionsSection,
                           TextView artistSuggestionsTitleView,
                           LinearLayout suggestionsContainer,
                           LinearLayout suggestionsSection,
                           TextView suggestionsTitleView,
                           LinearLayout trendingContainer,
                           LinearLayout trendingSection,
                           LinearLayout newSongsContainer,
                           LinearLayout newSongsSection,
                           LinearLayout mainListSection,
                           LinearLayout searchResultsContainer,
                           TextView mainListTitle,
                           TextView statusText,
                           ProgressBar progressBar) {
        this.activity = activity;
        this.uiRenderer = uiRenderer;
        this.uiManager = uiManager;
        this.favoritesManager = favoritesManager;
        this.downloadsManager = downloadsManager;
        this.artistSuggestionsContainer = artistSuggestionsContainer;
        this.artistSuggestionsSection = artistSuggestionsSection;
        this.artistSuggestionsTitleView = artistSuggestionsTitleView;
        this.suggestionsContainer = suggestionsContainer;
        this.suggestionsSection = suggestionsSection;
        this.suggestionsTitleView = suggestionsTitleView;
        this.trendingContainer = trendingContainer;
        this.trendingSection = trendingSection;
        this.newSongsContainer = newSongsContainer;
        this.newSongsSection = newSongsSection;
        this.mainListSection = mainListSection;
        this.searchResultsContainer = searchResultsContainer;
        this.mainListTitle = mainListTitle;
        this.statusText = statusText;
        this.progressBar = progressBar;
    }

    public void setStateProvider(StateProvider provider) { this.stateProvider = provider; }
    public void setStateUpdater(StateUpdater updater) { this.stateUpdater = updater; }

    public void forceRefresh() {
        lastFingerprint = null;
        updateUI();
    }

    public void updateUI() {
        if (stateProvider == null || stateUpdater == null) return;

        ArrayList<SongItem> songsList = stateProvider.getSongs();
        ArrayList<SongItem> recentList = stateProvider.getRecentlyPlayedList();
        ArrayList<SongItem> trendingList = stateProvider.getTrendingSongs();
        ArrayList<SongItem> newSongsList = stateProvider.getNewSongs();
        ArrayList<SongItem> suggestionsList = stateProvider.getSuggestions();
        String suggestionsTitle = stateProvider.getSuggestionsTitle();
        ArrayList<SongItem> artistSuggestionsList = stateProvider.getArtistSuggestions();
        String artistSuggestionsTitle = stateProvider.getArtistSuggestionsTitle();

        if (!stateProvider.isCustomViewActive()) {
            String fingerprint = buildFingerprint(songsList, recentList, trendingList,
                    newSongsList, suggestionsList, suggestionsTitle,
                    artistSuggestionsList, artistSuggestionsTitle);
            if (fingerprint.equals(lastFingerprint)) {
                Log.d(TAG, "⏭️ updateUI skipped — لا تغيير");
                clearLoadingTextIfPresent();
                refreshPlayingStatesIfNeeded();
                return;
            }
            lastFingerprint = fingerprint;
        } else {
            lastFingerprint = null;
        }

        boolean isCustom = stateProvider.isCustomViewActive();
        boolean isHome = stateProvider.isHomeScreen() && !stateProvider.isRadioScreen();

        if (isCustom) {
            renderCustomView(songsList);
            return;
        }

        if (isHome) {
            renderHomeSections(trendingList, newSongsList, suggestionsList, suggestionsTitle,
                    artistSuggestionsList, artistSuggestionsTitle);
            mainListSection.setVisibility(View.GONE);
            refreshPlayingStatesIfNeeded();
            return;
        }

        if (songsList == null || songsList.isEmpty()) {
            if (searchResultsContainer != null) {
                searchResultsContainer.removeAllViews();
            }
            cleanupEmptySections();
            mainListSection.setVisibility(View.GONE);
            return;
        }

        renderVerticalList(songsList);
        refreshPlayingStatesIfNeeded();
    }

    private void clearLoadingTextIfPresent() {
        if (searchResultsContainer == null) return;
        for (int i = searchResultsContainer.getChildCount() - 1; i >= 0; i--) {
            View child = searchResultsContainer.getChildAt(i);
            if (child.getTag() == null) {
                searchResultsContainer.removeViewAt(i);
            }
        }
    }

    private void renderCustomView(ArrayList<SongItem> songsList) {
        cleanupEmptySections();
        mainListSection.setVisibility(View.VISIBLE);
        reloadCurrentCustomViewList();

        if (songsList == null || songsList.isEmpty()) {
            uiManager.showEmptyState(searchResultsContainer, emptyMessageForCurrentView());
        } else {
            uiRenderer.buildSongList(searchResultsContainer, R.layout.item_song_card_vertical,
                    songsList, stateProvider.getCurrentViewType(), true);
        }
    }

    private void renderHomeSections(ArrayList<SongItem> trendingList,
                                    ArrayList<SongItem> newSongsList,
                                    ArrayList<SongItem> suggestionsList,
                                    String suggestionsTitle,
                                    ArrayList<SongItem> artistSuggestionsList,
                                    String artistSuggestionsTitle) {
        String viewType = stateProvider.getCurrentViewType();

        // ⭐ v14: قسم "لأنك استمعت" — محسّن
        renderArtistSuggestionsSection(artistSuggestionsContainer, artistSuggestionsSection,
                artistSuggestionsTitleView, artistSuggestionsTitle,
                limitList(artistSuggestionsList, ARTIST_SUGGESTIONS_PREVIEW_LIMIT), viewType);

        renderSuggestionsSection(suggestionsContainer, suggestionsSection,
                suggestionsTitleView, suggestionsTitle,
                limitList(suggestionsList, SUGGESTIONS_PREVIEW_LIMIT), viewType);

        renderHorizontalSection(trendingContainer, trendingSection,
                limitList(trendingList, TRENDING_PREVIEW_LIMIT), viewType);

        renderHorizontalSection(newSongsContainer, newSongsSection,
                limitList(newSongsList, NEW_SONGS_PREVIEW_LIMIT), viewType);
    }

    private void renderHorizontalSection(LinearLayout container, LinearLayout section,
                                         ArrayList<SongItem> list, String viewType) {
        if (list == null || list.isEmpty()) {
            hideSection(section);
            return;
        }

        if (container != null) {
            uiRenderer.buildSongList(container, R.layout.item_song_card_horizontal,
                    list, viewType, false);
        }
        if (section != null) {
            section.setVisibility(View.VISIBLE);
        }
    }

    /**
     * ⭐ v14: قسم "لأنك استمعت" — إخفاء كامل لو فاضي
     *
     * الشرط: أي من (list فاضي، title فاضي) → إخفاء القسم + مسح العنوان + مسح الحاوية
     */
    private void renderArtistSuggestionsSection(LinearLayout container, LinearLayout section,
                                                 TextView titleView, String title,
                                                 ArrayList<SongItem> list, String viewType) {
        boolean hasList = (list != null && !list.isEmpty());
        boolean hasTitle = (title != null && !title.trim().isEmpty());

        // ⭐ لو ما في قائمة أو ما في عنوان → إخفاء كامل
        if (!hasList || !hasTitle) {
            hideSection(section);
            if (titleView != null) titleView.setText("");
            if (container != null) container.removeAllViews();
            return;
        }

        if (titleView != null) {
            titleView.setText(title);
        }

        if (container != null) {
            uiRenderer.buildSongList(container, R.layout.item_song_card_horizontal,
                    list, viewType, false);
        }
        if (section != null) {
            section.setVisibility(View.VISIBLE);
        }
    }

    private void renderSuggestionsSection(LinearLayout container, LinearLayout section,
                                          TextView titleView, String title,
                                          ArrayList<SongItem> list, String viewType) {
        if (list == null || list.isEmpty()) {
            hideSection(section);
            return;
        }

        if (titleView != null && title != null) {
            titleView.setText(title);
        }

        if (container != null) {
            uiRenderer.buildSongList(container, R.layout.item_song_card_horizontal,
                    list, viewType, false);
        }
        if (section != null) {
            section.setVisibility(View.VISIBLE);
        }
    }

    private void renderVerticalList(ArrayList<SongItem> songsList) {
        cleanupEmptySections();

        if (searchResultsContainer != null) {
            searchResultsContainer.removeAllViews();
        }

        uiRenderer.buildSongList(searchResultsContainer, R.layout.item_song_card_vertical,
                songsList, stateProvider.getCurrentViewType(), false);
        mainListSection.setVisibility(View.VISIBLE);
    }

    private void cleanupEmptySections() {
        hideSection(artistSuggestionsSection);
        hideSection(suggestionsSection);
        hideSection(trendingSection);
        hideSection(newSongsSection);
    }

    private void hideSection(LinearLayout section) {
        if (section != null) section.setVisibility(View.GONE);
    }

    private ArrayList<SongItem> limitList(ArrayList<SongItem> list, int limit) {
        if (list == null || list.isEmpty()) return list;
        if (list.size() <= limit) return list;
        return new ArrayList<>(list.subList(0, limit));
    }

    private void refreshPlayingStatesIfNeeded() {
        SongItem current = stateProvider.getCurrentPlayingSong();
        if (current != null) {
            uiRenderer.updateAllPlayingStates(searchResultsContainer, trendingContainer,
                    current.getTitle());
        }
    }

    private String emptyMessageForCurrentView() {
        String viewType = stateProvider.getCurrentViewType();
        if (VIEW_FAVORITES.equals(viewType)) return "لا توجد أغاني في المفضلة";
        if (VIEW_HISTORY.equals(viewType)) return "لا يوجد سجل استماع";
        if (VIEW_DOWNLOADS.equals(viewType)) return "لا توجد تنزيلات";
        if (VIEW_QUEUE.equals(viewType)) return "قائمة الانتظار فارغة";
        return "لا توجد عناصر في هذه القائمة";
    }

    private String buildFingerprint(ArrayList<SongItem> songs, ArrayList<SongItem> recent,
                                    ArrayList<SongItem> trending,
                                    ArrayList<SongItem> newSongs,
                                    ArrayList<SongItem> suggestions,
                                    String suggestionsTitle,
                                    ArrayList<SongItem> artistSuggestions,
                                    String artistSuggestionsTitle) {
        StringBuilder sb = new StringBuilder(256);
        sb.append(stateProvider.getCurrentViewType()).append('|')
          .append(stateProvider.isHomeScreen()).append('|')
          .append(stateProvider.isRadioScreen()).append('|')
          .append(listSignature(songs)).append('|')
          .append(listSignature(recent)).append('|')
          .append(listSignature(trending)).append('|')
          .append(listSignature(newSongs)).append('|')
          .append(listSignature(suggestions)).append('|')
          .append(suggestionsTitle != null ? suggestionsTitle.hashCode() : 0).append('|')
          .append(listSignature(artistSuggestions)).append('|')
          .append(artistSuggestionsTitle != null ? artistSuggestionsTitle.hashCode() : 0);
        return sb.toString();
    }

    private static long listSignature(ArrayList<SongItem> list) {
        if (list == null) return 0L;
        long h = list.size();
        for (int i = 0; i < list.size(); i++) {
            SongItem item = list.get(i);
            h = h * 31 + (item != null ? System.identityHashCode(item) : 0);
        }
        return h;
    }

    public void showCustomList(String title, ArrayList<SongItem> items) {
        if (stateProvider == null || stateUpdater == null) return;

        lastFingerprint = null;

        ArrayList<SongItem> songsList = stateProvider.getSongs();
        songsList.clear();
        if (items != null) songsList.addAll(items);
        stateUpdater.setCurrentOffset(songsList.size());
        stateUpdater.setHasMoreData(false);

        if (mainListTitle != null) mainListTitle.setText(title);
        cleanupEmptySections();
        mainListSection.setVisibility(View.VISIBLE);

        if (songsList.isEmpty()) {
            uiManager.showEmptyState(searchResultsContainer, emptyMessageForCurrentView());
        } else {
            if (searchResultsContainer != null) {
                searchResultsContainer.removeAllViews();
            }
            uiRenderer.buildSongList(searchResultsContainer, R.layout.item_song_card_vertical,
                    songsList, stateProvider.getCurrentViewType(), true);
        }

        if (statusText != null) {
            statusText.setText(songsList.isEmpty()
                    ? "القائمة فارغة"
                    : title + " (" + songsList.size() + ")");
        }
    }

    public void reloadCurrentCustomViewList() {
        if (stateProvider == null) return;
        if (!stateProvider.isCustomViewActive()) return;
        if (VIEW_TRENDING.equals(stateProvider.getCurrentViewType())) return;

        ArrayList<SongItem> songsList = stateProvider.getSongs();
        if (songsList == null) return;
        songsList.clear();

        String viewType = stateProvider.getCurrentViewType();
        if (VIEW_HISTORY.equals(viewType)) {
            ArrayList<SongItem> historyList = stateProvider.getRecentlyPlayedList();
            if (historyList != null) {
                historyList.clear();
                ArrayList<SongItem> latest = favoritesManager.getRecentlyPlayed();
                if (latest != null) historyList.addAll(latest);
                songsList.addAll(historyList);
            }
        } else if (VIEW_FAVORITES.equals(viewType)) {
            ArrayList<SongItem> favs = favoritesManager.getFavorites();
            if (favs != null) songsList.addAll(favs);
        } else if (VIEW_DOWNLOADS.equals(viewType)) {
            ArrayList<SongItem> downloaded = downloadsManager.getDownloadedSongs();
            if (downloaded != null) songsList.addAll(downloaded);
        } else if (VIEW_QUEUE.equals(viewType)) {
            if (MusicService.userQueue != null) songsList.addAll(MusicService.userQueue);
        }
    }

    public void appendSongsToUI(ArrayList<SongItem> newSongs) {
        if (stateProvider == null) return;
        uiRenderer.appendSongsToList(searchResultsContainer, R.layout.item_song_card_vertical,
                newSongs, stateProvider.getCurrentViewType(), false);
    }
}