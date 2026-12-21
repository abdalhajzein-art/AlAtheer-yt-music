package com.abd.ytmusic;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;

/**
 * PlayerController — Refined animations & gesture handling.
 */
public class PlayerController {

    private static final int COLLAPSED_HEIGHT_DP = 74;
    private static final int EXPAND_DURATION_MS = 320;
    private static final int COLLAPSE_DURATION_MS = 280;

    private static final DecelerateInterpolator DECELERATE = new DecelerateInterpolator(1.6f);
    private static final AccelerateDecelerateInterpolator ACCEL_DECEL = new AccelerateDecelerateInterpolator();
    private static final LinearInterpolator LINEAR = new LinearInterpolator();

    private final Context context;
    private final LinearLayout playerContainer;
    private final ProgressBar playerProgress;
    private final LinearLayout collapsedView;
    private final LinearLayout expandedView;
    private final ImageView cdImage;
    private final View cdGlow;

    private boolean isPlayerExpanded = false;
    private boolean isAnimatingPlayer = false;
    private boolean isPlayingState = false;
    private boolean currentIsLive = false;

    private ObjectAnimator cdRotationAnimator = null;
    private ObjectAnimator cdGlowAnimator = null;
    private ValueAnimator heightAnimator = null;

    public interface OnExpandListener {
        void onExpanded();
        void onCollapsed();
        void onSwipeDown();
    }

    private OnExpandListener expandListener;

    public PlayerController(Context context, LinearLayout playerContainer, ProgressBar playerProgress,
                            LinearLayout collapsedView, LinearLayout expandedView,
                            ImageView cdImage, View cdGlow) {
        this.context = context;
        this.playerContainer = playerContainer;
        this.playerProgress = playerProgress;
        this.collapsedView = collapsedView;
        this.expandedView = expandedView;
        this.cdImage = cdImage;
        this.cdGlow = cdGlow;
    }

    public interface OnSwipeSkipListener {
        void onSwipeNext();
        void onSwipePrev();
    }

    private OnSwipeSkipListener swipeSkipListener;

    public void setOnSwipeSkipListener(OnSwipeSkipListener listener) {
        this.swipeSkipListener = listener;
    }

    public void setOnExpandListener(OnExpandListener listener) {
        this.expandListener = listener;
    }

    public void setLive(boolean isLive) {
        this.currentIsLive = isLive;
    }

    public void setPlaying(boolean playing) {
        this.isPlayingState = playing;
        if (isPlayerExpanded) {
            if (playing) {
                startCdRotation();
                startCdGlow();
            } else {
                pauseCdRotation();
                stopCdGlow();
            }
        }
    }

    public boolean isExpanded() { return isPlayerExpanded; }

    private int getCollapsedHeight() {
        return (int) (COLLAPSED_HEIGHT_DP * context.getResources().getDisplayMetrics().density);
    }

    private void cancelHeightAnimator() {
        if (heightAnimator != null) {
            heightAnimator.removeAllListeners();
            heightAnimator.cancel();
            heightAnimator = null;
        }
    }

