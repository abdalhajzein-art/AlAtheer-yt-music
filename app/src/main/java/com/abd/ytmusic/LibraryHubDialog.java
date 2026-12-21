package com.abd.ytmusic;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;

/**
 * Unified dark glass Library hub replacing the classic AlertDialog.
 * Displays live 2x2 stat cards and quick access to custom playlists.
 */
public class LibraryHubDialog {

    public interface Callback {
        void onOpenFavorites();
        void onOpenDownloads();
        void onOpenHistory();
        void onOpenPlaylists();
    }

    private final Context context;
    private final int favCount;
    private final int downloadCount;
    private final int historyCount;
    private final int playlistCount;
    private final Callback callback;

    public LibraryHubDialog(Context context, int favCount, int downloadCount,
                            int historyCount, int playlistCount, Callback callback) {
        this.context = context;
        this.favCount = favCount;
        this.downloadCount = downloadCount;
        this.historyCount = historyCount;
        this.playlistCount = playlistCount;
        this.callback = callback;
    }

    public void show() {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundResource(R.drawable.bg_sheet_dark);
        outer.setPadding(0, dp(10), 0, dp(22));

        View handle = new View(context);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(42), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(12);
        handle.setLayoutParams(hlp);
        handle.setBackgroundResource(R.drawable.bg_drag_handle);
        outer.addView(handle);

        ScrollView scroll = new ScrollView(context);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(4), dp(18), dp(8));
        scroll.addView(root);
        outer.addView(scroll);

        TextView title = new TextView(context);
        title.setText("مكتبتي");
        title.setTextColor(Color.parseColor("#F5F5F7"));
        title.setTextSize(20);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(0, 0, 0, dp(14));
        root.addView(title);

        // Row 1: Favorites + Downloads
        LinearLayout r1 = makeRow();
        r1.addView(makeStatCard("المفضلة", favCount + " أغنية", "#FF4D6D", R.drawable.bg_mood_3, () -> {
            if (callback != null) callback.onOpenFavorites();
            dialog.dismiss();
        }, true));
        r1.addView(makeStatCard("التحميلات", downloadCount + " ملف أوفلاين", "#00D9FF", R.drawable.bg_mood_2, () -> {
            if (callback != null) callback.onOpenDownloads();
            dialog.dismiss();
        }, false));
        root.addView(r1);

        // Row 2: History + Playlists
        LinearLayout r2 = makeRow();
        r2.addView(makeStatCard("سجل الاستماع", historyCount + " مقطع", "#A78BFA", R.drawable.bg_mood_6, () -> {
            if (callback != null) callback.onOpenHistory();
            dialog.dismiss();
        }, true));
        r2.addView(makeStatCard("قوائم التشغيل", playlistCount + " قائمة خاصة", "#6C63FF", R.drawable.bg_mood_1, () -> {
            if (callback != null) callback.onOpenPlaylists();
            dialog.dismiss();
        }, false));
        root.addView(r2);

        dialog.setContentView(outer);
        Window w = dialog.getWindow();
        if (w != null) {
            View sheet = w.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) sheet.setBackgroundColor(Color.TRANSPARENT);
        }
        dialog.show();
    }

    private LinearLayout makeRow() {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setWeightSum(2f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        row.setLayoutParams(lp);
        return row;
    }

    private View makeStatCard(String title, String sub, String accentHex, int bgRes,
                              Runnable action, boolean isFirst) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackgroundResource(bgRes);
        card.setPadding(dp(16), dp(20), dp(16), dp(20));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(104), 1f);
        if (isFirst) lp.setMarginEnd(dp(6));
        else lp.setMarginStart(dp(6));
        card.setLayoutParams(lp);
        card.setClickable(true);
        card.setFocusable(true);

        TextView tvTitle = new TextView(context);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(16);
        tvTitle.setTypeface(null, Typeface.BOLD);
        card.addView(tvTitle);

        TextView tvSub = new TextView(context);
        tvSub.setText(sub);
        tvSub.setTextColor(Color.parseColor("#DDFFFFFF"));
        tvSub.setTextSize(12);
        tvSub.setPadding(0, dp(6), 0, 0);
        card.addView(tvSub);

        card.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            action.run();
        });
        return card;
    }

    private int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }
}
