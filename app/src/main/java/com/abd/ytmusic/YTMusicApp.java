package com.abd.ytmusic;

import android.app.Application;
import android.util.Log;

public class YTMusicApp extends Application {

    private static final String TAG = "YTMusicApp";

    @Override
    public void onCreate() {
        super.onCreate();

        // ⭐ تهيئة DownloaderImpl مع Context (لحفظ cookies + visitor data بشكل دائم)
        try {
            DownloaderImpl.init(this, null);
            Log.d(TAG, "✅ DownloaderImpl initialized with context");
        } catch (Throwable e) {
            Log.e(TAG, "❌ Failed to initialize DownloaderImpl", e);
        }

        // ⭐ تهيئة NewPipeExtractor بعد تهيئة Downloader
        try {
            YouTubeExtractorHelper.init();
            Log.d(TAG, "✅ NewPipeExtractor initialized at app start");
        } catch (Throwable e) {
            Log.e(TAG, "❌ Failed to initialize NewPipeExtractor", e);
        }
    }
}