package com.abd.ytmusic;

import android.content.ComponentCallbacks2;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;

import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.bumptech.glide.Priority;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;

import java.io.File;

/**
 * ⭐ ImageLoader — v2.3 (خفيف، سريع آمن بدون عمليات بحث ثقيلة بأشجار العناصر)
 */
public final class ImageLoader {

    private static final String TAG = "ImageLoader";
    private static final String TAG_EMPTY = "__empty__";

    private static volatile Context appContext;
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    private ImageLoader() { }

    public static void init(Context context) {
        if (context != null) appContext = context.getApplicationContext();
    }

    public static void load(ImageView imageView, String urlStr) {
        load(imageView, urlStr, null);
    }

    public static void load(ImageView imageView, String urlStr, @Nullable ProgressBar progressBar) {
        if (imageView == null) return;

        // الحالة 1: URL فارغ
        if (urlStr == null || urlStr.isEmpty() || urlStr.equals("null")) {
            if (progressBar != null) progressBar.setVisibility(View.GONE);
            Object currentTag = imageView.getTag();
            if (currentTag != null && TAG_EMPTY.equals(currentTag)) return;
            imageView.setTag(TAG_EMPTY);
            imageView.setImageDrawable(new ColorDrawable(Color.TRANSPARENT));
            return;
        }

        // الحالة 2: الصورة محمّلة مسبقاً بنفس التاج (يمنع الوميض وإعادة التحميل)
        Object currentTag = imageView.getTag();
        if (currentTag != null && currentTag.equals(urlStr) && imageView.getDrawable() != null) {
            if (progressBar != null) progressBar.setVisibility(View.GONE);
            return;
        }

        if (appContext == null) {
            appContext = imageView.getContext().getApplicationContext();
        }

        imageView.setTag(urlStr);
        if (progressBar != null) progressBar.setVisibility(View.VISIBLE);

        RequestListener<Drawable> listener = new RequestListener<Drawable>() {
            @Override
            public boolean onLoadFailed(@Nullable GlideException e, Object model, Target<Drawable> target, boolean isFirstResource) {
                if (progressBar != null) progressBar.setVisibility(View.GONE);
                return false;
            }

            @Override
            public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                if (progressBar != null) progressBar.setVisibility(View.GONE);
                return false;
            }
        };

        try {
            if (urlStr.startsWith("/") || urlStr.startsWith("file://")) {
                String path = urlStr.startsWith("file://") ? urlStr.substring(7) : urlStr;
                Glide.with(imageView)
                        .load(new File(path))
                        .placeholder(new ColorDrawable(0xFF13131A))
                        .diskCacheStrategy(DiskCacheStrategy.ALL)
                        .listener(listener)
                        .into(imageView);
            } else {
                Glide.with(imageView)
                        .load(urlStr)
                        .placeholder(new ColorDrawable(0xFF13131A))
                        .diskCacheStrategy(DiskCacheStrategy.ALL)
                        .listener(listener)
                        .into(imageView);
            }
        } catch (Exception e) {
            if (progressBar != null) progressBar.setVisibility(View.GONE);
            Log.w(TAG, "Load skipped: " + e.getMessage());
        }
    }

    public static void preload(String urlStr) {
        if (urlStr == null || urlStr.isEmpty() || urlStr.equals("null")) return;
        Context ctx = appContext;
        if (ctx == null) return;
        try {
            Glide.with(ctx)
                    .load(urlStr)
                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                    .priority(Priority.LOW)
                    .preload();
        } catch (Exception ignored) { }
    }

    public static void clearCache() {
        mainHandler.post(() -> {
            try {
                if (appContext != null) Glide.get(appContext).clearMemory();
            } catch (Exception ignored) { }
        });
    }

    public static void trimCache() {
        mainHandler.post(() -> {
            try {
                if (appContext != null) Glide.get(appContext).trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW);
            } catch (Exception ignored) { }
        });
    }

    public static void clearDiskCache() {
        Context ctx = appContext;
        if (ctx == null) return;
        new Thread(() -> {
            try {
                Glide.get(ctx).clearDiskCache();
            } catch (Exception ignored) { }
        }, "glide-disk-clear").start();
    }

    public static void shutdown() {
        clearCache();
    }
}
