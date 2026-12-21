package com.abd.ytmusic;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class DownloadsManager {

    private static final String TAG = "DownloadsManager";
    private static final String PREFS_NAME = "yt_music_downloads";
    private static final String KEY_DOWNLOADS = "downloaded_songs_list";
    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    // ⭐ حد أقصى للتنزيلات (حل #15)
    private static final int MAX_DOWNLOADS = 100;

    private final Context context;
    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final Set<String> activeDownloads = Collections.synchronizedSet(new HashSet<>());
    private final Set<String> cancelledDownloads = Collections.synchronizedSet(new HashSet<>());

    // ⭐ Cache للتنزيلات (لتجنب قراءة JSON في كل مرة)
    private volatile ArrayList<SongItem> cachedDownloads = null;
    private volatile Set<String> cachedDownloadedIds = null;

    public interface DownloadListener {
        void onProgress(int progress);
        void onSuccess(SongItem downloadedSong);
        void onError(String errorMsg);
    }

    public DownloadsManager(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private String getSafeFileName(String id) {
        if (id == null || id.trim().isEmpty()) {
            return "track_" + System.currentTimeMillis();
        }
        return id.replaceAll("[^a-zA-Z0-9_-]", "_");
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ حالة التنزيلات
    // ═══════════════════════════════════════════════════════════

    public synchronized boolean isDownloaded(String videoId) {
        if (videoId == null || videoId.isEmpty()) return false;
        if (cachedDownloadedIds == null) {
            getDownloadedSongs();
        }
        return cachedDownloadedIds != null && cachedDownloadedIds.contains(videoId);
    }

    public boolean isDownloading(String videoId) {
        return videoId != null && activeDownloads.contains(videoId);
    }

    public void cancelDownload(String videoId) {
        if (videoId != null && activeDownloads.contains(videoId)) {
            cancelledDownloads.add(videoId);
            Log.d(TAG, "🚫 Cancelled: " + videoId);
        }
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ جلب التنزيلات (مع Cache)
    // ═══════════════════════════════════════════════════════════

    public synchronized ArrayList<SongItem> getDownloadedSongs() {
        // ⭐ استخدم Cache إن وُجد
        if (cachedDownloads != null) {
            return new ArrayList<>(cachedDownloads);
        }

        ArrayList<SongItem> list = new ArrayList<>();
        String json = prefs.getString(KEY_DOWNLOADS, null);
        if (json != null) {
            try {
                JSONArray array = new JSONArray(json);
                for (int i = 0; i < array.length(); i++) {
                    JSONObject obj = array.getJSONObject(i);
                    String localPath = obj.optString("localAudioPath");

                    if (localPath != null && new File(localPath).exists()) {
                        SongItem item = new SongItem(
                                obj.optString("videoId"),
                                obj.optString("title"),
                                obj.optString("artist"),
                                obj.optString("thumbUrl"),
                                obj.optString("duration")
                        );
                        item.setAudioUrl(localPath);
                        list.add(item);
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Error parsing downloads: " + e.getMessage());
            }
        }

        cachedDownloads = new ArrayList<>(list);
        Set<String> idSet = new HashSet<>();
        for (SongItem s : list) {
            if (s.getVideoId() != null) idSet.add(s.getVideoId());
        }
        cachedDownloadedIds = idSet;
        return new ArrayList<>(list);
    }

    /**
     * ⭐ إبطال الـ Cache
     */
    private synchronized void invalidateCache() {
        cachedDownloads = null;
        cachedDownloadedIds = null;
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ تنزيل أغنية
    // ═══════════════════════════════════════════════════════════

    public void downloadSong(final SongItem song, final DownloadListener listener) {
        if (song == null || song.getVideoId() == null) return;

        if (isDownloaded(song.getVideoId())) {
            if (listener != null) listener.onError("الأغنية محملة بالفعل!");
            return;
        }

        if (isDownloading(song.getVideoId())) {
            if (listener != null) listener.onError("جاري تنزيل الأغنية بالفعل!");
            return;
        }

        // ⭐ حل #15: التحقق من الحد الأقصى
        ArrayList<SongItem> downloaded = getDownloadedSongs();
        if (downloaded.size() >= MAX_DOWNLOADS) {
            if (listener != null) {
                listener.onError("وصلت للحد الأقصى (" + MAX_DOWNLOADS + " أغنية). احذف بعض التنزيلات أولاً.");
            }
            Log.w(TAG, "⚠️ Max downloads reached: " + downloaded.size() + "/" + MAX_DOWNLOADS);
            return;
        }

        activeDownloads.add(song.getVideoId());
        cancelledDownloads.remove(song.getVideoId());

        Log.d(TAG, "⬇️ Starting download: " + song.getTitle());

        YouTubeExtractorHelper.getAudioUrl(song.getVideoId(), new YouTubeExtractorHelper.ExtractorCallback() {
            @Override
            public void onSuccess(String directAudioUrl) {
                executor.execute(() -> startFileDownload(song, directAudioUrl, listener));
            }

            @Override
            public void onError(Exception e) {
                activeDownloads.remove(song.getVideoId());
                notifyError(listener, "فشل استخراج رابط التنزيل من يوتيوب: " + e.getMessage());
            }
        });
    }

    private void startFileDownload(SongItem song, String directAudioUrl, DownloadListener listener) {
        HttpURLConnection downloadConn = null;
        File audioFile = null;

        try {
            File dir = new File(context.getFilesDir(), "downloads");
            if (!dir.exists() && !dir.mkdirs()) {
                notifyError(listener, "فشل إنشاء مجلد التنزيلات");
                return;
            }

            String safeId = getSafeFileName(song.getVideoId());
            URL fileUrl = new URL(directAudioUrl);
            int responseCode = -1;
            int redirects = 0;

            while (redirects < 5) {
                downloadConn = (HttpURLConnection) fileUrl.openConnection();
                downloadConn.setRequestMethod("GET");
                downloadConn.setRequestProperty("User-Agent", USER_AGENT);
                downloadConn.setConnectTimeout(15000);
                downloadConn.setReadTimeout(20000);
                downloadConn.setInstanceFollowRedirects(true);
                responseCode = downloadConn.getResponseCode();

                if (responseCode == HttpURLConnection.HTTP_MOVED_PERM
                        || responseCode == HttpURLConnection.HTTP_MOVED_TEMP
                        || responseCode == HttpURLConnection.HTTP_SEE_OTHER
                        || responseCode == 307
                        || responseCode == 308) {
                    String newUrl = downloadConn.getHeaderField("Location");
                    downloadConn.disconnect();
                    if (newUrl == null || newUrl.isEmpty()) break;
                    fileUrl = new URL(fileUrl, newUrl);
                    redirects++;
                } else {
                    break;
                }
            }

            if (responseCode != HttpURLConnection.HTTP_OK && responseCode != HttpURLConnection.HTTP_PARTIAL) {
                notifyError(listener, "رفض السيرفر التنزيل (" + responseCode + ")");
                return;
            }

            String contentType = downloadConn.getContentType();
            String ext = ".m4a";
            if (contentType != null) {
                String ct = contentType.toLowerCase();
                if (ct.contains("mpeg") || ct.contains("mp3")) ext = ".mp3";
                else if (ct.contains("webm")) ext = ".webm";
                else if (ct.contains("ogg") || ct.contains("opus")) ext = ".ogg";
                else if (ct.contains("mp4") || ct.contains("aac") || ct.contains("m4a")) ext = ".m4a";
            }

            File tempFile = new File(dir, safeId + ext + ".tmp");
            audioFile = new File(dir, safeId + ext);

            long fileLength = downloadConn.getContentLength();
            InputStream input = downloadConn.getInputStream();
            FileOutputStream output = new FileOutputStream(tempFile);

            try {
                byte[] data = new byte[16384];
                long total = 0;
                int count;
                int lastProgress = -1;

                while ((count = input.read(data)) != -1) {
                    if (cancelledDownloads.contains(song.getVideoId())) {
                        if (tempFile.exists()) tempFile.delete();
                        notifyError(listener, "تم إلغاء التنزيل");
                        return;
                    }

                    total += count;
                    if (fileLength > 0) {
                        int progress = (int) (total * 100L / fileLength);
                        if (progress != lastProgress) {
                            lastProgress = progress;
                            notifyProgress(listener, progress);
                        }
                    }
                    output.write(data, 0, count);
                }

                output.flush();
            } finally {
                try { output.close(); } catch (Exception ignored) {}
                try { input.close(); } catch (Exception ignored) {}
            }

            if (audioFile.exists()) audioFile.delete();
            if (!tempFile.renameTo(audioFile)) {
                if (tempFile.exists()) tempFile.delete();
                notifyError(listener, "فشل حفظ ملف الصوت");
                return;
            }

            File thumbFile = new File(dir, safeId + ".jpg");
            downloadFile(song.getThumbnailUrl(), thumbFile);

            SongItem offlineSong = new SongItem(
                    song.getVideoId(),
                    song.getTitle(),
                    song.getChannel(),
                    thumbFile.exists() ? thumbFile.getAbsolutePath() : song.getThumbnailUrl(),
                    song.getDuration()
            );
            offlineSong.setAudioUrl(audioFile.getAbsolutePath());

            saveSongToPrefs(offlineSong);
            notifySuccess(listener, offlineSong);

            Log.d(TAG, "✅ Download complete: " + song.getTitle());

        } catch (Exception e) {
            Log.e(TAG, "Download failed", e);
            if (audioFile != null && audioFile.exists()) {
                audioFile.delete();
            }
            notifyError(listener, "خطأ أثناء التنزيل: " + e.getLocalizedMessage());
        } finally {
            activeDownloads.remove(song.getVideoId());
            cancelledDownloads.remove(song.getVideoId());
            if (downloadConn != null) downloadConn.disconnect();
        }
    }

    private void downloadFile(String fileUrlStr, File targetFile) {
        HttpURLConnection conn = null;
        try {
            if (fileUrlStr == null || fileUrlStr.isEmpty() || !fileUrlStr.startsWith("http")) return;
            URL url = new URL(fileUrlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.connect();

            if (conn.getResponseCode() == 200) {
                InputStream in = conn.getInputStream();
                FileOutputStream out = new FileOutputStream(targetFile);
                try {
                    byte[] buffer = new byte[4096];
                    int len;
                    while ((len = in.read(buffer)) != -1) {
                        out.write(buffer, 0, len);
                    }
                    out.flush();
                } finally {
                    try { out.close(); } catch (Exception ignored) {}
                    try { in.close(); } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ حفظ / حذف
    // ═══════════════════════════════════════════════════════════

    private synchronized void saveSongToPrefs(SongItem song) {
        ArrayList<SongItem> current = getDownloadedSongs();

        for (int i = 0; i < current.size(); i++) {
            if (current.get(i).getVideoId().equals(song.getVideoId())) {
                current.remove(i);
                break;
            }
        }
        current.add(0, song);

        try {
            JSONArray array = new JSONArray();
            for (SongItem item : current) {
                JSONObject obj = new JSONObject();
                obj.put("videoId", item.getVideoId());
                obj.put("title", item.getTitle());
                obj.put("artist", item.getChannel());
                obj.put("duration", item.getDuration());
                obj.put("localAudioPath", item.getAudioUrl());
                obj.put("thumbUrl", item.getThumbnailUrl());
                array.put(obj);
            }
            prefs.edit().putString(KEY_DOWNLOADS, array.toString()).apply();

            // ⭐ إبطال Cache
            cachedDownloads = new ArrayList<>(current);
                Set<String> idSet = new HashSet<>();
                for (SongItem s : current) {
                    if (s.getVideoId() != null) idSet.add(s.getVideoId());
                }
                cachedDownloadedIds = idSet;
        } catch (Exception e) {
            Log.e(TAG, "Failed to save song", e);
        }
    }

    public synchronized boolean deleteDownloadedSong(SongItem song) {
        if (song == null || song.getVideoId() == null) return false;
        ArrayList<SongItem> current = getDownloadedSongs();
        SongItem toRemove = null;
        for (SongItem item : current) {
            if (item.getVideoId().equals(song.getVideoId())) {
                toRemove = item;
                break;
            }
        }

        if (toRemove != null) {
            current.remove(toRemove);
            try {
                if (toRemove.getAudioUrl() != null) new File(toRemove.getAudioUrl()).delete();
                if (toRemove.getThumbnailUrl() != null && toRemove.getThumbnailUrl().startsWith("/")) {
                    new File(toRemove.getThumbnailUrl()).delete();
                }
            } catch (Exception ignored) {}

            try {
                JSONArray array = new JSONArray();
                for (SongItem item : current) {
                    JSONObject obj = new JSONObject();
                    obj.put("videoId", item.getVideoId());
                    obj.put("title", item.getTitle());
                    obj.put("artist", item.getChannel());
                    obj.put("duration", item.getDuration());
                    obj.put("localAudioPath", item.getAudioUrl());
                    obj.put("thumbUrl", item.getThumbnailUrl());
                    array.put(obj);
                }
                prefs.edit().putString(KEY_DOWNLOADS, array.toString()).apply();

                // ⭐ إبطال Cache
                cachedDownloads = new ArrayList<>(current);
                Set<String> idSet = new HashSet<>();
                for (SongItem s : current) {
                    if (s.getVideoId() != null) idSet.add(s.getVideoId());
                }
                cachedDownloadedIds = idSet;
                Log.d(TAG, "🗑️ Deleted: " + song.getTitle());
                return true;
            } catch (Exception ignored) {}
        }
        return false;
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Notifications
    // ═══════════════════════════════════════════════════════════

    private void notifyProgress(DownloadListener listener, int progress) {
        if (listener != null) mainHandler.post(() -> listener.onProgress(progress));
    }

    private void notifySuccess(DownloadListener listener, SongItem song) {
        if (listener != null) mainHandler.post(() -> listener.onSuccess(song));
    }

    private void notifyError(DownloadListener listener, String error) {
        if (listener != null) mainHandler.post(() -> listener.onError(error));
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Lifecycle
    // ═══════════════════════════════════════════════════════════

    /**
     * ⭐ إيقاف الـ Executor عند إنهاء التطبيق
     */
    public void shutdown() {
        try {
            executor.shutdownNow();
            Log.d(TAG, "🛑 DownloadsManager shutdown");
        } catch (Exception ignored) {}
    }
}