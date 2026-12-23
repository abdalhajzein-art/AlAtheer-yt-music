package com.abd.ytmusic;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.search.SearchExtractor;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.StreamExtractor;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class YouTubeExtractorHelper {

    private static final String TAG = "YouTubeExtractorHelper";
    private static volatile boolean isInitialized = false;
    private static final ExecutorService executor = Executors.newFixedThreadPool(4);
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    private static final ConcurrentHashMap<String, SearchExtractor> activeSearches = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, InfoItemsPage<InfoItem>> currentPages = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, HashSet<String>> seenIdsPerQuery = new ConcurrentHashMap<>();

    private static final long MIN_VIDEO_DURATION_SEC = 30;
    private static final int IDEAL_THUMB_SIZE_PX = 640;
    private static final long RETRY_DELAY_MS = 350;

    private static final int MIN_AUDIO_KBPS = 96;
    private static final int TARGET_AUDIO_KBPS = 160;
    private static final int MAX_AUDIO_KBPS = 192;
    private static final int AAC_PREFERENCE_WINDOW_KBPS = 16;

    public static final String TRENDING_QUERY_1 = "أغاني عربية 2026";
    public static final String TRENDING_DEFAULT_QUERY = TRENDING_QUERY_1;

    private static final Pattern YT_ID_PATTERN = Pattern.compile(
            "(?:v=|v\\/|vi=|vi\\/|youtu\\.be\\/|embed\\/|shorts\\/)([a-zA-Z0-9_-]{11})"
    );

    public interface ExtractorCallback {
        void onSuccess(String audioUrl);
        void onError(Exception e);
    }

    public interface SearchCallback {
        void onSuccess(ArrayList<SongItem> results);
        void onError(Exception e);
    }

    public static synchronized void init() {
        if (!isInitialized) {
            try {
                NewPipe.init(DownloaderImpl.getInstance());
                isInitialized = true;
                Log.d(TAG, "NewPipeExtractor initialized successfully");
            } catch (Throwable e) {
                // ⭐ ExceptionInInitializerError/NoClassDefFoundError على أندرويد قديم يجب ألا تُسقط التطبيق
                Log.e(TAG, "Failed to initialize NewPipeExtractor", e);
            }
        }
    }

    public static String extractVideoId(String input) {
        if (input == null || input.trim().isEmpty()) return "";
        input = input.trim();

        Matcher matcher = YT_ID_PATTERN.matcher(input);
        if (matcher.find()) {
            return matcher.group(1);
        }

        if (input.length() == 11 && !input.contains("/") && !input.contains("?") && !input.contains("&")) {
            return input;
        }

        return "";
    }

    /**
     * ⭐ تصحيح فحص البث الوهمي:
     * يُصنف الفيديو كبث وهمي فقط إذا كان يدعي أنه بث 24/7 مستمر ومدته طويلة جداً (أكثر من ساعتين) أو غير معروفة.
     * الأغاني العادية أو المقاطع القصيرة (Radio Edit, BBC Radio 1, Live Lounge, Radioactive) لن تُحذف أبداً.
     */
    private static boolean isFakeRadioVideo(String title, long durationSec) {
        if (title == null || title.trim().isEmpty()) return false;

        String lowerTitle = title.toLowerCase();

        // السماح الصريح بالأغاني والمقاطع الشهيرة
        if (lowerTitle.contains("radio edit") ||
            lowerTitle.contains("radio mix") ||
            lowerTitle.contains("radio 1") ||
            lowerTitle.contains("live lounge") ||
            lowerTitle.contains("live at") ||
            lowerTitle.contains("live in") ||
            lowerTitle.contains("live session") ||
            lowerTitle.contains("live acoustic") ||
            lowerTitle.contains("live performance") ||
            title.contains("حفلة") ||
            title.contains("جلسة")) {
            return false;
        }

        // الكلمات الدالة على البث المستمر
        boolean isContinuousStreamKeyword =
                lowerTitle.contains("24/7 live") ||
                lowerTitle.contains("live 24/7") ||
                lowerTitle.contains("livestream 24/7") ||
                lowerTitle.contains("24/7 radio") ||
                title.contains("بث مباشر 24") ||
                title.contains("راديو مباشر 24");

        // يُعتبر وهمياً فقط إذا كان مدته طويلة جداً (أكثر من ساعتين = 7200 ثانية) ويدعي أنه بث 24/7
        return isContinuousStreamKeyword && (durationSec > 7200 || durationSec <= 0);
    }

    private static String pickBestThumbnail(List<Image> thumbnails) {
        if (thumbnails == null || thumbnails.isEmpty()) return "";

        Image best = thumbnails.get(0);
        int bestDelta = Math.abs(best.getWidth() - IDEAL_THUMB_SIZE_PX);

        for (Image image : thumbnails) {
            int delta = Math.abs(image.getWidth() - IDEAL_THUMB_SIZE_PX);
            if (delta < bestDelta) {
                bestDelta = delta;
                best = image;
            }
        }

        String url = best.getUrl();
        return (url != null) ? url : "";
    }

    private static int effectiveKbps(AudioStream stream) {
        int kbps = stream.getAverageBitrate();
        if (kbps <= 0 && stream.getBitrate() > 0) {
            kbps = Math.round(stream.getBitrate() / 1000f);
        }
        return kbps;
    }

    private static boolean isAacStream(AudioStream stream) {
        MediaFormat format = stream.getFormat();
        return format == MediaFormat.M4A;
    }

    private static AudioStream selectBestAudioStream(List<AudioStream> audioStreams) {
        AudioStream bestCandidate = null;
        int bestCandidateScore = Integer.MAX_VALUE;

        AudioStream bestAacCandidate = null;
        int bestAacScore = Integer.MAX_VALUE;

        AudioStream bestAny = null;
        int bestAnyScore = Integer.MAX_VALUE;

        for (AudioStream stream : audioStreams) {
            int kbps = effectiveKbps(stream);
            if (kbps <= 0) continue;

            int score = Math.abs(kbps - TARGET_AUDIO_KBPS);

            if (score < bestAnyScore) {
                bestAnyScore = score;
                bestAny = stream;
            }

            if (kbps < MIN_AUDIO_KBPS || kbps > MAX_AUDIO_KBPS) continue;

            if (score < bestCandidateScore) {
                bestCandidateScore = score;
                bestCandidate = stream;
            }

            if (isAacStream(stream) && score < bestAacScore) {
                bestAacScore = score;
                bestAacCandidate = stream;
            }
        }

        if (bestAacCandidate != null && bestCandidate != null
                && bestAacScore <= bestCandidateScore + AAC_PREFERENCE_WINDOW_KBPS) {
            return bestAacCandidate;
        }
        if (bestCandidate != null) return bestCandidate;
        return bestAny;
    }

    public static void getAudioUrl(String youtubeUrlOrId, ExtractorCallback callback) {
        init();

        executor.execute(() -> {
            String cleanId = extractVideoId(youtubeUrlOrId);
            if (cleanId.isEmpty()) {
                mainHandler.post(() -> callback.onError(new Exception("Invalid Video ID")));
                return;
            }

            String fullUrl = "https://www.youtube.com/watch?v=" + cleanId;
            Exception lastError = null;

            for (int attempt = 1; attempt <= 2; attempt++) {
                try {
                    Log.d(TAG, "Extracting audio for: " + fullUrl + " (attempt " + attempt + ")");

                    StreamExtractor extractor = ServiceList.YouTube.getStreamExtractor(fullUrl);
                    extractor.fetchPage();

                    StreamType type = extractor.getStreamType();
                    if (type == StreamType.LIVE_STREAM || type == StreamType.AUDIO_LIVE_STREAM) {
                        mainHandler.post(() -> callback.onError(new Exception("البث المباشر متاح عبر قسم الراديو فقط")));
                        return;
                    }

                    List<AudioStream> audioStreams = extractor.getAudioStreams();

                    if (audioStreams != null && !audioStreams.isEmpty()) {
                        AudioStream bestAudio = selectBestAudioStream(audioStreams);

                        if (bestAudio != null) {
                            String extractedUrl = bestAudio.getUrl();
                            if (extractedUrl != null && !extractedUrl.isEmpty()) {
                                Log.d(TAG, "Extracted Audio Stream URL successfully! ("
                                        + effectiveKbps(bestAudio) + " kbps)");
                                mainHandler.post(() -> callback.onSuccess(extractedUrl));
                                return;
                            }
                            lastError = new Exception("Empty audio stream URL");
                        } else {
                            lastError = new Exception("No usable audio stream found");
                        }
                    } else {
                        lastError = new Exception("No audio streams found for video");
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Error extracting audio stream (attempt " + attempt + ")", e);
                    lastError = e;
                }

                if (attempt == 1) {
                    try {
                        Thread.sleep(RETRY_DELAY_MS);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }

            final Exception finalError = (lastError != null) ? lastError : new Exception("Unknown extraction error");
            mainHandler.post(() -> callback.onError(finalError));
        });
    }

    public static void fetchHomeTrending(SearchCallback callback) {
        init();

        executor.execute(() -> {
            try {
                Log.d(TAG, "🏠 fetchHomeTrending: single query");
                ArrayList<SongItem> results = fetchSingleQuerySync(TRENDING_QUERY_1);
                Log.d(TAG, "🏠 fetchHomeTrending: got " + results.size() + " items");
                mainHandler.post(() -> callback.onSuccess(results));
            } catch (Exception e) {
                Log.e(TAG, "Error in fetchHomeTrending", e);
                mainHandler.post(() -> callback.onError(e));
            }
        });
    }

    private static ArrayList<SongItem> fetchSingleQuerySync(String query) throws Exception {
        if (query == null || query.trim().isEmpty()) {
            return new ArrayList<>();
        }

        Log.d(TAG, "🔍 fetchSingleQuerySync: " + query);

        SearchExtractor searchExtractor = ServiceList.YouTube.getSearchExtractor(query);
        searchExtractor.fetchPage();

        InfoItemsPage<InfoItem> initialPage = searchExtractor.getInitialPage();
        List<InfoItem> items = initialPage.getItems();
        ArrayList<SongItem> results = new ArrayList<>();
        HashSet<String> seenIds = new HashSet<>();

        if (items != null) {
            for (InfoItem item : items) {
                if (!(item instanceof StreamInfoItem)) continue;
                StreamInfoItem streamItem = (StreamInfoItem) item;

                boolean isLive = streamItem.getStreamType() == StreamType.LIVE_STREAM
                              || streamItem.getStreamType() == StreamType.AUDIO_LIVE_STREAM;
                if (isLive) continue;

                String title = streamItem.getName() != null ? streamItem.getName() : "بدون عنوان";
                long durationSec = streamItem.getDuration();

                if (durationSec > 0 && durationSec < MIN_VIDEO_DURATION_SEC) continue;
                if (isFakeRadioVideo(title, durationSec)) continue;

                String videoId = extractVideoId(streamItem.getUrl());
                if (videoId.isEmpty() || !seenIds.add(videoId)) continue;

                String channel = streamItem.getUploaderName() != null
                                ? streamItem.getUploaderName() : "يوتيوب";
                String thumb = pickBestThumbnail(streamItem.getThumbnails());
                String durationStr = formatTime((int) (durationSec * 1000));

                SongItem song = new SongItem(videoId, title, channel, thumb, durationStr,
                                              "", false, SongItem.SOURCE_YOUTUBE);
                results.add(song);
            }
        }

        String storageKey = query.trim();
        if (!storageKey.isEmpty()) {
            activeSearches.put(storageKey, searchExtractor);
            currentPages.put(storageKey, initialPage);
            seenIdsPerQuery.put(storageKey, seenIds);
        }

        return results;
    }

    public static void searchYouTube(String query, SearchCallback callback) {
        searchYouTube(query, false, true, callback);
    }

    public static void searchYouTube(String query, boolean onlyLive, SearchCallback callback) {
        searchYouTube(query, onlyLive, !onlyLive, callback);
    }

    public static void searchYouTube(String query, boolean onlyLive, boolean excludeLive, SearchCallback callback) {
        init();
        executor.execute(() -> executeSearchWithRetry(query, onlyLive, excludeLive, callback));
    }

    private static void executeSearchWithRetry(String query, boolean onlyLive, boolean excludeLive, SearchCallback callback) {
        Exception lastException = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                executeSearch(query, onlyLive, excludeLive, callback);
                return;
            } catch (Exception e) {
                lastException = e;
                Log.w(TAG, "Search attempt " + attempt + " failed for: " + query, e);
                if (attempt == 1) {
                    try { Thread.sleep(RETRY_DELAY_MS); } catch (InterruptedException ignored) {}
                }
            }
        }
        final Exception finalError = (lastException != null) ? lastException : new Exception("Search failed");
        mainHandler.post(() -> callback.onError(finalError));
    }

    private static void executeSearch(String query, boolean onlyLive, boolean excludeLive, SearchCallback callback) throws Exception {
        if (query == null || query.trim().isEmpty()) {
            mainHandler.post(() -> callback.onError(new Exception("Empty query")));
            return;
        }

        String cleanQuery = query.trim();
        Log.d(TAG, "Searching YouTube for: " + cleanQuery
                + " (onlyLive=" + onlyLive + ", excludeLive=" + excludeLive + ")");

        SearchExtractor searchExtractor = ServiceList.YouTube.getSearchExtractor(cleanQuery);
        searchExtractor.fetchPage();

        InfoItemsPage<InfoItem> initialPage = searchExtractor.getInitialPage();
        List<InfoItem> items = initialPage.getItems();
        ArrayList<SongItem> results = new ArrayList<>();
        HashSet<String> seenIds = new HashSet<>();
        int skippedLive = 0;
        int skippedShort = 0;
        int skippedFakeRadio = 0;
        int skippedDuplicate = 0;

        if (items != null) {
            for (InfoItem item : items) {
                if (item instanceof StreamInfoItem) {
                    StreamInfoItem streamItem = (StreamInfoItem) item;

                    boolean isLive = streamItem.getStreamType() == StreamType.LIVE_STREAM
                                  || streamItem.getStreamType() == StreamType.AUDIO_LIVE_STREAM;

                    if (onlyLive && !isLive) {
                        continue;
                    }
                    if (excludeLive && isLive) {
                        skippedLive++;
                        continue;
                    }

                    String title = streamItem.getName() != null ? streamItem.getName() : "بدون عنوان";
                    String channel = streamItem.getUploaderName() != null ? streamItem.getUploaderName() : "يوتيوب";

                    long durationSec = streamItem.getDuration();

                    if (excludeLive && durationSec > 0 && durationSec < MIN_VIDEO_DURATION_SEC) {
                        skippedShort++;
                        continue;
                    }

                    if (excludeLive && isFakeRadioVideo(title, durationSec)) {
                        skippedFakeRadio++;
                        continue;
                    }

                    String videoId = extractVideoId(streamItem.getUrl());
                    if (videoId.isEmpty() || !seenIds.add(videoId)) {
                        skippedDuplicate++;
                        continue;
                    }

                    String thumb = pickBestThumbnail(streamItem.getThumbnails());
                    String durationStr = isLive ? "مباشر" : formatTime((int) (durationSec * 1000));

                    SongItem song = new SongItem(videoId, title, channel, thumb, durationStr, "", isLive, SongItem.SOURCE_YOUTUBE);
                    results.add(song);
                }
            }
        }

        if (!cleanQuery.isEmpty()) {
            activeSearches.put(cleanQuery, searchExtractor);
            currentPages.put(cleanQuery, initialPage);
            seenIdsPerQuery.put(cleanQuery, seenIds);
        }

        Log.d(TAG, "Found " + results.size() + " clean audio tracks from YouTube"
                + " (skipped: live=" + skippedLive
                + ", short=" + skippedShort
                + ", fakeRadio=" + skippedFakeRadio
                + ", duplicate=" + skippedDuplicate + ")");

        mainHandler.post(() -> callback.onSuccess(results));
    }

    public static void searchYouTubeMore(String query, SearchCallback callback) {
        init();

        final String cleanQuery = (query != null) ? query.trim() : "";

        executor.execute(() -> {
            try {
                if (cleanQuery.isEmpty()) {
                    mainHandler.post(() -> callback.onError(new Exception("Empty query")));
                    return;
                }

                SearchExtractor searchExtractor = activeSearches.get(cleanQuery);
                InfoItemsPage<InfoItem> currentPage = currentPages.get(cleanQuery);
                HashSet<String> seenIds = seenIdsPerQuery.get(cleanQuery);

                if (searchExtractor == null || currentPage == null || seenIds == null) {
                    Log.d(TAG, "searchYouTubeMore: no state, returning empty for: " + cleanQuery);
                    mainHandler.post(() -> callback.onSuccess(new ArrayList<>()));
                    return;
                }

                if (!currentPage.hasNextPage()) {
                    Log.d(TAG, "No more pages available for: " + cleanQuery);
                    mainHandler.post(() -> callback.onSuccess(new ArrayList<>()));
                    return;
                }

                InfoItemsPage<InfoItem> nextPage = searchExtractor.getPage(currentPage.getNextPage());

                if (nextPage == null || nextPage.getItems() == null) {
                    mainHandler.post(() -> callback.onSuccess(new ArrayList<>()));
                    return;
                }

                currentPages.put(cleanQuery, nextPage);

                List<InfoItem> items = nextPage.getItems();
                ArrayList<SongItem> results = new ArrayList<>();

                if (items != null) {
                    for (InfoItem item : items) {
                        if (!(item instanceof StreamInfoItem)) continue;
                        StreamInfoItem streamItem = (StreamInfoItem) item;

                        boolean isLive = streamItem.getStreamType() == StreamType.LIVE_STREAM
                                      || streamItem.getStreamType() == StreamType.AUDIO_LIVE_STREAM;
                        if (isLive) continue;

                        String title = streamItem.getName() != null ? streamItem.getName() : "بدون عنوان";
                        long durationSec = streamItem.getDuration();

                        if (durationSec > 0 && durationSec < MIN_VIDEO_DURATION_SEC) continue;
                        if (isFakeRadioVideo(title, durationSec)) continue;

                        String videoId = extractVideoId(streamItem.getUrl());
                        if (videoId.isEmpty() || !seenIds.add(videoId)) continue;

                        String channel = streamItem.getUploaderName() != null
                                        ? streamItem.getUploaderName() : "يوتيوب";
                        String thumb = pickBestThumbnail(streamItem.getThumbnails());
                        String durationStr = formatTime((int) (durationSec * 1000));

                        SongItem song = new SongItem(videoId, title, channel, thumb, durationStr,
                                                      "", false, SongItem.SOURCE_YOUTUBE);
                        results.add(song);
                    }
                }

                Log.d(TAG, "Loaded next page: " + results.size() + " new items for: " + cleanQuery);
                mainHandler.post(() -> callback.onSuccess(results));

            } catch (Exception e) {
                Log.e(TAG, "Error loading next page", e);
                mainHandler.post(() -> callback.onError(e));
            }
        });
    }

    public static void resetSearchState(String query) {
        if (query == null) return;
        String cleanQuery = query.trim();
        if (cleanQuery.isEmpty()) return;
        activeSearches.remove(cleanQuery);
        currentPages.remove(cleanQuery);
        seenIdsPerQuery.remove(cleanQuery);
    }

    public static void getRelatedVideos(String videoId, SearchCallback callback) {
        init();

        executor.execute(() -> {
            try {
                String cleanId = extractVideoId(videoId);
                if (cleanId.isEmpty()) {
                    mainHandler.post(() -> callback.onError(new Exception("Invalid Video ID")));
                    return;
                }

                String fullUrl = "https://www.youtube.com/watch?v=" + cleanId;
                Log.d(TAG, "Fetching related videos for: " + fullUrl);

                StreamExtractor extractor = ServiceList.YouTube.getStreamExtractor(fullUrl);
                extractor.fetchPage();

                List<InfoItem> relatedItems = new ArrayList<>(extractor.getRelatedStreams().getItems());
                ArrayList<SongItem> results = new ArrayList<>();
                HashSet<String> seenIds = new HashSet<>();

                if (relatedItems != null) {
                    for (InfoItem infoItem : relatedItems) {
                        if (!(infoItem instanceof StreamInfoItem)) continue;
                        StreamInfoItem streamItem = (StreamInfoItem) infoItem;

                        String title = streamItem.getName() != null ? streamItem.getName() : "بدون عنوان";
                        String channel = streamItem.getUploaderName() != null ? streamItem.getUploaderName() : "يوتيوب";

                        long durationSec = streamItem.getDuration();
                        boolean isLive = streamItem.getStreamType() == StreamType.LIVE_STREAM
                                      || streamItem.getStreamType() == StreamType.AUDIO_LIVE_STREAM;

                        if (isLive || isFakeRadioVideo(title, durationSec)) {
                            continue;
                        }

                        String relatedVideoId = extractVideoId(streamItem.getUrl());
                        if (relatedVideoId.isEmpty() || !seenIds.add(relatedVideoId)) {
                            continue;
                        }

                        String thumb = pickBestThumbnail(streamItem.getThumbnails());
                        String durationStr = formatTime((int) (durationSec * 1000));

                        SongItem song = new SongItem(relatedVideoId, title, channel, thumb, durationStr, "", false, SongItem.SOURCE_YOUTUBE);
                        results.add(song);
                    }
                }

                Log.d(TAG, "Found " + results.size() + " related clean videos");
                mainHandler.post(() -> callback.onSuccess(results));
            } catch (Exception e) {
                Log.e(TAG, "Error fetching related videos", e);
                mainHandler.post(() -> callback.onError(e));
            }
        });
    }

    private static String formatTime(int ms) {
        if (ms <= 0) return "0:00";
        long totalSeconds = ms / 1000;
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        return String.format("%d:%02d", minutes, seconds);
    }
}
