package com.abd.ytmusic;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.List;

/**
 * Modern Explore & Discovery sheet with Search History + "Clear History" action
 * and curated Mood / Genre gradient cards.
 */
public class ExploreHubDialog {

    public interface Callback {
        void onSelectQuery(String query);
        void onOpenRadio();
    }

    private final Context context;
    private final SearchHistoryManager historyManager;
    private final Callback callback;

    public ExploreHubDialog(Context context, SearchHistoryManager historyManager, Callback callback) {
        this.context = context;
        this.historyManager = historyManager;
        this.callback = callback;
    }

    public void show() {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundResource(R.drawable.bg_sheet_dark);
        outer.setPadding(0, dp(10), 0, dp(18));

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
        root.setPadding(dp(18), dp(4), dp(18), dp(10));
        scroll.addView(root);
        outer.addView(scroll);

        // Header
        TextView title = new TextView(context);
        title.setText("استكشاف ومزاجات");
        title.setTextColor(Color.parseColor("#F5F5F7"));
        title.setTextSize(19);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(0, 0, 0, dp(14));
        root.addView(title);

        // Search History Section with clear button
        List<String> history = historyManager != null ? historyManager.getAll() : null;
        if (history != null && !history.isEmpty()) {
            LinearLayout hRow = new LinearLayout(context);
            hRow.setOrientation(LinearLayout.HORIZONTAL);
            hRow.setGravity(Gravity.CENTER_VERTICAL);
            hRow.setPadding(0, 0, 0, dp(8));

            TextView hTitle = new TextView(context);
            hTitle.setText("عمليات البحث الأخيرة");
            hTitle.setTextColor(Color.parseColor("#B0B0C4"));
            hTitle.setTextSize(13);
            hTitle.setTypeface(null, Typeface.BOLD);
            LinearLayout.LayoutParams htLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f); htLp.setMarginEnd(dp(12)); hTitle.setLayoutParams(htLp);
            hRow.addView(hTitle);

            TextView clearBtn = new TextView(context);
            clearBtn.setText("مسح السجل");
            clearBtn.setTextColor(Color.parseColor("#FF4D6D"));
            clearBtn.setTextSize(12);
            clearBtn.setTypeface(null, Typeface.BOLD);
            clearBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
            clearBtn.setBackgroundResource(R.drawable.bg_tool_pill);
            hRow.addView(clearBtn);
            root.addView(hRow);

            HorizontalScrollView hScroll = new HorizontalScrollView(context);
            hScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout chips = new LinearLayout(context);
            chips.setOrientation(LinearLayout.HORIZONTAL);
            chips.setPadding(0, 0, 0, dp(16));
            hScroll.addView(chips);
            root.addView(hScroll);

            historyManager.renderChips(context, chips, q -> {
                if (callback != null) callback.onSelectQuery(q);
                dialog.dismiss();
            });

            clearBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                historyManager.clear();
                hRow.setVisibility(View.GONE);
                hScroll.setVisibility(View.GONE);
                Toast.makeText(context, "تم مسح سجل البحث", Toast.LENGTH_SHORT).show();
            });
        }

        // Mood / Genre Grid (2 columns x 4 rows)
        TextView mTitle = new TextView(context);
        mTitle.setText("تصفح حسب المزاج والتصنيف");
        mTitle.setTextColor(Color.parseColor("#B0B0C4"));
        mTitle.setTextSize(13);
        mTitle.setTypeface(null, Typeface.BOLD);
        mTitle.setPadding(0, dp(2), 0, dp(10));
        root.addView(mTitle);

        String[][] moods = {
                {"شامي وشرقي", "أغاني شامية", "bg_mood_1", "query"},
                {"جديد 2026", "أغاني 2026", "bg_mood_2", "query"},
                {"طرب وكلاسيك", "طرب عربي", "bg_mood_3", "query"},
                {"قيادة ليلية", "موسيقى ليلية", "bg_mood_4", "query"},
                {"قرآن كريم", "قرآن كريم", "bg_mood_5", "query"},
                {"تركيز وهدوء", "موسيقى هادئة", "bg_mood_6", "query"},
                {"رياضة وحماس", "موسيقى حماسية", "bg_mood_7", "query"},
                {"راديو العالم", "RADIO", "bg_mood_8", "radio"},
        };

        for (int i = 0; i < moods.length; i += 2) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setWeightSum(2f);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(10);
            row.setLayoutParams(rlp);

            for (int c = 0; c < 2; c++) {
                String[] m = moods[i + c];
                LinearLayout card = new LinearLayout(context);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setGravity(Gravity.CENTER_VERTICAL);
                int bgId = context.getResources().getIdentifier(m[2], "drawable", context.getPackageName());
                card.setBackgroundResource(bgId != 0 ? bgId : R.drawable.bg_stat_card);
                card.setPadding(dp(16), dp(18), dp(16), dp(18));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        0, dp(76), 1f);
                if (c == 0) clp.setMarginEnd(dp(5));
                else clp.setMarginStart(dp(5));
                card.setLayoutParams(clp);
                card.setClickable(true);
                card.setFocusable(true);

                TextView label = new TextView(context);
                label.setText(m[0]);
                label.setTextColor(Color.WHITE);
                label.setTextSize(14);
                label.setTypeface(null, Typeface.BOLD);
                card.addView(label);

                card.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    if (callback != null) {
                        if ("radio".equals(m[3])) callback.onOpenRadio();
                        else callback.onSelectQuery(m[1]);
                    }
                    dialog.dismiss();
                });
                row.addView(card);
            }
            root.addView(row);
        }

        dialog.setContentView(outer);
        Window w = dialog.getWindow();
        if (w != null) {
            View sheet = w.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) sheet.setBackgroundColor(Color.TRANSPARENT);
        }
        dialog.show();
    }

    private int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }
}
