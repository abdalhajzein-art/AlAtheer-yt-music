package com.abd.ytmusic;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.SeekBar;

/**
 * ⭐ ClickListenersSetup — v2
 * (نسخة مصححة: تمنع حلقة postDelayed + setText اللانهائية)
 * v2: حذف onRecentlyPlayedSeeAll + onToggleRecentlyPlayedCollapse
 */
public class ClickListenersSetup {

    private static final String TAG = "ClickListenersSetup";
    private static final int SEARCH_DELAY_MS = 400;

    public interface Callbacks {
        boolean isPlaying();
        boolean isCustomViewActive();
        String getCurrentViewType();
        String getSelectedCountryCode();
        void setUserSeeking(boolean seeking);
        void resetProgress();
        SongItem getCurrentPlayingSong();
        void startForegroundOrService(Intent intent);
        void onSearchTextChanged(String query);
        void onSearchCleared();
        void onCollapsePlayer();
        void onClosePlayer();
        void onTrendingSeeAll();
        void onClearHistory();
        void onPlayPause();
        void onNext();
        void onPrev();
        void onUserSeek(int positionMs);
        void onFavoriteToggle();
        void onDownloadToggle();
    }

    private final Context context;
    private final ViewsInitializer views;
    private final Callbacks callbacks;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable searchRunnable = null;

    // ⭐ حماية من الحلقة اللانهائية
    private volatile boolean isProgrammaticChange = false;
    private String lastProgrammaticText = null;

    public ClickListenersSetup(Context context, ViewsInitializer views, Callbacks callbacks) {
        this.context = context;
        this.views = views;
        this.callbacks = callbacks;
        setupAll();
    }

    /**
     * ⭐ استدعاؤها من NavigationCoordinator قبل/بعد تعديل searchInput
     */
    public void setProgrammaticSearchChange(boolean programmatic) {
        this.isProgrammaticChange = programmatic;
        if (programmatic) {
            cancelPendingSearch();
        }
    }

    /**
     * ⭐ يُستدعى من NavigationCoordinator ليُخبرنا ما هو النص البرمجي
     *    حتى نتجاهل أي إشعار مطابق.
     */
    public void setLastProgrammaticText(String text) {
        this.lastProgrammaticText = text;
    }

    private void cancelPendingSearch() {
        if (searchRunnable != null) {
            mainHandler.removeCallbacks(searchRunnable);
            searchRunnable = null;
        }
    }

    private void setupAll() {
        setupSeekBar();
        setupClearHistory();
        setupSearchInput();
        setupPlayPause();
        setupNextPrev();
        setupFavorite();
        setupDownload();
        setupPlayerControls();
        setupSeeAll();
    }

    private void setupSeekBar() {
        views.expandedSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser) views.expandedCurrentTime.setText(PlayerUIManager.formatTime(progress));
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { callbacks.setUserSeeking(true); }
            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                callbacks.setUserSeeking(false);
                // البوابة (صلاحيات الغرفة) والنشر اللحظي والتمرير المحلي
                // تُدار جميعها في MainActivity.onUserSeek
                callbacks.onUserSeek(sb.getProgress());
            }
        });
    }

    private void setupClearHistory() {
        views.clearHistoryButton.setOnClickListener(v -> callbacks.onClearHistory());
    }

    public void release() {
        cancelPendingSearch();
    }

    private void setupSearchInput() {
        if (views.searchClearBtn != null) {
            views.searchClearBtn.setOnClickListener(v -> views.searchInput.setText(""));
        }

        views.searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                cancelPendingSearch();
                String query = views.searchInput.getText() != null
                        ? views.searchInput.getText().toString().trim() : "";
                if (!query.isEmpty()) {
                    callbacks.onSearchTextChanged(query);
                }
                return true;
            }
            return false;
        });

        views.searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void afterTextChanged(Editable s) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (isProgrammaticChange) {
                    cancelPendingSearch();
                    return;
                }

                final String query = s.toString().trim();
                if (views.searchClearBtn != null) {
                    views.searchClearBtn.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
                }

                if (lastProgrammaticText != null
                        && query.equals(lastProgrammaticText.trim())) {
                    android.util.Log.d(TAG, "Ignoring text change (matches programmatic)");
                    cancelPendingSearch();
                    return;
                }

                cancelPendingSearch();

                searchRunnable = () -> {
                    searchRunnable = null;

                    if (isProgrammaticChange) {
                        android.util.Log.d(TAG, "Runnable skipped (programmatic at fire time)");
                        return;
                    }

                    CharSequence currentCs = views.searchInput.getText();
                    String current = (currentCs == null) ? "" : currentCs.toString().trim();
                    if (!current.equals(query)) {
                        android.util.Log.d(TAG, "Runnable skipped (text changed meanwhile)");
                        return;
                    }

                    if (query.isEmpty()) {
                        callbacks.onSearchCleared();
                    } else if (query.length() >= 2) {
                        callbacks.onSearchTextChanged(query);
                    }
                };
                mainHandler.postDelayed(searchRunnable, SEARCH_DELAY_MS);
            }
        });
    }

    private void setupPlayPause() {
        View.OnClickListener action = v -> callbacks.onPlayPause();
        views.miniPlayPauseBtn.setOnClickListener(action);
        views.expandedPlayPauseBtn.setOnClickListener(action);
    }

    private void setupNextPrev() {
        views.expandedNextBtn.setOnClickListener(v -> {
            callbacks.resetProgress();
            callbacks.onNext();
        });
        views.expandedPrevBtn.setOnClickListener(v -> {
            callbacks.resetProgress();
            callbacks.onPrev();
        });
    }

    private void setupFavorite() {
        views.expandedFavoriteBtn.setOnClickListener(v -> callbacks.onFavoriteToggle());
    }

    private void setupDownload() {
        if (views.expandedDownloadBtn != null) {
            views.expandedDownloadBtn.setOnClickListener(v -> callbacks.onDownloadToggle());
        }
    }

    private void setupPlayerControls() {
        views.collapsePlayerBtn.setOnClickListener(v -> callbacks.onCollapsePlayer());
        views.closePlayerBtn.setOnClickListener(v -> callbacks.onClosePlayer());
    }

    private void setupSeeAll() {
        if (views.trendingSeeAll != null) {
            views.trendingSeeAll.setOnClickListener(v -> callbacks.onTrendingSeeAll());
        }
    }
}