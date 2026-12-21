package com.abd.ytmusic;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * ⭐ UIRenderer — v3.3 (Fixed R.id references)
 */
public class UIRenderer {

    public static final int COLOR_FILTER_NONE = Color.parseColor("#F5F5F7");
    public static final int COLOR_FILTER_GRAY = Color.parseColor("#8B8B9E");
    public static final int COLOR_FILTER_ACCENT = Color.parseColor("#6C63FF");
    public static final int COLOR_FILTER_PINK = Color.parseColor("#FF4D6D");

    private static final int MAX_ANIMATED_CARDS = 15;
    private static final int MAX_CACHED_PER_CONTAINER = 120;
    private static final int MAX_SPARE_PER_LAYOUT = 40;

    private static final DecelerateInterpolator ENTRY_INTERPOLATOR = new DecelerateInterpolator();

    private final Activity activity;
    private final FavoritesManager favoritesManager;
    private final DownloadsManager downloadsManager;
    private final ConcurrentHashMap<String, Integer> activeDownloadsProgress;

    public interface CardClickListener {
        void onCardClick(SongItem song);
        void onCardLongClick(View view, SongItem song);
        void onOptionClick(View view, SongItem song, String viewType);
        void onQueueRemove(SongItem song);
        void onFavoriteToggle(SongItem song);
        void onDownloadToggle(View view, SongItem song);
        void onDownloadCancel(SongItem song);
        void onDownloadDelete(SongItem song);
    }

    private CardClickListener clickListener;

    private ObjectAnimator barAnimator1, barAnimator2, barAnimator3;

    private final View.OnAttachStateChangeListener detachStopper = new View.OnAttachStateChangeListener() {
        @Override
        public void onViewAttachedToWindow(View v) { }

        @Override
        public void onViewDetachedFromWindow(View v) {
            stopPlayingAnimation();
            v.removeOnAttachStateChangeListener(this);
        }
    };

    private final HashMap<LinearLayout, ArrayList<View>> recycledCards = new HashMap<>();
    private final HashMap<LinearLayout, Integer> recycledLayout = new HashMap<>();
    private final HashMap<Integer, ArrayList<View>> sparePool = new HashMap<>();

    private Drawable checkIcon;

    public UIRenderer(Activity activity, FavoritesManager favoritesManager,
                      DownloadsManager downloadsManager,
                      ConcurrentHashMap<String, Integer> activeDownloadsProgress) {
        this.activity = activity;
        this.favoritesManager = favoritesManager;
        this.downloadsManager = downloadsManager;
        this.activeDownloadsProgress = activeDownloadsProgress;
    }

