package com.abd.ytmusic;

import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Multi-candidate lyrics fetcher with STRICT Artist + Duration verification.
 * Never displays wrong/unrelated lyrics — returns an honest "not found" message instead.
 */
public class LyricsHelper {

    public static class LyricLine {
        public final long timeMs;
        public final String text;

        public LyricLine(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }
    }

    public static class LyricsResult {
        public final boolean synced;
        public final List<LyricLine> lines;
        public final String rawText;

        public LyricsResult(boolean synced, List<LyricLine> lines, String rawText) {
            this.synced = synced;
            this.lines = lines;
            this.rawText = rawText;
        }
    }

    public interface Callback {
        void onResult(LyricsResult result);
        void onError(String message);
    }

    private static final Pattern LRC_LINE = Pattern.compile("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?](.*)");
    private static final LruCache<String, LyricsResult> CACHE = new LruCache<>(40);
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
            .build();

    public static void fetchLyrics(String rawTitle, String rawArtist, Callback callback) {
        String artist = cleanQuery(rawArtist);
        long playingDurationSec = MusicService.getDurationStatic() / 1000L;
        List<String> candidates = buildTitleCandidates(rawTitle, artist);
        List<String> artistHints = buildArtistHints(rawTitle, artist);
        String cacheKey = ((rawTitle == null ? "" : rawTitle) + "|" + artist + "|" + playingDurationSec).toLowerCase();

        LyricsResult cached = CACHE.get(cacheKey);
        if (cached != null) {
            MAIN.post(() -> callback.onResult(cached));
            return;
        }

        EXECUTOR.execute(() -> {
            try {
                LyricsResult bestPlain = null;

                for (String titleCand : candidates) {
                    if (titleCand.length() < 2) continue;

                    // 1. Exact match with artist name
                    for (String aHint : artistHints) {
                        if (aHint.length() < 2) continue;
                        String exactUrl = "https://lrclib.net/api/get?track_name="
                                + URLEncoder.encode(titleCand, "UTF-8")
                                + "&artist_name=" + URLEncoder.encode(aHint, "UTF-8");
                        LyricsResult r = querySingle(exactUrl, candidates, artistHints, playingDurationSec);
                        if (r != null) {
                            if (r.synced) {
                                cacheAndPost(cacheKey, r, callback);
                                return;
                            }
                            if (bestPlain == null) bestPlain = r;
                        }
                    }

                    // 2. Search endpoint with STRICT verification (artist + duration match)
                    String q1 = artist.isEmpty() ? titleCand : (titleCand + " " + artist);
                    LyricsResult sr = querySearch(
                            "https://lrclib.net/api/search?q=" + URLEncoder.encode(q1, "UTF-8"),
                            candidates, artistHints, playingDurationSec
                    );
                    if (sr != null) {
                        if (sr.synced) {
                            cacheAndPost(cacheKey, sr, callback);
                            return;
                        }
                        if (bestPlain == null) bestPlain = sr;
                    }
                }

                if (bestPlain != null) {
                    cacheAndPost(cacheKey, bestPlain, callback);
                    return;
                }

                // Do NOT blindly return unverified lyrics from another artist!
                MAIN.post(() -> callback.onError("لا تتوفر كلمات مطابقة لهذه الأغنية حالياً"));
            } catch (Exception e) {
                MAIN.post(() -> callback.onError("تعذر الاتصال بخدمة الكلمات"));
            }
        });
    }

    private static void cacheAndPost(String key, LyricsResult r, Callback cb) {
        CACHE.put(key, r);
        MAIN.post(() -> cb.onResult(r));
    }

    private static List<String> buildArtistHints(String rawTitle, String channelArtist) {
        Set<String> hints = new LinkedHashSet<>();
        if (channelArtist != null && !channelArtist.trim().isEmpty()) {
            hints.add(channelArtist.trim());
        }
        String cleaned = cleanQuery(rawTitle);
        for (String p : cleaned.split("\\s*[|\\-–—•/]\\s*")) {
            String t = p.trim();
            if (t.length() >= 2) hints.add(t);
        }
        return new ArrayList<>(hints);
    }

    private static List<String> buildTitleCandidates(String rawTitle, String artist) {
        Set<String> set = new LinkedHashSet<>();
        String cleaned = cleanQuery(rawTitle);
        if (cleaned.isEmpty()) return new ArrayList<>();

        String[] parts = cleaned.split("\\s*[|\\-–—•/]\\s*");
        String artistLower = artist == null ? "" : normalize(artist);

        for (String p : parts) {
            String t = p.trim();
            if (t.length() < 2) continue;
            if (!artistLower.isEmpty() && normalize(t).equals(artistLower)) continue;
            if (t.toLowerCase().contains("official") || t.toLowerCase().contains("remix")) continue;
            if (t.matches("\\d{4}")) continue; // skip year-only chunks like "2026"
            set.add(t);
        }
        return new ArrayList<>(set);
    }

    private static LyricsResult querySingle(String url, List<String> titleCands,
                                            List<String> artistHints, long playingDurationSec) {
        Request req = new Request.Builder()
                .url(url)
                .header("User-Agent", "AlAtheerMusic/2.1")
                .build();
        try (Response resp = CLIENT.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return null;
            JSONObject obj = new JSONObject(resp.body().string());
            if (!isVerifiedMatch(obj, titleCands, artistHints, playingDurationSec)) return null;
            return parseLrclibObject(obj);
        } catch (Exception e) {
            return null;
        }
    }

