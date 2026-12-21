package com.abd.ytmusic;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.List;

/**
 * Bottom sheet displaying synced LRC lyrics with smooth centered highlight
 * AND automatic teleprompter / ticker ("تتر") scrolling even for plain lyrics.
 */
public class LyricsSheetDialog {

    public interface SeekCallback {
        void onSeekTo(long positionMs);
    }

    private final Context context;
    private final String title;
    private final String artist;
    private final SeekCallback seekCallback;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable syncRunnable;
    private Runnable tickerRunnable;
    private boolean tickerEnabled = true;
    private int activeIndex = -1;
    private boolean isSynced = false;
    private String rawLyricsText = "";
    private List<LyricsHelper.LyricLine> lines = new ArrayList<>();
    private LyricsAdapter adapter;
    private RecyclerView recyclerView;
    private LinearLayoutManager layoutManager;

    public LyricsSheetDialog(Context context, String title, String artist, SeekCallback seekCallback) {
        this.context = context;
        this.title = title;
        this.artist = artist;
        this.seekCallback = seekCallback;
    }

    public void show() {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_sheet_dark);
        root.setPadding(0, dp(10), 0, dp(16));

        View handle = new View(context);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(42), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(12);
        handle.setLayoutParams(hlp);
        handle.setBackgroundResource(R.drawable.bg_drag_handle);
        root.addView(handle);

