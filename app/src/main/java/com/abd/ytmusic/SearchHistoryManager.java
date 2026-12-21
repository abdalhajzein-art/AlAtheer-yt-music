package com.abd.ytmusic;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/**
 * Persists recent search queries and renders tappable history chips.
 */
public class SearchHistoryManager {

    private static final String PREFS = "yt_music_search_history";
    private static final String KEY_LIST = "history_list";
    private static final int MAX_ITEMS = 12;

    public interface OnQueryClick {
        void onSelect(String query);
    }

    private final SharedPreferences prefs;
    private final List<String> history = new ArrayList<>();

    public SearchHistoryManager(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        load();
    }

    private void load() {
        history.clear();
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_LIST, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String q = arr.optString(i, "").trim();
                if (!q.isEmpty()) history.add(q);
            }
        } catch (Exception ignored) {
        }
    }

    private void save() {
        JSONArray arr = new JSONArray();
        for (String q : history) arr.put(q);
        prefs.edit().putString(KEY_LIST, arr.toString()).apply();
    }

    public synchronized void addQuery(String query) {
        if (query == null) return;
        String q = query.trim();
        if (q.length() < 2) return;
        history.remove(q);
        history.add(0, q);
        while (history.size() > MAX_ITEMS) {
            history.remove(history.size() - 1);
        }
        save();
    }

    public synchronized void clear() {
        history.clear();
        save();
    }

    public synchronized List<String> getAll() {
        return new ArrayList<>(history);
    }

    public void renderChips(Context context, LinearLayout container, OnQueryClick listener) {
        if (container == null) return;
        container.removeAllViews();
        float d = context.getResources().getDisplayMetrics().density;
        int padH = Math.round(14 * d);
        int padV = Math.round(7 * d);
        int marginEnd = Math.round(8 * d);

        for (String q : getAll()) {
            TextView chip = new TextView(context);
            chip.setText(q);
            chip.setTextColor(Color.parseColor("#E5E5EF"));
            chip.setTextSize(12);
            chip.setSingleLine(true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(padH, padV, padH, padV);
            chip.setBackgroundResource(R.drawable.bg_chip_modern);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.setMarginEnd(marginEnd);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> {
                if (listener != null) listener.onSelect(q);
            });
            container.addView(chip);
        }
    }
}
