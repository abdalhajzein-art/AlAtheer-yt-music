package com.abd.ytmusic;

import android.app.Activity;
import android.graphics.Color;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * ⭐ UIManager — v5.1 (Public clearStatusText)
 *
 * ─────────────────────────────────────────────────────────
 * 🎯 v5.1 — التعديل:
 * ─────────────────────────────────────────────────────────
 * - clearStatusText() أصبح public + يخفي statusText بـ GONE
 *
 * ─────────────────────────────────────────────────────────
 * 🎯 ScreenMode — نوع الشاشة
 * ─────────────────────────────────────────────────────────
 * - HOME    → نُفرّغ الأقسام الأفقية
 * - SEARCH  → نُفرّغ mainList، نُخفي الأقسام الأفقية
 * - RADIO   → نفس SEARCH + لا نعرض "جاري التحميل"
 * - CAPSULE → نفس SEARCH
 * - CUSTOM  → نُفرّغ mainList
 */
public class UIManager {

    private static final String TAG = "UIManager";

    private static final int COLOR_TEXT_SECONDARY = Color.parseColor("#8B8B9E");

    public enum ScreenMode {
        HOME,
        SEARCH,
        RADIO,
        CAPSULE,
        CUSTOM
    }

    private final Activity activity;

    private final LinearLayout searchResultsContainer;
    private final LinearLayout mainListSection;
    private final TextView mainListTitle;

    private final LinearLayout artistSuggestionsSection;
    private final LinearLayout artistSuggestionsContainer;

    private final LinearLayout suggestionsSection;
    private final LinearLayout suggestionsContainer;

    private final LinearLayout trendingSection;
    private final LinearLayout trendingContainer;

    private final LinearLayout newSongsSection;
    private final LinearLayout newSongsContainer;

    private final ProgressBar progressBar;
    private final TextView statusText;

    public UIManager(Activity activity,
                     LinearLayout searchResultsContainer,
                     LinearLayout mainListSection,
                     TextView mainListTitle,
                     LinearLayout artistSuggestionsSection,
                     LinearLayout artistSuggestionsContainer,
                     LinearLayout suggestionsSection,
                     LinearLayout suggestionsContainer,
                     LinearLayout trendingSection,
                     LinearLayout trendingContainer,
                     LinearLayout newSongsSection,
                     LinearLayout newSongsContainer,
                     ProgressBar progressBar,
                     TextView statusText) {
        this.activity = activity;
        this.searchResultsContainer = searchResultsContainer;
        this.mainListSection = mainListSection;
        this.mainListTitle = mainListTitle;
        this.artistSuggestionsSection = artistSuggestionsSection;
        this.artistSuggestionsContainer = artistSuggestionsContainer;
        this.suggestionsSection = suggestionsSection;
        this.suggestionsContainer = suggestionsContainer;
        this.trendingSection = trendingSection;
        this.trendingContainer = trendingContainer;
        this.newSongsSection = newSongsSection;
        this.newSongsContainer = newSongsContainer;
        this.progressBar = progressBar;
        this.statusText = statusText;
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Clear UI
    // ═══════════════════════════════════════════════════════════

    public void clearUIBeforeLoading(ScreenMode mode) {
        if (mode == null) mode = ScreenMode.HOME;
        Log.d(TAG, "🧹 clearUIBeforeLoading: mode=" + mode);

        switch (mode) {
            case HOME:
                clearHomeSections();
                hideMainList();
                break;
            case SEARCH:
            case CAPSULE:
            case CUSTOM:
                hideAllHomeSections();
                clearMainList();
                showSimpleLoadingText(searchResultsContainer);
                break;
            case RADIO:
                hideAllHomeSections();
                clearMainList();
                break;
        }

        clearStatusText();
    }

    @Deprecated
    public void clearUIBeforeLoading() {
        clearUIBeforeLoading(ScreenMode.HOME);
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Clear helpers
    // ═══════════════════════════════════════════════════════════

    private void clearHomeSections() {
        if (artistSuggestionsContainer != null) artistSuggestionsContainer.removeAllViews();
        if (suggestionsContainer != null) suggestionsContainer.removeAllViews();
        if (trendingContainer != null) trendingContainer.removeAllViews();
        if (newSongsContainer != null) newSongsContainer.removeAllViews();

        hideAllHomeSections();
    }

    private void hideAllHomeSections() {
        hideSection(artistSuggestionsSection);
        hideSection(suggestionsSection);
        hideSection(trendingSection);
        hideSection(newSongsSection);
    }

    private void clearMainList() {
        if (searchResultsContainer != null) searchResultsContainer.removeAllViews();
    }

    /**
     * ⭐ v5.1: مسح نص الحالة والعنوان (public)
     * يُستدعى من NavigationCoordinator عند دخول الرئيسية
     */
    public void clearStatusText() {
        if (statusText != null) {
            statusText.setText("");
            statusText.setVisibility(View.GONE);
        }
        if (mainListTitle != null) {
            mainListTitle.setText("");
        }
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Show / Hide mainListSection
    // ═══════════════════════════════════════════════════════════

    public void showMainList() {
        if (mainListSection != null) mainListSection.setVisibility(View.VISIBLE);
    }

    public void hideMainList() {
        if (mainListSection != null) mainListSection.setVisibility(View.GONE);
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Loading Text
    // ═══════════════════════════════════════════════════════════

    public void showSimpleLoadingText(LinearLayout container) {
        if (container == null) return;

        TextView loadingText = new TextView(activity);
        loadingText.setText("جاري التحميل...");
        loadingText.setTextColor(COLOR_TEXT_SECONDARY);
        loadingText.setTextSize(14);
        loadingText.setGravity(Gravity.CENTER);
        loadingText.setPadding(48, 96, 48, 96);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        loadingText.setLayoutParams(params);

        container.addView(loadingText);
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Empty State
    // ═══════════════════════════════════════════════════════════

    public void showEmptyState(LinearLayout container, String message) {
        if (container == null) return;
        container.removeAllViews();

        TextView emptyView = new TextView(activity);
        emptyView.setText(message);
        emptyView.setTextColor(COLOR_TEXT_SECONDARY);
        emptyView.setTextSize(16);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(48, 96, 48, 96);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        emptyView.setLayoutParams(params);

        container.addView(emptyView);
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ ProgressBar
    // ═══════════════════════════════════════════════════════════

    public void hideProgressBar() {
        if (progressBar != null) progressBar.setVisibility(View.GONE);
    }

    public void showProgressBar() {
        if (progressBar != null) progressBar.setVisibility(View.VISIBLE);
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Status Text / Title
    // ═══════════════════════════════════════════════════════════

    public void setStatusText(String text) {
        if (statusText != null) statusText.setText(text);
    }

    public void setMainListTitle(String title) {
        if (mainListTitle != null) mainListTitle.setText(title);
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Helpers
    // ═══════════════════════════════════════════════════════════

    private void hideSection(LinearLayout section) {
        if (section != null) section.setVisibility(View.GONE);
    }
}