    private static LyricsResult querySearch(String url, List<String> titleCands,
                                            List<String> artistHints, long playingDurationSec) {
        Request req = new Request.Builder()
                .url(url)
                .header("User-Agent", "AlAtheerMusic/2.1")
                .build();
        try (Response resp = CLIENT.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return null;
            JSONArray arr = new JSONArray(resp.body().string());
            LyricsResult plainFallback = null;
            for (int i = 0; i < Math.min(arr.length(), 10); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) continue;
                if (!isVerifiedMatch(obj, titleCands, artistHints, playingDurationSec)) continue;
                LyricsResult r = parseLrclibObject(obj);
                if (r != null) {
                    if (r.synced) return r;
                    if (plainFallback == null) plainFallback = r;
                }
            }
            return plainFallback;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Strict guard against wrong-song lyrics:
     * 1. Duration must match within ±15s (when known).
     * 2. Track title MUST match one of our clean title candidates.
     * 3. Artist name MUST match one of our artist hints (prevents random covers/unrelated songs).
     */
    private static boolean isVerifiedMatch(JSONObject obj, List<String> titleCands,
                                           List<String> artistHints, long playingDurationSec) {
        double retDur = obj.optDouble("duration", 0);
        if (playingDurationSec > 15 && retDur > 15) {
            if (Math.abs(retDur - playingDurationSec) > 15.0) {
                return false;
            }
        }

        String retTrack = normalize(obj.optString("trackName", ""));
        String retArtist = normalize(obj.optString("artistName", ""));
        if (retTrack.isEmpty()) return false;

        boolean titleMatches = false;
        for (String c : titleCands) {
            String nc = normalize(c);
            if (nc.length() >= 2 && (retTrack.equals(nc) || retTrack.contains(nc) || nc.contains(retTrack))) {
                titleMatches = true;
                break;
            }
        }
        if (!titleMatches) return false;

        if (!artistHints.isEmpty() && !retArtist.isEmpty()) {
            boolean artistMatches = false;
            for (String a : artistHints) {
                String na = normalize(a);
                if (na.length() >= 2 && (retArtist.equals(na) || retArtist.contains(na) || na.contains(retArtist))) {
                    artistMatches = true;
                    break;
                }
            }
            if (!artistMatches) return false;
        }

        return true;
    }

    private static String normalize(String s) {
        if (s == null) return "";
        return s.toLowerCase()
                .replaceAll("[أإآ]", "ا")
                .replace("ة", "ه")
                .replace("ى", "ي")
                .replaceAll("[^\\p{L}\\p{N}\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static LyricsResult parseLrclibObject(JSONObject obj) {
        if (obj == null) return null;
        String syncedLyrics = obj.optString("syncedLyrics", "");
        if (!syncedLyrics.isEmpty() && !"null".equals(syncedLyrics)) {
            List<LyricLine> lines = parseLrc(syncedLyrics);
            if (!lines.isEmpty()) {
                return new LyricsResult(true, lines, stripTimestamps(syncedLyrics));
            }
        }
        String plain = obj.optString("plainLyrics", "");
        if (!plain.isEmpty() && !"null".equals(plain)) {
            List<LyricLine> lines = new ArrayList<>();
            for (String line : plain.split("\\r?\\n")) {
                if (!line.trim().isEmpty()) {
                    lines.add(new LyricLine(-1, line.trim()));
                }
            }
            if (!lines.isEmpty()) {
                return new LyricsResult(false, lines, plain);
            }
        }
        return null;
    }

    private static String stripTimestamps(String lrc) {
        return lrc.replaceAll("\\[\\d{1,2}:\\d{2}(?:[.:]\\d{1,3})?]", "").trim();
    }

    private static List<LyricLine> parseLrc(String lrc) {
        List<LyricLine> out = new ArrayList<>();
        for (String line : lrc.split("\\r?\\n")) {
            Matcher m = LRC_LINE.matcher(line.trim());
            if (m.matches()) {
                long min = Long.parseLong(m.group(1));
                long sec = Long.parseLong(m.group(2));
                String msStr = m.group(3);
                long ms = 0;
                if (msStr != null) {
                    if (msStr.length() == 1) ms = Long.parseLong(msStr) * 100;
                    else if (msStr.length() == 2) ms = Long.parseLong(msStr) * 10;
                    else ms = Long.parseLong(msStr.substring(0, 3));
                }
                String text = m.group(4).trim();
                if (!text.isEmpty()) {
                    out.add(new LyricLine(min * 60_000L + sec * 1_000L + ms, text));
                }
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(a.timeMs, b.timeMs));
        return out;
    }

    private static String cleanQuery(String s) {
        if (s == null) return "";
        return s.replaceAll("(?i)\\(.*?(official|video|audio|lyrics|hd|4k|clip|music|فيديو|كليب|رسمي|حصري|كلمات|\\d{4}).*?\\)", "")
                .replaceAll("(?i)\\[.*?(official|video|audio|lyrics|hd|4k|clip|music|فيديو|كليب|رسمي|حصري|كلمات|\\d{4}).*?]", "")
                .replaceAll("(?i)\\b(ft\\.|feat\\.|official video|official audio|lyrics|music video|HD|4K|VEVO|Topic)\\b", "")
                .replaceAll("\\s+", " ")
                .trim();
    }
}
