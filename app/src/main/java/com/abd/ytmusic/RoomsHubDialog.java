package com.abd.ytmusic;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.bottomsheet.BottomSheetDialog;

/**
 * Sleek dark glass Bottom Sheet for Listen Together Rooms with:
 * - Pro rounded gradient CTA buttons
 * - Display name saved locally
 * - Live connected members list + count
 * - Host Guest-Control toggle + explicit End & Delete Room
 */
public class RoomsHubDialog {

    private static final String PREFS = "yt_music_room_prefs";
    private static final String KEY_NAME = "user_display_name";
    private final Context context;

    public RoomsHubDialog(Context context) {
        this.context = context;
    }

    public void show() {
        RoomSyncManager mgr = RoomSyncManager.get();
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundResource(R.drawable.bg_sheet_dark);
        outer.setPadding(0, dp(10), 0, dp(20));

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
        root.setPadding(dp(20), dp(4), dp(20), dp(8));
        scroll.addView(root);
        outer.addView(scroll);

        TextView title = new TextView(context);
        title.setText("غرف الاستماع المشتركة");
        title.setTextColor(Color.parseColor("#F5F5F7"));
        title.setTextSize(19);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(0, 0, 0, dp(6));
        root.addView(title);

        if (mgr.isInRoom() && mgr.getCurrentState() != null) {
            buildActiveRoomUI(root, mgr, dialog);
        } else {
            buildLobbyUI(root, mgr, dialog);
        }

        dialog.setContentView(outer);
        Window w = dialog.getWindow();
        if (w != null) {
            View sheet = w.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) sheet.setBackgroundColor(Color.TRANSPARENT);
        }
        dialog.show();
    }

    private String getSavedName() {
        SharedPreferences p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return p.getString(KEY_NAME, "");
    }

    private void saveName(String name) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_NAME, name.trim()).apply();
    }

    private void buildLobbyUI(LinearLayout root, RoomSyncManager mgr, BottomSheetDialog dialog) {
        TextView desc = new TextView(context);
        desc.setText("استمع مع أصدقائك لنفس الأغنية متزامنة مع إشعار دخول وخروج المستمعين");
        desc.setTextColor(Color.parseColor("#8B8B9E"));
        desc.setTextSize(12);
        desc.setPadding(0, 0, 0, dp(14));
        root.addView(desc);

        EditText nameInput = makeInput("اسمك الذي يراه الآخرون (مثال: عبد)");
        nameInput.setText(getSavedName());
        LinearLayout.LayoutParams niLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        niLp.bottomMargin = dp(12);
        nameInput.setLayoutParams(niLp);
        root.addView(nameInput);

        // === Create Room Card ===
        LinearLayout createCard = makeCard();
        createCard.addView(label("إنشاء غرفة جديدة (مضيف)"));

        EditText roomNameInput = makeInput("اسم الغرفة (مثال: سهرة الأصدقاء)");
        createCard.addView(roomNameInput);

        EditText createPassInput = makeInput("كلمة سر الغرفة (يشاركها الضيوف)");
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cpLp.topMargin = dp(8);
        createPassInput.setLayoutParams(cpLp);
        createCard.addView(createPassInput);

        TextView createBtn = makePrimaryButton("إنشاء الغرفة");
        createBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            String myName = nameInput.getText().toString().trim();
            if (!myName.isEmpty()) saveName(myName);
            createBtn.setEnabled(false);
            createBtn.setText("جاري الإنشاء...");
            mgr.createRoom(roomNameInput.getText().toString(), createPassInput.getText().toString(),
                    myName, MusicService.currentSongStatic, MusicService.isPlayingStatic,
                    MusicService.getCurrentPositionStatic(), new RoomSyncManager.ActionCallback() {
                        @Override
                        public void onSuccess(RoomSyncManager.RoomState state) {
                            Toast.makeText(context, "تم إنشاء الغرفة: " + state.name, Toast.LENGTH_SHORT).show();
                            dialog.dismiss();
                        }

                        @Override
                        public void onError(String message) {
                            createBtn.setEnabled(true);
                            createBtn.setText("إنشاء الغرفة");
                            Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
                        }
                    });
        });
        createCard.addView(createBtn);
        root.addView(createCard);

        // === Join Room Card (Password only!) ===
        LinearLayout joinCard = makeCard();
        LinearLayout.LayoutParams jcLp = (LinearLayout.LayoutParams) joinCard.getLayoutParams();
        jcLp.topMargin = dp(12);
        joinCard.addView(label("انضمام إلى غرفة (ضيف)"));

        EditText joinNameInput = makeInput("اسمك في الغرفة (مثال: محمد)");
        joinNameInput.setText(getSavedName());
        LinearLayout.LayoutParams jnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        jnLp.bottomMargin = dp(8);
        joinNameInput.setLayoutParams(jnLp);
        joinCard.addView(joinNameInput);

        EditText joinPassInput = makeInput("كلمة سر الغرفة");
        joinCard.addView(joinPassInput);

        TextView joinBtn = makeSecondaryButton("انضمام الآن");
        joinBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            String myName = joinNameInput.getText().toString().trim();
            if (myName.isEmpty()) myName = nameInput.getText().toString().trim();
            if (!myName.isEmpty()) saveName(myName);
            joinBtn.setEnabled(false);
            joinBtn.setText("جاري الانضمام...");
            mgr.joinRoomByPassword(joinPassInput.getText().toString(), myName, new RoomSyncManager.ActionCallback() {
                @Override
                public void onSuccess(RoomSyncManager.RoomState state) {
                    Toast.makeText(context, "انضممت إلى غرفة: " + state.name, Toast.LENGTH_SHORT).show();
                    dialog.dismiss();
                }

                @Override
                public void onError(String message) {
                    joinBtn.setEnabled(true);
                    joinBtn.setText("انضمام الآن");
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
                }
            });
        });
        joinCard.addView(joinBtn);
        root.addView(joinCard);
    }

    private void buildActiveRoomUI(LinearLayout root, RoomSyncManager mgr, BottomSheetDialog dialog) {
        RoomSyncManager.RoomState st = mgr.getCurrentState();
        boolean isHost = mgr.isHost();

        LinearLayout info = makeCard();
        TextView rName = new TextView(context);
        rName.setText(st.name);
        rName.setTextColor(Color.WHITE);
        rName.setTextSize(17);
        rName.setTypeface(null, Typeface.BOLD);
        info.addView(rName);

        TextView role = new TextView(context);
        role.setText(isHost ? "أنت مضيف الغرفة • متزامنة الآن"
                : ("ضيف في الغرفة • " + (st.allowGuestControl ? "معك صلاحية التحكم" : "استماع فقط")));
        role.setTextColor(Color.parseColor("#00D9FF"));
        role.setTextSize(12);
        role.setPadding(0, dp(4), 0, dp(8));
        info.addView(role);

        if (st.title != null && !st.title.isEmpty()) {
            TextView playingNow = new TextView(context);
            playingNow.setText("يعمل الآن: " + st.title);
            playingNow.setTextColor(Color.parseColor("#D0D0E0"));
            playingNow.setTextSize(12);
            info.addView(playingNow);
        }
        root.addView(info);

        // Connected Members Card
        LinearLayout membersCard = makeCard();
        LinearLayout.LayoutParams mcLp = (LinearLayout.LayoutParams) membersCard.getLayoutParams();
        mcLp.topMargin = dp(12);
        membersCard.addView(label("المتواجدون الآن (" + st.members.size() + ")"));
        if (st.members.isEmpty()) {
            TextView none = new TextView(context);
            none.setText("لا يوجد مستمعون آخرون حالياً");
            none.setTextColor(Color.parseColor("#8B8B9E"));
            none.setTextSize(12);
            membersCard.addView(none);
        } else {
            for (RoomSyncManager.RoomMember m : st.members) {
                TextView row = new TextView(context);
                row.setText((m.isHost ? "★ " : "• ") + m.name + (m.isHost ? " (المضيف)" : ""));
                row.setTextColor(m.isHost ? Color.parseColor("#00D9FF") : Color.parseColor("#E5E5EF"));
                row.setTextSize(13);
                row.setPadding(0, dp(3), 0, dp(3));
                membersCard.addView(row);
            }
        }
        root.addView(membersCard);

        if (isHost) {
            LinearLayout permCard = makeCard();
            LinearLayout.LayoutParams pcLp = (LinearLayout.LayoutParams) permCard.getLayoutParams();
            pcLp.topMargin = dp(12);
            permCard.setOrientation(LinearLayout.HORIZONTAL);
            permCard.setGravity(Gravity.CENTER_VERTICAL);

            TextView pLabel = new TextView(context);
            pLabel.setText("السماح للضيوف بالتحكم بالتشغيل");
            pLabel.setTextColor(Color.parseColor("#F5F5F7"));
            pLabel.setTextSize(13);
            pLabel.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            permCard.addView(pLabel);

            Switch sw = new Switch(context);
            sw.setChecked(st.allowGuestControl);
            sw.setOnCheckedChangeListener((buttonView, checked) -> {
                buttonView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                mgr.setGuestControlAllowed(checked, new RoomSyncManager.ActionCallback() {
                    @Override public void onSuccess(RoomSyncManager.RoomState state) {
                        Toast.makeText(context, checked ? "تم منح صلاحية التحكم للضيوف" : "تم سحب صلاحية التحكم", Toast.LENGTH_SHORT).show();
                    }
                    @Override public void onError(String message) {
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
                    }
                });
            });
            permCard.addView(sw);
            root.addView(permCard);

            TextView endBtn = makeDangerButton("إنهاء الغرفة وحذفها من الخادم");
            endBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                mgr.endAndDeleteRoom(new RoomSyncManager.ActionCallback() {
                    @Override public void onSuccess(RoomSyncManager.RoomState state) {
                        Toast.makeText(context, "تم إنهاء الغرفة وحذفها نهائياً", Toast.LENGTH_SHORT).show();
                        dialog.dismiss();
                    }
                    @Override public void onError(String message) {
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
                    }
                });
            });
            root.addView(endBtn);
        } else {
            TextView leaveBtn = makeDangerButton("مغادرة الغرفة");
            leaveBtn.setOnClickListener(v -> {
                mgr.leaveRoomLocal();
                Toast.makeText(context, "تمت مغادرة الغرفة", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            });
            root.addView(leaveBtn);
        }
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_stat_card);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private TextView label(String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#F5F5F7"));
        tv.setTextSize(14);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(0, 0, 0, dp(10));
        return tv;
    }

    private EditText makeInput(String hint) {
        EditText et = new EditText(context);
        et.setHint(hint);
        et.setTextColor(Color.parseColor("#F5F5F7"));
        et.setHintTextColor(Color.parseColor("#8B8B9E"));
        et.setBackgroundResource(R.drawable.bg_search);
        et.setPadding(dp(14), dp(11), dp(14), dp(11));
        et.setTextSize(13);
        et.setSingleLine(true);
        return et;
    }

    private TextView makePrimaryButton(String text) {
        TextView btn = new TextView(context);
        btn.setText(text);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(14);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setBackgroundResource(R.drawable.bg_room_btn_primary);
        btn.setElevation(dp(4));
        btn.setPadding(dp(14), dp(13), dp(14), dp(13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        btn.setLayoutParams(lp);
        return btn;
    }

    private TextView makeSecondaryButton(String text) {
        TextView btn = new TextView(context);
        btn.setText(text);
        btn.setTextColor(Color.parseColor("#00D9FF"));
        btn.setTextSize(14);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setBackgroundResource(R.drawable.bg_room_btn_secondary);
        btn.setPadding(dp(14), dp(13), dp(14), dp(13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        btn.setLayoutParams(lp);
        return btn;
    }

    private TextView makeDangerButton(String text) {
        TextView btn = new TextView(context);
        btn.setText(text);
        btn.setTextColor(Color.parseColor("#FF4D6D"));
        btn.setTextSize(13);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setBackgroundResource(R.drawable.bg_tool_pill);
        btn.setPadding(dp(14), dp(13), dp(14), dp(13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        btn.setLayoutParams(lp);
        return btn;
    }

    private int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }
}
