package com.abd.ytmusic;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

public class PlaybackReceiverManager {

    private static final String TAG = "PlaybackReceiverMgr";

    public interface Callback {
        void onTimeUpdate(int current, int total, boolean isLive);
        void onStopped();
        void onSongChanged(String title, String thumb);
        void onPlaybackStateChanged(boolean isPlaying);
        void onRequestMix(String seedTitle);
    }

    private final Context context;
    private final Callback callback;

    private BroadcastReceiver timeReceiver, stopReceiver, songChangedReceiver,
            stateReceiver, mixReceiver;
    private boolean isRegistered = false;

    public PlaybackReceiverManager(Context context, Callback callback) {
        this.context = context;
        this.callback = callback;
    }

    public void register() {
        if (isRegistered) return;

        timeReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                int current = intent.getIntExtra("current", 0);
                int total = intent.getIntExtra("total", 0);
                boolean isLive = intent.getBooleanExtra("is_live", false);
                callback.onTimeUpdate(current, total, isLive);
            }
        };

        stopReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                callback.onStopped();
            }
        };

        songChangedReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                String title = intent.getStringExtra("title");
                String thumb = intent.getStringExtra("thumb");
                callback.onSongChanged(title, thumb);
            }
        };

        stateReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                boolean isPlaying = intent.getBooleanExtra("playing", false);
                callback.onPlaybackStateChanged(isPlaying);
            }
        };

        mixReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                String seedTitle = intent.getStringExtra("seed_title");
                callback.onRequestMix(seedTitle);
            }
        };

        IntentFilter timeFilter = new IntentFilter(MusicService.BROADCAST_UPDATE);
        IntentFilter stopFilter = new IntentFilter(MusicService.BROADCAST_STOPPED);
        IntentFilter songFilter = new IntentFilter(MusicService.BROADCAST_SONG_CHANGED);
        IntentFilter stateFilter = new IntentFilter(MusicService.BROADCAST_STATE_CHANGED);
        IntentFilter mixFilter = new IntentFilter(MusicService.BROADCAST_REQUEST_MIX);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(timeReceiver, timeFilter, Context.RECEIVER_NOT_EXPORTED);
            context.registerReceiver(stopReceiver, stopFilter, Context.RECEIVER_NOT_EXPORTED);
            context.registerReceiver(songChangedReceiver, songFilter, Context.RECEIVER_NOT_EXPORTED);
            context.registerReceiver(stateReceiver, stateFilter, Context.RECEIVER_NOT_EXPORTED);
            context.registerReceiver(mixReceiver, mixFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.registerReceiver(timeReceiver, timeFilter);
            context.registerReceiver(stopReceiver, stopFilter);
            context.registerReceiver(songChangedReceiver, songFilter);
            context.registerReceiver(stateReceiver, stateFilter);
            context.registerReceiver(mixReceiver, mixFilter);
        }

        isRegistered = true;
    }

    public void unregister() {
        if (!isRegistered) return;
        unregisterSafe(timeReceiver);
        unregisterSafe(stopReceiver);
        unregisterSafe(songChangedReceiver);
        unregisterSafe(stateReceiver);
        unregisterSafe(mixReceiver);
        isRegistered = false;
    }

    private void unregisterSafe(BroadcastReceiver receiver) {
        if (receiver != null) {
            try { context.unregisterReceiver(receiver); } catch (Exception ignored) {}
        }
    }
}