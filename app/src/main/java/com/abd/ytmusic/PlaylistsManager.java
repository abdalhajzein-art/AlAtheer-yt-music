package com.abd.ytmusic;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Thread-safe custom playlists manager persisted as JSON in SharedPreferences
 * with an in-memory cache for fast UI rendering.
 */
public class PlaylistsManager {

    public static class UserPlaylist {
        public final String id;
        public String name;
        public final List<SongItem> songs = new ArrayList<>();

        public UserPlaylist(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    private static final String PREFS = "yt_music_playlists";
    private static final String KEY_DATA = "playlists_json";

    private static PlaylistsManager instance;
    private final SharedPreferences prefs;
    private final List<UserPlaylist> cache = new ArrayList<>();

    private PlaylistsManager(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        load();
    }

    public static synchronized PlaylistsManager get(Context context) {
        if (instance == null) {
            instance = new PlaylistsManager(context);
        }
        return instance;
    }

    private synchronized void load() {
        cache.clear();
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_DATA, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                UserPlaylist pl = new UserPlaylist(o.optString("id"), o.optString("name", "قائمة"));
                JSONArray songsArr = o.optJSONArray("songs");
                if (songsArr != null) {
                    for (int j = 0; j < songsArr.length(); j++) {
                        SongItem item = SongItem.fromJsonObject(songsArr.optJSONObject(j));
                        if (item != null) pl.songs.add(item);
                    }
                }
                cache.add(pl);
            }
        } catch (Exception ignored) {
        }
    }

    private synchronized void save() {
        try {
            JSONArray arr = new JSONArray();
            for (UserPlaylist pl : cache) {
                JSONObject o = new JSONObject();
                o.put("id", pl.id);
                o.put("name", pl.name);
                JSONArray songsArr = new JSONArray();
                for (SongItem s : pl.songs) {
                    JSONObject sj = s.toJsonObject();
                    if (sj != null) songsArr.put(sj);
                }
                o.put("songs", songsArr);
                arr.put(o);
            }
            prefs.edit().putString(KEY_DATA, arr.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public synchronized List<UserPlaylist> getAll() {
        return new ArrayList<>(cache);
    }

    public synchronized UserPlaylist createPlaylist(String name) {
        String id = "pl_" + System.currentTimeMillis();
        UserPlaylist pl = new UserPlaylist(id, name.trim());
        cache.add(0, pl);
        save();
        return pl;
    }

    public synchronized void deletePlaylist(String id) {
        for (int i = 0; i < cache.size(); i++) {
            if (cache.get(i).id.equals(id)) {
                cache.remove(i);
                save();
                return;
            }
        }
    }

    public synchronized boolean removeSong(String playlistId, String videoId) {
        if (playlistId == null || videoId == null) return false;
        for (UserPlaylist pl : cache) {
            if (pl.id.equals(playlistId)) {
                for (int i = 0; i < pl.songs.size(); i++) {
                    if (videoId.equals(pl.songs.get(i).getVideoId())) {
                        pl.songs.remove(i);
                        save();
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public synchronized boolean addSong(String playlistId, SongItem song) {
        if (song == null) return false;
        for (UserPlaylist pl : cache) {
            if (pl.id.equals(playlistId)) {
                for (SongItem existing : pl.songs) {
                    if (existing.getVideoId().equals(song.getVideoId())) return false;
                }
                pl.songs.add(song);
                save();
                return true;
            }
        }
        return false;
    }
}
