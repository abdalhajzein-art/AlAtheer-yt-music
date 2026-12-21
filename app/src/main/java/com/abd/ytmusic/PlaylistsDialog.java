package com.abd.ytmusic;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.List;

/**
 * Modern glass bottom sheet for managing custom playlists,
 * creating new playlists (no AlertDialog), and removing individual songs.
 */
public class PlaylistsDialog {

    public interface Callback {
        void onPlaySongFromPlaylist(SongItem song, List<SongItem> allSongs);
    }

    private final Context context;
    private final SongItem songToAdd; // nullable
    private final Callback callback;

    public PlaylistsDialog(Context context, SongItem songToAdd, Callback callback) {
        this.context = context;
        this.songToAdd = songToAdd;
        this.callback = callback;
    }

    public void show() {
        PlaylistsManager mgr = PlaylistsManager.get(context);
        BottomSheetDialog dialog = new BottomSheetDialog(context);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_sheet_dark);
        root.setPadding(0, dp(10), 0, dp(16));

        addHandle(root);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(2), dp(20), dp(12));

        TextView title = new TextView(context);
        title.setText(songToAdd != null ? "إضافة إلى قائمة تشغيل" : "قوائم التشغيل الخاصة بك");
        title.setTextColor(Color.parseColor("#F5F5F7"));
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(title);

        List<PlaylistsManager.UserPlaylist> items = new ArrayList<>(mgr.getAll());
        RecyclerView rv = new RecyclerView(context);
        rv.setLayoutManager(new LinearLayoutManager(context));
        int maxH = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.50f);
        rv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));
        PlaylistAdapter adapter = new PlaylistAdapter(items, mgr, dialog);
        rv.setAdapter(adapter);

        TextView newBtn = new TextView(context);
        newBtn.setText("+ جديدة");
        newBtn.setTextColor(Color.parseColor("#00D9FF"));
        newBtn.setTextSize(13);
        newBtn.setTypeface(null, Typeface.BOLD);
        newBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        newBtn.setBackgroundResource(R.drawable.bg_tool_pill);
        newBtn.setOnClickListener(v -> showCreateBottomSheet(mgr, created -> {
            if (songToAdd != null) {
                mgr.addSong(created.id, songToAdd);
                Toast.makeText(context, "تمت الإضافة إلى «" + created.name + "»", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            } else {
                items.add(0, created);
                adapter.notifyItemInserted(0);
            }
        }));
        header.addView(newBtn);
        root.addView(header);
        root.addView(rv);

        showSheet(dialog, root);
    }

    private void showPlaylistSongsSheet(PlaylistsManager mgr, PlaylistsManager.UserPlaylist pl, Runnable onChanged) {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_sheet_dark);
        root.setPadding(0, dp(10), 0, dp(16));

        addHandle(root);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(2), dp(20), dp(12));

        TextView title = new TextView(context);
        title.setText(pl.name);
        title.setTextColor(Color.parseColor("#F5F5F7"));
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(title);

        TextView countBadge = new TextView(context);
        countBadge.setText(pl.songs.size() + " أغنية");
        countBadge.setTextColor(Color.parseColor("#00D9FF"));
        countBadge.setTextSize(12);
        header.addView(countBadge);
        root.addView(header);

        if (pl.songs.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText("القائمة فارغة\nأضف أغاني من المشغل الموسع بزر «قائمة»");
            empty.setTextColor(Color.parseColor("#8B8B9E"));
            empty.setTextSize(14);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(24), dp(42), dp(24), dp(42));
            root.addView(empty);
        } else {
            RecyclerView rv = new RecyclerView(context);
            rv.setLayoutManager(new LinearLayoutManager(context));
            int maxH = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.54f);
            rv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxH));
            List<SongItem> songsCopy = new ArrayList<>(pl.songs);
            PlaylistSongsAdapter sAdapter = new PlaylistSongsAdapter(songsCopy, pl.id, mgr, countBadge, dialog, onChanged);
            rv.setAdapter(sAdapter);
            root.addView(rv);
        }

        showSheet(dialog, root);
    }

    private interface OnCreated { void created(PlaylistsManager.UserPlaylist pl); }

    private void showCreateBottomSheet(PlaylistsManager mgr, OnCreated cb) {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_sheet_dark);
        root.setPadding(dp(20), dp(12), dp(20), dp(22));

        addHandle(root);

        TextView title = new TextView(context);
        title.setText("إنشاء قائمة تشغيل جديدة");
        title.setTextColor(Color.parseColor("#F5F5F7"));
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(0, dp(4), 0, dp(14));
        root.addView(title);

        EditText input = new EditText(context);
        input.setHint("مثال: تمرين، قيادة ليلية، طرب...");
        input.setTextColor(Color.parseColor("#F5F5F7"));
        input.setHintTextColor(Color.parseColor("#8B8B9E"));
        input.setBackgroundResource(R.drawable.bg_search);
        input.setPadding(dp(16), dp(12), dp(16), dp(12));
        root.addView(input);

        TextView saveBtn = new TextView(context);
        saveBtn.setText("إنشاء القائمة");
        saveBtn.setTextColor(Color.WHITE);
        saveBtn.setTextSize(14);
        saveBtn.setTypeface(null, Typeface.BOLD);
        saveBtn.setGravity(Gravity.CENTER);
        saveBtn.setBackgroundResource(R.drawable.bg_room_btn_primary);
        saveBtn.setPadding(dp(16), dp(13), dp(16), dp(13));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(14);
        saveBtn.setLayoutParams(slp);
        saveBtn.setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty()) {
                Toast.makeText(context, "اكتب اسماً للقائمة", Toast.LENGTH_SHORT).show();
                return;
            }
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            cb.created(mgr.createPlaylist(name));
            dialog.dismiss();
        });
        root.addView(saveBtn);

        showSheet(dialog, root);
    }

    private void addHandle(LinearLayout root) {
        View handle = new View(context);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(42), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(12);
        handle.setLayoutParams(hlp);
        handle.setBackgroundResource(R.drawable.bg_drag_handle);
        root.addView(handle);
    }

    private void showSheet(BottomSheetDialog dialog, View root) {
        dialog.setContentView(root);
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

    private class PlaylistAdapter extends RecyclerView.Adapter<PlaylistAdapter.VH> {
        private final List<PlaylistsManager.UserPlaylist> items;
        private final PlaylistsManager mgr;
        private final BottomSheetDialog dialog;

        PlaylistAdapter(List<PlaylistsManager.UserPlaylist> items, PlaylistsManager mgr, BottomSheetDialog dialog) {
            this.items = items;
            this.mgr = mgr;
            this.dialog = dialog;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_playlist_row, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            PlaylistsManager.UserPlaylist pl = items.get(position);
            holder.name.setText(pl.name);
            holder.count.setText(pl.songs.size() + " أغنية");

            holder.deleteBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                int idx = holder.getAdapterPosition();
                if (idx >= 0 && idx < items.size()) {
                    mgr.deletePlaylist(pl.id);
                    items.remove(idx);
                    notifyItemRemoved(idx);
                    Toast.makeText(context, "تم حذف القائمة", Toast.LENGTH_SHORT).show();
                }
            });

            holder.itemView.setOnClickListener(v -> {
                if (songToAdd != null) {
                    boolean added = mgr.addSong(pl.id, songToAdd);
                    Toast.makeText(context,
                            added ? "تمت الإضافة إلى «" + pl.name + "»" : "الأغنية موجودة بالفعل في القائمة",
                            Toast.LENGTH_SHORT).show();
                    dialog.dismiss();
                } else {
                    showPlaylistSongsSheet(mgr, pl, () -> {
                        int idx = holder.getAdapterPosition();
                        if (idx >= 0 && idx < items.size()) notifyItemChanged(idx);
                    });
                }
            });
        }

        @Override
        public int getItemCount() { return items.size(); }

        class VH extends RecyclerView.ViewHolder {
            final TextView name, count;
            final ImageButton deleteBtn;
            VH(@NonNull View itemView) {
                super(itemView);
                name = itemView.findViewById(R.id.playlistName);
                count = itemView.findViewById(R.id.playlistCount);
                deleteBtn = itemView.findViewById(R.id.playlistDeleteBtn);
            }
        }
    }

    private class PlaylistSongsAdapter extends RecyclerView.Adapter<PlaylistSongsAdapter.VH> {
        private final List<SongItem> songs;
        private final String playlistId;
        private final PlaylistsManager mgr;
        private final TextView countBadge;
        private final BottomSheetDialog dialog;
        private final Runnable onChanged;

        PlaylistSongsAdapter(List<SongItem> songs, String playlistId, PlaylistsManager mgr,
                             TextView countBadge, BottomSheetDialog dialog, Runnable onChanged) {
            this.songs = songs;
            this.playlistId = playlistId;
            this.mgr = mgr;
            this.countBadge = countBadge;
            this.dialog = dialog;
            this.onChanged = onChanged;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_queue_row, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            SongItem s = songs.get(position);
            holder.dragHandle.setVisibility(View.GONE);
            holder.title.setText(s.getTitle());
            holder.artist.setText(s.getChannel());
            String thumb = s.getThumbnailUrl();
            if (thumb != null && !thumb.isEmpty()) {
                Glide.with(holder.thumb.getContext())
                        .load(thumb)
                        .placeholder(R.drawable.radio_placeholder)
                        .error(R.drawable.radio_placeholder)
                        .centerCrop()
                        .into(holder.thumb);
            } else {
                holder.thumb.setImageResource(R.drawable.radio_placeholder);
            }

            holder.removeBtn.setImageResource(R.drawable.ic_delete);
            holder.removeBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                int idx = holder.getAdapterPosition();
                if (idx >= 0 && idx < songs.size()) {
                    SongItem target = songs.get(idx);
                    if (mgr.removeSong(playlistId, target.getVideoId())) {
                        songs.remove(idx);
                        notifyItemRemoved(idx);
                        countBadge.setText(songs.size() + " أغنية");
                        if (onChanged != null) onChanged.run();
                        Toast.makeText(context, "تمت إزالة الأغنية من القائمة", Toast.LENGTH_SHORT).show();
                    }
                }
            });

            holder.itemView.setOnClickListener(v -> {
                if (callback != null) callback.onPlaySongFromPlaylist(s, new ArrayList<>(songs));
                dialog.dismiss();
            });
        }

        @Override
        public int getItemCount() { return songs.size(); }

        class VH extends RecyclerView.ViewHolder {
            final ImageView dragHandle, thumb;
            final TextView title, artist;
            final ImageButton removeBtn;
            VH(@NonNull View itemView) {
                super(itemView);
                dragHandle = itemView.findViewById(R.id.queueDragHandle);
                thumb = itemView.findViewById(R.id.queueThumb);
                title = itemView.findViewById(R.id.queueTitle);
                artist = itemView.findViewById(R.id.queueArtist);
                removeBtn = itemView.findViewById(R.id.queueRemoveBtn);
            }
        }
    }
}
