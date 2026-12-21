package com.abd.ytmusic;

import android.app.Activity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.concurrent.ConcurrentHashMap;

/**
 * ⭐ ViewsInitializer — v7 (Final)
 *
 * ─────────────────────────────────────────────────────────
 * 🎯 v7 — التعديلات:
 * ─────────────────────────────────────────────────────────
 * - إضافة حقول artistSuggestions* (قسم "لأنك استمعت لـ X")
 *
 * ─────────────────────────────────────────────────────────
 * 🎯 التنظيم:
 * ─────────────────────────────────────────────────────────
 * 1. الشريط العلوي (بحث + فلترة + كبسولات)
 * 2. أقسام الرئيسية (أفقية): لأنك استمعت + مختار + ترند + جديد
 * 3. القائمة العمودية
 * 4. مشغل الموسيقى (Mini + Expanded)
 */
public class ViewsInitializer {

    // ═══════════════════════════════════════════════════════════
    // ⭐ 1. الشريط العلوي
    // ═══════════════════════════════════════════════════════════

    /** حقل البحث الرئيسي */
    public final EditText searchInput;
    public final ImageButton searchClearBtn;

    /** زر مسح السجل (أعلى اليمين) */
    public final ImageButton clearHistoryButton;

    /** زر القائمة الجانبية */
    public final ImageButton sidebarBtn;

    /** نص الحالة (أسفل البحث) */
    public final TextView statusText;

    /** مؤشر التحميل الرئيسي */
    public final ProgressBar progressBar;

    /** فلتر الدولة (للراديو) */
    public final Spinner countryFilterSpinner;
    public final View countryFilterSection;

    /** حاوية الكبسولات */
    public final LinearLayout capsulesContainer;

    // ═══════════════════════════════════════════════════════════
    // ⭐ 2. أقسام الرئيسية (أفقية)
    // ═══════════════════════════════════════════════════════════

    /** ⭐ v7: قسم "🎵 لأنك استمعت لـ X" — يظهر فقط إذا فيه سجل */
    public final LinearLayout artistSuggestionsSection;
    public final LinearLayout artistSuggestionsContainer;
    public final TextView artistSuggestionsTitle;

    /** قسم "💡 مختار لك" (حسب الوقت — دائماً) */
    public final LinearLayout suggestionsSection;
    public final LinearLayout suggestionsContainer;

    /** العنوان الديناميكي لقسم المقترحات */
    public final TextView suggestionsTitle;

    /** قسم "🔥 ترند الآن" */
    public final LinearLayout trendingSection;
    public final LinearLayout trendingContainer;

    /** زر "عرض الكل" في قسم ترند */
    public final TextView trendingSeeAll;

    /** قسم "🎵 جديد 2026" */
    public final LinearLayout newSongsSection;
    public final LinearLayout newSongsContainer;

    // ═══════════════════════════════════════════════════════════
    // ⭐ 3. القائمة العمودية (البحث / الكبسولة / المفضلة / ...)
    // ═══════════════════════════════════════════════════════════

    /** الحاوية الرئيسية للقائمة العمودية */
    public final LinearLayout mainListSection;
    public final LinearLayout searchResultsContainer;
    public final TextView mainListTitle;

    // ═══════════════════════════════════════════════════════════
    // ⭐ 4. مشغل الموسيقى
    // ═══════════════════════════════════════════════════════════

    // ---- Mini Player ----
    public final LinearLayout playerContainer;
    public final LinearLayout collapsedView;
    public final ImageView miniPlayerImage;
    public final TextView miniPlayerTitle;
    public final TextView miniPlayerArtist;
    public final ImageButton miniPlayPauseBtn;
    public final ProgressBar playerProgress;

    // ---- Expanded Player ----
    public final LinearLayout expandedView;
    public final ImageButton collapsePlayerBtn;
    public final ImageButton closePlayerBtn;

    public final ImageView cdImage;
    public final View cdGlow;

    public final TextView expandedTitle;
    public final TextView expandedArtist;
    public final ImageButton expandedFavoriteBtn;
    public final ImageButton expandedDownloadBtn;

    public final SeekBar expandedSeekBar;
    public final TextView expandedCurrentTime;
    public final TextView expandedTotalTime;

    public final ImageButton expandedPrevBtn;
    public final ImageButton expandedPlayPauseBtn;
    public final ImageButton expandedNextBtn;