    public void setCardClickListener(CardClickListener listener) {
        this.clickListener = listener;
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Thumbnail
    // ═══════════════════════════════════════════════════════════

    public void applyThumbnailToView(ImageView imageView, SongItem song) {
        applyThumbnailToView(imageView, song, null);
    }

    public void applyThumbnailToView(ImageView imageView, SongItem song, ProgressBar progressBar) {
        if (imageView == null || song == null) return;
        String thumbUrl = song.getThumbnailUrl();
        boolean noThumb = (thumbUrl == null || thumbUrl.isEmpty() || thumbUrl.equalsIgnoreCase("null"));

        if (noThumb && song.isRadio()) {
            imageView.setTag("__radio_placeholder__");
            imageView.setAlpha(1f);
            imageView.setImageResource(R.drawable.radio_placeholder);
            if (progressBar != null) progressBar.setVisibility(View.GONE);
        } else if (noThumb) {
            imageView.setTag("__empty__");
            imageView.setAlpha(1f);
            imageView.setImageResource(android.R.color.transparent);
            if (progressBar != null) progressBar.setVisibility(View.GONE);
        } else {
            ImageLoader.load(imageView, thumbUrl, progressBar);
        }
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Bind Song Card
    // ═══════════════════════════════════════════════════════════

    public void bindSongCard(View card, final SongItem song, String currentViewType, boolean isCustomViewActive) {
        card.setTag(song.getVideoId());

        ImageView thumb = card.findViewById(R.id.songThumb);
        TextView title = card.findViewById(R.id.songTitleTxt);
        TextView artist = card.findViewById(R.id.songArtistTxt);
        ImageButton songOptionBtn = card.findViewById(R.id.songOptionBtn);

        ProgressBar cardProgressBar = card.findViewById(R.id.progressBar);

        View downloadProgressContainer = card.findViewById(R.id.downloadProgressContainer);
        TextView downloadProgressTxt = card.findViewById(R.id.downloadProgressTxt);
        ImageView downloadedBadge = card.findViewById(R.id.downloadedBadge);

        View liveBadge = card.findViewById(R.id.liveBadge);

        if (title != null) title.setText(song.getTitle());
        if (artist != null) artist.setText(song.getChannel());
        if (thumb != null) applyThumbnailToView(thumb, song, cardProgressBar);
        if (liveBadge != null) liveBadge.setVisibility((song.isLive() || song.isRadio()) ? View.VISIBLE : View.GONE);
        if (downloadedBadge != null) {
            downloadedBadge.setImageResource(R.drawable.ic_check_circle);
            downloadedBadge.clearColorFilter();
        }

        View.OnClickListener cardClickListener = v -> {
            if (clickListener != null) clickListener.onCardClick(song);
        };
        card.setOnClickListener(cardClickListener);
        card.setOnLongClickListener(null);

        View innerContent = card.findViewById(R.id.songCardContent);
        if (innerContent != null) {
            innerContent.setOnClickListener(cardClickListener);
            innerContent.setOnLongClickListener(null);
        }

        boolean isDownloaded = downloadsManager.isDownloaded(song.getVideoId());
        Integer progress = activeDownloadsProgress.get(song.getVideoId());

        if (progress != null) {
            if (downloadProgressContainer != null) downloadProgressContainer.setVisibility(View.VISIBLE);
            if (downloadProgressTxt != null) downloadProgressTxt.setText(progress + "%");
            if (downloadedBadge != null) downloadedBadge.setVisibility(View.GONE);
        } else if (isDownloaded) {
            if (downloadProgressContainer != null) downloadProgressContainer.setVisibility(View.GONE);
            if (downloadedBadge != null) downloadedBadge.setVisibility(View.VISIBLE);
        } else {
            if (downloadProgressContainer != null) downloadProgressContainer.setVisibility(View.GONE);
            if (downloadedBadge != null) downloadedBadge.setVisibility(View.GONE);
        }

        if (songOptionBtn != null) {
            if (isCustomViewActive) {
                songOptionBtn.setImageDrawable(AppIcons.delete(activity));
                songOptionBtn.setColorFilter(COLOR_FILTER_NONE);
            } else {
                songOptionBtn.setImageDrawable(AppIcons.more(activity));
                songOptionBtn.setColorFilter(COLOR_FILTER_NONE);
            }

            songOptionBtn.setOnClickListener(v -> {
                if (clickListener == null) return;
                if (isCustomViewActive) {
                    clickListener.onOptionClick(v, song, currentViewType);
                } else {
                    clickListener.onCardLongClick(v, song);
                }
            });
        }
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Options Menu
    // ═══════════════════════════════════════════════════════════

    public void showSongOptionsMenu(View anchorView, SongItem song, boolean isCustomViewActive) {
        boolean isFav = favoritesManager.isFavorite(song.getVideoId());
        boolean isDownloaded = downloadsManager.isDownloaded(song.getVideoId());
        boolean isDownloading = downloadsManager.isDownloading(song.getVideoId());

        AppIcons menu = new AppIcons(activity)
            .fromAnchor().width(58)
            .addItem(AppIcons.queue(activity), "إضافة إلى قائمة الانتظار", () -> {
                if (clickListener != null) clickListener.onQueueRemove(song);
            })
            .addItem(isFav ? AppIcons.favorite(activity, true) : AppIcons.favorite(activity, false),
                isFav ? "إزالة من المفضلة" : "إضافة للمفضلة",
                () -> {
                    if (clickListener != null) clickListener.onFavoriteToggle(song);
                });

        if (isDownloading) {
            menu.addItem(AppIcons.delete(activity), "إلغاء التنزيل الحالي", () -> {
                if (clickListener != null) clickListener.onDownloadCancel(song);
            });
        } else if (isDownloaded) {
            menu.addItem(AppIcons.delete(activity), "حذف من التنزيلات", () -> {
                if (clickListener != null) clickListener.onDownloadDelete(song);
            }, true);
        } else if (!song.isRadio()) {
            menu.addItem(AppIcons.download(activity), "تنزيل الأغنية (أوفلاين)", () -> {
                if (clickListener != null) clickListener.onDownloadToggle(anchorView, song);
            });
        }
        menu.show(anchorView);
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Animate Card Entry
    // ═══════════════════════════════════════════════════════════

    public void animateCardEntry(View card, int index) {
        if (index >= MAX_ANIMATED_CARDS) {
            card.animate().cancel();
            card.setAlpha(1f);
            card.setTranslationY(0f);
            return;
        }

        card.animate().cancel();
        card.setAlpha(0f);
        card.setTranslationY(30f);
        long delay = Math.min(index * 40L, 300L);
        card.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(350)
                .setStartDelay(delay)
                .setInterpolator(ENTRY_INTERPOLATOR)
                .start();
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Playing States
    // ═══════════════════════════════════════════════════════════

    public void updateAllPlayingStates(LinearLayout searchResultsContainer, LinearLayout trendingContainer,
                                       String playingTitle) {
        resetPlayingStatesInContainer(searchResultsContainer, playingTitle, null);
        resetPlayingStatesInContainer(trendingContainer, playingTitle, null);
    }

    public void updateAllPlayingStatesByVideoId(LinearLayout searchResultsContainer, LinearLayout trendingContainer,
                                                String playingVideoId) {
        resetPlayingStatesInContainer(searchResultsContainer, null, playingVideoId);
        resetPlayingStatesInContainer(trendingContainer, null, playingVideoId);
    }

    private void resetPlayingStatesInContainer(LinearLayout container, String playingTitle, String playingVideoId) {
        if (container == null) return;
        for (int i = 0; i < container.getChildCount(); i++) {
            applyPlayingStateToCard(container.getChildAt(i), playingTitle, playingVideoId);
        }
    }

    private void applyPlayingStateToCard(View card, String playingTitle, String playingVideoId) {
        TextView titleTxt = card.findViewById(R.id.songTitleTxt);
        if (titleTxt == null) return;

        Object cardTag = card.getTag();
        boolean matchedById = playingVideoId != null && cardTag != null
                && playingVideoId.equals(cardTag.toString());
        boolean matchedByTitle = playingTitle != null
                && titleTxt.getText().toString().equals(playingTitle);
        boolean isCardPlaying = matchedById || matchedByTitle;

        View playingOverlay = card.findViewById(R.id.playingOverlay);
        FrameLayout playingIconWrapper = card.findViewById(R.id.playingIconWrapper);

        if (playingOverlay != null) playingOverlay.setVisibility(isCardPlaying ? View.VISIBLE : View.GONE);
        if (playingIconWrapper != null) playingIconWrapper.setVisibility(isCardPlaying ? View.VISIBLE : View.GONE);

        View playingIndicator = card.findViewById(R.id.playingIndicator);
        if (playingIndicator != null) playingIndicator.setVisibility(isCardPlaying ? View.VISIBLE : View.GONE);

        if (isCardPlaying) {
            View bar1 = card.findViewById(R.id.bar1);
            View bar2 = card.findViewById(R.id.bar2);
            View bar3 = card.findViewById(R.id.bar3);
            if (bar1 != null && bar2 != null && bar3 != null) {
                startPlayingAnimation(bar1, bar2, bar3);
            }
        }
    }

    public void startPlayingAnimation(View bar1, View bar2, View bar3) {
        stopPlayingAnimation();
        if (bar1 == null || bar2 == null || bar3 == null) return;

        barAnimator1 = createBarAnimator(bar1, 0.6f, 1.0f, 400);
        barAnimator2 = createBarAnimator(bar2, 1.0f, 0.5f, 300);
        barAnimator3 = createBarAnimator(bar3, 0.7f, 1.0f, 500);

        if (barAnimator1 != null) barAnimator1.start();
        if (barAnimator2 != null) barAnimator2.start();
        if (barAnimator3 != null) barAnimator3.start();

        bar1.removeOnAttachStateChangeListener(detachStopper);
        bar1.addOnAttachStateChangeListener(detachStopper);
    }

    private ObjectAnimator createBarAnimator(View bar, float fromScale, float toScale, long duration) {
        bar.post(() -> bar.setPivotY(bar.getHeight()));
        ObjectAnimator anim = ObjectAnimator.ofFloat(bar, "scaleY", fromScale, toScale);
        anim.setDuration(duration);
        anim.setRepeatCount(ObjectAnimator.INFINITE);
        anim.setRepeatMode(ObjectAnimator.REVERSE);
        anim.setInterpolator(new AccelerateDecelerateInterpolator());
        return anim;
    }

    public void stopPlayingAnimation() {
        if (barAnimator1 != null) { barAnimator1.cancel(); barAnimator1 = null; }
        if (barAnimator2 != null) { barAnimator2.cancel(); barAnimator2 = null; }
        if (barAnimator3 != null) { barAnimator3.cancel(); barAnimator3 = null; }
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Progress Updates
    // ═══════════════════════════════════════════════════════════

    public void updateCardProgress(LinearLayout searchResultsContainer, LinearLayout trendingContainer,
                                    String videoId, int progress) {
        updateCardProgressInContainer(searchResultsContainer, videoId, progress);
        updateCardProgressInContainer(trendingContainer, videoId, progress);
    }

    private void updateCardProgressInContainer(LinearLayout container, String videoId, int progress) {
        if (container == null) return;
        for (int i = 0; i < container.getChildCount(); i++) {
            View card = container.getChildAt(i);
            Object tag = card.getTag();
            if (tag == null || !videoId.equals(tag.toString())) continue;

            View progressContainer = card.findViewById(R.id.downloadProgressContainer);
            TextView progressTxt = card.findViewById(R.id.downloadProgressTxt);
            ImageView downloadedBadge = card.findViewById(R.id.downloadedBadge);

            if (progress == -1) {
                if (progressContainer != null) progressContainer.setVisibility(View.GONE);
                if (downloadedBadge != null) {
                    boolean isDownloaded = downloadsManager.isDownloaded(videoId);
                    downloadedBadge.setVisibility(isDownloaded ? View.VISIBLE : View.GONE);
                }
            } else if (progress >= 100) {
                if (progressContainer != null) progressContainer.setVisibility(View.GONE);
                if (downloadedBadge != null) downloadedBadge.setVisibility(View.VISIBLE);
            } else {
                if (progressContainer != null) progressContainer.setVisibility(View.VISIBLE);
                if (progressTxt != null) progressTxt.setText(progress + "%");
                if (downloadedBadge != null) downloadedBadge.setVisibility(View.GONE);
            }
        }
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Build Song List
    // ═══════════════════════════════════════════════════════════

    public void buildSongList(LinearLayout container, int layoutResId, ArrayList<SongItem> songs,
                              String currentViewType, boolean isCustomViewActive) {
        if (container == null) return;
        stopPlayingAnimation();

        int newCount = (songs != null) ? songs.size() : 0;

        if (newCount == 0) {
            container.removeAllViews();
            return;
        }

        while (container.getChildCount() > newCount) {
            View v = container.getChildAt(container.getChildCount() - 1);
            container.removeViewAt(container.getChildCount() - 1);
            resetTransientCardState(v);
            stashSpareSingle(layoutResId, v);
        }

        for (int i = 0; i < newCount; i++) {
            SongItem song = songs.get(i);
            View card;
            boolean isNew = false;

            if (i < container.getChildCount()) {
                card = container.getChildAt(i);
            } else {
                card = obtainSpare(layoutResId, container);
                isNew = true;
                container.addView(card);
            }

            bindSongCard(card, song, currentViewType, isCustomViewActive);

            if (isNew && i < MAX_ANIMATED_CARDS) {
                animateCardEntry(card, i);
            } else {
                card.animate().cancel();
                card.setAlpha(1f);
                card.setTranslationY(0f);
            }
        }

        ArrayList<View> snapshot = new ArrayList<>();
        for (int i = 0; i < container.getChildCount(); i++) snapshot.add(container.getChildAt(i));
        if (snapshot.size() > MAX_CACHED_PER_CONTAINER) {
            snapshot.subList(MAX_CACHED_PER_CONTAINER, snapshot.size()).clear();
        }
        recycledCards.put(container, snapshot);
        recycledLayout.put(container, layoutResId);
    }

    public void appendSongsToList(LinearLayout container, int layoutResId, ArrayList<SongItem> newSongs,
                                  String currentViewType, boolean isCustomViewActive) {
        if (container == null || newSongs == null) return;
        int startIdx = container.getChildCount();
        int index = 0;
        for (SongItem song : newSongs) {
            View card = obtainSpare(layoutResId, container);
            if (card != null) resetTransientCardState(card);
            bindSongCard(card, song, currentViewType, isCustomViewActive);
            container.addView(card);
            if (startIdx + index < MAX_ANIMATED_CARDS) {
                animateCardEntry(card, index);
            } else {
                card.animate().cancel();
                card.setAlpha(1f);
                card.setTranslationY(0f);
            }
            index++;
        }
        ArrayList<View> snapshot = new ArrayList<>();
        for (int i = 0; i < container.getChildCount(); i++) snapshot.add(container.getChildAt(i));
        if (snapshot.size() > MAX_CACHED_PER_CONTAINER) {
            snapshot.subList(MAX_CACHED_PER_CONTAINER, snapshot.size()).clear();
        }
        recycledCards.put(container, snapshot);
        recycledLayout.put(container, layoutResId);
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Pool Helpers
    // ═══════════════════════════════════════════════════════════

    private void stashSpareSingle(int layoutResId, View view) {
        if (view == null) return;
        ArrayList<View> spare = sparePool.get(layoutResId);
        if (spare == null) {
            spare = new ArrayList<>();
            sparePool.put(layoutResId, spare);
        }
        if (spare.size() < MAX_SPARE_PER_LAYOUT) {
            resetTransientCardState(view);
            spare.add(view);
        }
    }

    private View obtainSpare(int layoutResId, LinearLayout parent) {
        ArrayList<View> spare = sparePool.get(layoutResId);
        if (spare != null && !spare.isEmpty()) return spare.remove(spare.size() - 1);
        return LayoutInflater.from(activity).inflate(layoutResId, parent, false);
    }

    private void resetTransientCardState(View card) {
        card.animate().cancel();
        int[] goneIds = { R.id.playingOverlay, R.id.playingIconWrapper, R.id.playingIndicator,
                          R.id.downloadProgressContainer, R.id.liveBadge, R.id.progressBar };
        for (int id : goneIds) {
            View v = card.findViewById(id);
            if (v != null) v.setVisibility(View.GONE);
        }
        View b1 = card.findViewById(R.id.bar1);
        View b2 = card.findViewById(R.id.bar2);
        View b3 = card.findViewById(R.id.bar3);
        if (b1 != null) b1.setScaleY(1f);
        if (b2 != null) b2.setScaleY(1f);
        if (b3 != null) b3.setScaleY(1f);
    }

    public void clearCardPool() {
        recycledCards.clear();
        recycledLayout.clear();
        sparePool.clear();
    }
}
