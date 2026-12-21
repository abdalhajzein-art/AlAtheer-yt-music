package com.abd.ytmusic;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * ═══════════════════════════════════════════════════════════════
 * 🌌 AppIcons — AL ATHEER ETHEREAL IDENTITY
 * ═══════════════════════════════════════════════════════════════
 *  - نظام أيقونات موحد (سماكة 0.07، حجم 24dp)
 *  - ألوان "الأثير" (بنفسجي + سماوي)
 *  - محرك قوائم ذكي
 * ═══════════════════════════════════════════════════════════════
 */
public class AppIcons {

    // ============================================================
    // 🌌 ألوان الأثير (Ethereal Palette)
    // ============================================================
    public static final int ETHEREAL_PURPLE = Color.parseColor("#6C63FF");
    public static final int ETHEREAL_BLUE   = Color.parseColor("#00D9FF");
    public static final int ETHEREAL_PURPLE_LIGHT = Color.parseColor("#8B84FF");
    public static final int ETHEREAL_BLUE_LIGHT   = Color.parseColor("#5EE7FF");

    public static final int COLOR_QUEUE    = ETHEREAL_PURPLE;
    public static final int COLOR_FAVORITE = Color.parseColor("#FF4D6D");
    public static final int COLOR_HISTORY  = ETHEREAL_BLUE;
    public static final int COLOR_DOWNLOAD = ETHEREAL_BLUE;
    public static final int COLOR_DELETE   = Color.parseColor("#FF4D6D");
    public static final int COLOR_PLAY     = Color.parseColor("#F5F5F7");
    public static final int COLOR_MORE     = Color.parseColor("#8B8B9E");
    public static final int COLOR_SEARCH   = Color.parseColor("#8B8B9E");
    public static final int COLOR_CLOSE    = Color.parseColor("#F5F5F7");
    public static final int COLOR_COLLAPSE = Color.parseColor("#F5F5F7");
    public static final int COLOR_NEXT     = Color.parseColor("#F5F5F7");
    public static final int COLOR_PREV     = Color.parseColor("#F5F5F7");
    public static final int COLOR_LIVE     = Color.parseColor("#FF3B30");
    public static final int COLOR_CHECK    = Color.parseColor("#4CD964");
    public static final int COLOR_ACCENT   = ETHEREAL_PURPLE;

    private static final int SIZE_DP = 24;
    private static final float STROKE = 0.07f;

    // ============================================================
    // 🎵 أيقونات المشغل الأساسية
    // ============================================================

    public static Drawable play(Context ctx) {
        return draw(ctx, c -> {
            Paint p = newPaint(COLOR_PLAY);
            float s = c.getWidth();
            Path tri = new Path();
            tri.moveTo(s * 0.32f, s * 0.22f);
            tri.lineTo(s * 0.32f, s * 0.78f);
            tri.lineTo(s * 0.78f, s * 0.50f);
            tri.close();
            c.drawPath(tri, p);
        });
    }

    public static Drawable pause(Context ctx) {
        return draw(ctx, c -> {
            Paint p = newPaint(COLOR_PLAY);
            float s = c.getWidth();
            float w = s * 0.13f;
            c.drawRoundRect(new RectF(s*0.30f, s*0.22f, s*0.30f+w, s*0.78f), w/2, w/2, p);
            c.drawRoundRect(new RectF(s*0.57f, s*0.22f, s*0.57f+w, s*0.78f), w/2, w/2, p);
        });
    }

    public static Drawable next(Context ctx) {
        return draw(ctx, c -> {
            Paint p = newPaint(COLOR_NEXT);
            float s = c.getWidth();
            Path tri = new Path();
            tri.moveTo(s * 0.22f, s * 0.28f);
            tri.lineTo(s * 0.22f, s * 0.72f);
            tri.lineTo(s * 0.58f, s * 0.50f);
            tri.close();
            c.drawPath(tri, p);
            c.drawRoundRect(new RectF(s*0.65f, s*0.28f, s*0.72f, s*0.72f), s*0.02f, s*0.02f, p);
        });
    }

    public static Drawable prev(Context ctx) {
        return draw(ctx, c -> {
            Paint p = newPaint(COLOR_PREV);
            float s = c.getWidth();
            Path tri = new Path();
            tri.moveTo(s * 0.78f, s * 0.28f);
            tri.lineTo(s * 0.78f, s * 0.72f);
            tri.lineTo(s * 0.42f, s * 0.50f);
            tri.close();
            c.drawPath(tri, p);
            c.drawRoundRect(new RectF(s*0.28f, s*0.28f, s*0.35f, s*0.72f), s*0.02f, s*0.02f, p);
        });
    }

