package com.abd.ytmusic;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.palette.graphics.Palette;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;

/**
 * Extracts vibrant/dominant color from album artwork using AndroidX Palette
 * and smoothly animates the expanded player gradient background.
 */
public class PaletteColorHelper {

    private static final int DEFAULT_ACCENT = Color.parseColor("#6C63FF");
    private static final int BASE_DARK = Color.parseColor("#0A0A12");
    private static final int MID_DARK = Color.parseColor("#11111C");

    private int currentAccentColor = DEFAULT_ACCENT;
    private ValueAnimator colorAnimator;
    private String lastThumbKey = "";

    public void applyDynamicGradient(@NonNull Context context,
                                     @Nullable String thumbUrl,
                                     @Nullable View targetView) {
        if (targetView == null) return;
        String key = thumbUrl == null ? "" : thumbUrl;
        if (key.equals(lastThumbKey)) return;
        lastThumbKey = key;

        if (key.isEmpty()) {
            animateToColor(targetView, DEFAULT_ACCENT);
            return;
        }

        Glide.with(context.getApplicationContext())
                .asBitmap()
                .load(key)
                .override(120, 120)
                .into(new CustomTarget<Bitmap>() {
                    @Override
                    public void onResourceReady(@NonNull Bitmap resource,
                                                @Nullable Transition<? super Bitmap> transition) {
                        Palette.from(resource).generate(palette -> {
                            int extracted = DEFAULT_ACCENT;
                            if (palette != null) {
                                int vibrant = palette.getVibrantColor(0);
                                int darkVibrant = palette.getDarkVibrantColor(0);
                                int dominant = palette.getDominantColor(0);
                                if (vibrant != 0) extracted = vibrant;
                                else if (darkVibrant != 0) extracted = darkVibrant;
                                else if (dominant != 0) extracted = dominant;
                            }
                            int darkened = darkenForBackground(extracted);
                            targetView.post(() -> animateToColor(targetView, darkened));
                        });
                    }

                    @Override
                    public void onLoadCleared(@Nullable Drawable placeholder) {
                        // no-op
                    }

                    @Override
                    public void onLoadFailed(@Nullable Drawable errorDrawable) {
                        animateToColor(targetView, darkenForBackground(DEFAULT_ACCENT));
                    }
                });
    }

    private int darkenForBackground(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[1] = Math.min(hsv[1], 0.72f);
        hsv[2] = Math.max(0.22f, Math.min(hsv[2], 0.42f));
        return Color.HSVToColor(hsv);
    }

    private void animateToColor(@NonNull View targetView, int newTopColor) {
        if (colorAnimator != null) {
            colorAnimator.cancel();
        }
        int startColor = currentAccentColor;
        colorAnimator = ValueAnimator.ofObject(new ArgbEvaluator(), startColor, newTopColor);
        colorAnimator.setDuration(650);
        colorAnimator.addUpdateListener(anim -> {
            int c = (int) anim.getAnimatedValue();
            currentAccentColor = c;
            GradientDrawable gd = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{c, MID_DARK, BASE_DARK}
            );
            gd.setCornerRadii(new float[]{48, 48, 48, 48, 0, 0, 0, 0});
            targetView.setBackground(gd);
        });
        colorAnimator.start();
    }

    public int getCurrentAccentColor() {
        return currentAccentColor;
    }

    public void release() {
        if (colorAnimator != null) {
            colorAnimator.cancel();
            colorAnimator = null;
        }
    }
}
