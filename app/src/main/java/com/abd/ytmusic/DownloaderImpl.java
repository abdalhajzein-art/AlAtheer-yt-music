package com.abd.ytmusic;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.ConnectionPool;
import okhttp3.Cookie;
import okhttp3.CookieJar;
import okhttp3.Headers;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.RequestBody;

public class DownloaderImpl extends Downloader {

    private static final String TAG = "DownloaderImpl";
    private static final String PREFS_NAME = "newpipe_cookies";
    private static final String KEY_COOKIES = "cookies_json";
    private static final String DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    // ⭐ ثوابت مشتركة: تُبنى مرة واحدة بدل parse/إنشاء جديد مع كل طلب
    private static final MediaType MEDIA_TYPE_JSON = MediaType.parse("application/json; charset=utf-8");
    private static final byte[] EMPTY_BODY = new byte[0];

    private static DownloaderImpl instance;
    private final OkHttpClient client;

    // ⭐⭐ CookieJar دائم — يحفظ cookies + visitor data
    private final SimpleCookieJar cookieJar;

    // ⭐ Context للتخزين الدائم (يُمرَّر من YTMusicApp)
    private static Context appContext;

    private DownloaderImpl(OkHttpClient.Builder builder) {
        // ⭐ CookieJar دائم
        this.cookieJar = new SimpleCookieJar();

        // Connection Pool محسّن (5 اتصالات خاملة لمدة 5 دقائق)
        ConnectionPool connectionPool = new ConnectionPool(5, 5, TimeUnit.MINUTES);

        this.client = builder
                // ⭐ Timeouts متوسطة (توازن بين السرعة والتحمل)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .callTimeout(30, TimeUnit.SECONDS)  // ⭐ حد أقصى عام: فشل أسرع = إعادة محاولة أسرع من المستخرج

                // ⭐ إعادة المحاولة التلقائية عند فشل الاتصال
                .retryOnConnectionFailure(true)

                // ⭐ اتباع الروابط
                .followRedirects(true)
                .followSslRedirects(true)

                // ⭐ Connection Pool
                .connectionPool(connectionPool)

                // ⭐⭐ ربط CookieJar الدائم (يحفظ visitor data + cookies)
                .cookieJar(cookieJar)

                .build();
    }

    // ⭐ synchronized: يمنع إنشاء نسختين OkHttpClient عند أول تهيئة متزامنة
    // (تُنادى مرة واحدة فقط عند الإقلاع — صفر تكلفة بعد ذلك)
    public static synchronized DownloaderImpl init(Context context, OkHttpClient.Builder builder) {
        if (context != null) {
            appContext = context.getApplicationContext();
        }
        if (instance == null) {
            instance = new DownloaderImpl(builder != null ? builder : new OkHttpClient.Builder());
        }
        return instance;
    }