    // ============================================================
    // 🎨 أيقونات الواجهة
    // ============================================================

    public static Drawable search(Context ctx) {
        return draw(ctx, c -> {
            Paint p = newPaint(COLOR_SEARCH);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(c.getWidth() * STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            float s = c.getWidth();
            c.drawCircle(s * 0.45f, s * 0.45f, s * 0.28f, p);
            c.drawLine(s * 0.65f, s * 0.65f, s * 0.82f, s * 0.82f, p);
        });
    }

    public static Drawable more(Context ctx) {
        return draw(ctx, c -> {
            Paint p = newPaint(COLOR_MORE);
            float s = c.getWidth();
            float r = s * 0.07f;
            c.drawCircle(s * 0.5f, s * 0.25f, r, p);
            c.drawCircle(s * 0.5f, s * 0.50f, r, p);
            c.drawCircle(s * 0.5f, s * 0.75f, r, p);
        });
    }

    public static Drawable close(Context ctx) {
        return draw(ctx, c -> {
            Paint p = newPaint(COLOR_CLOSE);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(c.getWidth() * STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            float s = c.getWidth();
            c.drawLine(s*0.28f, s*0.28f, s*0.72f, s*0.72f, p);
            c.drawLine(s*0.72f, s*0.28f, s*0.28f, s*0.72f, p);
        });
    }

    public static Drawable collapse(Context ctx) {
        return draw(ctx, c -> {
            Paint p = newPaint(COLOR_COLLAPSE);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(c.getWidth() * STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            float s = c.getWidth();
            Path path = new Path();
            path.moveTo(s*0.28f, s*0.42f);
            path.lineTo(s*0.50f, s*0.64f);
            path.lineTo(s*0.72f, s*0.42f);
            c.drawPath(path, p);
        });
    }

    // ============================================================
    // ❤️ المفضلة (قلب)
    // ============================================================

    public static Drawable favorite(Context ctx) {
        return favorite(ctx, false);
    }

    public static Drawable favorite(Context ctx, boolean filled) {
        return draw(ctx, c -> {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(COLOR_FAVORITE);
            float w = c.getWidth(), h = c.getHeight();

            Path heart = new Path();
            heart.moveTo(w * 0.5f, h * 0.82f);
            heart.cubicTo(w * 0.15f, h * 0.55f, w * 0.05f, h * 0.35f, w * 0.15f, h * 0.20f);
            heart.cubicTo(w * 0.30f, h * 0.05f, w * 0.50f, h * 0.20f, w * 0.50f, h * 0.30f);
            heart.cubicTo(w * 0.50f, h * 0.20f, w * 0.70f, h * 0.05f, w * 0.85f, h * 0.20f);
            heart.cubicTo(w * 0.95f, h * 0.35f, w * 0.85f, h * 0.55f, w * 0.50f, h * 0.82f);
            heart.close();

            if (filled) {
                p.setStyle(Paint.Style.FILL);
                c.drawPath(heart, p);
            } else {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(w * STROKE);
                p.setStrokeJoin(Paint.Join.ROUND);
                c.drawPath(heart, p);
            }
        });
    }

    // ============================================================
    // ⬇️ التنزيل (سهم + خط)
    // ============================================================

    public static Drawable download(Context ctx) {
        return draw(ctx, c -> {
            Paint p = newPaint(COLOR_DOWNLOAD);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(c.getWidth() * STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            float s = c.getWidth();

            Path arrow = new Path();
            arrow.moveTo(s * 0.5f, s * 0.20f);
            arrow.lineTo(s * 0.5f, s * 0.62f);
            c.drawPath(arrow, p);

            Path head = new Path();
            head.moveTo(s * 0.32f, s * 0.48f);
            head.lineTo(s * 0.5f, s * 0.66f);
            head.lineTo(s * 0.68f, s * 0.48f);
            c.drawPath(head, p);

            c.drawLine(s * 0.28f, s * 0.80f, s * 0.72f, s * 0.80f, p);
        });
    }

    // ============================================================
    // ✅ التحميل المكتمل (صح)
    // ============================================================

    public static Drawable check(Context ctx) {
        return draw(ctx, c -> {
            Paint p = newPaint(COLOR_CHECK);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(c.getWidth() * (STROKE + 0.03f));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            float s = c.getWidth();
            Path path = new Path();
            path.moveTo(s * 0.25f, s * 0.50f);
            path.lineTo(s * 0.45f, s * 0.70f);
            path.lineTo(s * 0.78f, s * 0.30f);
            c.drawPath(path, p);
        });
    }

    // ============================================================
    // 🗑️ الحذف (سلة)
    // ============================================================

    public static Drawable delete(Context ctx) {
        return draw(ctx, c -> {
            Paint p = newPaint(COLOR_DELETE);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(c.getWidth() * STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            float s = c.getWidth();

            c.drawLine(s * 0.20f, s * 0.28f, s * 0.80f, s * 0.28f, p);
            c.drawLine(s * 0.40f, s * 0.28f, s * 0.42f, s * 0.20f, p);
            c.drawLine(s * 0.60f, s * 0.28f, s * 0.58f, s * 0.20f, p);
            c.drawLine(s * 0.42f, s * 0.20f, s * 0.58f, s * 0.20f, p);

            Path body = new Path();
            body.moveTo(s * 0.28f, s * 0.32f);
            body.lineTo(s * 0.32f, s * 0.82f);
            body.lineTo(s * 0.68f, s * 0.82f);
            body.lineTo(s * 0.72f, s * 0.32f);
            c.drawPath(body, p);

            c.drawLine(s * 0.42f, s * 0.42f, s * 0.44f, s * 0.72f, p);
            c.drawLine(s * 0.58f, s * 0.42f, s * 0.56f, s * 0.72f, p);
        });
    }

    // ============================================================
    // 📥 قائمة الانتظار
    // ============================================================

    public static Drawable queue(Context ctx) {
        return draw(ctx, c -> {
            Paint p = newPaint(COLOR_QUEUE);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(c.getWidth() * STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            float s = c.getWidth();

            for (int i = 0; i < 3; i++) {
                float y = s * (0.28f + i * 0.22f);
                c.drawLine(s * 0.18f, y, s * 0.62f, y, p);
            }

            p.setStyle(Paint.Style.FILL);
            p.setColor(ETHEREAL_BLUE);
            Path tri = new Path();
            tri.moveTo(s * 0.72f, s * 0.55f);
            tri.lineTo(s * 0.72f, s * 0.85f);
            tri.lineTo(s * 0.92f, s * 0.70f);
            tri.close();
            c.drawPath(tri, p);
        });
    }

    // ============================================================
    // 🕒 السجل (ساعة)
    // ============================================================

    public static Drawable history(Context ctx) {
        return draw(ctx, c -> {
            Paint p = newPaint(COLOR_HISTORY);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(c.getWidth() * STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            float s = c.getWidth();

            c.drawCircle(s * 0.5f, s * 0.5f, s * 0.35f, p);
            c.drawLine(s * 0.5f, s * 0.5f, s * 0.5f, s * 0.30f, p);
            c.drawLine(s * 0.5f, s * 0.5f, s * 0.66f, s * 0.55f, p);
        });
    }

    // ============================================================
    // 🔴 البث المباشر (نقطة متوهجة)
    // ============================================================

    public static Drawable live(Context ctx) {
        return draw(ctx, c -> {
            float s = c.getWidth();

            Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
            glow.setColor(Color.parseColor("#40FF3B30"));
            c.drawCircle(s * 0.5f, s * 0.5f, s * 0.42f, glow);

            Paint p = newPaint(COLOR_LIVE);
            c.drawCircle(s * 0.5f, s * 0.5f, s * 0.25f, p);
        });
    }

    // ============================================================
    // ⚖️ Equalizer (للمستقبل)
    // ============================================================

    public static Drawable equalizer(Context ctx) {
        return draw(ctx, c -> {
            Paint p = newPaint(ETHEREAL_BLUE);
            float s = c.getWidth();
            float barW = s * 0.12f;
            float[] heights = {0.40f, 0.70f, 0.55f, 0.85f, 0.50f};
            float gap = (s - barW * heights.length) / (heights.length + 1);

            for (int i = 0; i < heights.length; i++) {
                float x = gap + i * (barW + gap);
                float h = s * heights[i];
                float y = s - h - s * 0.1f;
                c.drawRoundRect(new RectF(x, y, x + barW, s - s * 0.1f),
                        barW/2, barW/2, p);
            }
        });
    }

    // ============================================================
    // 🔀 Shuffle (للمستقبل)
    // ============================================================

    public static Drawable shuffle(Context ctx) {
        return draw(ctx, c -> {
            Paint p = newPaint(COLOR_PLAY);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(c.getWidth() * STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            float s = c.getWidth();

            Path path = new Path();
            path.moveTo(s * 0.20f, s * 0.30f);
            path.lineTo(s * 0.40f, s * 0.30f);
            path.cubicTo(s * 0.55f, s * 0.30f, s * 0.55f, s * 0.70f, s * 0.70f, s * 0.70f);
            path.lineTo(s * 0.80f, s * 0.70f);
            c.drawPath(path, p);

            Path path2 = new Path();
            path2.moveTo(s * 0.20f, s * 0.70f);
            path2.lineTo(s * 0.40f, s * 0.70f);
            path2.cubicTo(s * 0.55f, s * 0.70f, s * 0.55f, s * 0.30f, s * 0.70f, s * 0.30f);
            path2.lineTo(s * 0.80f, s * 0.30f);
            c.drawPath(path2, p);

            p.setStyle(Paint.Style.FILL);
            Path arrow1 = new Path();
            arrow1.moveTo(s * 0.78f, s * 0.22f);
            arrow1.lineTo(s * 0.90f, s * 0.30f);
            arrow1.lineTo(s * 0.78f, s * 0.38f);
            arrow1.close();
            c.drawPath(arrow1, p);

            Path arrow2 = new Path();
            arrow2.moveTo(s * 0.78f, s * 0.62f);
            arrow2.lineTo(s * 0.90f, s * 0.70f);
            arrow2.lineTo(s * 0.78f, s * 0.78f);
            arrow2.close();
            c.drawPath(arrow2, p);
        });
    }

    // ============================================================
    // 🎨 أدوات الرسم الداخلية
    // ============================================================

    private interface DrawAction { void draw(Canvas c); }

    private static Drawable draw(Context ctx, DrawAction action) {
        int size = (int) (SIZE_DP * ctx.getResources().getDisplayMetrics().density);
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        action.draw(c);
        return new BitmapDrawable(ctx.getResources(), bmp);
    }

    private static Paint newPaint(int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);
        return p;
    }

    // ═══════════════════════════════════════════════════════════════
    // 🧩 MENU ENGINE
    // ═══════════════════════════════════════════════════════════════

    public static class MenuItem {
        Drawable icon;
        String title;
        Runnable action;
        boolean danger;
        boolean isDivider;
        MenuItem(Drawable icon, String title, Runnable action, boolean danger) {
            this.icon = icon; this.title = title; this.action = action; this.danger = danger;
        }
        MenuItem() { this.isDivider = true; }
    }

    private final Activity activity;
    private final List<MenuItem> items = new ArrayList<>();
    private Dialog dialog;

    private int widthPercent = 68;
    private int offsetX = 12, offsetY = 80;
    private boolean showFromAnchor = false;
    private String headerText = null;

    public AppIcons(Activity activity) { this.activity = activity; }

    public AppIcons width(int p) { this.widthPercent = p; return this; }
    public AppIcons offset(int x, int y) { this.offsetX = x; this.offsetY = y; return this; }
    public AppIcons fromTop() { this.showFromAnchor = false; return this; }
    public AppIcons fromAnchor() { this.showFromAnchor = true; return this; }
    public AppIcons header(String t) { this.headerText = t; return this; }

    public AppIcons addItem(Drawable icon, String title, Runnable action) {
        items.add(new MenuItem(icon, title, action, false));
        return this;
    }
    public AppIcons addItem(Drawable icon, String title, Runnable action, boolean danger) {
        items.add(new MenuItem(icon, title, action, danger));
        return this;
    }
    public AppIcons addDivider() {
        items.add(new MenuItem());
        return this;
    }

    public void show(View anchorView) {
        if (dialog != null && dialog.isShowing()) dialog.dismiss();

        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_menu);

        Window window = dialog.getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));

        DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        float density = metrics.density;
        int screenWidth = metrics.widthPixels;
        int screenHeight = metrics.heightPixels;

        int dialogWidth = (int) (screenWidth * (widthPercent / 100f));
        window.setLayout(dialogWidth, ViewGroup.LayoutParams.WRAP_CONTENT);

        int menuHeight = measureMenuHeight(density);
        WindowManager.LayoutParams params = window.getAttributes();

        if (showFromAnchor && anchorView != null) {
            int[] loc = new int[2];
            anchorView.getLocationOnScreen(loc);
            int anchorX = loc[0];
            int anchorY = loc[1];
            int anchorW = anchorView.getWidth();
            int anchorH = anchorView.getHeight();

            int x = anchorX - dialogWidth + anchorW;
            int marginX = (int) (8 * density);
            if (x < marginX) x = marginX;
            if (x + dialogWidth > screenWidth - marginX) {
                x = screenWidth - dialogWidth - marginX;
            }

            int marginY = (int) (6 * density);
            int spaceBelow = screenHeight - (anchorY + anchorH);
            int spaceAbove = anchorY;

            int y;
            if (spaceBelow >= menuHeight + marginY) {
                y = anchorY + anchorH + marginY;
            } else if (spaceAbove >= menuHeight + marginY) {
                y = anchorY - menuHeight - marginY;
            } else {
                y = (spaceBelow >= spaceAbove)
                        ? screenHeight - menuHeight - marginY
                        : marginY;
            }

            params.gravity = Gravity.TOP | Gravity.START;
            params.x = x;
            params.y = y;
        } else {
            params.gravity = Gravity.TOP | Gravity.START;
            params.x = (int) (offsetX * density);
            params.y = (int) (offsetY * density);
        }

        window.setAttributes(params);

        TextView header = dialog.findViewById(R.id.menuHeader);
        View headerDivider = dialog.findViewById(R.id.headerDivider);
        if (headerText != null && header != null) {
            header.setText(headerText);
            header.setVisibility(View.VISIBLE);
            if (headerDivider != null) headerDivider.setVisibility(View.VISIBLE);
        } else {
            if (header != null) header.setVisibility(View.GONE);
            if (headerDivider != null) headerDivider.setVisibility(View.GONE);
        }

        LinearLayout container = dialog.findViewById(R.id.menuContainer);
        container.removeAllViews();

        for (MenuItem item : items) {
            if (item.isDivider) {
                container.addView(buildDivider(density));
            } else {
                container.addView(buildItem(item, density));
            }
        }

        dialog.show();
    }

    private int measureMenuHeight(float density) {
        int totalHeight = 0;
        if (headerText != null) {
            totalHeight += (int) (48 * density);
            totalHeight += (int) (1 * density);
        }
        int itemHeight = (int) (48 * density);
        int dividerHeight = (int) (17 * density);
        for (MenuItem item : items) {
            totalHeight += item.isDivider ? dividerHeight : itemHeight;
        }
        totalHeight += (int) (16 * density);
        return Math.max(totalHeight, (int) (100 * density));
    }

    private View buildItem(MenuItem item, float density) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int pad = (int) (12 * density);
        row.setPadding(pad, pad, pad, pad);
        row.setClickable(true);
        row.setFocusable(true);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            int[][] states = {{android.R.attr.state_pressed}, {}};
            int[] colors = {0x336C63FF, 0x00000000};
            ColorStateList ripple = new ColorStateList(states, colors);
            row.setBackground(new RippleDrawable(ripple, null, null));
        }

        ImageView icon = new ImageView(activity);
        int iconSize = (int) (24 * density);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(iconSize, iconSize);
        iconParams.setMarginEnd((int) (12 * density));
        icon.setLayoutParams(iconParams);
        if (item.icon != null) icon.setImageDrawable(item.icon);
        row.addView(icon);

        TextView title = new TextView(activity);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        title.setLayoutParams(titleParams);
        title.setText(item.title);
        title.setTextSize(15);
        title.setTextColor(item.danger
                ? Color.parseColor("#FF4D6D")
                : Color.parseColor("#F5F5F7"));
        row.addView(title);

        final Runnable action = item.action;
        row.setOnClickListener(v -> {
            dismiss();
            if (action != null) action.run();
        });

        return row;
    }

    private View buildDivider(float density) {
        View div = new View(activity);
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (1 * density));
        dp.setMargins((int) (20 * density), (int) (8 * density),
                (int) (20 * density), (int) (8 * density));
        div.setLayoutParams(dp);
        div.setBackgroundColor(0x1F6C63FF);
        return div;
    }

    public void dismiss() {
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
    }
    public boolean isShowing() { return dialog != null && dialog.isShowing(); }
}