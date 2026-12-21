package com.abd.ytmusic;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.List;

/**
 * Sleek bottom sheet providing 5-band Equalizer, Bass Boost,
 * Playback Speed controls, and Sleep Timer.
 */
public class AudioToolsDialog {

    public interface Callback {
        void onSpeedSelected(float speed);
        void onSleepTimerChanged(int minutes);
    }

    private final Context context;
    private final Callback callback;

    public AudioToolsDialog(Context context, Callback callback) {
        this.context = context;
        this.callback = callback;
    }

    public void show() {
        AudioEffectsManager fx = AudioEffectsManager.get(context);
        int sessionId = MusicService.getAudioSessionIdStatic();
        if (sessionId > 0) fx.attachToSession(sessionId);

        BottomSheetDialog dialog = new BottomSheetDialog(context);
        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundResource(R.drawable.bg_sheet_dark);
        outer.setPadding(0, dp(10), 0, dp(18));

        // Handle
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
        root.setPadding(dp(20), dp(4), dp(20), dp(12));
        scroll.addView(root);
        outer.addView(scroll);

        // Title
        TextView title = new TextView(context);
        title.setText("الصوت والمعادل والمؤقت");
        title.setTextColor(Color.parseColor("#F5F5F7"));
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(0, 0, 0, dp(14));
        root.addView(title);

        // === Playback Speed ===
        root.addView(sectionLabel("سرعة التشغيل"));
        HorizontalScrollView speedScroll = new HorizontalScrollView(context);
        speedScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout speedRow = new LinearLayout(context);
        speedRow.setOrientation(LinearLayout.HORIZONTAL);
        speedRow.setPadding(0, dp(6), 0, dp(14));
        float[] speeds = {0.75f, 1.0f, 1.25f, 1.5f, 2.0f};
        List<TextView> speedChips = new ArrayList<>();
        for (float sp : speeds) {
            TextView chip = makeChip(sp + "x", Math.abs(MusicService.currentPlaybackSpeed - sp) < 0.01f);
            speedChips.add(chip);
            chip.setOnClickListener(v -> {
                for (TextView c : speedChips) c.setBackgroundResource(R.drawable.bg_chip_modern);
                chip.setBackgroundResource(R.drawable.bg_chip_active);
                if (callback != null) callback.onSpeedSelected(sp);
            });
            speedRow.addView(chip);
        }
        speedScroll.addView(speedRow);
        root.addView(speedScroll);

        // === Sleep Timer ===
        root.addView(sectionLabel("مؤقت النوم"));
        HorizontalScrollView timerScroll = new HorizontalScrollView(context);
        timerScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout timerRow = new LinearLayout(context);
        timerRow.setOrientation(LinearLayout.HORIZONTAL);
        timerRow.setPadding(0, dp(6), 0, dp(16));
        int[] mins = {0, -1, 15, 30, 45, 60};
        String[] labels = {"إيقاف", "نهاية الأغنية", "15د", "30د", "45د", "60د"};
        long rem = fx.getRemainingSleepMs();
        boolean endTrack = fx.isStopAfterCurrentTrack();
        List<TextView> timerChips = new ArrayList<>();
        for (int i = 0; i < mins.length; i++) {
            int m = mins[i];
            boolean active = (m == -1 && endTrack) || (m == 0 && rem <= 0 && !endTrack);
            TextView chip = makeChip(labels[i], active);
            timerChips.add(chip);
            chip.setOnClickListener(v -> {
                for (TextView c : timerChips) c.setBackgroundResource(R.drawable.bg_chip_modern);
                chip.setBackgroundResource(R.drawable.bg_chip_active);
                if (callback != null) callback.onSleepTimerChanged(m);
                String msg = m == 0 ? "تم إلغاء مؤقت النوم"
                        : (m == -1 ? "سيتوقف التشغيل عند انتهاء الأغنية الحالية"
                        : "سيتوقف التشغيل بعد " + m + " دقيقة");
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show();
            });
            timerRow.addView(chip);
        }
        timerScroll.addView(timerRow);
        root.addView(timerScroll);

        // === Equalizer Presets ===
        root.addView(sectionLabel("أوضاع المعادل (Equalizer)"));
        HorizontalScrollView eqScroll = new HorizontalScrollView(context);
        eqScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout eqPresetRow = new LinearLayout(context);
        eqPresetRow.setOrientation(LinearLayout.HORIZONTAL);
        eqPresetRow.setPadding(0, dp(6), 0, dp(12));
        String[] presetNames = {"عادي", "باص قوي", "غناء", "بوب", "روك", "كلاسيك", "جاز"};
        List<SeekBar> bandBars = new ArrayList<>();
        int minL = fx.getMinLevel();
        int maxL = fx.getMaxLevel();
        int span = Math.max(1, maxL - minL);

        List<TextView> presetChips = new ArrayList<>();
        int savedPreset = fx.getSavedPreset();
        for (int i = 0; i < presetNames.length; i++) {
            final int pi = i;
            TextView chip = makeChip(presetNames[i], i == savedPreset);
            presetChips.add(chip);
            chip.setOnClickListener(v -> {
                for (TextView c : presetChips) c.setBackgroundResource(R.drawable.bg_chip_modern);
                chip.setBackgroundResource(R.drawable.bg_chip_active);
                fx.applyPreset(pi);
                for (int b = 0; b < bandBars.size(); b++) {
                    bandBars.get(b).setProgress(fx.getBandLevel(b) - minL);
                }
            });
            eqPresetRow.addView(chip);
        }
        eqScroll.addView(eqPresetRow);
        root.addView(eqScroll);

        // === 5-Band Sliders ===
        int bands = fx.getBandCount();
        for (int b = 0; b < bands; b++) {
            final int band = b;
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(4), 0, dp(4));

            TextView lbl = new TextView(context);
            lbl.setText(fx.getBandLabel(b));
            lbl.setTextColor(Color.parseColor("#B0B0C4"));
            lbl.setTextSize(12);
            lbl.setLayoutParams(new LinearLayout.LayoutParams(dp(56), ViewGroup.LayoutParams.WRAP_CONTENT));
            row.addView(lbl);

            SeekBar sb = new SeekBar(context);
            sb.setMax(span);
            sb.setProgress(Math.max(0, Math.min(span, fx.getBandLevel(b) - minL)));
            sb.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser) fx.setBandLevel(band, progress + minL);
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) {}
            });
            bandBars.add(sb);
            row.addView(sb);
            root.addView(row);
        }

        // === Bass Boost ===
        root.addView(sectionLabel("تعزيز الجهير (Bass Boost)"));
        SeekBar bassBar = new SeekBar(context);
        bassBar.setMax(1000);
        bassBar.setProgress(fx.getBassStrength());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(6);
        bassBar.setLayoutParams(blp);
        bassBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) fx.setBassStrength(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        root.addView(bassBar);

        dialog.setContentView(outer);
        Window window = dialog.getWindow();
        if (window != null) {
            View sheet = window.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) sheet.setBackgroundColor(Color.TRANSPARENT);
        }
        dialog.show();
    }

    private TextView sectionLabel(String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#8B8B9E"));
        tv.setTextSize(12);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(0, dp(8), 0, dp(2));
        return tv;
    }

    private TextView makeChip(String text, boolean active) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#F5F5F7"));
        tv.setTextSize(12);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(16), dp(8), dp(16), dp(8));
        tv.setBackgroundResource(active ? R.drawable.bg_chip_active : R.drawable.bg_chip_modern);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(dp(8));
        tv.setLayoutParams(lp);
        return tv;
    }

    private int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }
}
