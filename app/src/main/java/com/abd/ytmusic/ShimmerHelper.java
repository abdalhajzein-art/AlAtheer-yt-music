package com.abd.ytmusic;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight pulsing skeleton placeholders shown while home/search data loads.
 */
public class ShimmerHelper {

    private static final List<ObjectAnimator> ACTIVE = new ArrayList<>();

    public static void showListSkeleton(Context context, LinearLayout container, int count) {
        if (container == null) return;
        clear();
        container.removeAllViews();
        float d = context.getResources().getDisplayMetrics().density;

        for (int i = 0; i < count; i++) {
            View row = new View(context);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    Math.round(68 * d)
            );
            lp.setMargins(Math.round(14 * d), Math.round(5 * d), Math.round(14 * d), Math.round(5 * d));
            row.setLayoutParams(lp);
            row.setBackgroundResource(R.drawable.bg_shimmer_card);
            row.setTag("shimmer_skeleton");
            container.addView(row);

            ObjectAnimator pulse = ObjectAnimator.ofFloat(row, "alpha", 0.35f, 0.85f);
            pulse.setDuration(750);
            pulse.setStartDelay(i * 90L);
            pulse.setRepeatMode(ValueAnimator.REVERSE);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
            pulse.start();
            ACTIVE.add(pulse);
        }
    }

    public static void clear() {
        for (ObjectAnimator a : ACTIVE) {
            a.cancel();
        }
        ACTIVE.clear();
    }
}
