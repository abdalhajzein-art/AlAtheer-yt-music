package com.abd.ytmusic;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ⭐ SearchController — v16.0 (Global Cross-Section Deduplication)
 *
 * v16.0:
 *  - إضافة الفلترة الصارمة العابرة للقطاعات (Cross-Section Deduplication) لمنع تكرار البطاقات
 *    بين الترند، جديد 2026، مختار لك، ولأنك استمعت لـ.
 *  - ربط الذاكرة المؤقتة (Cache) بحسّاس الفلترة العالمي لعدم تسريب البطاقات المكررة.
 */
public class SearchController {

    private static final String TAG = "SearchController";

    private static final int SEARCH_CACHE_SIZE = 50;
    private static final long SEARCH_TIMEOUT_MS = 25000;
    private static final long HOME_CACHE_TTL_MS = 2 * 60 * 60 * 1000L;

    // ═══════════════════════════════════════════════════════════
    // ⭐ ثوابت الأقسام
    // ═══════════════════════════════════════════════════════════

    public static final String QUERY_HOME_TRENDING = "__home_trending__";
    public static final String QUERY_HOME_NEW_2026 = "__home_new_2026__";
    public static final String QUERY_HOME_SUGGESTIONS = "__home_suggestions__";
    public static final String QUERY_HOME_ARTIST = "__home_artist__";

    // ═══════════════════════════════════════════════════════════
    // ⭐ خزان الاستعلامات الديناميكية (مُحسّن ومنقّى)
    // ═══════════════════════════════════════════════════════════

    private static final String[] POOL_NEW_SONGS = {
            "أحدث الأغاني العربية 2026",
            "جديد الأغاني العربية هذا الأسبوع",
            "أحدث الفيديو كليبات العربية 2026"
    };

    private static final String[] POOL_MORNING_SUGGESTIONS = {
            "فيروزيات الصباح",
            "أغاني صباحية هادئة",
            "كوكتيل صباحي روقان"
    };

    private static final String[] POOL_EVENING_SUGGESTIONS = {
            "أغاني طرب عربي أصيل",
            "جلسات وناسة طرب",
            "أغاني رومانسية هادئة",
            "أجمل الأغاني العربية الخالدة"
    };

    private static final String[] POOL_GENERIC_SUGGESTIONS = {
            "أفضل الأغاني العربية المميزة",
            "روائع الموسيقى العربية",
            "كوكتيل أغاني شامي وعراقي مميز"
    };

    private static final int HOME_SUGGESTIONS_LIMIT = 6;
    private static final int HOME_ARTIST_SUGGESTIONS_LIMIT = 6;
    private static final int MAX_SEEDS = 3;
    private static final int PER_SEED_RESULTS = 2;

    private static final String QUERY_TOP_ARTIST = "أفضل أغاني ";

    // ═══════════════════════════════════════════════════════════
    // ⭐ State
    // ═══════════════════════════════════════════════════════════

    private final Set<String> globalHomeVideoIds = new HashSet<>();

    private final AtomicInteger trendingGen = new AtomicInteger(0);
    private final AtomicInteger newSongsGen = new AtomicInteger(0);
    private final AtomicInteger suggestionsGen = new AtomicInteger(0);
    private final AtomicInteger artistSuggestionsGen = new AtomicInteger(0);
    private final AtomicInteger searchGen = new AtomicInteger(0);

    public interface SearchListener {
        void onSearchStart();
        void onSearchComplete(ArrayList<SongItem> results, boolean isRadioCapsule, String query, int generation);
        void onSearchError(String message, int generation);
    }

    private final SearchListener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final LruCache<String, ArrayList<SongItem>> searchCache;

    // ═══════════════════════════════════════════════════════════
    // ⭐ كاش الرئيسية
    // ═══════════════════════════════════════════════════════════

    private ArrayList<SongItem> cachedHomeTrending = null;
    private long cachedHomeTrendingTimestamp = 0;

    private ArrayList<SongItem> cachedHomeNewSongs = null;
    private long cachedHomeNewSongsTimestamp = 0;

    private ArrayList<SongItem> cachedHomeSuggestions = null;
    private long cachedHomeSuggestionsTimestamp = 0;

