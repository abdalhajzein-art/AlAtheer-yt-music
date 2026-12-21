package com.abd.ytmusic;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Arrays;
import java.util.List;

public class CapsuleManager {

    private static final String TAG = "CapsuleManager";
    private static final String PREFS_NAME = "capsules_prefs";
    private static final String KEY_SELECTED = "selected_capsule_id";

    public static final String CAPSULE_TRENDING = "trending";
    public static final String CAPSULE_RADIO = "radio";
    public static final String CAPSULE_CHARTS = "charts";
    public static final String CAPSULE_MOODS = "moods";
    public static final String CAPSULE_PARTY = "party";
    public static final String CAPSULE_NEW = "new";
    public static final String CAPSULE_RELAX = "relax";
    public static final String CAPSULE_WORKOUT = "workout";
    public static final String CAPSULE_FOCUS = "focus";
    public static final String CAPSULE_SLEEP = "sleep";

    private final Context context;
    private final LinearLayout container;
    private final List<HomeCapsule> capsules;
    private String selectedId;

    private ObjectAnimator currentPulseAnimator = null;
    private View currentlyAnimatedView = null;

    public interface OnCapsuleSelected {
        void onCapsuleSelected(HomeCapsule capsule);
    }

    private OnCapsuleSelected listener;

    public CapsuleManager(Context context, LinearLayout container) {
        this.context = context;
        this.container = container;
        this.capsules = Arrays.asList(HomeCapsule.getDefaultCapsules());
        // ⭐ اقرأ من SharedPreferences عند الإنشاء
        this.selectedId = getSavedSelection();
    }

    /**
     * ⭐ قراءة الكبسولة المحفوظة (مع التحقق من الوجود)
     */
    private String getSavedSelection() {
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String saved = prefs.getString(KEY_SELECTED, CAPSULE_TRENDING);
            if (saved == null || saved.isEmpty()) {
                return CAPSULE_TRENDING;
            }
            // ⭐ التحقق من الوجود
            for (HomeCapsule capsule : capsules) {
                if (capsule.getId().equals(saved)) {
                    Log.d(TAG, "📍 Loaded saved capsule: " + saved);
                    return saved;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to load saved capsule: " + e.getMessage());
        }
        return CAPSULE_TRENDING;
    }

    public void setOnCapsuleSelected(OnCapsuleSelected listener) {
        this.listener = listener;
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Build
    // ═══════════════════════════════════════════════════════════

    public void build() {
        if (container == null) {
            Log.e(TAG, "❌ container is null");
            return;
        }

        Log.d(TAG, "🔨 Building " + capsules.size() + " capsules (selected=" + selectedId + ")");

        container.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(context);

        for (HomeCapsule capsule : capsules) {
            View itemView = inflater.inflate(R.layout.item_capsule, container, false);

            TextView icon = itemView.findViewById(R.id.capsuleIcon);
            TextView title = itemView.findViewById(R.id.capsuleTitle);

            if (icon != null) icon.setText(capsule.getEmoji());
            if (title != null) title.setText(capsule.getTitle());

            updateCapsuleState(itemView, capsule.getId().equals(selectedId));

            if (capsule.getId().equals(selectedId)) {
                // Infinite pulse removed for battery efficiency
            }

            itemView.setOnClickListener(v -> {
                if (capsule.getId().equals(selectedId)) {
                    Log.d(TAG, "⏭️ Already selected: " + capsule.getId());
                    return;
                }
                Log.d(TAG, "📌 Capsule clicked: " + capsule.getId());
                selectedId = capsule.getId();
                saveSelection(selectedId);

                animatePress(v);

                refreshStates();
                if (listener != null) {
                    listener.onCapsuleSelected(capsule);
                }
            });

            setupTouchEffect(itemView);

            container.addView(itemView);
        }

        Log.d(TAG, "✅ Built " + container.getChildCount() + " capsule views");
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Refresh
    // ═══════════════════════════════════════════════════════════

    private void refreshStates() {
        if (container == null) return;

        stopCurrentPulse();

        for (int i = 0; i < container.getChildCount() && i < capsules.size(); i++) {
            View child = container.getChildAt(i);
            HomeCapsule capsule = capsules.get(i);
            boolean isSelected = capsule.getId().equals(selectedId);

            updateCapsuleState(child, isSelected);

            if (isSelected) {
                // Infinite pulse removed for battery efficiency
            }
        }
    }

    private void updateCapsuleState(View itemView, boolean isSelected) {
        TextView icon = itemView.findViewById(R.id.capsuleIcon);
        TextView title = itemView.findViewById(R.id.capsuleTitle);

        if (isSelected) {
            itemView.setBackgroundResource(R.drawable.bg_capsule_selected);
            if (title != null) title.setTextColor(context.getResources().getColor(R.color.capsule_text_selected));
            itemView.setElevation(dpToPx(3));
        } else {
            itemView.setBackgroundResource(R.drawable.bg_capsule);
            if (title != null) title.setTextColor(context.getResources().getColor(R.color.capsule_text));
            itemView.setElevation(dpToPx(1));
        }
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Animations
    // ═══════════════════════════════════════════════════════════

    private void startPulse(View itemView) {
        stopCurrentPulse();

        PropertyValuesHolder scaleX = PropertyValuesHolder.ofFloat(
                View.SCALE_X, 1.0f, 1.03f, 1.0f);
        PropertyValuesHolder scaleY = PropertyValuesHolder.ofFloat(
                View.SCALE_Y, 1.0f, 1.03f, 1.0f);

        currentPulseAnimator = ObjectAnimator.ofPropertyValuesHolder(itemView, scaleX, scaleY);
        currentPulseAnimator.setDuration(2400);
        currentPulseAnimator.setRepeatCount(ObjectAnimator.INFINITE);
        currentPulseAnimator.setRepeatMode(ObjectAnimator.RESTART);
        currentPulseAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        currentPulseAnimator.start();

        currentlyAnimatedView = itemView;
    }

    private void stopCurrentPulse() {
        if (currentPulseAnimator != null) {
            currentPulseAnimator.cancel();
            currentPulseAnimator = null;
        }
        if (currentlyAnimatedView != null) {
            currentlyAnimatedView.setScaleX(1.0f);
            currentlyAnimatedView.setScaleY(1.0f);
            currentlyAnimatedView = null;
        }
    }

    private void animatePress(View itemView) {
        itemView.animate()
                .scaleX(0.94f)
                .scaleY(0.94f)
                .setDuration(100)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    itemView.animate()
                            .scaleX(1.0f)
                            .scaleY(1.0f)
                            .setDuration(180)
                            .setInterpolator(new AccelerateDecelerateInterpolator())
                            .start();
                })
                .start();
    }

    private void setupTouchEffect(View itemView) {
        itemView.setOnTouchListener(new View.OnTouchListener() {
            private boolean isPressed = false;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        isPressed = true;
                        if (v == currentlyAnimatedView && currentPulseAnimator != null) {
                            currentPulseAnimator.cancel();
                        }
                        v.animate()
                                .scaleX(0.96f)
                                .scaleY(0.96f)
                                .setDuration(120)
                                .setInterpolator(new DecelerateInterpolator())
                                .start();
                        return false;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (isPressed) {
                            isPressed = false;
                            v.animate()
                                    .scaleX(1.0f)
                                    .scaleY(1.0f)
                                    .setDuration(200)
                                    .setInterpolator(new AccelerateDecelerateInterpolator())
                                    .start();
                        }
                        return false;
                }
                return false;
            }
        });
    }