        // Header
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(4), dp(20), dp(12));

        LinearLayout titleCol = new LinearLayout(context);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tcLp.setMarginEnd(dp(10));
        titleCol.setLayoutParams(tcLp);

        TextView tvTitle = new TextView(context);
        tvTitle.setText("كلمات الأغنية");
        tvTitle.setTextColor(Color.parseColor("#F5F5F7"));
        tvTitle.setTextSize(17);
        tvTitle.setTypeface(null, Typeface.BOLD);
        titleCol.addView(tvTitle);

        TextView tvSub = new TextView(context);
        tvSub.setText(title + (artist != null && !artist.isEmpty() ? " • " + artist : ""));
        tvSub.setTextColor(Color.parseColor("#8B8B9E"));
        tvSub.setTextSize(11.5f);
        tvSub.setMaxLines(1);
        titleCol.addView(tvSub);
        header.addView(titleCol);

        // Ticker toggle button ("تتر")
        TextView tickerBtn = new TextView(context);
        tickerBtn.setText("تتر ✓");
        tickerBtn.setTextColor(Color.parseColor("#00D9FF"));
        tickerBtn.setTextSize(12);
        tickerBtn.setTypeface(null, Typeface.BOLD);
        tickerBtn.setPadding(dp(12), dp(7), dp(12), dp(7));
        tickerBtn.setBackgroundResource(R.drawable.bg_bottom_nav_active);
        LinearLayout.LayoutParams tkLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tkLp.setMarginEnd(dp(6));
        tickerBtn.setLayoutParams(tkLp);
        tickerBtn.setOnClickListener(v -> {
            tickerEnabled = !tickerEnabled;
            tickerBtn.setText(tickerEnabled ? "تتر ✓" : "تتر");
            tickerBtn.setAlpha(tickerEnabled ? 1f : 0.6f);
            if (!isSynced) {
                if (tickerEnabled) startTicker();
                else stopTicker();
            }
        });
        header.addView(tickerBtn);

        TextView copyBtn = new TextView(context);
        copyBtn.setText("نسخ");
        copyBtn.setTextColor(Color.parseColor("#F5F5F7"));
        copyBtn.setTextSize(12);
        copyBtn.setTypeface(null, Typeface.BOLD);
        copyBtn.setPadding(dp(12), dp(7), dp(12), dp(7));
        copyBtn.setBackgroundResource(R.drawable.bg_tool_pill);
        copyBtn.setOnClickListener(v -> {
            if (!rawLyricsText.isEmpty()) {
                ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("lyrics", rawLyricsText));
                    Toast.makeText(context, "تم نسخ الكلمات", Toast.LENGTH_SHORT).show();
                }
            }
        });
        header.addView(copyBtn);
        root.addView(header);

        ProgressBar loader = new ProgressBar(context);
        LinearLayout.LayoutParams lpLoad = new LinearLayout.LayoutParams(dp(36), dp(36));
        lpLoad.gravity = Gravity.CENTER_HORIZONTAL;
        lpLoad.topMargin = dp(48);
        lpLoad.bottomMargin = dp(48);
        loader.setLayoutParams(lpLoad);
        root.addView(loader);

        TextView emptyText = new TextView(context);
        emptyText.setTextColor(Color.parseColor("#8B8B9E"));
        emptyText.setTextSize(14);
        emptyText.setGravity(Gravity.CENTER);
        emptyText.setPadding(dp(24), dp(48), dp(24), dp(48));
        emptyText.setVisibility(View.GONE);
        root.addView(emptyText);

        recyclerView = new RecyclerView(context);
        layoutManager = new LinearLayoutManager(context);
        recyclerView.setLayoutManager(layoutManager);
        recyclerView.setClipToPadding(false);
        recyclerView.setPadding(0, dp(90), 0, dp(140));
        int sheetHeight = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.65f);
        recyclerView.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, sheetHeight));
        recyclerView.setVisibility(View.GONE);
        adapter = new LyricsAdapter();
        recyclerView.setAdapter(adapter);
        root.addView(recyclerView);

        dialog.setContentView(root);
        dialog.setOnDismissListener(d -> {
            stopSync();
            stopTicker();
        });
        Window window = dialog.getWindow();
        if (window != null) {
            View sheet = window.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) sheet.setBackgroundColor(Color.TRANSPARENT);
        }
        dialog.show();

        LyricsHelper.fetchLyrics(title, artist, new LyricsHelper.Callback() {
            @Override
            public void onResult(LyricsHelper.LyricsResult result) {
                loader.setVisibility(View.GONE);
                lines = result.lines;
                isSynced = result.synced;
                rawLyricsText = result.rawText;
                recyclerView.setVisibility(View.VISIBLE);
                adapter.notifyDataSetChanged();
                if (isSynced) {
                    startSync();
                } else if (tickerEnabled) {
                    startTicker();
                }
            }

            @Override
            public void onError(String message) {
                loader.setVisibility(View.GONE);
                emptyText.setText(message);
                emptyText.setVisibility(View.VISIBLE);
            }
        });
    }

    /** Smooth karaoke/synced highlighting centered in viewport. */
    private void startSync() {
        stopSync();
        syncRunnable = new Runnable() {
            @Override
            public void run() {
                if (lines.isEmpty() || !isSynced) return;
                long pos = MusicService.getCurrentPositionStatic();
                int idx = -1;
                for (int i = 0; i < lines.size(); i++) {
                    if (pos >= lines.get(i).timeMs) idx = i;
                    else break;
                }
                if (idx != activeIndex && idx >= 0) {
                    int old = activeIndex;
                    activeIndex = idx;
                    if (old >= 0) adapter.notifyItemChanged(old);
                    adapter.notifyItemChanged(activeIndex);
                    if (tickerEnabled && layoutManager != null && recyclerView != null) {
                        int centerOffset = recyclerView.getHeight() / 3;
                        layoutManager.scrollToPositionWithOffset(activeIndex, centerOffset);
                    }
                }
                handler.postDelayed(this, 350);
            }
        };
        handler.post(syncRunnable);
    }

    /** Smooth continuous teleprompter / ticker ("تتر") for plain unsynced lyrics. */
    private void startTicker() {
        stopTicker();
        tickerRunnable = new Runnable() {
            @Override
            public void run() {
                if (!tickerEnabled || recyclerView == null || isSynced) return;
                if (MusicService.isPlayingStatic) {
                    recyclerView.smoothScrollBy(0, dp(1) + 1);
                }
                handler.postDelayed(this, 55);
            }
        };
        handler.postDelayed(tickerRunnable, 800);
    }

    private void stopSync() {
        if (syncRunnable != null) {
            handler.removeCallbacks(syncRunnable);
            syncRunnable = null;
        }
    }

    private void stopTicker() {
        if (tickerRunnable != null) {
            handler.removeCallbacks(tickerRunnable);
            tickerRunnable = null;
        }
    }

    private int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }

    private class LyricsAdapter extends RecyclerView.Adapter<LyricsAdapter.VH> {
        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_lyric_line, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            LyricsHelper.LyricLine line = lines.get(position);
            holder.tv.setText(line.text);
            boolean active = isSynced && position == activeIndex;
            holder.tv.setTextColor(active ? Color.WHITE : (isSynced ? Color.parseColor("#6EFFFFFF") : Color.parseColor("#E8E8F4")));
            holder.tv.setTextSize(active ? 22 : (isSynced ? 16.5f : 18));
            holder.tv.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
            holder.tv.animate()
                    .scaleX(active ? 1.05f : 1f)
                    .scaleY(active ? 1.05f : 1f)
                    .setDuration(220)
                    .start();
            holder.itemView.setOnClickListener(v -> {
                if (line.timeMs >= 0 && seekCallback != null) {
                    seekCallback.onSeekTo(line.timeMs);
                }
            });
        }

        @Override
        public int getItemCount() {
            return lines.size();
        }

        class VH extends RecyclerView.ViewHolder {
            final TextView tv;
            VH(@NonNull View itemView) {
                super(itemView);
                tv = itemView.findViewById(R.id.lyricLineText);
            }
        }
    }
}
