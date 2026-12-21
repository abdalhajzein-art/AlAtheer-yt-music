package com.abd.ytmusic;

import android.app.Activity;
import android.view.View;
import android.widget.ImageButton;

/**
 * ⭐ SidebarManager — إدارة القائمة الجانبية
 */
public class SidebarManager {

    public interface SidebarActionCallback {
        void onSidebarAction(int actionId);
        void onClearHistory();
    }

    private final Activity activity;
    private final SidebarActionCallback callback;

    public SidebarManager(Activity activity, ImageButton sidebarBtn, SidebarActionCallback callback) {
        this.activity = activity;
        this.callback = callback;
        if (sidebarBtn != null) {
            sidebarBtn.setOnClickListener(this::showSidebarMenu);
        }
    }

    private void showSidebarMenu(View anchorView) {
        new AppIcons(activity)
            .fromTop().offset(12, 80).width(65)
            .header("Al Atheer الأثيــر")
            .addItem(AppIcons.queue(activity), "قائمة الانتظار", () -> callback.onSidebarAction(1))
            .addItem(AppIcons.favorite(activity), "الأغاني المفضلة", () -> callback.onSidebarAction(2))
            .addItem(AppIcons.history(activity), "سجل الاستماع", () -> callback.onSidebarAction(3))
            .addItem(AppIcons.download(activity), "التنزيلات (أوفلاين)", () -> callback.onSidebarAction(4))
            .addDivider()
            .addItem(AppIcons.delete(activity), "مسح السجل", callback::onClearHistory, true)
            .show(anchorView);
    }
}