    public void expand() {
        if (isPlayerExpanded || isAnimatingPlayer) return;
        isPlayerExpanded = true;
        isAnimatingPlayer = true;

        if (playerProgress != null && !currentIsLive) playerProgress.setVisibility(View.GONE);

        float d = context.getResources().getDisplayMetrics().density;
        int startBottomMargin = (int) (80 * d);
        int startSideMargin = (int) (8 * d);
        int collapsedHeight = getCollapsedHeight();

        int parentHeight = (playerContainer.getParent() instanceof View)
                ? ((View) playerContainer.getParent()).getHeight()
                : context.getResources().getDisplayMetrics().heightPixels;
        int expandedHeight = parentHeight > 0 ? parentHeight : context.getResources().getDisplayMetrics().heightPixels;
        int deltaHeight = expandedHeight - collapsedHeight;

        cancelHeightAnimator();

        collapsedView.setVisibility(View.VISIBLE);
        collapsedView.setAlpha(1f);
        expandedView.setVisibility(View.VISIBLE);
        expandedView.setAlpha(0f);

        heightAnimator = ValueAnimator.ofFloat(0f, 1f);
        heightAnimator.setDuration(EXPAND_DURATION_MS);
        heightAnimator.setInterpolator(DECELERATE);
        heightAnimator.addUpdateListener(animation -> {
            float progress = (float) animation.getAnimatedValue();
            ViewGroup.LayoutParams params = playerContainer.getLayoutParams();
            params.height = collapsedHeight + (int) (deltaHeight * progress);
            if (params instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mp = (ViewGroup.MarginLayoutParams) params;
                mp.bottomMargin = (int) (startBottomMargin * (1f - progress));
                int side = (int) (startSideMargin * (1f - progress));
                mp.setMarginStart(side);
                mp.setMarginEnd(side);
            }
            playerContainer.setLayoutParams(params);
            collapsedView.setAlpha(1f - progress);
            expandedView.setAlpha(progress);
        });
        heightAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                isAnimatingPlayer = false;
                collapsedView.setVisibility(View.GONE);
                collapsedView.setAlpha(1f);
                expandedView.setAlpha(1f);
                ViewGroup.LayoutParams params = playerContainer.getLayoutParams();
                params.height = ViewGroup.LayoutParams.MATCH_PARENT;
                if (params instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mp = (ViewGroup.MarginLayoutParams) params;
                    mp.bottomMargin = 0;
                    mp.setMarginStart(0);
                    mp.setMarginEnd(0);
                }
                playerContainer.setLayoutParams(params);
                if (expandListener != null) expandListener.onExpanded();
            }
        });
        heightAnimator.start();

        if (isPlayingState || MusicService.isPlayingStatic) {
            startCdRotation();
            startCdGlow();
        }
    }

    public void collapse() {
        if (!isPlayerExpanded || isAnimatingPlayer) return;
        isPlayerExpanded = false;
        isAnimatingPlayer = true;

        int collapsedHeight = getCollapsedHeight();
        int currentHeight = playerContainer.getHeight();
        int deltaHeight = currentHeight - collapsedHeight;

        cancelHeightAnimator();

        collapsedView.setVisibility(View.VISIBLE);
        collapsedView.setAlpha(0f);
        expandedView.setVisibility(View.VISIBLE);
        expandedView.setAlpha(1f);

        heightAnimator = ValueAnimator.ofFloat(0f, 1f);
        heightAnimator.setDuration(COLLAPSE_DURATION_MS);
        heightAnimator.setInterpolator(DECELERATE);
        heightAnimator.addUpdateListener(animation -> {
            float progress = (float) animation.getAnimatedValue();
            float d = context.getResources().getDisplayMetrics().density;
            ViewGroup.LayoutParams params = playerContainer.getLayoutParams();
            params.height = currentHeight - (int) (deltaHeight * progress);
            if (params instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams mp = (ViewGroup.MarginLayoutParams) params;
                mp.bottomMargin = (int) (80 * d * progress);
                int side = (int) (8 * d * progress);
                mp.setMarginStart(side);
                mp.setMarginEnd(side);
            }
            playerContainer.setLayoutParams(params);
            expandedView.setAlpha(1f - progress);
            collapsedView.setAlpha(progress);
        });
        heightAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                isAnimatingPlayer = false;
                expandedView.setVisibility(View.GONE);
                expandedView.setAlpha(1f);
                collapsedView.setAlpha(1f);
                ViewGroup.LayoutParams params = playerContainer.getLayoutParams();
                params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                playerContainer.setLayoutParams(params);
                if (playerProgress != null && !currentIsLive) playerProgress.setVisibility(View.VISIBLE);
                if (expandListener != null) expandListener.onCollapsed();
            }
        });
        heightAnimator.start();

        pauseCdRotation();
        stopCdGlow();
    }

    public void setupGestures() {
        if (collapsedView == null || expandedView == null) return;

        collapsedView.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private boolean isSwiping = false;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX();
                        downY = event.getRawY();
                        isSwiping = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float deltaX = event.getRawX() - downX;
                        float deltaY = event.getRawY() - downY;
                        if (Math.abs(deltaX) > Math.abs(deltaY) && Math.abs(deltaX) > 95 && !isSwiping) {
                            isSwiping = true;
                            v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                            if (swipeSkipListener != null) {
                                if (deltaX < 0) swipeSkipListener.onSwipeNext();
                                else swipeSkipListener.onSwipePrev();
                            }
                            return true;
                        }
                        if (deltaY < -50 && !isSwiping) {
                            isSwiping = true;
                            expand();
                            return true;
                        } else if (deltaY > 90 && !isSwiping) {
                            isSwiping = true;
                            if (expandListener != null) expandListener.onSwipeDown();
                            return true;
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                        if (!isSwiping && Math.abs(event.getRawY() - downY) < 25 && Math.abs(event.getRawX() - downX) < 25) {
                            expand();
                            return true;
                        }
                        break;
                }
                return false;
            }
        });

        expandedView.setOnTouchListener(new View.OnTouchListener() {
            private float downY;
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    downY = event.getRawY();
                    return true;
                } else if (event.getAction() == MotionEvent.ACTION_MOVE) {
                    float deltaY = event.getRawY() - downY;
                    if (deltaY > 110) {
                        collapse();
                        return true;
                    }
                }
                return false;
            }
        });

        // Swipe left/right on album art to skip next/previous
        if (cdImage != null) {
            cdImage.setOnTouchListener(new View.OnTouchListener() {
                private float downX;
                private float downY;
                private boolean handled = false;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    if (!isPlayerExpanded) return false;
                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            downX = event.getRawX();
                            downY = event.getRawY();
                            handled = false;
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            float dx = event.getRawX() - downX;
                            float dy = event.getRawY() - downY;
                            if (Math.abs(dx) > Math.abs(dy) && Math.abs(dx) > 16f) {
                                v.setTranslationX(dx * 0.45f);
                                v.setAlpha(Math.max(0.45f, 1f - Math.abs(dx) / 480f));
                                handled = true;
                                return true;
                            }
                            return false;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            float totalDx = event.getRawX() - downX;
                            v.animate().translationX(0f).alpha(1f).setDuration(180).start();
                            if (handled && Math.abs(totalDx) > 140f && swipeSkipListener != null) {
                                if (totalDx < 0) swipeSkipListener.onSwipeNext();
                                else swipeSkipListener.onSwipePrev();
                                return true;
                            }
                            return handled;
                    }
                    return false;
                }
            });
        }
    }

    public void startCdRotation() {
        if (cdImage == null) return;
        if (cdRotationAnimator == null) {
            cdRotationAnimator = ObjectAnimator.ofFloat(cdImage, "rotation", 0f, 360f);
            cdRotationAnimator.setDuration(14000);
            cdRotationAnimator.setRepeatCount(ObjectAnimator.INFINITE);
            cdRotationAnimator.setInterpolator(LINEAR);
        }
        if (cdRotationAnimator.isPaused()) {
            cdRotationAnimator.resume();
        } else if (!cdRotationAnimator.isStarted()) {
            cdRotationAnimator.start();
        }
    }

    public void pauseCdRotation() {
        if (cdRotationAnimator != null && cdRotationAnimator.isRunning()) {
            cdRotationAnimator.pause();
        }
    }

    public void stopCdRotation() {
        if (cdRotationAnimator != null) {
            cdRotationAnimator.cancel();
        }
        if (cdImage != null) cdImage.setRotation(0f);
    }

    public void startCdGlow() {
        if (cdGlow == null) return;
        cdGlow.animate().cancel();
        if (cdGlowAnimator == null) {
            cdGlowAnimator = ObjectAnimator.ofFloat(cdGlow, "alpha", 0.35f, 0.85f);
            cdGlowAnimator.setDuration(2200);
            cdGlowAnimator.setRepeatCount(ObjectAnimator.INFINITE);
            cdGlowAnimator.setRepeatMode(ObjectAnimator.REVERSE);
            cdGlowAnimator.setInterpolator(ACCEL_DECEL);
        }
        if (!cdGlowAnimator.isRunning()) {
            cdGlowAnimator.start();
        }
    }

    public void stopCdGlow() {
        if (cdGlowAnimator != null) {
            cdGlowAnimator.cancel();
        }
        if (cdGlow != null) {
            cdGlow.animate().alpha(0f).setDuration(280).start();
        }
    }

    public void release() {
        cancelHeightAnimator();
        stopCdRotation();
        stopCdGlow();
    }
}