    // Pro features & Floating Bottom Navigation
    public final android.widget.HorizontalScrollView searchHistoryScroll;
    public final LinearLayout searchHistoryContainer;
    public final View expandedLyricsBtn, expandedQueueBtn, expandedEqBtn, expandedPlaylistBtn;
    public final TextView activeToolsStatusBadge;
    public final View bottomNavContainer;
    public final LinearLayout bottomNavHome, bottomNavExplore, bottomNavRooms, bottomNavLibrary;
    public final ImageView bottomNavHomeIcon, bottomNavExploreIcon, bottomNavRoomsIcon, bottomNavLibraryIcon;
    public final TextView bottomNavHomeLabel, bottomNavExploreLabel, bottomNavRoomsLabel, bottomNavLibraryLabel;

    // ═══════════════════════════════════════════════════════════
    // ⭐ Activity
    // ═══════════════════════════════════════════════════════════

    private final Activity activity;

    // ═══════════════════════════════════════════════════════════
    // ⭐ Constructor — تهيئة كل الـ Views
    // ═══════════════════════════════════════════════════════════

    public ViewsInitializer(Activity activity) {
        this.activity = activity;

        // ----- 1. الشريط العلوي -----
        searchInput = activity.findViewById(R.id.searchInput);
        searchClearBtn = activity.findViewById(R.id.searchClearBtn);
        clearHistoryButton = activity.findViewById(R.id.clearHistoryButton);
        sidebarBtn = activity.findViewById(R.id.sidebarBtn);
        statusText = activity.findViewById(R.id.statusText);
        progressBar = activity.findViewById(R.id.progressBar);
        countryFilterSpinner = activity.findViewById(R.id.countryFilterSpinner);
        countryFilterSection = activity.findViewById(R.id.countryFilterSection);
        capsulesContainer = activity.findViewById(R.id.capsulesContainer);

        // ----- 2. أقسام الرئيسية (أفقية) -----
        // ⭐ v7: قسم "لأنك استمعت"
        artistSuggestionsSection = activity.findViewById(R.id.artistSuggestionsSection);
        artistSuggestionsContainer = activity.findViewById(R.id.artistSuggestionsContainer);
        artistSuggestionsTitle = activity.findViewById(R.id.artistSuggestionsTitle);

        // قسم "مختار لك"
        suggestionsSection = activity.findViewById(R.id.suggestionsSection);
        suggestionsContainer = activity.findViewById(R.id.suggestionsContainer);
        suggestionsTitle = activity.findViewById(R.id.suggestionsTitle);

        // قسم "ترند"
        trendingSection = activity.findViewById(R.id.trendingSection);
        trendingContainer = activity.findViewById(R.id.trendingContainer);
        trendingSeeAll = activity.findViewById(R.id.trendingSeeAll);

        // قسم "جديد"
        newSongsSection = activity.findViewById(R.id.newSongsSection);
        newSongsContainer = activity.findViewById(R.id.newSongsContainer);

        // ----- 3. القائمة العمودية -----
        mainListSection = activity.findViewById(R.id.mainListSection);
        mainListTitle = activity.findViewById(R.id.mainListTitle);
        searchResultsContainer = activity.findViewById(R.id.searchResultsContainer);

        // ----- 4. مشغل الموسيقى -----
        playerContainer = activity.findViewById(R.id.playerContainer);
        playerProgress = activity.findViewById(R.id.playerProgress);

        // Mini Player
        collapsedView = activity.findViewById(R.id.collapsedView);
        miniPlayerImage = activity.findViewById(R.id.miniPlayerImage);
        miniPlayerTitle = activity.findViewById(R.id.miniPlayerTitle);
        miniPlayerArtist = activity.findViewById(R.id.miniPlayerArtist);
        miniPlayPauseBtn = activity.findViewById(R.id.miniPlayPauseBtn);

        // Expanded Player
        expandedView = activity.findViewById(R.id.expandedView);
        collapsePlayerBtn = activity.findViewById(R.id.collapsePlayerBtn);
        closePlayerBtn = activity.findViewById(R.id.closePlayerBtn);

        cdImage = activity.findViewById(R.id.cdImage);
        cdGlow = activity.findViewById(R.id.cdGlow);

        expandedTitle = activity.findViewById(R.id.expandedTitle);
        expandedArtist = activity.findViewById(R.id.expandedArtist);
        expandedFavoriteBtn = activity.findViewById(R.id.expandedFavoriteBtn);
        expandedDownloadBtn = activity.findViewById(R.id.expandedDownloadBtn);

        expandedSeekBar = activity.findViewById(R.id.expandedSeekBar);
        expandedCurrentTime = activity.findViewById(R.id.expandedCurrentTime);
        expandedTotalTime = activity.findViewById(R.id.expandedTotalTime);

        expandedPrevBtn = activity.findViewById(R.id.expandedPrevBtn);
        expandedPlayPauseBtn = activity.findViewById(R.id.expandedPlayPauseBtn);
        expandedNextBtn = activity.findViewById(R.id.expandedNextBtn);

        // Pro features & Floating Bottom Navigation
        searchHistoryScroll = activity.findViewById(R.id.searchHistoryScroll);
        searchHistoryContainer = activity.findViewById(R.id.searchHistoryContainer);
        expandedLyricsBtn = activity.findViewById(R.id.expandedLyricsBtn);
        expandedQueueBtn = activity.findViewById(R.id.expandedQueueBtn);
        expandedEqBtn = activity.findViewById(R.id.expandedEqBtn);
        expandedPlaylistBtn = activity.findViewById(R.id.expandedPlaylistBtn);
        activeToolsStatusBadge = activity.findViewById(R.id.activeToolsStatusBadge);
        bottomNavContainer = activity.findViewById(R.id.bottomNavContainer);
        bottomNavHome = activity.findViewById(R.id.bottomNavHome);
        bottomNavExplore = activity.findViewById(R.id.bottomNavExplore);
        bottomNavRooms = activity.findViewById(R.id.bottomNavRooms);
        bottomNavLibrary = activity.findViewById(R.id.bottomNavLibrary);
        bottomNavHomeIcon = activity.findViewById(R.id.bottomNavHomeIcon);
        bottomNavExploreIcon = activity.findViewById(R.id.bottomNavExploreIcon);
        bottomNavRoomsIcon = activity.findViewById(R.id.bottomNavRoomsIcon);
        bottomNavLibraryIcon = activity.findViewById(R.id.bottomNavLibraryIcon);
        bottomNavHomeLabel = activity.findViewById(R.id.bottomNavHomeLabel);
        bottomNavExploreLabel = activity.findViewById(R.id.bottomNavExploreLabel);
        bottomNavRoomsLabel = activity.findViewById(R.id.bottomNavRoomsLabel);
        bottomNavLibraryLabel = activity.findViewById(R.id.bottomNavLibraryLabel);

        // ⭐ توهج القرص يبدأ مخفياً
        if (cdGlow != null) cdGlow.setAlpha(0f);
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ setupCustomIcons
    // ═══════════════════════════════════════════════════════════

    public void setupCustomIcons(PlayerUIManager playerUIManager,
                                 DownloadsManager downloadsManager,
                                 ConcurrentHashMap<String, Integer> activeDownloadsProgress,
                                 SongItem currentPlayingSong) {

        if (clearHistoryButton != null) clearHistoryButton.setImageDrawable(AppIcons.delete(activity));
        if (sidebarBtn != null) sidebarBtn.setImageResource(R.drawable.ic_menu);
        if (miniPlayPauseBtn != null) miniPlayPauseBtn.setImageDrawable(AppIcons.play(activity));
        if (expandedPlayPauseBtn != null) expandedPlayPauseBtn.setImageDrawable(AppIcons.play(activity));
        if (expandedPrevBtn != null) expandedPrevBtn.setImageDrawable(AppIcons.prev(activity));
        if (expandedNextBtn != null) expandedNextBtn.setImageDrawable(AppIcons.next(activity));
        if (collapsePlayerBtn != null) collapsePlayerBtn.setImageDrawable(AppIcons.collapse(activity));
        if (closePlayerBtn != null) closePlayerBtn.setImageDrawable(AppIcons.close(activity));
        if (expandedFavoriteBtn != null) expandedFavoriteBtn.setImageDrawable(AppIcons.favorite(activity));

        if (playerUIManager != null) {
            playerUIManager.updateFavoriteButton(false);
            playerUIManager.updateDownloadButton(currentPlayingSong, downloadsManager, activeDownloadsProgress);
        }
    }
}