    public static synchronized DownloaderImpl getInstance() {
        if (instance == null) {
            instance = init(null, null);
        }
        return instance;
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐⭐ CookieJar بسيط مع حفظ دائم في SharedPreferences
    // ═══════════════════════════════════════════════════════════

    private static class SimpleCookieJar implements CookieJar {
        private final Map<String, List<Cookie>> memoryStore = new java.util.concurrent.ConcurrentHashMap<>();
        private volatile boolean loadedFromPrefs = false;

        private synchronized void ensureLoaded() {
            if (loadedFromPrefs) return;
            loadedFromPrefs = true;
            loadCookiesFromPrefs();
        }

        private static String cookieKey(Cookie c) {
            return c.name() + "|" + c.domain() + "|" + c.path();
        }

        @Override
        public synchronized void saveFromResponse(HttpUrl url, List<Cookie> cookies) {
            if (cookies == null || cookies.isEmpty()) return;
            ensureLoaded();

            long now = System.currentTimeMillis();
            String host = url.host();
            List<Cookie> existing = memoryStore.get(host);
            Map<String, Cookie> merged = new java.util.LinkedHashMap<>();

            if (existing != null) {
                for (Cookie c : existing) {
                    if (c.expiresAt() > now) {
                        merged.put(cookieKey(c), c);
                    }
                }
            }
            for (Cookie c : cookies) {
                String k = cookieKey(c);
                if (c.expiresAt() > now) {
                    merged.put(k, c);
                } else {
                    merged.remove(k);
                }
            }

            memoryStore.put(host, new ArrayList<>(merged.values()));
            persistCookies();
        }

        @Override
        public synchronized List<Cookie> loadForRequest(HttpUrl url) {
            ensureLoaded();
            List<Cookie> hostCookies = memoryStore.get(url.host());
            if (hostCookies == null || hostCookies.isEmpty()) {
                return new ArrayList<>();
            }
            long now = System.currentTimeMillis();
            List<Cookie> valid = new ArrayList<>();
            boolean removedExpired = false;
            for (Cookie c : hostCookies) {
                if (c.expiresAt() <= now) {
                    removedExpired = true;
                    continue;
                }
                if (c.matches(url)) {
                    valid.add(c);
                }
            }
            if (removedExpired) {
                List<Cookie> kept = new ArrayList<>();
                for (Cookie c : hostCookies) {
                    if (c.expiresAt() > now) kept.add(c);
                }
                memoryStore.put(url.host(), kept);
            }
            return valid;
        }

        private void persistCookies() {
            if (appContext == null) return;
            try {
                SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                StringBuilder sb = new StringBuilder();
                long now = System.currentTimeMillis();

                for (Map.Entry<String, List<Cookie>> entry : memoryStore.entrySet()) {
                    String host = entry.getKey();
                    for (Cookie cookie : entry.getValue()) {
                        if (cookie.expiresAt() <= now) continue;
                        sb.append(host).append("|")
                          .append(cookie.name()).append("|")
                          .append(cookie.value()).append("|")
                          .append(cookie.expiresAt()).append("|")
                          .append(cookie.domain()).append("|")
                          .append(cookie.path()).append("|")
                          .append(cookie.secure() ? "1" : "0").append("|")
                          .append(cookie.httpOnly() ? "1" : "0").append("\n");
                    }
                }
                prefs.edit().putString(KEY_COOKIES, sb.toString()).apply();
            } catch (Exception e) {
                Log.e(TAG, "Failed to persist cookies", e);
            }
        }

        private void loadCookiesFromPrefs() {
            if (appContext == null) return;
            try {
                SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                String data = prefs.getString(KEY_COOKIES, "");
                if (data == null || data.isEmpty()) return;

                long now = System.currentTimeMillis();
                Map<String, Map<String, Cookie>> byHost = new HashMap<>();

                String[] lines = data.split("\n");
                for (String line : lines) {
                    String[] parts = line.split("\\|", -1);
                    if (parts.length < 8) continue;
                    try {
                        String host = parts[0];
                        long expiresAt = Long.parseLong(parts[3]);
                        if (expiresAt <= now) continue;

                        Cookie.Builder cb = new Cookie.Builder()
                                .name(parts[1])
                                .value(parts[2])
                                .domain(parts[4])
                                .path(parts[5])
                                .expiresAt(expiresAt);
                        if ("1".equals(parts[6])) cb.secure();
                        if ("1".equals(parts[7])) cb.httpOnly();

                        Cookie cookie = cb.build();
                        Map<String, Cookie> map = byHost.get(host);
                        if (map == null) {
                            map = new java.util.LinkedHashMap<>();
                            byHost.put(host, map);
                        }
                        map.put(cookieKey(cookie), cookie);
                    } catch (Exception ignored) { }
                }

                for (Map.Entry<String, Map<String, Cookie>> e : byHost.entrySet()) {
                    memoryStore.put(e.getKey(), new ArrayList<>(e.getValue().values()));
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to load cookies", e);
            }
        }
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Execute (لم يتغير)
    // ═══════════════════════════════════════════════════════════

    @Override
    public Response execute(Request request) throws IOException, ReCaptchaException {
        String httpMethod = request.httpMethod();
        String url = request.url();
        Map<String, List<String>> headers = request.headers();
        byte[] dataToSend = request.dataToSend();

        // بناء Headers + كشف وجود User-Agent / Accept-Language / Content-Type
        Headers.Builder headersBuilder = new Headers.Builder();
        boolean hasUserAgent = false;
        boolean hasAcceptLanguage = false;
        String requestContentType = null;

        if (headers != null) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                String headerName = entry.getKey();
                if (headerName == null) continue; // ⭐ حماية من اسم header فارغ

                if ("User-Agent".equalsIgnoreCase(headerName)) {
                    hasUserAgent = true;
                }
                if ("Accept-Language".equalsIgnoreCase(headerName)) {
                    hasAcceptLanguage = true;
                }
                // ⭐ التقاط Content-Type المرسل مع الطلب نفسه (إن وجد)
                if ("Content-Type".equalsIgnoreCase(headerName) && !entry.getValue().isEmpty()) {
                    requestContentType = entry.getValue().get(0);
                }
                for (String headerValue : entry.getValue()) {
                    headersBuilder.add(headerName, headerValue);
                }
            }
        }

        // معالجة POST/PUT/PATCH بشكل صحيح
        RequestBody requestBody = null;
        if ("POST".equalsIgnoreCase(httpMethod)
                || "PUT".equalsIgnoreCase(httpMethod)
                || "PATCH".equalsIgnoreCase(httpMethod)) {

            MediaType mediaType = (requestContentType != null && !requestContentType.isEmpty())
                    ? MediaType.parse(requestContentType)
                    : MEDIA_TYPE_JSON;

            requestBody = (dataToSend != null && dataToSend.length > 0)
                    ? RequestBody.create(dataToSend, mediaType)
                    : RequestBody.create(EMPTY_BODY, mediaType);
        }

        // إضافة User-Agent افتراضي إذا لم يوجد
        if (!hasUserAgent) {
            headersBuilder.add("User-Agent", DEFAULT_USER_AGENT);
        }

        // إضافة Accept-Language افتراضي
        if (!hasAcceptLanguage) {
            headersBuilder.add("Accept-Language", "en-US,en;q=0.9,ar;q=0.8");
        }

        // بناء الطلب
        okhttp3.Request.Builder requestBuilder = new okhttp3.Request.Builder()
                .url(url)
                .headers(headersBuilder.build())
                .method(httpMethod, requestBody);

        // تنفيذ الطلب
        try (okhttp3.Response response = client.newCall(requestBuilder.build()).execute()) {

            int code = response.code();

            // معالجة ReCaptcha (429 و 403)
            if (code == 429) {
                throw new ReCaptchaException("ReCaptcha required (Rate Limited)", url);
            }
            if (code == 403) {
                throw new ReCaptchaException("Access Forbidden - possibly ReCaptcha", url);
            }

            // قراءة جسم الاستجابة بأمان
            String responseBody = "";
            if (response.body() != null) {
                try {
                    responseBody = response.body().string();
                } catch (IOException e) {
                    // تجاهل - قد يكون الجسم فارغاً أو غير قابل للقراءة
                }
            }

            String latestUrl = response.request().url().toString();

            return new Response(
                    code,
                    response.message(),
                    response.headers().toMultimap(),
                    responseBody,
                    latestUrl
            );
        }
    }
}