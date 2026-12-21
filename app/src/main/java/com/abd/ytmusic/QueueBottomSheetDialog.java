package com.abd.ytmusic;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Modern Up Next Queue bottom sheet with drag-and-drop reorder,
 * swipe-to-remove, and tap-to-play.
 */
public class QueueBottomSheetDialog {

    public interface PlayQueueCallback {
        void onPlaySong(SongItem song, List<SongItem> list, int index);
    }

    private final Context context;
    private final PlayQueueCallback playCallback;
    private ItemTouchHelper touchHelper;

    public QueueBottomSheetDialog(Context context, PlayQueueCallback playCallback) {
        this.context = context;
        this.playCallback = playCallback;
    }

    public void show() {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_sheet_dark);
        root.setPadding(0, dp(10), 0, dp(14));

        // Drag handle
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
        header.setPadding(dp(20), dp(2), dp(20), dp(12));

        TextView titleTv = new TextView(context);
        titleTv.setText("طابور التشغيل التالي");
        titleTv.setTextColor(Color.parseColor("#F5F5F7"));
        titleTv.setTextSize(17);
        titleTv.setTypeface(null, Typeface.BOLD);
        titleTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(titleTv);

        boolean usingUserQueue = !MusicService.userQueue.isEmpty();
        List<SongItem> sourceList = usingUserQueue ? MusicService.userQueue : MusicService.playlist;

        TextView clearBtn = new TextView(context);
        clearBtn.setText("مسح");
        clearBtn.setTextColor(Color.parseColor("#FF4D6D"));
        clearBtn.setTextSize(13);
        clearBtn.setTypeface(null, Typeface.BOLD);
        clearBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        clearBtn.setBackgroundResource(R.drawable.bg_tool_pill);
        clearBtn.setOnClickListener(v -> {
            if (usingUserQueue) {
                MusicService.userQueue.clear();
            } else {
                MusicService.playlist.clear();
            }
            Toast.makeText(context, "تم مسح الطابور", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        });
        header.addView(clearBtn);
        root.addView(header);

        if (sourceList.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText("الطابور فارغ حالياً\nأضف أغاني من زر الخيارات لتظهر هنا");
            empty.setTextColor(Color.parseColor("#8B8B9E"));
            empty.setTextSize(14);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(24), dp(48), dp(24), dp(48));
            root.addView(empty);
        } else {
            RecyclerView rv = new RecyclerView(context);
            rv.setLayoutManager(new LinearLayoutManager(context));
            int h = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.56f);
            rv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h));
            QueueAdapter adapter = new QueueAdapter(sourceList, dialog);
            rv.setAdapter(adapter);

            ItemTouchHelper.SimpleCallback cb = new ItemTouchHelper.SimpleCallback(
                    ItemTouchHelper.UP | ItemTouchHelper.DOWN,
                    ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT
            ) {
                @Override
                public boolean onMove(@NonNull RecyclerView recyclerView,
                                      @NonNull RecyclerView.ViewHolder viewHolder,
                                      @NonNull RecyclerView.ViewHolder target) {
                    int from = viewHolder.getAdapterPosition();
                    int to = target.getAdapterPosition();
                    if (from < 0 || to < 0 || from >= sourceList.size() || to >= sourceList.size()) {
                        return false;
                    }
                    Collections.swap(sourceList, from, to);
                    adapter.notifyItemMoved(from, to);
                    return true;
                }

                @Override
                public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                    int pos = viewHolder.getAdapterPosition();
                    if (pos >= 0 && pos < sourceList.size()) {
                        sourceList.remove(pos);
                        adapter.notifyItemRemoved(pos);
                    }
                }
            };
            touchHelper = new ItemTouchHelper(cb);
            touchHelper.attachToRecyclerView(rv);
            root.addView(rv);
        }

        dialog.setContentView(root);
        Window window = dialog.getWindow();
        if (window != null) {
            View sheet = window.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) sheet.setBackgroundColor(Color.TRANSPARENT);
        }
        dialog.show();
    }

    private int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }

    private class QueueAdapter extends RecyclerView.Adapter<QueueAdapter.VH> {
        private final List<SongItem> items;
        private final BottomSheetDialog dialog;

        QueueAdapter(List<SongItem> items, BottomSheetDialog dialog) {
            this.items = items;
            this.dialog = dialog;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_queue_row, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            SongItem song = items.get(position);
            holder.title.setText(song.getTitle());
            holder.artist.setText(song.getChannel());

            boolean isCurrent = MusicService.currentSongStatic != null
                    && song.getVideoId().equals(MusicService.currentSongStatic.getVideoId());
            holder.title.setTextColor(isCurrent ? Color.parseColor("#00D9FF") : Color.parseColor("#F5F5F7"));

            String thumb = song.getThumbnailUrl();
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

            holder.dragHandle.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN && touchHelper != null) {
                    touchHelper.startDrag(holder);
                }
                return false;
            });

            holder.removeBtn.setOnClickListener(v -> {
                int idx = holder.getAdapterPosition();
                if (idx >= 0 && idx < items.size()) {
                    items.remove(idx);
                    notifyItemRemoved(idx);
                }
            });

            holder.itemView.setOnClickListener(v -> {
                int idx = holder.getAdapterPosition();
                if (idx >= 0 && idx < items.size() && playCallback != null) {
                    playCallback.onPlaySong(items.get(idx), new ArrayList<>(items), idx);
                    dialog.dismiss();
                }
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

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