    private int dpToPx(float dp) {
        return (int) (dp * context.getResources().getDisplayMetrics().density);
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Save / Retrieve
    // ═══════════════════════════════════════════════════════════

    private void saveSelection(String id) {
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            prefs.edit().putString(KEY_SELECTED, id).apply();
        } catch (Exception ignored) {}
    }

    public HomeCapsule getCurrentCapsule() {
        for (HomeCapsule capsule : capsules) {
            if (capsule.getId().equals(selectedId)) {
                return capsule;
            }
        }
        return capsules.get(0);
    }

    public HomeCapsule getDefaultCapsule() {
        return capsules.get(0);
    }

    public boolean isCurrentCapsuleLive() {
        return getCurrentCapsule().isLive();
    }

    public static boolean isLiveCapsule(HomeCapsule capsule) {
        return capsule != null && capsule.isLive();
    }

    public void cleanup() {
        stopCurrentPulse();
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ دوال التنقل الموحد
    // ═══════════════════════════════════════════════════════════

    public String getSelectedId() {
        return selectedId;
    }

    /**
     * ⭐ تفعيل كبسولة برمجياً (بدون إطلاق listener)
     */
    public void setActiveCapsule(String capsuleId) {
        if (capsuleId == null || capsuleId.isEmpty()) return;
        if (capsuleId.equals(selectedId)) {
            Log.d(TAG, "ℹ️ setActiveCapsule: already " + capsuleId);
            return;
        }

        // ⭐ التحقق من الوجود
        boolean exists = false;
        for (HomeCapsule capsule : capsules) {
            if (capsule.getId().equals(capsuleId)) {
                exists = true;
                break;
            }
        }
        if (!exists) {
            Log.w(TAG, "⚠️ setActiveCapsule: unknown id " + capsuleId);
            return;
        }

        Log.d(TAG, "🎨 setActiveCapsule: " + selectedId + " → " + capsuleId);
        selectedId = capsuleId;
        saveSelection(selectedId);
        refreshStates();
    }

    /**
     * ⭐ إعادة تعيين الكبسولة إلى "الرائج" + إطلاق المستمع
     */
    public void resetToTrending() {
        if (CAPSULE_TRENDING.equals(selectedId)) {
            return;
        }
        selectedId = CAPSULE_TRENDING;
        saveSelection(selectedId);
        refreshStates();

        if (listener != null) {
            HomeCapsule trending = getCurrentCapsule();
            listener.onCapsuleSelected(trending);
        }
    }
}