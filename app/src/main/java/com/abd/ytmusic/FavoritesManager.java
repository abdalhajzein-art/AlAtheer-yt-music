package com.abd.ytmusic;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;

/**
 * FavoritesManager — Thread-safe in-memory cache.
 * Eliminates repeated SharedPreferences JSON parsing on the main thread.
 */
public class FavoritesManager {
    private static final String PREF_NAME = "ytmusic_offline_prefs";
    private static final String KEY_FAVORITES = "favorite_songs_list";
    private static final String KEY_RECENT = "recent_songs_list";
    private static final int MAX_RECENT_SIZE = 20;

    private final SharedPreferences prefs;
    private ArrayList<SongItem> cachedFavorites = null;
    private HashSet<String> cachedFavoriteIds = null;
    private ArrayList<SongItem> cachedRecent = null;

    public FavoritesManager(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    private synchronized void ensureFavoritesLoaded() {
        if (cachedFavorites == null || cachedFavoriteIds == null) {
            cachedFavorites = loadList(KEY_FAVORITES);
            cachedFavoriteIds = new HashSet<>();
            for (SongItem item : cachedFavorites) {
                if (item.getVideoId() != null && !item.getVideoId().isEmpty()) {
                    cachedFavoriteIds.add(item.getVideoId());
                }
            }
        }
    }

    private synchronized void ensureRecentLoaded() {
        if (cachedRecent == null) {
            cachedRecent = loadList(KEY_RECENT);
        }
    }

    public synchronized boolean toggleFavorite(SongItem song) {
        if (song == null || song.getVideoId() == null || song.getVideoId().isEmpty()) return false;
        ensureFavoritesLoaded();

        String id = song.getVideoId();
        for (int i = 0; i < cachedFavorites.size(); i++) {
            if (id.equals(cachedFavorites.get(i).getVideoId())) {
                cachedFavorites.remove(i);
                cachedFavoriteIds.remove(id);
                saveList(KEY_FAVORITES, cachedFavorites);
                return false;
            }
        }

        cachedFavorites.add(0, song);
        cachedFavoriteIds.add(id);
        saveList(KEY_FAVORITES, cachedFavorites);
        return true;
    }

    public synchronized boolean isFavorite(String videoId) {
        if (videoId == null || videoId.isEmpty()) return false;
        ensureFavoritesLoaded();
        return cachedFavoriteIds.contains(videoId);
    }

    public synchronized ArrayList<SongItem> getFavorites() {
        ensureFavoritesLoaded();
        return new ArrayList<>(cachedFavorites);
    }

    public synchronized boolean removeFavoriteByVideoId(String videoId) {
        if (videoId == null || videoId.isEmpty()) return false;
        ensureFavoritesLoaded();

        for (int i = 0; i < cachedFavorites.size(); i++) {
            if (videoId.equals(cachedFavorites.get(i).getVideoId())) {
                cachedFavorites.remove(i);
                cachedFavoriteIds.remove(videoId);
                saveList(KEY_FAVORITES, cachedFavorites);
                return true;
            }
        }
        return false;
    }

    public synchronized void addRecentlyPlayed(SongItem song) {
        if (song == null || song.getVideoId() == null || song.getVideoId().isEmpty()) return;
        ensureRecentLoaded();

        String id = song.getVideoId();
        for (int i = 0; i < cachedRecent.size(); i++) {
            if (id.equals(cachedRecent.get(i).getVideoId())) {
                cachedRecent.remove(i);
                break;
            }
        }

        cachedRecent.add(0, song);
        if (cachedRecent.size() > MAX_RECENT_SIZE) {
            cachedRecent = new ArrayList<>(cachedRecent.subList(0, MAX_RECENT_SIZE));
        }

        saveList(KEY_RECENT, cachedRecent);
    }

    public synchronized void saveRecentlyPlayed(ArrayList<SongItem> recentList) {
        if (recentList == null) return;
        ArrayList<SongItem> copy = new ArrayList<>(recentList);
        if (copy.size() > MAX_RECENT_SIZE) {
            copy = new ArrayList<>(copy.subList(0, MAX_RECENT_SIZE));
        }
        cachedRecent = copy;
        saveList(KEY_RECENT, cachedRecent);
    }

    public synchronized ArrayList<SongItem> getRecentlyPlayed() {
        ensureRecentLoaded();
        return new ArrayList<>(cachedRecent);
    }

    public synchronized boolean removeFromRecentlyPlayed(String videoId) {
        if (videoId == null || videoId.isEmpty()) return false;
        ensureRecentLoaded();

        for (int i = 0; i < cachedRecent.size(); i++) {
            if (videoId.equals(cachedRecent.get(i).getVideoId())) {
                cachedRecent.remove(i);
                saveList(KEY_RECENT, cachedRecent);
                return true;
            }
        }
        return false;
    }

    public synchronized void clearHistory() {
        cachedRecent = new ArrayList<>();
        prefs.edit().remove(KEY_RECENT).apply();
    }

    private void saveList(String key, ArrayList<SongItem> list) {
        if (list == null) return;
        JSONArray jsonArray = new JSONArray();
        for (SongItem song : list) {
            if (song == null) continue;
            JSONObject json = song.toJsonObject();
            if (json != null) jsonArray.put(json);
        }
        prefs.edit().putString(key, jsonArray.toString()).apply();
    }

    private ArrayList<SongItem> loadList(String key) {
        ArrayList<SongItem> list = new ArrayList<>();
        String jsonStr = prefs.getString(key, "[]");
        try {
            JSONArray jsonArray = new JSONArray(jsonStr);
            for (int i = 0; i < jsonArray.length(); i++) {
                SongItem song = SongItem.fromJsonObject(jsonArray.getJSONObject(i));
                if (song != null) list.add(song);
            }
        } catch (Exception ignored) { }
        return list;
    }
}