    private ArrayList<SongItem> cachedHomeArtistSuggestions = null;
    private long cachedHomeArtistSuggestionsTimestamp = 0;
    private String cachedHomeArtistSuggestionsCacheKey = null;

    private final Random random = new Random();

    public SearchController(SearchListener listener) {
        this.listener = listener;
        this.searchCache = new LruCache<String, ArrayList<SongItem>>(SEARCH_CACHE_SIZE) {
            @Override
            protected int sizeOf(String key, ArrayList<SongItem> value) {
                return (value != null) ? Math.max(1, value.size()) : 1;
            }
        };
    }

    public int getCurrentGeneration() {
        return searchGen.get();
    }

    private boolean isCacheValid(ArrayList<SongItem> cache, long timestamp) {
        if (cache == null || cache.isEmpty()) return false;
        return (System.currentTimeMillis() - timestamp) < HOME_CACHE_TTL_MS;
    }

    private String getRandomQueryForNewSongs() {
        return POOL_NEW_SONGS[random.nextInt(POOL_NEW_SONGS.length)];
    }

    private String getSmartQueryForSuggestions() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (hour >= 6 && hour < 12) {
            return POOL_MORNING_SUGGESTIONS[random.nextInt(POOL_MORNING_SUGGESTIONS.length)];
        } else if (hour >= 18 || hour < 2) {
            return POOL_EVENING_SUGGESTIONS[random.nextInt(POOL_EVENING_SUGGESTIONS.length)];
        } else {
            return POOL_GENERIC_SUGGESTIONS[random.nextInt(POOL_GENERIC_SUGGESTIONS.length)];
        }
    }

    private String extractArtist(String title) {
        if (title == null) return null;
        title = title.trim();
        if (title.isEmpty()) return null;

        int dashIdx = title.indexOf(" - ");
        if (dashIdx > 0) return title.substring(0, dashIdx).trim();

        int pipeIdx = title.indexOf(" | ");
        if (pipeIdx > 0) return title.substring(0, pipeIdx).trim();

        int colonIdx = title.indexOf(" : ");
        if (colonIdx > 0) return title.substring(0, colonIdx).trim();

        if (title.length() > 40) return title.substring(0, 40).trim();
        return title;
    }

    private ArrayList<SongItem> filterDuplicates(ArrayList<SongItem> input) {
        if (input == null) return new ArrayList<>();
        ArrayList<SongItem> uniqueList = new ArrayList<>();
        synchronized (globalHomeVideoIds) {
            for (SongItem item : input) {
                if (item == null || item.getVideoId() == null) continue;
                if (!globalHomeVideoIds.contains(item.getVideoId())) {
                    globalHomeVideoIds.add(item.getVideoId());
                    uniqueList.add(item);
                }
            }
        }
        return uniqueList;
    }

    private void registerInGlobalVideoIds(ArrayList<SongItem> list) {
        if (list == null) return;
        synchronized (globalHomeVideoIds) {
            for (SongItem item : list) {
                if (item != null && item.getVideoId() != null) {
                    globalHomeVideoIds.add(item.getVideoId());
                }
            }
        }
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ إلغاء الـ fetch
    // ═══════════════════════════════════════════════════════════

    public void cancelArtistFetch() {
        artistSuggestionsGen.incrementAndGet();
        Log.d(TAG, "🛑 Artist fetch cancelled");
    }

    public void cancelHomeFetches() {
        trendingGen.incrementAndGet();
        newSongsGen.incrementAndGet();
        suggestionsGen.incrementAndGet();
        artistSuggestionsGen.incrementAndGet();
        Log.d(TAG, "🛑 All home fetches cancelled");
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ 1. ترند
    // ═══════════════════════════════════════════════════════════

    public void fetchHomeTrending() {
        if (listener == null) return;
        final int myGen = trendingGen.incrementAndGet();

        if (isCacheValid(cachedHomeTrending, cachedHomeTrendingTimestamp)) {
            synchronized (globalHomeVideoIds) {
                globalHomeVideoIds.clear();
            }
            registerInGlobalVideoIds(cachedHomeTrending);
            listener.onSearchComplete(new ArrayList<>(cachedHomeTrending), false, QUERY_HOME_TRENDING, myGen);
            return;
        }

        listener.onSearchStart();
        final boolean[] responded = {false};

        mainHandler.postDelayed(() -> {
            if (!responded[0] && myGen == trendingGen.get()) {
                responded[0] = true;
                listener.onSearchError("تجاوز الوقت", myGen);
            }
        }, SEARCH_TIMEOUT_MS);

        YouTubeExtractorHelper.fetchHomeTrending(new YouTubeExtractorHelper.SearchCallback() {
            @Override
            public void onSuccess(ArrayList<SongItem> results) {
                if (responded[0]) return;
                if (myGen != trendingGen.get()) return;
                responded[0] = true;

                synchronized (globalHomeVideoIds) {
                    globalHomeVideoIds.clear();
                }
                ArrayList<SongItem> cleanResults = filterDuplicates(results);

                if (!cleanResults.isEmpty()) {
                    cachedHomeTrending = new ArrayList<>(cleanResults);
                    cachedHomeTrendingTimestamp = System.currentTimeMillis();
                }

                mainHandler.post(() -> listener.onSearchComplete(cleanResults, false, QUERY_HOME_TRENDING, myGen));
            }

            @Override
            public void onError(Exception e) {
                if (responded[0]) return;
                if (myGen != trendingGen.get()) return;
                responded[0] = true;
                mainHandler.post(() -> listener.onSearchError("فشل تحميل الترند", myGen));
            }
        });
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ 2. جديد 2026
    // ═══════════════════════════════════════════════════════════

    public void fetchHomeNewSongs() {
        if (listener == null) return;
        final int myGen = newSongsGen.incrementAndGet();

        if (isCacheValid(cachedHomeNewSongs, cachedHomeNewSongsTimestamp)) {
            registerInGlobalVideoIds(cachedHomeNewSongs);
            listener.onSearchComplete(new ArrayList<>(cachedHomeNewSongs), false, QUERY_HOME_NEW_2026, myGen);
            return;
        }

        String dynamicQuery = getRandomQueryForNewSongs();
        final boolean[] responded = {false};

        mainHandler.postDelayed(() -> {
            if (!responded[0] && myGen == newSongsGen.get()) {
                responded[0] = true;
                listener.onSearchError("تجاوز الوقت", myGen);
            }
        }, SEARCH_TIMEOUT_MS);

        YouTubeExtractorHelper.searchYouTube(dynamicQuery, false, false, new YouTubeExtractorHelper.SearchCallback() {
            @Override
            public void onSuccess(ArrayList<SongItem> results) {
                if (responded[0]) return;
                if (myGen != newSongsGen.get()) return;
                responded[0] = true;

                ArrayList<SongItem> cleanResults = filterDuplicates(results);

                if (!cleanResults.isEmpty()) {
                    cachedHomeNewSongs = new ArrayList<>(cleanResults);
                    cachedHomeNewSongsTimestamp = System.currentTimeMillis();
                }

                mainHandler.post(() -> listener.onSearchComplete(cleanResults, false, QUERY_HOME_NEW_2026, myGen));
            }

            @Override
            public void onError(Exception e) {
                if (responded[0]) return;
                if (myGen != newSongsGen.get()) return;
                responded[0] = true;
                mainHandler.post(() -> listener.onSearchError("فشل تحميل الجديد", myGen));
            }
        });
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ 3. مختار لك
    // ═══════════════════════════════════════════════════════════

    public void fetchHomeGenericSuggestions() {
        if (listener == null) return;
        final int myGen = suggestionsGen.incrementAndGet();

        if (isCacheValid(cachedHomeSuggestions, cachedHomeSuggestionsTimestamp)) {
            registerInGlobalVideoIds(cachedHomeSuggestions);
            listener.onSearchComplete(new ArrayList<>(cachedHomeSuggestions), false, QUERY_HOME_SUGGESTIONS, myGen);
            return;
        }

        String smartQuery = getSmartQueryForSuggestions();
        Log.d(TAG, "💡 fetchHomeGenericSuggestions: " + smartQuery);

        final boolean[] responded = {false};

        mainHandler.postDelayed(() -> {
            if (!responded[0] && myGen == suggestionsGen.get()) {
                responded[0] = true;
                listener.onSearchError("تجاوز الوقت", myGen);
            }
        }, SEARCH_TIMEOUT_MS);

        YouTubeExtractorHelper.searchYouTube(smartQuery, false, false, new YouTubeExtractorHelper.SearchCallback() {
            @Override
            public void onSuccess(ArrayList<SongItem> results) {
                if (responded[0]) return;
                if (myGen != suggestionsGen.get()) return;
                responded[0] = true;

                ArrayList<SongItem> clean = filterDuplicates(results);
                ArrayList<SongItem> limited = new ArrayList<>();
                int count = Math.min(HOME_SUGGESTIONS_LIMIT, clean.size());
                for (int i = 0; i < count; i++) limited.add(clean.get(i));

                if (!limited.isEmpty()) {
                    cachedHomeSuggestions = new ArrayList<>(limited);
                    cachedHomeSuggestionsTimestamp = System.currentTimeMillis();
                }

                mainHandler.post(() -> listener.onSearchComplete(limited, false, QUERY_HOME_SUGGESTIONS, myGen));
            }

            @Override
            public void onError(Exception e) {
                if (responded[0]) return;
                if (myGen != suggestionsGen.get()) return;
                responded[0] = true;
                mainHandler.post(() -> listener.onSearchError("فشل مختار لك", myGen));
            }
        });
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ 4. لأنك استمعت — بذرة واحدة
    // ═══════════════════════════════════════════════════════════

    public void fetchHomeArtistSuggestions(String seedVideoId, String seedTitle) {
        if (listener == null) return;
        if (seedVideoId == null || seedVideoId.isEmpty()) {
            listener.onSearchComplete(new ArrayList<>(), false, QUERY_HOME_ARTIST, artistSuggestionsGen.get());
            return;
        }

        ArrayList<String[]> seeds = new ArrayList<>();
        seeds.add(new String[]{seedVideoId, seedTitle});
        fetchHomeArtistSuggestionsFromSeeds(seeds);
    }

    public void refreshHomeArtistSuggestions(String seedVideoId, String seedTitle) {
        if (listener == null || seedVideoId == null || seedVideoId.isEmpty()) return;

        ArrayList<String[]> seeds = new ArrayList<>();
        seeds.add(new String[]{seedVideoId, seedTitle});
        refreshHomeArtistSuggestionsFromSeeds(seeds);
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ 5. لأنك استمعت — بذور متعددة
    // ═══════════════════════════════════════════════════════════

    public void fetchHomeArtistSuggestionsFromSeeds(ArrayList<String[]> seeds) {
        if (listener == null) return;

        if (seeds == null || seeds.isEmpty()) {
            listener.onSearchComplete(new ArrayList<>(), false, QUERY_HOME_ARTIST, artistSuggestionsGen.get());
            return;
        }

        final int seedCount = Math.min(MAX_SEEDS, seeds.size());
        final int myGen = artistSuggestionsGen.incrementAndGet();

        StringBuilder cacheKeySb = new StringBuilder();
        for (int i = 0; i < seedCount; i++) {
            if (i > 0) cacheKeySb.append("|");
            cacheKeySb.append(seeds.get(i)[0]);
        }
        final String cacheKey = cacheKeySb.toString();

        if (isCacheValid(cachedHomeArtistSuggestions, cachedHomeArtistSuggestionsTimestamp)
                && cacheKey.equals(cachedHomeArtistSuggestionsCacheKey)) {
            registerInGlobalVideoIds(cachedHomeArtistSuggestions);
            listener.onSearchComplete(new ArrayList<>(cachedHomeArtistSuggestions),
                    false, QUERY_HOME_ARTIST, myGen);
            return;
        }

        final ArrayList<ArrayList<SongItem>> resultsBySeed = new ArrayList<>();
        for (int i = 0; i < seedCount; i++) resultsBySeed.add(null);

        final AtomicInteger completed = new AtomicInteger(0);
        final Object lock = new Object();
        final boolean[] responded = {false};

        mainHandler.postDelayed(() -> {
            if (!responded[0] && myGen == artistSuggestionsGen.get()) {
                responded[0] = true;
                listener.onSearchError("تجاوز الوقت", myGen);
            }
        }, SEARCH_TIMEOUT_MS);

        for (int i = 0; i < seedCount; i++) {
            final int idx = i;
            final String[] seed = seeds.get(i);
            String artist = extractArtist(seed[1]);
            String query = (artist != null && !artist.isEmpty())
                    ? QUERY_TOP_ARTIST + artist
                    : seed[1];

            Log.d(TAG, "🎤 Seed[" + i + "]: artist=" + artist + " → " + query);

            YouTubeExtractorHelper.searchYouTube(query, false, false,
                    new YouTubeExtractorHelper.SearchCallback() {
                @Override
                public void onSuccess(ArrayList<SongItem> results) {
                    if (responded[0]) return;
                    if (myGen != artistSuggestionsGen.get()) return;
                    synchronized (lock) {
                        resultsBySeed.set(idx, results);
                    }
                    if (completed.incrementAndGet() == seedCount) {
                        finishMultiSeed(cacheKey, resultsBySeed, myGen, responded);
                    }
                }

                @Override
                public void onError(Exception e) {
                    if (responded[0]) return;
                    if (myGen != artistSuggestionsGen.get()) return;
                    synchronized (lock) {
                        resultsBySeed.set(idx, new ArrayList<>());
                    }
                    if (completed.incrementAndGet() == seedCount) {
                        finishMultiSeed(cacheKey, resultsBySeed, myGen, responded);
                    }
                }
            });
        }
    }

    public void refreshHomeArtistSuggestionsFromSeeds(ArrayList<String[]> seeds) {
        if (listener == null || seeds == null || seeds.isEmpty()) return;

        final int seedCount = Math.min(MAX_SEEDS, seeds.size());
        StringBuilder cacheKeySb = new StringBuilder();
        for (int i = 0; i < seedCount; i++) {
            if (i > 0) cacheKeySb.append("|");
            cacheKeySb.append(seeds.get(i)[0]);
        }
        String cacheKey = cacheKeySb.toString();

        if (isCacheValid(cachedHomeArtistSuggestions, cachedHomeArtistSuggestionsTimestamp)
                && cacheKey.equals(cachedHomeArtistSuggestionsCacheKey)) {
            return;
        }

        fetchHomeArtistSuggestionsFromSeeds(seeds);
    }

    private void finishMultiSeed(String cacheKey,
                                  ArrayList<ArrayList<SongItem>> resultsBySeed,
                                  int myGen, boolean[] responded) {
        if (responded[0]) return;
        responded[0] = true;

        ArrayList<SongItem> rawList = new ArrayList<>();
        Set<String> localSeen = new HashSet<>();

        for (int round = 0; round < PER_SEED_RESULTS; round++) {
            for (ArrayList<SongItem> list : resultsBySeed) {
                if (list == null || round >= list.size()) continue;
                SongItem item = list.get(round);
                if (item == null || item.getVideoId() == null) continue;
                String vId = item.getVideoId();
                if (localSeen.contains(vId)) continue;
                localSeen.add(vId);
                rawList.add(item);
                if (rawList.size() >= HOME_ARTIST_SUGGESTIONS_LIMIT * 2) break;
            }
            if (rawList.size() >= HOME_ARTIST_SUGGESTIONS_LIMIT * 2) break;
        }

        ArrayList<SongItem> cleanList = filterDuplicates(rawList);
        ArrayList<SongItem> finalList = new ArrayList<>();
        int limit = Math.min(HOME_ARTIST_SUGGESTIONS_LIMIT, cleanList.size());
        for (int i = 0; i < limit; i++) {
            finalList.add(cleanList.get(i));
        }

        if (!finalList.isEmpty()) {
            cachedHomeArtistSuggestions = new ArrayList<>(finalList);
            cachedHomeArtistSuggestionsTimestamp = System.currentTimeMillis();
            cachedHomeArtistSuggestionsCacheKey = cacheKey;
        }

        Log.d(TAG, "🎤 finishMultiSeed: " + finalList.size()
                + " songs من " + resultsBySeed.size() + " بذور (بعد الفلترة العابرة للقطاعات)");

        final ArrayList<SongItem> toSend = finalList;
        mainHandler.post(() -> listener.onSearchComplete(toSend, false, QUERY_HOME_ARTIST, myGen));
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ إدارة الكاش
    // ═══════════════════════════════════════════════════════════

    public void clearHomeTrendingCache() {
        cachedHomeTrending = null;
        cachedHomeTrendingTimestamp = 0;
    }

    public void clearHomeNewSongsCache() {
        cachedHomeNewSongs = null;
        cachedHomeNewSongsTimestamp = 0;
    }

    public void clearHomeSuggestionsCache() {
        cachedHomeSuggestions = null;
        cachedHomeSuggestionsTimestamp = 0;
    }

    public void clearHomeArtistSuggestionsCache() {
        cachedHomeArtistSuggestions = null;
        cachedHomeArtistSuggestionsTimestamp = 0;
        cachedHomeArtistSuggestionsCacheKey = null;
        Log.d(TAG, "🗑️ Artist suggestions cache cleared");
    }

    public void clearHomeEssentialsCache() {
        clearHomeTrendingCache();
        clearHomeSuggestionsCache();
        clearHomeArtistSuggestionsCache();
        Log.d(TAG, "🗑️ Home essentials cache cleared (trending + generic + artist)");
    }

    public void clearAllHomeCaches() {
        clearHomeTrendingCache();
        clearHomeNewSongsCache();
        clearHomeSuggestionsCache();
        clearHomeArtistSuggestionsCache();
        synchronized (globalHomeVideoIds) {
            globalHomeVideoIds.clear();
        }
    }

    public void forceRefreshHome() {
        clearAllHomeCaches();
        fetchHomeTrending();
        mainHandler.postDelayed(this::fetchHomeNewSongs, 150);
        mainHandler.postDelayed(this::fetchHomeGenericSuggestions, 300);
    }

    public boolean hasHomeCache() {
        return isCacheValid(cachedHomeTrending, cachedHomeTrendingTimestamp);
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ البحث العام
    // ═══════════════════════════════════════════════════════════

    public void search(String query, boolean isRadioCapsule, String countryCode) {
        final int myGen = searchGen.incrementAndGet();

        String literalQuery = (query != null) ? query.trim() : "";
        String safeCountryCode = (countryCode != null) ? countryCode.trim() : "";

        if (!isRadioCapsule && literalQuery.isEmpty()) {
            if (listener != null) listener.onSearchComplete(new ArrayList<>(), isRadioCapsule, "", myGen);
            return;
        }

        String cacheKey = buildCacheKey(literalQuery, isRadioCapsule, safeCountryCode);
        ArrayList<SongItem> cachedResults = searchCache.get(cacheKey);
        if (cachedResults != null && !cachedResults.isEmpty()) {
            if (listener != null) listener.onSearchComplete(new ArrayList<>(cachedResults), isRadioCapsule, literalQuery, myGen);
            return;
        }

        if (listener != null) listener.onSearchStart();

        final ArrayList<SongItem> combinedResults = new ArrayList<>();
        final AtomicInteger tasksCompleted = new AtomicInteger(0);
        final Object lock = new Object();
        final int totalTasks = isRadioCapsule ? 1 : 2;

        final boolean[] responded = {false};
        mainHandler.postDelayed(() -> {
            if (!responded[0] && listener != null && myGen == searchGen.get()) {
                responded[0] = true;
                listener.onSearchError("تجاوز مهلة البحث", myGen);
            }
        }, SEARCH_TIMEOUT_MS);

        if (isRadioCapsule) {
            RadioExtractorHelper.searchRadio(literalQuery, safeCountryCode, new RadioExtractorHelper.SearchCallback() {
                @Override
                public void onSuccess(ArrayList<SongItem> results) {
                    if (responded[0]) return;
                    if (myGen != searchGen.get()) return;
                    synchronized (lock) {
                        if (results != null && !results.isEmpty()) combinedResults.addAll(0, results);
                    }
                    checkAndFinish(literalQuery, isRadioCapsule, safeCountryCode, combinedResults, tasksCompleted.incrementAndGet(), totalTasks, lock, myGen, responded);
                }

                @Override
                public void onError(Exception e) {
                    if (responded[0]) return;
                    if (myGen != searchGen.get()) return;
                    checkAndFinish(literalQuery, isRadioCapsule, safeCountryCode, combinedResults, tasksCompleted.incrementAndGet(), totalTasks, lock, myGen, responded);
                }
            });
        } else {
            YouTubeExtractorHelper.searchYouTube(literalQuery, false, true, new YouTubeExtractorHelper.SearchCallback() {
                @Override
                public void onSuccess(ArrayList<SongItem> results) {
                    if (responded[0]) return;
                    if (myGen != searchGen.get()) return;
                    synchronized (lock) {
                        if (results != null && !results.isEmpty()) combinedResults.addAll(results);
                    }
                    checkAndFinish(literalQuery, isRadioCapsule, safeCountryCode, combinedResults, tasksCompleted.incrementAndGet(), totalTasks, lock, myGen, responded);
                }

                @Override
                public void onError(Exception e) {
                    if (responded[0]) return;
                    if (myGen != searchGen.get()) return;
                    checkAndFinish(literalQuery, isRadioCapsule, safeCountryCode, combinedResults, tasksCompleted.incrementAndGet(), totalTasks, lock, myGen, responded);
                }
            });

            RadioExtractorHelper.searchRadio(literalQuery, safeCountryCode, new RadioExtractorHelper.SearchCallback() {
                @Override
                public void onSuccess(ArrayList<SongItem> results) {
                    if (responded[0]) return;
                    if (myGen != searchGen.get()) return;
                    synchronized (lock) {
                        if (results != null && !results.isEmpty()) combinedResults.addAll(results);
                    }
                    checkAndFinish(literalQuery, isRadioCapsule, safeCountryCode, combinedResults, tasksCompleted.incrementAndGet(), totalTasks, lock, myGen, responded);
                }

                @Override
                public void onError(Exception e) {
                    if (responded[0]) return;
                    if (myGen != searchGen.get()) return;
                    checkAndFinish(literalQuery, isRadioCapsule, safeCountryCode, combinedResults, tasksCompleted.incrementAndGet(), totalTasks, lock, myGen, responded);
                }
            });
        }
    }

    public void searchYouTubeOnly(String query, SearchListener targetListener) {
        final SearchListener activeListener = (targetListener != null) ? targetListener : this.listener;
        if (activeListener == null) return;

        final int myGen = searchGen.incrementAndGet();

        if (query == null || query.trim().isEmpty()) {
            activeListener.onSearchComplete(new ArrayList<>(), false, "", myGen);
            return;
        }

        final String literalQuery = query.trim();
        final String cacheKey = "yt_only|" + literalQuery.toLowerCase();

        ArrayList<SongItem> cached = searchCache.get(cacheKey);
        if (cached != null && !cached.isEmpty()) {
            activeListener.onSearchComplete(new ArrayList<>(cached), false, literalQuery, myGen);
            return;
        }

        activeListener.onSearchStart();

        final boolean[] responded = {false};
        mainHandler.postDelayed(() -> {
            if (!responded[0] && myGen == searchGen.get()) {
                responded[0] = true;
                activeListener.onSearchError("تجاوز مهلة البحث", myGen);
            }
        }, SEARCH_TIMEOUT_MS);

        YouTubeExtractorHelper.searchYouTube(literalQuery, false, true, new YouTubeExtractorHelper.SearchCallback() {
            @Override
            public void onSuccess(ArrayList<SongItem> results) {
                if (responded[0]) return;
                if (myGen != searchGen.get()) return;
                responded[0] = true;

                mainHandler.post(() -> {
                    if (results != null && !results.isEmpty()) {
                        searchCache.put(cacheKey, new ArrayList<>(results));
                        activeListener.onSearchComplete(results, false, literalQuery, myGen);
                    } else {
                        activeListener.onSearchError("لا توجد نتائج", myGen);
                    }
                });
            }

            @Override
            public void onError(Exception e) {
                if (responded[0]) return;
                if (myGen != searchGen.get()) return;
                responded[0] = true;
                mainHandler.post(() -> activeListener.onSearchError("فشل البحث", myGen));
            }
        });
    }

    public void searchYouTubeOnlyInternal(String query) {
        searchYouTubeOnly(query, this.listener);
    }

    private void checkAndFinish(String query, boolean isRadioCapsule, String countryCode,
                                ArrayList<SongItem> results, int completedCount, int totalTasks,
                                Object lock, int myGen, boolean[] responded) {
        if (completedCount < totalTasks || responded[0]) return;

        responded[0] = true;
        ArrayList<SongItem> rawResults;
        synchronized (lock) {
            rawResults = new ArrayList<>(results);
        }

        final ArrayList<SongItem> finalResults = isRadioCapsule
                ? rawResults
                : reorderForBestRelevance(rawResults, query);

        mainHandler.post(() -> {
            try {
                if (finalResults != null && !finalResults.isEmpty()) {
                    String cacheKey = buildCacheKey(query, isRadioCapsule, countryCode);
                    searchCache.put(cacheKey, new ArrayList<>(finalResults));
                    if (listener != null) listener.onSearchComplete(finalResults, isRadioCapsule, query, myGen);
                } else {
                    if (listener != null) listener.onSearchError("لا توجد نتائج مطابقة", myGen);
                }
            } catch (Exception e) {
                Log.e(TAG, "Error in checkAndFinish", e);
            }
        });
    }

    private ArrayList<SongItem> reorderForBestRelevance(ArrayList<SongItem> results, String query) {
        if (results == null || results.isEmpty()) return results;

        ArrayList<SongItem> youtube = new ArrayList<>();
        ArrayList<SongItem> radio = new ArrayList<>();

        for (SongItem item : results) {
            if (item.isRadio()) {
                radio.add(item);
            } else {
                youtube.add(item);
            }
        }

        boolean isRadioIntent = isRadioQueryIntent(query, radio);
        ArrayList<SongItem> ordered = new ArrayList<>();

        if (isRadioIntent) {
            ordered.addAll(radio);
            ordered.addAll(youtube);
        } else {
            ordered.addAll(youtube);
            int maxRadio = Math.min(3, radio.size());
            for (int i = 0; i < maxRadio; i++) {
                ordered.add(radio.get(i));
            }
        }

        return ordered;
    }

    private boolean isRadioQueryIntent(String query, ArrayList<SongItem> radioList) {
        if (query == null || query.trim().isEmpty()) return false;

        String q = query.toLowerCase().trim();

        if (q.contains("fm") || q.contains("اف ام") || q.contains("أف أم") ||
            q.contains("radio") || q.contains("راديو") || q.contains("إذاعة") ||
            q.contains("اذاعة") || q.contains("أثير")) {
            return true;
        }

        if (radioList != null && !radioList.isEmpty()) {
            for (SongItem r : radioList) {
                String title = (r.getTitle() != null) ? r.getTitle().toLowerCase() : "";
                if (!title.isEmpty() && (title.contains(q) || q.contains(title))) {
                    return true;
                }
            }
        }

        return false;
    }

    private String buildCacheKey(String query, boolean isRadioCapsule, String countryCode) {
        return (query == null ? "" : query.toLowerCase()) + "|"
                + isRadioCapsule + "|"
                + (countryCode == null ? "" : countryCode.toLowerCase());
    }

    public void clearCache() {
        if (searchCache != null) searchCache.evictAll();
        clearAllHomeCaches();
    }

    public void clearCacheForQuery(String query) {
        if (query == null || query.isEmpty()) return;
        String cleanQuery = query.trim().toLowerCase();
        if (cleanQuery.isEmpty()) return;

        Map<String, ArrayList<SongItem>> snapshot = searchCache.snapshot();
        for (String key : snapshot.keySet()) {
            if (key.startsWith(cleanQuery + "|") || key.startsWith("yt_only|" + cleanQuery)) {
                searchCache.remove(key);
            }
        }
    }

    public void trimCache() {
        int currentSize = searchCache.size();
        int targetSize = currentSize / 2;
        if (targetSize > 0) {
            Map<String, ArrayList<SongItem>> snapshot = searchCache.snapshot();
            int removed = 0;
            for (String key : snapshot.keySet()) {
                if (removed >= targetSize) break;
                searchCache.remove(key);
                removed++;
            }
        }
    }
}
