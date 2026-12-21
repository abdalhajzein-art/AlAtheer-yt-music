package com.abd.ytmusic;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPInputStream;

public class RadioExtractorHelper {

    private static final String TAG = "RadioExtractorHelper";

    private static final String[] API_SERVERS = {
            "https://de1.api.radio-browser.info",
            "https://nl1.api.radio-browser.info",
            "https://at1.api.radio-browser.info"
    };

    private static final int TIMEOUT_MS = 12000;
    private static final int MAX_RESULTS = 100;

    // ⭐ زيادة المهلة + طابور أكبر
    private static final long PARALLEL_TIMEOUT_MS = 9000;

    // ⭐ رفع عدد الخيوط لاستيعاب المهام المتوازية
    private static final ExecutorService executor = Executors.newFixedThreadPool(12);
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());

    private static final Set<String> ARAB_COUNTRY_CODES = new HashSet<>(Arrays.asList(
            "sy", "eg", "sa", "ae", "iq", "jo", "lb", "ps", "kw", "qa",
            "om", "bh", "ye", "dz", "ma", "tn", "ly", "sd", "so", "mr"
    ));

    // ⭐ UA بسيط — بعض الخوادم تحجب UA الفارغ لكن لا تحب الطويل جداً
    private static final String USER_AGENT = "AlAtheer/1.0";

    private static final String[][] PHONETIC_DICTIONARY = {
            {"إف إم", "fm"}, {"اف ام", "fm"}, {"إف ام", "fm"}, {"اف إم", "fm"},
            {"ام", "am"}, {"أم", "am"},
            {"بي بي سي", "bbc"}, {"سي إن إن", "cnn"}, {"إم تي في", "mtv"},
            {"إتش دي", "hd"},
            {"راديو", "radio"}, {"اذاعة", "radio"}, {"إذاعة", "radio"},
            {"بث مباشر", "live"}, {"مباشر", "live"},
            {"قرآن", "quran"}, {"قران", "quran"},
            {"اخبار", "news"}, {"أخبار", "news"},
            {"موسيقى", "music"}, {"رياضة", "sports"},
            {"ثقافة", "culture"}, {"شام", "sham"}, {"فرح", "farah"},
            {"مونت كارلو", "monte carlo"}, {"الجزيرة", "al jazeera"},
            {"العربية", "al arabiya"}, {"صوت", "voice"},
            {"نجوم", "nujoom"}, {"ميغا", "mega"}, {"سوا", "sawa"},
            {"ماريا", "maria"}, {"الشرق", "asharq"}
    };

    public static class CountryItem {
        public String name;
        public String code;
        public int stationCount;
    }

    public interface SearchCallback {
        void onSuccess(ArrayList<SongItem> results);
        void onError(Exception e);
    }

    public interface CountriesCallback {
        void onSuccess(ArrayList<CountryItem> countries);
        void onError(Exception e);
    }

    // ═══════════════════════════════════════════════════════════
    // خرائط الدول
    // ═══════════════════════════════════════════════════════════

    private static String getCountryKeyword(String isoCode) {
        if (isoCode == null || isoCode.isEmpty()) return "";
        switch (isoCode.toLowerCase()) {
            case "sy": return "syria";
            case "eg": return "egypt";
            case "sa": return "saudi";
            case "ae": return "emirates";
            case "iq": return "iraq";
            case "jo": return "jordan";
            case "lb": return "lebanon";
            case "ps": return "palestin";
            case "kw": return "kuwait";
            case "qa": return "qatar";
            case "om": return "oman";
            case "bh": return "bahrain";
            case "ye": return "yemen";
            case "dz": return "algeria";
            case "ma": return "morocco";
            case "tn": return "tunisia";
            case "ly": return "libya";
            case "sd": return "sudan";
            case "so": return "somalia";
            case "mr": return "mauritania";
            default: return isoCode;
        }
    }

    private static String getCountryKeywordArabic(String isoCode) {
        if (isoCode == null || isoCode.isEmpty()) return "";
        switch (isoCode.toLowerCase()) {
            case "sy": return "سوريا";
            case "eg": return "مصر";
            case "sa": return "السعودية";
            case "ae": return "الإمارات";
            case "iq": return "العراق";
            case "jo": return "الأردن";
            case "lb": return "لبنان";
            case "ps": return "فلسطين";
            case "kw": return "الكويت";
            case "qa": return "قطر";
            case "om": return "عمان";
            case "bh": return "البحرين";
            case "ye": return "اليمن";
            case "dz": return "الجزائر";
            case "ma": return "المغرب";
            case "tn": return "تونس";
            case "ly": return "ليبيا";
            case "sd": return "السودان";
            case "so": return "الصومال";
            case "mr": return "موريتانيا";
            default: return "";
        }
    }

    private static boolean matchesCountryName(String countryName, String isoCode) {
        if (countryName == null || countryName.isEmpty()) return true;
        if (isoCode == null || isoCode.isEmpty()) return true;
        String lower = countryName.toLowerCase();
        String keywordEn = getCountryKeyword(isoCode);
        if (!keywordEn.isEmpty() && lower.contains(keywordEn)) return true;
        String keywordAr = getCountryKeywordArabic(isoCode);
        if (!keywordAr.isEmpty() && countryName.contains(keywordAr)) return true;
        return false;
    }

    // ═══════════════════════════════════════════════════════════
    // جلب الدول
    // ═══════════════════════════════════════════════════════════

    public static void fetchCountries(CountriesCallback callback) {
        executor.execute(() -> {
            try {
                ArrayList<CountryItem> arabCountries = new ArrayList<>();
                for (String server : API_SERVERS) {
                    try {
                        String json = httpGet(server + "/json/countries");
                        if (json != null && !json.isEmpty()) {
                            ArrayList<CountryItem> parsed = parseArabCountries(json);
                            if (!parsed.isEmpty()) {
                                arabCountries = parsed;
                                break;
                            }
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "⚠️ Server failed: " + server);
                    }
                }
                Collections.sort(arabCountries, (a, b) -> Integer.compare(b.stationCount, a.stationCount));
                ArrayList<CountryItem> finalCountries = arabCountries;
                mainHandler.post(() -> callback.onSuccess(finalCountries));
            } catch (Exception e) {
                mainHandler.post(() -> callback.onError(e));
            }
        });
    }

    private static ArrayList<CountryItem> parseArabCountries(String jsonResponse) {
        ArrayList<CountryItem> countries = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(jsonResponse);
            for (int i = 0; i < arr.length(); i++) {
                try {
                    JSONObject obj = arr.getJSONObject(i);
                    String name = obj.optString("name", "").trim();
                    String code = obj.optString("iso_3166_1", "").trim().toLowerCase();
                    int count = obj.optInt("stationcount", 0);
                    if (code.isEmpty() || count <= 0 || !ARAB_COUNTRY_CODES.contains(code)) continue;
                    CountryItem item = new CountryItem();
                    item.name = translateCountryName(code, name);
                    item.code = code;
                    item.stationCount = count;
                    countries.add(item);
                } catch (Exception ignored) {}
            }
        } catch (Exception e) {
            Log.e(TAG, "❌ parse countries", e);
        }
        return countries;
    }

    // ═══════════════════════════════════════════════════════════
    // البحث الرئيسي
    // ═══════════════════════════════════════════════════════════

    public static void searchRadio(String query, SearchCallback callback) {
        searchRadio(query, "", callback);
    }

    public static void searchRadio(String query, String countryCode, SearchCallback callback) {
        if (query == null) query = "";
        if (countryCode == null) countryCode = "";

        final String finalQuery = query.trim();
        final String finalCountryCode = normalizeCountryCode(countryCode);

        executor.execute(() -> {
            try {
                if (finalQuery.isEmpty() || finalQuery.equals("arabic")) {
                    ArrayList<SongItem> results = finalCountryCode.isEmpty()
                            ? searchByTagArabic()
                            : searchByCountry(finalCountryCode);
                    mainHandler.post(() -> callback.onSuccess(results));
                    return;
                }

                LinkedHashSet<String> searchTerms = buildSearchTerms(finalQuery);
                ArrayList<SongItem> allResults = new ArrayList<>();
                Set<String> seenUuids = new HashSet<>();

                for (String term : searchTerms) {
                    ArrayList<SongItem> results = searchWithQuery(term, finalCountryCode);
                    for (SongItem song : results) {
                        if (!seenUuids.contains(song.getStationUuid())) {
                            seenUuids.add(song.getStationUuid());
                            allResults.add(song);
                        }
                    }
                    if (allResults.size() >= 30) break;
                }

                if (allResults.isEmpty() && !finalCountryCode.isEmpty()) {
                    allResults = searchByCountry(finalCountryCode);
                }

                ArrayList<SongItem> finalResults = allResults;
                mainHandler.post(() -> callback.onSuccess(finalResults));
            } catch (Exception e) {
                mainHandler.post(() -> callback.onError(e));
            }
        });
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ searchRadioHome — نسخة خاصة للصفحة الرئيسية
    // تجمع كل النتائج من كل المصادر، تُزيل التكرار، وترتبها
    // ⭐ لا تُلغي المهام الأخرى عند أول نجاح (عكس searchRadio العادية)
    // ═══════════════════════════════════════════════════════════

    public static void searchRadioHome(String query, String countryCode, SearchCallback callback) {
        if (query == null) query = "";
        if (countryCode == null) countryCode = "";

        final String finalQuery = query.trim();
        final String finalCountryCode = normalizeCountryCode(countryCode);

        executor.execute(() -> {
            try {
                ArrayList<SongItem> results;
                if (finalQuery.isEmpty() || finalQuery.equals("arabic")) {
                    results = finalCountryCode.isEmpty()
                            ? searchByTagArabic()
                            : searchByCountryAccumulated(finalCountryCode);
                } else {
                    results = searchRadioAccumulated(finalQuery, finalCountryCode);
                }

                ArrayList<SongItem> finalResults = deduplicateByStationUuid(results);
                mainHandler.post(() -> callback.onSuccess(finalResults));
            } catch (Exception e) {
                mainHandler.post(() -> callback.onError(e));
            }
        });
    }

    /**
     * ⭐ يجمع كل النتائج من كل المصطلحات والاستعلامات (بدون إلغاء)
     */
    private static ArrayList<SongItem> searchRadioAccumulated(String query, String countryCode) {
        LinkedHashSet<String> searchTerms = buildSearchTerms(query);
        if (!query.isEmpty() && !searchTerms.contains(query.toLowerCase())) {
            searchTerms.add(query.toLowerCase());
        }

        ArrayList<SongItem> allResults = new ArrayList<>();
        Set<String> seenUuids = new HashSet<>();

        // 1️⃣ ابحث بكل مصطلح + الدولة
        for (String term : searchTerms) {
            ArrayList<SongItem> results = searchWithQuery(term, countryCode);
            for (SongItem song : results) {
                String uuid = song.getStationUuid();
                if (uuid != null && !uuid.isEmpty() && !seenUuids.contains(uuid)) {
                    seenUuids.add(uuid);
                    allResults.add(song);
                }
            }
        }

        // 2️⃣ أضف نتائج الدولة الكاملة (كل الإذاعات السورية المتاحة)
        if (!countryCode.isEmpty()) {
            ArrayList<SongItem> countryResults = searchByCountryAccumulated(countryCode);
            for (SongItem song : countryResults) {
                String uuid = song.getStationUuid();
                if (uuid != null && !uuid.isEmpty() && !seenUuids.contains(uuid)) {
                    seenUuids.add(uuid);
                    allResults.add(song);
                }
            }
        }

        Log.d(TAG, "🌟 Accumulated (query+country): " + allResults.size() + " unique stations");
        return allResults;
    }

    /**
     * ⭐ يجمع كل النتائج من كل المصادر المتاحة للدولة (بدون found flag)
     */
    private static ArrayList<SongItem> searchByCountryAccumulated(String countryCode) {
        if (countryCode == null || countryCode.isEmpty()) return new ArrayList<>();

        Log.d(TAG, "🚀 Country search (accumulated): " + countryCode);

        final ArrayList<SongItem> results = new ArrayList<>();
        final CountDownLatch latch = new CountDownLatch(5); // 5 مراحل

        String lower = countryCode.toLowerCase();
        String keywordEn = getCountryKeyword(countryCode);
        String keywordAr = getCountryKeywordArabic(countryCode);

        // ⭐ المرحلة 1: countrycode بدون hidebroken (الأوسع)
        executor.execute(() -> {
            try {
                for (String server : API_SERVERS) {
                    try {
                        String url = server + "/json/stations/search?limit=" + MAX_RESULTS
                                + "&order=clicktrend&reverse=true"
                                + "&countrycode=" + URLEncoder.encode(lower, "UTF-8");
                        String json = httpGet(url);
                        if (json != null && !json.isEmpty()) {
                            ArrayList<SongItem> r = parseStations(json, "");
                            synchronized (results) { results.addAll(r); }
                        }
                    } catch (Exception ignored) {}
                }
            } finally { latch.countDown(); }
        });

        // ⭐ المرحلة 2: countrycode + hidebroken=true
        executor.execute(() -> {
            try {
                for (String server : API_SERVERS) {
                    try {
                        String url = server + "/json/stations/search?limit=" + MAX_RESULTS
                                + "&order=clicktrend&reverse=true&hidebroken=true"
                                + "&countrycode=" + URLEncoder.encode(lower, "UTF-8");
                        String json = httpGet(url);
                        if (json != null && !json.isEmpty()) {
                            ArrayList<SongItem> r = parseStations(json, "");
                            synchronized (results) { results.addAll(r); }
                        }
                    } catch (Exception ignored) {}
                }
            } finally { latch.countDown(); }
        });

        // ⭐ المرحلة 3: country=keyword EN
        if (!keywordEn.isEmpty()) {
            executor.execute(() -> {
                try {
                    for (String server : API_SERVERS) {
                        try {
                            String url = server + "/json/stations/search?limit=" + MAX_RESULTS
                                    + "&order=clicktrend&reverse=true"
                                    + "&country=" + URLEncoder.encode(keywordEn, "UTF-8");
                            String json = httpGet(url);
                            if (json != null && !json.isEmpty()) {
                                ArrayList<SongItem> r = parseStations(json, "");
                                synchronized (results) { results.addAll(r); }
                            }
                        } catch (Exception ignored) {}
                    }
                } finally { latch.countDown(); }
            });
        } else {
            latch.countDown();
        }

        // ⭐ المرحلة 4: country=keyword AR
        if (!keywordAr.isEmpty()) {
            executor.execute(() -> {
                try {
                    for (String server : API_SERVERS) {
                        try {
                            String url = server + "/json/stations/search?limit=" + MAX_RESULTS
                                    + "&order=clicktrend&reverse=true"
                                    + "&country=" + URLEncoder.encode(keywordAr, "UTF-8");
                            String json = httpGet(url);
                            if (json != null && !json.isEmpty()) {
                                ArrayList<SongItem> r = parseStations(json, "");
                                synchronized (results) { results.addAll(r); }
                            }
                        } catch (Exception ignored) {}
                    }
                } finally { latch.countDown(); }
            });
        } else {
            latch.countDown();
        }

        // ⭐ المرحلة 5: tag=arabic + الدولة كفلتر
        executor.execute(() -> {
            try {
                for (String server : API_SERVERS) {
                    try {
                        String url = server + "/json/stations/search?limit=" + MAX_RESULTS
                                + "&order=clicktrend&reverse=true&tag=arabic"
                                + "&countrycode=" + URLEncoder.encode(lower, "UTF-8");
                        String json = httpGet(url);
                        if (json != null && !json.isEmpty()) {
                            ArrayList<SongItem> r = parseStations(json, "");
                            synchronized (results) { results.addAll(r); }
                        }
                    } catch (Exception ignored) {}
                }
            } finally { latch.countDown(); }
        });

        try {
            latch.await(PARALLEL_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {}

        Log.d(TAG, "✅ Country search done (accumulated): " + results.size() + " (before dedupe)");
        return results;
    }

    /**
     * ⭐ إزالة التكرار على أساس stationUuid
     * لو uuid فارغ، نستخدم videoId أو streamUrl كبديل
     */
    private static ArrayList<SongItem> deduplicateByStationUuid(ArrayList<SongItem> input) {
        if (input == null || input.isEmpty()) return new ArrayList<>();

        LinkedHashSet<String> seenKeys = new LinkedHashSet<>();
        ArrayList<SongItem> output = new ArrayList<>();

        for (SongItem song : input) {
            if (song == null) continue;

            String key = song.getStationUuid();
            if (key == null || key.isEmpty()) {
                key = song.getVideoId();
            }
            if (key == null || key.isEmpty()) {
                key = song.getAudioUrl();
            }
            if (key == null || key.isEmpty()) continue;

            if (seenKeys.contains(key)) continue;

            seenKeys.add(key);
            output.add(song);
        }

        Log.d(TAG, "🧹 Dedupe: " + input.size() + " → " + output.size());
        return output;
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ searchByCountry — النسخة القديمة (Fallback للبحث العادي)
    // ═══════════════════════════════════════════════════════════

    private static ArrayList<SongItem> searchByCountry(String countryCode) {
        if (countryCode == null || countryCode.isEmpty()) return new ArrayList<>();

        Log.d(TAG, "🚀 Country search: " + countryCode);

        final ArrayList<SongItem> results = new ArrayList<>();
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean found = new AtomicBoolean(false);

        String lower = countryCode.toLowerCase();
        String keywordEn = getCountryKeyword(countryCode);
        String keywordAr = getCountryKeywordArabic(countryCode);

        ArrayList<Runnable> tasks = new ArrayList<>();

        for (String server : API_SERVERS) {
            final String srv = server;
            tasks.add(() -> trySearch(srv, "countrycode", lower,
                    /* hidebroken */ false, /* order */ "clicktrend",
                    results, latch, found));
        }

        for (String server : API_SERVERS) {
            final String srv = server;
            tasks.add(() -> trySearch(srv, "countrycode", lower,
                    /* hidebroken */ true, /* order */ "clicktrend",
                    results, latch, found));
        }

        if (!keywordEn.isEmpty()) {
            for (String server : API_SERVERS) {
                final String srv = server;
                tasks.add(() -> trySearch(srv, "country", keywordEn,
                        false, "clicktrend",
                        results, latch, found));
            }
        }

        if (!keywordAr.isEmpty()) {
            for (String server : API_SERVERS) {
                final String srv = server;
                tasks.add(() -> trySearch(srv, "country", keywordAr,
                        false, "clicktrend",
                        results, latch, found));
            }
        }

        for (String server : API_SERVERS) {
            final String srv = server;
            tasks.add(() -> trySearchTag(srv, false, results, latch, found));
        }

        Log.d(TAG, "🚀 Launching " + tasks.size() + " parallel tasks");
        for (Runnable task : tasks) {
            executor.execute(task);
        }

        try {
            latch.await(PARALLEL_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {}

        Log.d(TAG, "✅ Country search done: " + results.size() + " results");
        return results;
    }

    // ⭐ مهمة بحث محسّنة
    private static void trySearch(String server, String param, String value,
                                   boolean hidebroken, String order,
                                   ArrayList<SongItem> results,
                                   CountDownLatch latch,
                                   AtomicBoolean found) {
        if (found.get()) return;

        try {
            StringBuilder url = new StringBuilder(server)
                    .append("/json/stations/search?limit=").append(MAX_RESULTS)
                    .append("&order=").append(order)
                    .append("&reverse=true");

            if (hidebroken) url.append("&hidebroken=true");

            url.append("&").append(param).append("=")
               .append(URLEncoder.encode(value, "UTF-8"));

            String json = httpGet(url.toString());

            if (json != null && !json.isEmpty() && !found.get()) {
                ArrayList<SongItem> r = parseStations(json, "");
                if (!r.isEmpty()) {
                    synchronized (results) {
                        if (results.isEmpty()) {
                            results.addAll(r);
                            found.set(true);
                            latch.countDown();
                            Log.d(TAG, "🎯 SUCCESS: " + r.size() + " from " + param + "=" + value
                                    + " (hidebroken=" + hidebroken + ")");
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "⚠️ " + param + "=" + value + " @ " + server + ": " + e.getMessage());
        }
    }

    private static void trySearchTag(String server, boolean hidebroken,
                                      ArrayList<SongItem> results,
                                      CountDownLatch latch,
                                      AtomicBoolean found) {
        if (found.get()) return;
        try {
            String url = server + "/json/stations/search?limit=" + MAX_RESULTS
                    + "&order=clicktrend&reverse=true&tag=arabic"
                    + (hidebroken ? "&hidebroken=true" : "");
            String json = httpGet(url);
            if (json != null && !json.isEmpty() && !found.get()) {
                ArrayList<SongItem> r = parseStations(json, "");
                if (!r.isEmpty()) {
                    synchronized (results) {
                        if (results.isEmpty()) {
                            results.addAll(r);
                            found.set(true);
                            latch.countDown();
                            Log.d(TAG, "🎯 SUCCESS tag=arabic: " + r.size());
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "⚠️ tag=arabic @ " + server + ": " + e.getMessage());
        }
    }

    // ═══════════════════════════════════════════════════════════
    // بحث بالاسم
    // ═══════════════════════════════════════════════════════════

    private static ArrayList<SongItem> searchWithQuery(String query, String countryCode) {
        ArrayList<SongItem> results = new ArrayList<>();

        for (String server : API_SERVERS) {
            try {
                String url = buildSearchUrl(server, query, countryCode, false, false);
                String json = httpGet(url);
                if (json != null && !json.isEmpty()) {
                    results = parseStations(json, "");
                    if (!results.isEmpty()) return results;
                }
            } catch (Exception ignored) {}

            try {
                String url = buildSearchUrl(server, query, countryCode, true, false);
                String json = httpGet(url);
                if (json != null && !json.isEmpty()) {
                    results = parseStations(json, "");
                    if (!results.isEmpty()) return results;
                }
            } catch (Exception ignored) {}

            try {
                String url = buildSearchUrl(server, query, countryCode, false, true);
                String json = httpGet(url);
                if (json != null && !json.isEmpty()) {
                    results = parseStations(json, "");
                    if (!results.isEmpty()) return results;
                }
            } catch (Exception ignored) {}
        }

        return results;
    }

    private static ArrayList<SongItem> searchByTagArabic() {
        ArrayList<SongItem> results = new ArrayList<>();

        for (boolean hidebroken : new boolean[]{false, true}) {
            for (String server : API_SERVERS) {
                try {
                    String url = server + "/json/stations/search?limit=" + MAX_RESULTS
                            + "&order=clicktrend&reverse=true&tag=arabic"
                            + (hidebroken ? "&hidebroken=true" : "");
                    String json = httpGet(url);
                    if (json != null && !json.isEmpty()) {
                        results = parseStations(json, "");
                        if (!results.isEmpty()) return results;
                    }
                } catch (Exception ignored) {}
            }
        }
        return results;
    }

    // ═══════════════════════════════════════════════════════════
    // بناء الاستعلامات الذكية
    // ═══════════════════════════════════════════════════════════

    private static LinkedHashSet<String> buildSearchTerms(String originalQuery) {
        LinkedHashSet<String> terms = new LinkedHashSet<>();
        String cleaned = cleanQuery(originalQuery);
        if (!cleaned.isEmpty() && !cleaned.equals("arabic")) terms.add(cleaned);

        String dictionaryQuery = applyDictionary(cleaned);
        if (!dictionaryQuery.equals(cleaned) && !dictionaryQuery.isEmpty()) {
            terms.add(dictionaryQuery);
        }

        String phonetic = arabicToLatin(originalQuery);
        if (!phonetic.isEmpty() && !phonetic.equals(cleaned)) {
            terms.add(phonetic);
            String[] words = phonetic.split("\\s+");
            if (words.length > 1) {
                for (String w : words) if (w.length() >= 3) terms.add(w);
            }
        }

        if (!containsArabic(originalQuery)) {
            String[] words = originalQuery.split("\\s+");
            if (words.length > 1) {
                for (String w : words) if (w.length() >= 3) terms.add(w);
            }
        }

        terms.remove("");
        return terms;
    }

    private static String applyDictionary(String query) {
        if (query == null || query.isEmpty()) return query;
        String remaining = query.toLowerCase().trim();
        String[][] sortedDict = PHONETIC_DICTIONARY.clone();
        Arrays.sort(sortedDict, (a, b) -> Integer.compare(b[0].length(), a[0].length()));
        for (String[] pair : sortedDict) {
            if (remaining.contains(pair[0].toLowerCase())) {
                remaining = remaining.replace(pair[0].toLowerCase(), " " + pair[1] + " ");
            }
        }
        return remaining.trim().replaceAll("\\s+", " ");
    }

    private static String arabicToLatin(String arabic) {
        if (arabic == null || arabic.isEmpty()) return "";
        String normalized = Normalizer.normalize(arabic, Normalizer.Form.NFD);
        normalized = normalized.replaceAll("\\p{M}", "");
        normalized = normalized.replace("أ", "ا").replace("إ", "ا")
                .replace("آ", "ا").replace("ى", "ي").replace("ة", "ه");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < normalized.length(); i++) {
            switch (normalized.charAt(i)) {
                case 'ا': sb.append('a'); break;
                case 'ب': sb.append('b'); break;
                case 'ت': sb.append('t'); break;
                case 'ث': sb.append("th"); break;
                case 'ج': sb.append('j'); break;
                case 'ح': sb.append('h'); break;
                case 'خ': sb.append("kh"); break;
                case 'د': sb.append('d'); break;
                case 'ذ': sb.append("dh"); break;
                case 'ر': sb.append('r'); break;
                case 'ز': sb.append('z'); break;
                case 'س': sb.append('s'); break;
                case 'ش': sb.append("sh"); break;
                case 'ص': sb.append('s'); break;
                case 'ض': sb.append('d'); break;
                case 'ط': sb.append('t'); break;
                case 'ظ': sb.append('z'); break;
                case 'ع': sb.append('a'); break;
                case 'غ': sb.append("gh"); break;
                case 'ف': sb.append('f'); break;
                case 'ق': sb.append('q'); break;
                case 'ك': sb.append('k'); break;
                case 'ل': sb.append('l'); break;
                case 'م': sb.append('m'); break;
                case 'ن': sb.append('n'); break;
                case 'ه': sb.append('h'); break;
                case 'و': sb.append('w'); break;
                case 'ي': sb.append('y'); break;
                case ' ': sb.append(' '); break;
                default:
                    char c = normalized.charAt(i);
                    if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) {
                        sb.append(c);
                    }
                    break;
            }
        }
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    private static boolean containsArabic(String text) {
        if (text == null) return false;
        for (char c : text.toCharArray()) {
            if (Character.UnicodeBlock.of(c) == Character.UnicodeBlock.ARABIC) return true;
        }
        return false;
    }

    private static String normalizeCountryCode(String input) {
        if (input == null || input.isEmpty()) return "";
        String lower = input.trim().toLowerCase();
        if (lower.length() == 2) return lower;
        switch (lower) {
            case "syria": return "sy";
            case "egypt": return "eg";
            case "saudi arabia": return "sa";
            case "united arab emirates": case "uae": return "ae";
            case "iraq": return "iq";
            case "jordan": return "jo";
            case "lebanon": return "lb";
            case "palestine": return "ps";
            case "kuwait": return "kw";
            case "qatar": return "qa";
            case "oman": return "om";
            case "bahrain": return "bh";
            case "yemen": return "ye";
            case "algeria": return "dz";
            case "morocco": return "ma";
            case "tunisia": return "tn";
            case "libya": return "ly";
            case "sudan": return "sd";
            case "somalia": return "so";
            case "mauritania": return "mr";
            default: return lower;
        }
    }

    private static String buildSearchUrl(String baseUrl, String query, String countryCode,
                                          boolean searchByTag, boolean hidebroken) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append(baseUrl).append("/json/stations/search");
        sb.append("?limit=").append(MAX_RESULTS);
        if (hidebroken) sb.append("&hidebroken=true");
        sb.append("&order=clicktrend&reverse=true");

        if (!countryCode.isEmpty()) {
            sb.append("&countrycode=").append(URLEncoder.encode(countryCode, "UTF-8"));
        }

        if (!query.isEmpty() && !query.equals("arabic")) {
            if (searchByTag) {
                sb.append("&tag=").append(URLEncoder.encode(query, "UTF-8"));
            } else {
                sb.append("&name=").append(URLEncoder.encode(query, "UTF-8"));
            }
        }
        return sb.toString();
    }

    // ═══════════════════════════════════════════════════════════
    // parseStations
    // ═══════════════════════════════════════════════════════════

    private static ArrayList<SongItem> parseStations(String jsonResponse, String expectedCountryCode) {
        ArrayList<SongItem> results = new ArrayList<>();
        int totalParsed = 0, filteredOut = 0;

        try {
            JSONArray stations = new JSONArray(jsonResponse);
            for (int i = 0; i < stations.length(); i++) {
                try {
                    JSONObject station = stations.getJSONObject(i);
                    String stationUuid = station.optString("stationuuid", "");
                    String name = station.optString("name", "").trim();
                    String streamUrl = station.optString("url_resolved", "").trim();
                    if (streamUrl.isEmpty()) streamUrl = station.optString("url", "").trim();

                    String favicon = station.optString("favicon", "").trim();
                    String country = station.optString("country", "").trim();
                    String countryCode = station.optString("countrycode", "").trim().toLowerCase();
                    int bitrate = station.optInt("bitrate", 0);
                    String tags = station.optString("tags", "").trim();

                    if (streamUrl.isEmpty() || name.isEmpty()) continue;
                    totalParsed++;

                    if (expectedCountryCode != null && !expectedCountryCode.isEmpty()) {
                        String expected = expectedCountryCode.toLowerCase();
                        boolean matches = countryCode.equals(expected)
                                || countryCode.isEmpty()
                                || matchesCountryName(country, expected);
                        if (!matches) { filteredOut++; continue; }
                    }

                    if (favicon.equalsIgnoreCase("null") || !favicon.startsWith("http")) favicon = "";

                    String bitrateStr = bitrate > 0 ? bitrate + " kbps" : "";
                    String channelInfo = !country.isEmpty() ? country : "إذاعة راديو";

                    SongItem song = new SongItem(stationUuid, name, channelInfo, favicon,
                            "مباشر", streamUrl, true, SongItem.SOURCE_RADIO);
                    song.setStationUuid(stationUuid);
                    song.setRadioBitrate(bitrateStr);
                    song.setRadioCountry(country);
                    song.setRadioTags(tags);
                    results.add(song);
                } catch (Exception ignored) {}
            }
            Log.d(TAG, "📊 Parsed: " + totalParsed + ", Filtered: " + filteredOut + ", Kept: " + results.size());
        } catch (Exception e) {
            Log.e(TAG, "❌ parseStations", e);
        }
        return results;
    }

    private static String cleanQuery(String query) {
        if (query == null || query.isEmpty()) return "";
        String clean = query.toLowerCase()
                .replace("راديو", "").replace("radio", "")
                .replace("بث مباشر", "").replace("live", "")
                .replace("إذاعة", "").replace("اذاعة", "")
                .replace("قناة", "").trim();
        if (clean.isEmpty()) clean = "arabic";
        return clean;
    }

    private static String translateCountryName(String code, String defaultName) {
        if (code == null || code.isEmpty()) return defaultName;
        switch (code.toLowerCase()) {
            case "sy": return "سوريا 🇸🇾";
            case "eg": return "مصر 🇪🇬";
            case "sa": return "السعودية 🇸🇦";
            case "ae": return "الإمارات 🇦🇪";
            case "iq": return "العراق 🇮🇶";
            case "jo": return "الأردن 🇯🇴";
            case "lb": return "لبنان 🇱🇧";
            case "ps": return "فلسطين 🇵🇸";
            case "kw": return "الكويت 🇰🇼";
            case "qa": return "قطر 🇶🇦";
            case "om": return "عُمان 🇴🇲";
            case "bh": return "البحرين 🇧🇭";
            case "ye": return "اليمن 🇾🇪";
            case "dz": return "الجزائر 🇩🇿";
            case "ma": return "المغرب 🇲🇦";
            case "tn": return "تونس 🇹🇳";
            case "ly": return "ليبيا 🇱🇾";
            case "sd": return "السودان 🇸🇩";
            case "so": return "الصومال 🇸🇴";
            case "mr": return "موريتانيا 🇲🇷";
            default: return defaultName;
        }
    }

    // ═══════════════════════════════════════════════════════════
    // httpGet
    // ═══════════════════════════════════════════════════════════

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = null;
        BufferedReader reader = null;

        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Accept-Encoding", "gzip");
            conn.connect();

            int code = conn.getResponseCode();
            if (code != 200) {
                throw new Exception("HTTP " + code);
            }

            InputStream inputStream = conn.getInputStream();
            String encoding = conn.getContentEncoding();
            if (encoding != null && encoding.toLowerCase().contains("gzip")) {
                inputStream = new GZIPInputStream(inputStream);
            }

            reader = new BufferedReader(new InputStreamReader(inputStream, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            return sb.toString();

        } finally {
            try { if (reader != null) reader.close(); } catch (Exception ignored) {}
            if (conn != null) conn.disconnect();
        }
    }
}