package com.abd.ytmusic;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.LruCache;
import android.widget.Toast;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;

public class MusicService extends Service implements AudioManager.OnAudioFocusChangeListener {

    private static final String TAG = "MusicService";
    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final int AUDIO_URL_CACHE_SIZE = 30;
    private static final long BUFFER_TIMEOUT_MS = 20000;
    private static final int TIME_UPDATER_INTERVAL_MS = 1500;

    private static final int MAX_ERROR_RETRIES = 2;
    private static final int MAX_RADIO_RECONNECTS = 10;
    private static final int MAX_TIMEOUT_SKIPS = 2;
    private static final float DUCK_VOLUME = 0.2f;

    private static final int MIN_BUFFER_MS = 30000;
    private static final int MAX_BUFFER_MS = 120000;
    private static final int BUFFER_FOR_PLAYBACK_MS = 5000;
    private static final int BUFFER_AFTER_REBUFFER_MS = 10000;

    private static final int HTTP_CONNECT_TIMEOUT_MS = 30000;
    private static final int HTTP_READ_TIMEOUT_MS = 60000;

    private ExoPlayer exoPlayer;
    private MediaSession mediaSession;
    private AudioManager audioManager;
    private AudioFocusRequest audioFocusRequest;
    private boolean hasAudioFocus = false;

    private String songTitle = "";
    private String songArtist = "";
    private String thumbUrl = "";
    private Bitmap songBitmap = null;
    private boolean isPlaying = false;
    private boolean isPrepared = false;
    private boolean resumeOnFocusGain = false;

    private boolean isCurrentSongLive = false;
    private boolean currentSongIsRadio = false;

    private boolean isRequestingMix = false;
    private int seekToPositionOnPrepared = -1;
    // تحضير متوقف: ضيف غرفة يجهّز المقطع صامتاً حتى يعلن المضيف التشغيل
    private volatile boolean pendingStartPaused = false;

    // ── فشل التشغيل لضيف الغرفة: لا تقديم محلي إطلاقاً ──
    /** آخر مدخل استخراج قيد المحاولة (videoId أو رابط) لإعادة المحاولة على نفس الأغنية */
    private volatile String currentExtractionInput = null;
    private int guestSongRetryCount = 0;
    /** رابط المضيف كخيار أخير إذا فشل الاستخراج المحلي عند الضيف (روابط googlevideo مقيدة بـIP المضيف غالباً) */
    public static volatile String roomHostAudioUrlFallback = null;

    private Handler handler;
    private Runnable timeUpdater;
    private Runnable bufferTimeoutRunnable;
    private boolean isUpdaterRunning = false;
    private final java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newFixedThreadPool(2);

    private int errorRetryCount = 0;
    private volatile long playbackGeneration = 0;
    private int radioReconnectCount = 0;
    private int timeoutSkipCount = 0;
    private boolean isDucking = false;

    private String lastRadioUrl = null;
    private String lastThumbUrl = null;

    private boolean pendingIntentsBuilt = false;
    private boolean isForegroundActive = false;
    private PendingIntent piContent, piPlay, piPause, piNext, piPrev, piDelete;

    public static ArrayList<SongItem> playlist = new ArrayList<>();
    public static ArrayList<SongItem> userQueue = new ArrayList<>();

    public static ArrayList<String> playlistTitles = new ArrayList<>();
    public static ArrayList<String> playlistArtists = new ArrayList<>();
    public static ArrayList<String> playlistUrls = new ArrayList<>();
    public static ArrayList<String> playlistThumbs = new ArrayList<>();

    public static String currentTitle = "";
    public static String currentArtist = "";
    public static String currentThumb = "";
    public static boolean isPlayingStatic = false;
    public static boolean isCurrentSongLiveStatic = false;
    public static boolean isCurrentSongRadioStatic = false;
    public static boolean isPreparedStatic = false;

    public static SongItem currentSongStatic = null;
    public static float currentPlaybackSpeed = 1.0f;
    private static volatile int audioSessionIdStatic = -1;
    private static volatile long currentPositionStatic = 0L;
    private static volatile long durationStatic = 0L;

    public static int getAudioSessionIdStatic() { return audioSessionIdStatic; }
    public static long getCurrentPositionStatic() { return currentPositionStatic; }
    public static long getDurationStatic() { return durationStatic; }

    public static int playbackStateStatic = Player.STATE_IDLE;

    private int currentIndex = -1;

    private static final LruCache<String, String> audioUrlCache =
        new LruCache<String, String>(AUDIO_URL_CACHE_SIZE) {
            @Override
            protected int sizeOf(String key, String value) {
                return 1;
            }
        };

    private final ConcurrentHashMap<String, Boolean> preloadingUrls = new ConcurrentHashMap<>();
    private boolean nextPreloaded = false;
    private static final int PRELOAD_TRIGGER_MS = 15000;

    private static final String CHANNEL_ID = "yt_music_interactive_channel";
    private static final int NOTIFICATION_ID = 1001;

    public static final String ACTION_PLAY = "com.abd.ytmusic.PLAY";
    public static final String ACTION_PAUSE = "com.abd.ytmusic.PAUSE";
    public static final String ACTION_STOP = "com.abd.ytmusic.STOP";
    public static final String ACTION_NEXT = "com.abd.ytmusic.NEXT";
    public static final String ACTION_PREV = "com.abd.ytmusic.PREV";
    public static final String ACTION_SEEK = "com.abd.ytmusic.SEEK";
    public static final String ACTION_ADD_TO_QUEUE = "com.abd.ytmusic.ADD_TO_QUEUE";
    public static final String ACTION_GET_STATE = "com.abd.ytmusic.GET_STATE";
    public static final String ACTION_SET_SPEED = "com.abd.ytmusic.SET_SPEED";

    public static final String BROADCAST_UPDATE = "com.abd.ytmusic.UPDATE";
    public static final String BROADCAST_STOPPED = "com.abd.ytmusic.STOPPED";
    public static final String BROADCAST_SONG_CHANGED = "com.abd.ytmusic.SONG_CHANGED";
    public static final String BROADCAST_STATE_CHANGED = "com.abd.ytmusic.STATE_CHANGED";
    public static final String BROADCAST_REQUEST_MIX = "com.abd.ytmusic.REQUEST_MIX";
    public static final String BROADCAST_LIVE_STATE = "com.abd.ytmusic.LIVE_STATE";

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();

        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        handler = new Handler(Looper.getMainLooper());

        Log.d(TAG, "Service created");
        initializeExoPlayer();

        timeUpdater = new Runnable() {
            @Override
            public void run() {
                if (exoPlayer != null && isPlaying && isPrepared) {
                    try {
                        if (currentSongIsRadio) {
                            sendTimeUpdateBroadcast(0, 0);
                        } else {
                            int current = (int) exoPlayer.getCurrentPosition();
                            int total = (int) exoPlayer.getDuration();

                            if (total <= 0) {
                                isCurrentSongLive = true;
                                isCurrentSongLiveStatic = true;
                                sendTimeUpdateBroadcast(current, 0);
                            } else {
                                isCurrentSongLive = false;
                                isCurrentSongLiveStatic = false;
                                sendTimeUpdateBroadcast(current, total);

                                if (!nextPreloaded && total - current < PRELOAD_TRIGGER_MS) {
                                    nextPreloaded = true;
                                    triggerNextPreload();
                                }
                            }
                        }
                    } catch (Exception ignored) {}
                    handler.postDelayed(this, TIME_UPDATER_INTERVAL_MS);
                } else {
                    isUpdaterRunning = false;
                }
            }
        };

        bufferTimeoutRunnable = () -> {
            if (isPrepared || exoPlayer == null) return;

            Log.e(TAG, "⏰ Buffer timeout! Playback didn't start within " + BUFFER_TIMEOUT_MS + "ms");

            if (currentSongIsRadio) {
                if (lastRadioUrl != null && radioReconnectCount < MAX_RADIO_RECONNECTS) {
                    radioReconnectCount++;
                    long delay = Math.min(2000L * radioReconnectCount, 8000L);
                    Log.d(TAG, "📻 Radio reconnect on timeout (" + radioReconnectCount
                            + "/" + MAX_RADIO_RECONNECTS + ") in " + delay + "ms");
                    handler.postDelayed(() -> playMusic(lastRadioUrl), delay);
                } else {
                    Log.e(TAG, "📻 Radio giving up after " + radioReconnectCount + " attempts");
                    sendStateBroadcast(false);
                }
                return;
            }

            // ضيف الغرفة: مهلة التخزين المؤقت لا تقدّم أغنية محلية — إعادة محاولة/توقف
            if (RoomSyncManager.get().isInRoom() && !RoomSyncManager.get().isHost()) {
                handler.post(() -> handleSongPlaybackFailure("مهلة تخزين مؤقت"));
                return;
            }

            if (timeoutSkipCount < MAX_TIMEOUT_SKIPS && currentIndex < playlistUrls.size() - 1) {
                timeoutSkipCount++;
                currentIndex++;
                playFromPlaylist();
            } else {
                Log.w(TAG, "⏹️ Stopping auto-skip (network down?)");
                sendStateBroadcast(false);
            }
        };

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            mediaSession = new MediaSession(this, "YTMusicInteractiveSession");
            mediaSession.setCallback(new MediaSession.Callback() {
                @Override public void onPlay() {
                    // ضيف الاستماع فقط: أزرار الإشعار/السماعة/شاشة القفل لا تتحكم محلياً
                    if (roomGuestLocked()) { roomGuestToast("أنت في وضع الاستماع فقط — التحكم مع المضيف"); return; }
                    resumeMusic();
                }
                @Override public void onPause() {
                    if (roomGuestLocked()) { roomGuestToast("أنت في وضع الاستماع فقط — التحكم مع المضيف"); return; }
                    pauseMusic();
                }
                @Override public void onSkipToNext() { playNext(); }   // محمية داخل playNext
                @Override public void onSkipToPrevious() { playPrevious(); } // محمية داخل playPrevious
                @Override public void onSeekTo(long pos) {
                    if (roomGuestLocked()) return;
                    if (exoPlayer != null && isPrepared && !isCurrentSongLive && !currentSongIsRadio) {
                        try {
                            exoPlayer.seekTo(pos);
                            updateMediaSessionState(isPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED);
                            sendTimeUpdateBroadcast((int) pos, (int) exoPlayer.getDuration());
                            // تمرير من الإشعار/السماعة عند المضيف: انشر فوراً للغرفة
                            maybePublishHostState(null, pos);
                        } catch (Exception ignored) {}
                    }
                }
            });
            mediaSession.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            mediaSession.setActive(true);
        }
    }

    private void initializeExoPlayer() {
        try {
            DefaultHttpDataSource.Factory httpFactory =
                new DefaultHttpDataSource.Factory()
                    .setUserAgent(USER_AGENT)
                    .setConnectTimeoutMs(HTTP_CONNECT_TIMEOUT_MS)
                    .setReadTimeoutMs(HTTP_READ_TIMEOUT_MS)
                    .setAllowCrossProtocolRedirects(true);

            MediaSource.Factory mediaSourceFactory =
                new DefaultMediaSourceFactory(httpFactory);

            DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                            MIN_BUFFER_MS,
                            MAX_BUFFER_MS,
                            BUFFER_FOR_PLAYBACK_MS,
                            BUFFER_AFTER_REBUFFER_MS
                    )
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build();

            exoPlayer = new ExoPlayer.Builder(this)
                    .setMediaSourceFactory(mediaSourceFactory)
                    .setLoadControl(loadControl)
                    .build();
            exoPlayer.setHandleAudioBecomingNoisy(true);

            try {
                androidx.media3.common.AudioAttributes audioAttributes =
                        new androidx.media3.common.AudioAttributes.Builder()
                                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC)
                                .build();
                exoPlayer.setAudioAttributes(audioAttributes, false);
            } catch (Throwable t) {
                Log.w(TAG, "⚠️ AudioAttributes setup skipped");
            }

            try {
                boolean hasWakeLockPerm = androidx.core.content.ContextCompat.checkSelfPermission(
                        this, android.Manifest.permission.WAKE_LOCK)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED;
                if (hasWakeLockPerm) {
                    exoPlayer.setWakeMode(androidx.media3.common.C.WAKE_MODE_NETWORK);
                }
            } catch (Throwable t) {}

            try {
                audioSessionIdStatic = exoPlayer.getAudioSessionId();
                AudioEffectsManager.get(this).attachToSession(audioSessionIdStatic);
            } catch (Throwable ignored) {}

            exoPlayer.addListener(new Player.Listener() {
                @Override
                public void onPlaybackStateChanged(int playbackState) {
                    playbackStateStatic = playbackState;

                    switch (playbackState) {
                        case Player.STATE_BUFFERING:
                            isPrepared = false;
                            isPreparedStatic = false;
                            handler.removeCallbacks(bufferTimeoutRunnable);
                            handler.postDelayed(bufferTimeoutRunnable, BUFFER_TIMEOUT_MS);
                            break;

                        case Player.STATE_READY:
                            isPrepared = true;
                            isPreparedStatic = true;
                            handler.removeCallbacks(bufferTimeoutRunnable);

                            errorRetryCount = 0;
                            radioReconnectCount = 0;
                            timeoutSkipCount = 0;

                            long duration = exoPlayer.getDuration();
                            if (currentSongIsRadio) {
                                isCurrentSongLive = true;
                                isCurrentSongLiveStatic = true;
                            } else {
                                isCurrentSongLive = (duration <= 0 || duration == androidx.media3.common.C.TIME_UNSET);
                                isCurrentSongLiveStatic = isCurrentSongLive;
                            }
                            notifyLiveStateChanged();

                            if (exoPlayer.getPlayWhenReady()) {
                                isPlaying = true;
                                isPlayingStatic = true;
                                updateMediaSessionState(PlaybackState.STATE_PLAYING);
                                showNotification(songTitle, true);
                                sendStateBroadcast(true);
                                startProgressUpdater();
                                if (!isCurrentSongLive && !currentSongIsRadio) {
                                    preloadUpcomingSongs();
                                }
                            }
                            break;

                        case Player.STATE_ENDED:
                            isPlaying = false;
                            isPlayingStatic = false;
                            isPrepared = false;
                            isPreparedStatic = false;
                            stopProgressUpdater();
                            handler.removeCallbacks(bufferTimeoutRunnable);
                            nextPreloaded = false;
                            if (AudioEffectsManager.get(MusicService.this).isStopAfterCurrentTrack()) {
                                AudioEffectsManager.get(MusicService.this).setStopAfterCurrentTrack(false);
                                if (exoPlayer != null) {
                                    try { exoPlayer.seekTo(0); exoPlayer.pause(); } catch (Exception ignored) {}
                                }
                                sendStateBroadcast(false);
                                updateMediaSessionState(PlaybackState.STATE_PAUSED);
                                showNotification(songTitle, false);
                            } else if (RoomSyncManager.get().isInRoom() && !RoomSyncManager.get().isHost()) {
                                // الضيف لا يقدّم الأغنية تلقائياً — يتبع قائمة المضيف عبر
                                // حالة الغرفة (كان التقديم المحلي يعزف أغنية مختلفة عن
                                // أغنية المضيف ثم "يصححها" اللاحق: وميض ولوب)
                                sendStateBroadcast(false);
                                updateMediaSessionState(PlaybackState.STATE_PAUSED);
                                showNotification(songTitle, false);
                            } else {
                                handler.postDelayed(() -> playNext(), 200);
                            }
                            break;

                        case Player.STATE_IDLE:
                            isPrepared = false;
                            isPreparedStatic = false;
                            handler.removeCallbacks(bufferTimeoutRunnable);
                            break;
                    }
                }

                @Override
                public void onIsPlayingChanged(boolean playing) {
                    isPlaying = playing;
                    isPlayingStatic = playing;
                    sendStateBroadcast(playing);
                    if (playing) startProgressUpdater();
                    else stopProgressUpdater();
                }

                @Override
                public void onPlayerError(PlaybackException error) {
                    Log.e(TAG, "❌ ExoPlayer Error: " + error.getMessage(), error);
                    playbackStateStatic = Player.STATE_IDLE;
                    isPrepared = false;
                    isPreparedStatic = false;
                    isPlaying = false;
                    isPlayingStatic = false;
                    stopProgressUpdater();
                    handler.removeCallbacks(bufferTimeoutRunnable);
                    sendStateBroadcast(false);

                    final long errGen = playbackGeneration;
                    if (currentSongIsRadio) {
                        if (lastRadioUrl != null && radioReconnectCount < MAX_RADIO_RECONNECTS) {
                            radioReconnectCount++;
                            long delay = Math.min(2000L * radioReconnectCount, 8000L);
                            final String retryUrl = lastRadioUrl;
                            handler.postDelayed(() -> {
                                if (errGen == playbackGeneration) playMusic(retryUrl);
                            }, delay);
                        } else {
                            Log.e(TAG, "📻 Radio reconnect failed after " + radioReconnectCount + " attempts");
                        }
                        return;
                    }

                    String currentUrl = (playlistUrls.size() > 0 && currentIndex >= 0) ? playlistUrls.get(currentIndex) : null;
                    // ضيف الغرفة: خطأ المشغل لا يقدّم أغنية محلية — إعادة محاولة على نفس الأغنية
                    if (RoomSyncManager.get().isInRoom() && !RoomSyncManager.get().isHost()) {
                        handler.post(() -> handleSongPlaybackFailure("خطأ مشغل"));
                        return;
                    }
                    if (errorRetryCount < MAX_ERROR_RETRIES && currentUrl != null) {
                        errorRetryCount++;
                        audioUrlCache.remove(currentUrl);
                        handler.postDelayed(() -> {
                            if (errGen == playbackGeneration) playMusic(currentUrl);
                        }, 1500);
                        return;
                    }

                    errorRetryCount = 0;
                    handler.postDelayed(() -> {
                        if (errGen == playbackGeneration) playNext();
                    }, 1000);
                }
            });

        } catch (Exception e) {
            Log.e(TAG, "❌ Failed to init ExoPlayer", e);
        }
    }

    private boolean isLocalPath(String path) {
        if (path == null) return false;
        return path.startsWith("/") || path.startsWith("file://");
    }

    private void startProgressUpdater() {
        if (!isUpdaterRunning) {
            isUpdaterRunning = true;
            handler.removeCallbacks(timeUpdater);
            handler.post(timeUpdater);
        }
    }

    private void stopProgressUpdater() {
        isUpdaterRunning = false;
        if (handler != null) handler.removeCallbacks(timeUpdater);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "مشغل موسيقى تفاعلي",
                    NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private void sendTimeUpdateBroadcast(int current, int total) {
        currentPositionStatic = Math.max(0L, current);
        durationStatic = Math.max(0L, total);
        Intent intent = new Intent(BROADCAST_UPDATE);
        intent.setPackage(getPackageName());
        intent.putExtra("current", current);
        intent.putExtra("total", total);
        intent.putExtra("is_live", isCurrentSongLive);
        sendBroadcast(intent);
    }

    private void notifyLiveStateChanged() {
        Intent intent = new Intent(BROADCAST_LIVE_STATE);
        intent.setPackage(getPackageName());
        intent.putExtra("is_live", isCurrentSongLive);
        sendBroadcast(intent);
    }

    private void resetProgressUI() {
        isPrepared = false;
        isPreparedStatic = false;
        stopProgressUpdater();
        sendTimeUpdateBroadcast(0, 0);
    }

    private void broadcastCurrentState() {
        if (songTitle == null || songTitle.isEmpty()) return;

        Intent songIntent = new Intent(BROADCAST_SONG_CHANGED);
        songIntent.setPackage(getPackageName());
        songIntent.putExtra("title", songTitle);
        songIntent.putExtra("artist", songArtist);
        songIntent.putExtra("thumb", thumbUrl);
        songIntent.putExtra("is_live", isCurrentSongLive);
        sendBroadcast(songIntent);

        sendStateBroadcast(isPlaying);
        notifyLiveStateChanged();

        if (isPrepared && exoPlayer != null) {
            if (currentSongIsRadio || isCurrentSongLive) {
                sendTimeUpdateBroadcast(0, 0);
            } else {
                int current = (int) exoPlayer.getCurrentPosition();
                int total = (int) exoPlayer.getDuration();
                sendTimeUpdateBroadcast(current, total);
            }
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
            isForegroundActive = false;
            stopSelf();
            return START_NOT_STICKY;
        }

        boolean hasSong = (songTitle != null && !songTitle.isEmpty()) || isPrepared;
        if (hasSong) {
            showNotification(songTitle, isPlaying);
        }

        if (intent.getAction() != null) {
            switch (intent.getAction()) {
                case ACTION_GET_STATE:
                    broadcastCurrentState();
                    return START_NOT_STICKY;

                case ACTION_ADD_TO_QUEUE:
                    SongItem queueSong = intent.getParcelableExtra("song_item");
                    if (queueSong != null) {
                        if (userQueue == null) userQueue = new ArrayList<>();
                        userQueue.add(queueSong);
                    }
                    return START_NOT_STICKY;

                case ACTION_PLAY:
                    // ضيف بوضع الاستماع فقط: تجاهل فعل المستخدم (الإشعار/الأزرار)
                    // إلا إن كان صادراً من محرك مزامنة الغرفة نفسه
                    if (roomGuestLocked() && !intent.getBooleanExtra("room_sync", false)) {
                        roomGuestToast("أنت في وضع الاستماع فقط — التحكم مع المضيف");
                        break;
                    }
                    resumeMusic();
                    break;
                case ACTION_PAUSE:
                    if (roomGuestLocked() && !intent.getBooleanExtra("room_sync", false)) {
                        roomGuestToast("أنت في وضع الاستماع فقط — التحكم مع المضيف");
                        break;
                    }
                    pauseMusic();
                    break;
                case ACTION_STOP:
                    // إطفاء المضيف: انشر الإيقاف للغرفة قبل موت الخدمة —
                    // كان الإطفاء لا يصل للضيوف إطلاقاً فبقوا عازفين للأبد
                    try {
                        if (RoomSyncManager.get().isInRoom() && RoomSyncManager.get().isHost()) {
                            RoomSyncManager.get().publishHostPlaybackStopped();
                        }
                    } catch (Exception ignored) {}
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
                    isForegroundActive = false;
                    stopSelf();
                    break;
                case ACTION_NEXT: playNext(); break;
                case ACTION_PREV: playPrevious(); break;
                case ACTION_SEEK:
                    if (roomGuestLocked() && !intent.getBooleanExtra("room_sync", false)) {
                        roomGuestToast("أنت في وضع الاستماع فقط — التحكم مع المضيف");
                        break;
                    }
                    int seekPos = intent.getIntExtra("position", 0);
                    if (exoPlayer != null && isPrepared && !isCurrentSongLive && !currentSongIsRadio) {
                        try {
                            exoPlayer.seekTo(seekPos);
                            updateMediaSessionState(isPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED);
                            sendTimeUpdateBroadcast(seekPos, (int) exoPlayer.getDuration());
                        } catch (Exception ignored) {}
                    }
                    break;
                case ACTION_SET_SPEED:
                    float speed = intent.getFloatExtra("speed", 1.0f);
                    currentPlaybackSpeed = Math.max(0.5f, Math.min(2.5f, speed));
                    if (exoPlayer != null) {
                        try {
                            exoPlayer.setPlaybackSpeed(currentPlaybackSpeed);
                        } catch (Exception ignored) {}
                    }
                    break;
            }
            return START_STICKY;
        }

        ArrayList<SongItem> parcelableList = intent.getParcelableArrayListExtra("playlist_songs");
        boolean fromUserQueue = intent.getBooleanExtra("from_user_queue", false);
        boolean fromMix = intent.getBooleanExtra("from_mix", false);

        if (!fromUserQueue || fromMix) {
            if (parcelableList != null && !parcelableList.isEmpty()) {
                playlist = parcelableList;
                syncLegacyLists();
                if (fromMix) isRequestingMix = false;
            }
        }

        int passedIndex = intent.getIntExtra("currentIndex", intent.getIntExtra("index", -1));
        SongItem singleSong = intent.getParcelableExtra("song_item");
        String url = intent.getStringExtra("url");

        int targetPosition = intent.getIntExtra("target_position", -1);
        if (targetPosition > 0) seekToPositionOnPrepared = targetPosition;
        // الضيف يستقبل أغنية المضيف بوضع "جهّز متوقفاً" (start_paused)
        if (intent.getBooleanExtra("start_paused", false)) pendingStartPaused = true;

        if (fromUserQueue && singleSong != null) {
            songTitle = singleSong.getTitle();
            songArtist = singleSong.getChannel();
            thumbUrl = singleSong.getThumbnailUrl();
            isCurrentSongLive = singleSong.isLive();
            currentSongIsRadio = singleSong.isRadio();
            isCurrentSongLiveStatic = isCurrentSongLive;
            isCurrentSongRadioStatic = currentSongIsRadio;

            url = (singleSong.getAudioUrl() != null && !singleSong.getAudioUrl().isEmpty())
                    ? singleSong.getAudioUrl() : singleSong.getVideoId();

            if (userQueue != null) {
                for (int i = userQueue.size() - 1; i >= 0; i--) {
                    String queueId = userQueue.get(i).getVideoId();
                    if (queueId != null && queueId.equals(singleSong.getVideoId())) {
                        userQueue.remove(i);
                        break;
                    }
                }
            }
            currentIndex = -1;
            if (url != null && !url.isEmpty()) {
                startPlayingSong(url, songTitle, songArtist, thumbUrl, singleSong);
            }
            return START_STICKY;
        }

        if (passedIndex >= 0 && passedIndex < playlistUrls.size()) currentIndex = passedIndex;

        if (singleSong != null) {
            songTitle = singleSong.getTitle();
            songArtist = singleSong.getChannel();
            thumbUrl = singleSong.getThumbnailUrl();
            isCurrentSongLive = singleSong.isLive();
            currentSongIsRadio = singleSong.isRadio();
            isCurrentSongLiveStatic = isCurrentSongLive;
            isCurrentSongRadioStatic = currentSongIsRadio;
            url = (singleSong.getAudioUrl() != null && !singleSong.getAudioUrl().isEmpty())
                    ? singleSong.getAudioUrl() : singleSong.getVideoId();
        } else {
            if (intent.hasExtra("title") && intent.getStringExtra("title") != null) {
                songTitle = intent.getStringExtra("title");
            } else if (currentIndex >= 0 && currentIndex < playlistTitles.size()) {
                songTitle = playlistTitles.get(currentIndex);
            }

            if (intent.hasExtra("channel") && intent.getStringExtra("channel") != null) {
                songArtist = intent.getStringExtra("channel");
            } else if (currentIndex >= 0 && currentIndex < playlistArtists.size()) {
                songArtist = playlistArtists.get(currentIndex);
            }

            if (intent.hasExtra("thumb") && intent.getStringExtra("thumb") != null) {
                thumbUrl = intent.getStringExtra("thumb");
            } else if (currentIndex >= 0 && currentIndex < playlistThumbs.size()) {
                thumbUrl = playlistThumbs.get(currentIndex);
            }

            if (currentIndex >= 0 && currentIndex < playlist.size()) {
                SongItem item = playlist.get(currentIndex);
                isCurrentSongLive = item.isLive();
                currentSongIsRadio = item.isRadio();
                isCurrentSongLiveStatic = isCurrentSongLive;
                isCurrentSongRadioStatic = currentSongIsRadio;
            }
        }

        if (url != null && !url.isEmpty()) {
            startPlayingSong(url, songTitle, songArtist, thumbUrl, singleSong);
        }
        return START_STICKY;
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ بوابة ضيف الغرفة بوضع الاستماع فقط — لا تحكم محلي إطلاقاً
    // ═══════════════════════════════════════════════════════════

    /** هل هذا الجهاز ضيف في غرفة بلا صلاحية تحكم؟ (يغطي الأزرار والإشعار وجميع المسارات) */
    private boolean roomGuestLocked() {
        try {
            return RoomSyncManager.get().isInRoom()
                    && !RoomSyncManager.get().isHost()
                    && !RoomSyncManager.get().canControlPlayback();
        } catch (Exception e) {
            return false;
        }
    }

    private void roomGuestToast(String msg) {
        handler.post(() -> {
            try { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show(); } catch (Exception ignored) {}
        });
    }

    /**
     * معالجة فشل تحميل/تشغيل أغنية:
     * - المستقل/المضيف: التقدم للأغنية التالية كما كان.
     * - ضيف الغرفة: لا تقديم محلي إطلاقاً (كان التقديم يعزف أغنية مختلفة عن
     *   المضيف ثم يبقى الطرفان متباعدين) — أعد المحاولة على نفس الأغنية،
     *   ثم جرّب رابط المضيف كخيار أخير، ثم اثبت متوقفاً على نفس الأغنية.
     */
    private void handleSongPlaybackFailure(String phase) {
        boolean guest = false;
        try {
            guest = RoomSyncManager.get().isInRoom() && !RoomSyncManager.get().isHost();
        } catch (Exception ignored) {}
        if (!guest) {
            sendStateBroadcast(false);
            final String failedVideoId = (currentSongStatic != null) ? currentSongStatic.getVideoId() : "";
            handler.postDelayed(() -> playNext(), 1000);
            // إن لم يقدّم playNext لأغنية تالية (قائمة فارغة/منتهية) انشر
            // الإيقاف — وإلا يبقى الضيوف معلقين بانتظار إعلان لا يأتي أبداً
            final long gen = playbackGeneration;
            handler.postDelayed(() -> {
                if (gen == playbackGeneration && !isPlayingStatic && !isPlaying
                        && currentSongStatic != null && failedVideoId != null
                        && failedVideoId.equals(currentSongStatic.getVideoId())) {
                    try {
                        if (RoomSyncManager.get().isInRoom() && RoomSyncManager.get().isHost()) {
                            RoomSyncManager.get().publishStateNow(null, Boolean.FALSE, null);
                        }
                    } catch (Exception ignored) {}
                }
            }, 2800L);
            return;
        }
        String input = currentExtractionInput;
        if (guestSongRetryCount < 2 && input != null && !input.isEmpty()) {
            guestSongRetryCount++;
            audioUrlCache.remove(input); // استخراج طازج لا نسخة فاشلة مخزنة
            final long gen = playbackGeneration;
            Log.w(TAG, "⏳ ضيف الغرفة: إعادة محاولة (" + guestSongRetryCount + "/2) للأغنية نفسها — " + phase);
            handler.postDelayed(() -> {
                if (gen == playbackGeneration) playMusic(input);
            }, 1200);
            return;
        }
        String fb = roomHostAudioUrlFallback;
        if (fb != null && !fb.isEmpty()) {
            roomHostAudioUrlFallback = null;
            final long gen = playbackGeneration;
            Log.w(TAG, "🔗 ضيف الغرفة: محاولة أخيرة برابط المضيف مباشرة");
            handler.postDelayed(() -> {
                if (gen == playbackGeneration) startExoPlayback(fb);
            }, 800);
            return;
        }
        Log.e(TAG, "⛔ ضيف الغرفة: تعذر تشغيل الأغنية — يبقى متوقفاً عليها متابعاً للمضيف");
        sendStateBroadcast(false);
        roomGuestToast("تعذر تشغيل هذه الأغنية عندك — تابع الاستماع مع المضيف");
        // بلاغ بروتوكولي للمضيف: "لا أستطيع تشغيل هذه الأغنية إطلاقاً" —
        // المضيف يقرر التخطي الجماعي فلا يبقى الطرفان على تجربتين مختلفتين
        try {
            String failedId = (currentSongStatic != null) ? currentSongStatic.getVideoId() : input;
            RoomSyncManager.get().reportGuestSongFailed(failedId);
        } catch (Exception ignored) {}
    }

    private void startPlayingSong(String url, String title, String artist, String thumb, SongItem songItem) {
        playbackGeneration++;
        resetProgressUI();
        nextPreloaded = false;
        guestSongRetryCount = 0; // أغنية جديدة: صفّر عدّاد إعادة المحاولة
        currentExtractionInput = null;

        if (thumb == null || !thumb.equals(lastThumbUrl)) {
            songBitmap = null;
        }

        currentSongStatic = songItem;

        final String finalUrl = url;
        final String finalTitle = title;
        final String finalArtist = artist;
        final String finalThumb = thumb;

        currentTitle = finalTitle;
        currentArtist = finalArtist;
        currentThumb = finalThumb;

        if (currentSongIsRadio) lastRadioUrl = finalUrl;

        updateMediaSessionState(PlaybackState.STATE_BUFFERING);
        showNotification(finalTitle, true);

        Intent songIntent = new Intent(BROADCAST_SONG_CHANGED);
        songIntent.setPackage(getPackageName());
        songIntent.putExtra("title", finalTitle);
        songIntent.putExtra("artist", finalArtist);
        songIntent.putExtra("thumb", finalThumb);
        songIntent.putExtra("is_live", isCurrentSongLive);
        sendBroadcast(songIntent);

        sendStateBroadcast(true);

        playMusic(finalUrl);

        loadNotificationArtAsync(finalThumb, finalTitle);
    }

    private void syncLegacyLists() {
        playlistTitles.clear();
        playlistArtists.clear();
        playlistUrls.clear();
        playlistThumbs.clear();
        for (SongItem item : playlist) {
            playlistTitles.add(item.getTitle());
            playlistArtists.add(item.getChannel());
            String path = (item.getAudioUrl() != null && !item.getAudioUrl().isEmpty())
                    ? item.getAudioUrl() : item.getVideoId();
            playlistUrls.add(path);
            playlistThumbs.add(item.getThumbnailUrl());
        }
    }

    private boolean requestAudioFocus() {
        if (audioManager == null) return false;
        if (hasAudioFocus) return true;

        int res;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioAttributes playbackAttributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            audioFocusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(playbackAttributes)
                    .setAcceptsDelayedFocusGain(true)
                    .setOnAudioFocusChangeListener(this)
                    .build();
            res = audioManager.requestAudioFocus(audioFocusRequest);
        } else {
            res = audioManager.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        }

        hasAudioFocus = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED);
        return hasAudioFocus;
    }

    private void abandonAudioFocus() {
        if (audioManager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioFocusRequest != null) {
            audioManager.abandonAudioFocusRequest(audioFocusRequest);
        } else {
            audioManager.abandonAudioFocus(this);
        }
        hasAudioFocus = false;
    }

    @Override
    public void onAudioFocusChange(int focusChange) {
        switch (focusChange) {
            case AudioManager.AUDIOFOCUS_LOSS:
                isDucking = false;
                if (isPlaying) { resumeOnFocusGain = false; pauseMusic(); }
                hasAudioFocus = false;
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                isDucking = false;
                if (isPlaying) { resumeOnFocusGain = true; pauseMusic(); }
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                if (isPlaying && exoPlayer != null) {
                    try { exoPlayer.setVolume(DUCK_VOLUME); isDucking = true; } catch (Exception ignored) {}
                }
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                hasAudioFocus = true;
                if (exoPlayer != null) {
                    try { exoPlayer.setVolume(1.0f); } catch (Exception ignored) {}
                }
                isDucking = false;
                if (resumeOnFocusGain) { resumeOnFocusGain = false; resumeMusic(); }
                break;
        }
    }

    private Bitmap loadThumbnailBitmap(String pathOrUrl, int reqWidth, int reqHeight) {
        if (pathOrUrl == null || pathOrUrl.isEmpty() || pathOrUrl.equalsIgnoreCase("null")) return null;

        if (isLocalPath(pathOrUrl)) {
            try {
                File file = new File(pathOrUrl);
                if (file.exists()) {
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(file.getAbsolutePath(), options);
                    options.inSampleSize = calculateInSampleSize(options, reqWidth, reqHeight);
                    options.inJustDecodeBounds = false;
                    options.inPreferredConfig = Bitmap.Config.RGB_565;
                    return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
                }
            } catch (Exception ignored) {}
            return null;
        }

        HttpURLConnection connection = null;
        InputStream input = null;
        try {
            if (!pathOrUrl.startsWith("http://") && !pathOrUrl.startsWith("https://")) return null;

            URL url = new URL(pathOrUrl);
            connection = (HttpURLConnection) url.openConnection();
            connection.setDoInput(true);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.connect();

            if (connection.getResponseCode() != 200) return null;

            input = connection.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int bytesRead;
            while ((bytesRead = input.read(buffer)) != -1) bos.write(buffer, 0, bytesRead);
            byte[] imageBytes = bos.toByteArray();

            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.length, options);
            options.inSampleSize = calculateInSampleSize(options, reqWidth, reqHeight);
            options.inJustDecodeBounds = false;
            options.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.length, options);
        } catch (Exception e) {
            return null;
        } finally {
            try { if (input != null) input.close(); } catch (Exception ignored) {}
            if (connection != null) connection.disconnect();
        }
    }

    private int calculateInSampleSize(BitmapFactory.Options options, int reqWidth, int reqHeight) {
        final int height = options.outHeight;
        final int width = options.outWidth;
        int inSampleSize = 1;
        if (height > reqHeight || width > reqWidth) {
            final int halfHeight = height / 2;
            final int halfWidth = width / 2;
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2;
            }
        }
        return inSampleSize;
    }

    private boolean isDirectStreamUrl(String url) {
        if (url == null) return false;
        if (isLocalPath(url)) return true;

        String lower = url.toLowerCase();
        return lower.contains("googlevideo.com")
                || lower.contains(".m3u8")
                || lower.contains(".mpd")
                || lower.contains("/hls")
                || lower.contains("manifest.googlevideo.com")
                || lower.contains(".mp3")
                || lower.contains(".m4a")
                || lower.contains(".aac")
                || lower.contains(".ogg");
    }

    private void playMusic(final String inputUrlOrId) {
        try {
            currentExtractionInput = inputUrlOrId; // لإعادة المحاولة على نفس الأغنية عند الفشل

            if (!requestAudioFocus()) {
                Log.w(TAG, "⚠️ Audio focus request failed");
            }

            isPrepared = false;
            isPreparedStatic = false;
            stopProgressUpdater();
            handler.removeCallbacks(bufferTimeoutRunnable);

            if (exoPlayer == null) initializeExoPlayer();
            if (exoPlayer == null) {
                sendStateBroadcast(false);
                return;
            }

            exoPlayer.stop();
            exoPlayer.clearMediaItems();

            if (currentSongIsRadio) {
                startExoPlayback(inputUrlOrId);
                return;
            }

            if (isDirectStreamUrl(inputUrlOrId)) {
                startExoPlayback(inputUrlOrId);
            } else {
                String cachedUrl = audioUrlCache.get(inputUrlOrId);
                if (cachedUrl != null) {
                    startExoPlayback(cachedUrl);
                    return;
                }

                YouTubeExtractorHelper.getAudioUrl(inputUrlOrId, new YouTubeExtractorHelper.ExtractorCallback() {
                    @Override
                    public void onSuccess(String extractedAudioUrl) {
                        if (extractedAudioUrl != null && !extractedAudioUrl.isEmpty()) {
                            audioUrlCache.put(inputUrlOrId, extractedAudioUrl);
                            handler.post(() -> startExoPlayback(extractedAudioUrl));
                        } else {
                            // استخراج فاشل صامت: كان يمرّر null فيسكت التطبيق بلا معالجة
                            handler.post(() -> handleSongPlaybackFailure("استخراج فارغ"));
                        }
                    }

                    @Override
                    public void onError(Exception e) {
                        handler.post(() -> handleSongPlaybackFailure("فشل الاستخراج"));
                    }
                });
            }
        } catch (Exception e) {
            Log.e(TAG, "playMusic failed", e);
        }
    }

    private void startExoPlayback(String url) {
        try {
            if (url == null || url.isEmpty()) {
                handleSongPlaybackFailure("رابط فارغ");
                return;
            }

            Log.e(TAG, "▶️ startExoPlayback: " + url.substring(0, Math.min(100, url.length())));

            isDucking = false;
            try { exoPlayer.setVolume(1.0f); } catch (Exception ignored) {}

            MediaItem mediaItem;
            String lower = url.toLowerCase();

            if (lower.contains(".m3u8") || lower.contains("/hls")) {
                mediaItem = new MediaItem.Builder()
                        .setUri(url)
                        .setMimeType(MimeTypes.APPLICATION_M3U8)
                        .build();
            } else if (lower.contains(".mpd") || lower.contains("manifest.googlevideo.com")) {
                mediaItem = new MediaItem.Builder()
                        .setUri(url)
                        .setMimeType(MimeTypes.APPLICATION_MPD)
                        .build();
            } else if (isLocalPath(url)) {
                String filePath = url;
                if (filePath.startsWith("file://")) {
                    filePath = filePath.substring(7);
                }
                android.net.Uri fileUri = android.net.Uri.fromFile(new File(filePath));
                MediaItem.Builder b = new MediaItem.Builder().setUri(fileUri);

                if (lower.endsWith(".m4a") || lower.endsWith(".mp4")) {
                    b.setMimeType(MimeTypes.AUDIO_MP4);
                } else if (lower.endsWith(".mp3")) {
                    b.setMimeType(MimeTypes.AUDIO_MPEG);
                } else if (lower.endsWith(".aac")) {
                    b.setMimeType(MimeTypes.AUDIO_AAC);
                } else if (lower.endsWith(".ogg")) {
                    b.setMimeType(MimeTypes.AUDIO_OGG);
                }

                mediaItem = b.build();
                Log.e(TAG, "🎵 Local file URI: " + fileUri);
            } else if (currentSongIsRadio) {
                mediaItem = new MediaItem.Builder()
                        .setUri(url)
                        .setMimeType(MimeTypes.AUDIO_MPEG)
                        .build();
            } else {
                mediaItem = MediaItem.fromUri(url);
            }

            exoPlayer.setMediaItem(mediaItem);

            if (seekToPositionOnPrepared > 0 && !currentSongIsRadio) {
                exoPlayer.seekTo(seekToPositionOnPrepared);
                seekToPositionOnPrepared = -1;
            }

            // تحضير متوقف للضيف في الغرفة: يجهّز المقطع ويبقى صامتاً حتى يعلن
            // المضيف التشغيل — كذلك كانت setPlayWhenReady(true) الدائمة تجعل
            // أغنية الضيف تسبق صوت المضيف رغم إيقافه المؤقت
            boolean playWhenReadyNow = !pendingStartPaused;
            pendingStartPaused = false;
            exoPlayer.setPlayWhenReady(playWhenReadyNow);
            exoPlayer.prepare();

            handler.removeCallbacks(bufferTimeoutRunnable);
            handler.postDelayed(bufferTimeoutRunnable, BUFFER_TIMEOUT_MS);

        } catch (Exception e) {
            Log.e(TAG, "startExoPlayback error", e);
        }
    }

    private void triggerNextPreload() {
        int nextIndex = currentIndex + 1;

        if (userQueue != null && !userQueue.isEmpty()) {
            preloadSong(userQueue.get(0));
            return;
        }

        if (nextIndex < playlistUrls.size()) {
            String nextUrl = playlistUrls.get(nextIndex);
            SongItem nextSong = (nextIndex < playlist.size()) ? playlist.get(nextIndex) : null;
            if (nextSong != null) {
                preloadSong(nextSong);
            } else if (nextUrl != null) {
                preloadUrl(nextUrl);
            }
        }
    }

    private void preloadUpcomingSongs() {
        if (currentIndex < 0) return;

        for (int i = 1; i <= 2; i++) {
            int idx = currentIndex + i;
            if (idx < playlist.size()) {
                SongItem song = playlist.get(idx);
                if (song != null && !song.isLive() && !song.isRadio()) {
                    preloadSong(song);
                }
            }
        }
    }

    private void preloadSong(SongItem song) {
        if (song == null || song.isLive() || song.isRadio()) return;

        final String videoId = song.getVideoId();
        if (videoId == null || videoId.isEmpty()) return;

        if (audioUrlCache.get(videoId) != null) return;
        if (preloadingUrls.containsKey(videoId)) return;

        preloadingUrls.put(videoId, true);

        executor.execute(() -> {
            try {
                YouTubeExtractorHelper.getAudioUrl(videoId, new YouTubeExtractorHelper.ExtractorCallback() {
                    @Override
                    public void onSuccess(String extractedAudioUrl) {
                        if (extractedAudioUrl != null && !extractedAudioUrl.isEmpty()) {
                            audioUrlCache.put(videoId, extractedAudioUrl);
                        }
                        preloadingUrls.remove(videoId);
                    }

                    @Override
                    public void onError(Exception e) {
                        preloadingUrls.remove(videoId);
                    }
                });
            } catch (Exception e) {
                preloadingUrls.remove(videoId);
            }
        });
    }

    private void preloadUrl(String url) {
        if (url == null || url.isEmpty()) return;
        if (audioUrlCache.get(url) != null) return;
        if (preloadingUrls.containsKey(url)) return;

        preloadingUrls.put(url, true);

        executor.execute(() -> {
            try {
                YouTubeExtractorHelper.getAudioUrl(url, new YouTubeExtractorHelper.ExtractorCallback() {
                    @Override
                    public void onSuccess(String extractedAudioUrl) {
                        if (extractedAudioUrl != null && !extractedAudioUrl.isEmpty()) {
                            audioUrlCache.put(url, extractedAudioUrl);
                        }
                        preloadingUrls.remove(url);
                    }

                    @Override
                    public void onError(Exception e) {
                        preloadingUrls.remove(url);
                    }
                });
            } catch (Exception e) {
                preloadingUrls.remove(url);
            }
        });
    }

    /** المضيف غيّر التشغيل من داخل الخدمة (إشعار/سماعة/شاشة قفل): انشر
     *  فوراً — كان ينتظر نبضة القلب التالية (حتى 6 ث) فيتأخر الضيف. */
    private void maybePublishHostState(Boolean playing, Long pos) {
        try {
            if (RoomSyncManager.get().isInRoom() && RoomSyncManager.get().isHost()) {
                RoomSyncManager.get().publishStateNow(null, playing, pos);
            }
        } catch (Exception ignored) {}
    }

    private void pauseMusic() {
        try {
            if (exoPlayer != null && exoPlayer.isPlaying()) {
                exoPlayer.pause();
                isPlaying = false;
                isPlayingStatic = false;
                stopProgressUpdater();
                updateMediaSessionState(PlaybackState.STATE_PAUSED);
                showNotification(songTitle, false);
                sendStateBroadcast(false);
                maybePublishHostState(Boolean.FALSE, null);
            }
        } catch (Exception ignored) {}
    }

    private void resumeMusic() {
        try {
            if (exoPlayer != null && !exoPlayer.isPlaying()) {
                if (requestAudioFocus()) {
                    try { exoPlayer.setVolume(1.0f); } catch (Exception ignored) {}
                    isDucking = false;

                    errorRetryCount = 0;
                    radioReconnectCount = 0;
                    timeoutSkipCount = 0;

                    exoPlayer.play();
                    isPlaying = true;
                    isPlayingStatic = true;
                    startProgressUpdater();
                    updateMediaSessionState(PlaybackState.STATE_PLAYING);
                    showNotification(songTitle, true);
                    sendStateBroadcast(true);
                    maybePublishHostState(Boolean.TRUE, null);
                }
            }
        } catch (Exception ignored) {}
    }

    private void sendStateBroadcast(boolean playing) {
        Intent intent = new Intent(BROADCAST_STATE_CHANGED);
        intent.setPackage(getPackageName());
        intent.putExtra("playing", playing);
        sendBroadcast(intent);
    }

    private void playNext() {
        // ضيف بوضع الاستماع فقط: التقديم قرار المضيف وحده (يغطي الأزرار
        // والإشعار وأزرار الوسائط ومسارات الفشل/المهلات معاً)
        if (roomGuestLocked()) {
            roomGuestToast("أنت في وضع الاستماع فقط — التحكم مع المضيف");
            return;
        }
        nextPreloaded = false;

        if (userQueue != null && !userQueue.isEmpty()) {
            SongItem nextFromQueue = userQueue.remove(0);
            currentIndex = -1;
            songTitle = nextFromQueue.getTitle();
            songArtist = nextFromQueue.getChannel();
            thumbUrl = nextFromQueue.getThumbnailUrl();
            isCurrentSongLive = nextFromQueue.isLive();
            currentSongIsRadio = nextFromQueue.isRadio();
            isCurrentSongLiveStatic = isCurrentSongLive;
            isCurrentSongRadioStatic = currentSongIsRadio;
            currentSongStatic = nextFromQueue;
            String url = (nextFromQueue.getAudioUrl() != null && !nextFromQueue.getAudioUrl().isEmpty())
                    ? nextFromQueue.getAudioUrl() : nextFromQueue.getVideoId();
            startPlayingSong(url, songTitle, songArtist, thumbUrl, nextFromQueue);
            return;
        }
        if (playlistUrls.isEmpty()) { requestMixFromActivity(); return; }
        if (currentIndex < playlistUrls.size() - 1) {
            currentIndex++;
            if (currentIndex >= playlist.size() && !playlist.isEmpty()) {
                currentIndex = playlist.size() - 1;
            }
            playFromPlaylist();
        } else {
            requestMixFromActivity();
        }
    }

    private void requestMixFromActivity() {
        if (isRequestingMix) return;
        isRequestingMix = true;

        Intent mixIntent = new Intent(BROADCAST_REQUEST_MIX);
        mixIntent.setPackage(getPackageName());
        mixIntent.putExtra("seed_title", songTitle);
        sendBroadcast(mixIntent);

        isPlaying = false;
        isPlayingStatic = false;
        stopProgressUpdater();
        updateMediaSessionState(PlaybackState.STATE_BUFFERING);
        showNotification(songTitle, false);
        sendStateBroadcast(false);

        handler.postDelayed(() -> isRequestingMix = false, 10000);
    }

    private void playPrevious() {
        // ضيف بوضع الاستماع فقط: التراجع قرار المضيف وحده
        if (roomGuestLocked()) {
            roomGuestToast("أنت في وضع الاستماع فقط — التحكم مع المضيف");
            return;
        }
        nextPreloaded = false;
        if (playlistUrls.isEmpty()) return;
        try {
            if (exoPlayer != null && isPrepared && !isCurrentSongLive && !currentSongIsRadio && exoPlayer.getCurrentPosition() > 3000) {
                exoPlayer.seekTo(0);
                updateMediaSessionState(isPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED);
                sendTimeUpdateBroadcast(0, (int) exoPlayer.getDuration());
                return;
            }
        } catch (Exception ignored) {}

        if (currentIndex > 0) {
            currentIndex--;
            if (currentIndex < 0) currentIndex = 0;
            playFromPlaylist();
        } else {
            try {
                if (exoPlayer != null && isPrepared && !isCurrentSongLive && !currentSongIsRadio) {
                    exoPlayer.seekTo(0);
                    updateMediaSessionState(isPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED);
                    sendTimeUpdateBroadcast(0, (int) exoPlayer.getDuration());
                }
            } catch (Exception ignored) {}
        }
    }

    private void playFromPlaylist() {
        if (currentIndex < 0 || currentIndex >= playlistUrls.size()) return;

        resetProgressUI();
        nextPreloaded = false;

        songTitle = playlistTitles.get(currentIndex);
        songArtist = (currentIndex < playlistArtists.size()) ? playlistArtists.get(currentIndex) : "";
        thumbUrl = playlistThumbs.get(currentIndex);
        final String streamEndpoint = playlistUrls.get(currentIndex);
        final String newTitle = songTitle;
        final String newArtist = songArtist;
        final String newThumb = thumbUrl;

        currentTitle = newTitle;
        currentArtist = newArtist;
        currentThumb = newThumb;

        if (newThumb == null || !newThumb.equals(lastThumbUrl)) {
            songBitmap = null;
        }

        if (currentIndex < playlist.size()) {
            SongItem item = playlist.get(currentIndex);
            currentSongStatic = item;
            isCurrentSongLive = item.isLive();
            currentSongIsRadio = item.isRadio();
            isCurrentSongLiveStatic = isCurrentSongLive;
            isCurrentSongRadioStatic = currentSongIsRadio;
            if (currentSongIsRadio) lastRadioUrl = streamEndpoint;
        } else {
            isCurrentSongLive = false;
            currentSongIsRadio = false;
            isCurrentSongLiveStatic = false;
            isCurrentSongRadioStatic = false;
        }

        Intent changeIntent = new Intent(BROADCAST_SONG_CHANGED);
        changeIntent.setPackage(getPackageName());
        changeIntent.putExtra("title", newTitle);
        changeIntent.putExtra("artist", newArtist);
        changeIntent.putExtra("thumb", newThumb);
        changeIntent.putExtra("is_live", isCurrentSongLive);
        sendBroadcast(changeIntent);

        sendStateBroadcast(true);
        updateMediaSessionState(PlaybackState.STATE_BUFFERING);
        showNotification(newTitle, true);

        playMusic(streamEndpoint);

        loadNotificationArtAsync(newThumb, newTitle);
    }

    private void updateMediaSessionState(int state) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && mediaSession != null) {
            long position = 0;
            long duration = 0;
            try {
                if (exoPlayer != null && isPrepared) {
                    position = exoPlayer.getCurrentPosition();
                    duration = exoPlayer.getDuration();
                    if (duration < 0) duration = 0;
                }
            } catch (Exception ignored) {}

            float playbackSpeed = (state == PlaybackState.STATE_PLAYING) ? 1.0f : 0.0f;

            long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE |
                          PlaybackState.ACTION_STOP | PlaybackState.ACTION_PLAY_PAUSE |
                          PlaybackState.ACTION_SKIP_TO_NEXT |
                          PlaybackState.ACTION_SKIP_TO_PREVIOUS;
            if (!isCurrentSongLive && !currentSongIsRadio) {
                actions |= PlaybackState.ACTION_SEEK_TO;
            }

            PlaybackState.Builder stateBuilder = new PlaybackState.Builder()
                    .setActions(actions)
                    .setState(state, position, playbackSpeed, SystemClock.elapsedRealtime());

            mediaSession.setPlaybackState(stateBuilder.build());

            MediaMetadata.Builder metaBuilder = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, songTitle)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST,
                            !songArtist.isEmpty() ? songArtist : (currentSongIsRadio ? "إذاعة راديو" : "Al Atheer"))
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, duration);

            if (songBitmap != null) {
                metaBuilder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, songBitmap);
            }
            mediaSession.setMetadata(metaBuilder.build());
        }
    }

    private void ensurePendingIntents() {
        if (pendingIntentsBuilt) return;

        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                : PendingIntent.FLAG_UPDATE_CURRENT;

        Intent openAppIntent = new Intent(this, MainActivity.class);
        openAppIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        piContent = PendingIntent.getActivity(this, 0, openAppIntent, flags);

        piDelete = PendingIntent.getService(this, 5,
                new Intent(this, MusicService.class).setAction(ACTION_STOP), flags);
        piPlay = PendingIntent.getService(this, 1,
                new Intent(this, MusicService.class).setAction(ACTION_PLAY), flags);
        piPause = PendingIntent.getService(this, 2,
                new Intent(this, MusicService.class).setAction(ACTION_PAUSE), flags);
        piNext = PendingIntent.getService(this, 3,
                new Intent(this, MusicService.class).setAction(ACTION_NEXT), flags);
        piPrev = PendingIntent.getService(this, 4,
                new Intent(this, MusicService.class).setAction(ACTION_PREV), flags);

        pendingIntentsBuilt = true;
    }

    private void loadNotificationArtAsync(final String thumb, final String title) {
        if (thumb == null || thumb.isEmpty() || thumb.equalsIgnoreCase("null")) return;
        if (songBitmap != null && thumb.equals(lastThumbUrl)) return;

        executor.execute(() -> {
            Bitmap bmp = loadThumbnailBitmap(thumb, 300, 300);
            if (bmp != null) {
                handler.post(() -> {
                    if (!thumb.equals(thumbUrl)) return;
                    songBitmap = bmp;
                    lastThumbUrl = thumb;
                    showNotification(title, isPlaying);
                    updateMediaSessionState(isPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_BUFFERING);
                });
            }
        });
    }

    private void showNotification(String title, boolean playing) {
        createNotificationChannel();
        ensurePendingIntents();

        Notification.Builder builder = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        String subtitle;
        if (currentSongIsRadio) {
            subtitle = !songArtist.isEmpty() ? "📻 " + songArtist : "📻 راديو مباشر";
        } else if (isCurrentSongLive) {
            subtitle = !songArtist.isEmpty() ? "🔴 " + songArtist : "🔴 بث مباشر";
        } else {
            subtitle = !songArtist.isEmpty() ? songArtist : "Al Atheer";
        }

        builder.setSmallIcon(R.drawable.ic_stat_atheer)
               .setContentTitle(title != null && !title.isEmpty() ? title : "Al Atheer")
               .setContentText(subtitle)
               .setContentIntent(piContent)
               .setOnlyAlertOnce(true)
               .setShowWhen(false)
               .setVisibility(Notification.VISIBILITY_PUBLIC);

        if (playing) {
            builder.setOngoing(true);
            builder.setDeleteIntent(null);
        } else {
            builder.setOngoing(false);
            builder.setDeleteIntent(piDelete);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }

        if (songBitmap != null) {
            builder.setLargeIcon(songBitmap);
        } else {
            builder.setLargeIcon((Bitmap) null);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            Notification.MediaStyle mediaStyle = new Notification.MediaStyle();
            if (mediaSession != null) mediaStyle.setMediaSession(mediaSession.getSessionToken());
            mediaStyle.setShowActionsInCompactView(0, 1, 2);
            builder.setStyle(mediaStyle);
        }

        builder.addAction(R.drawable.ic_notif_prev, "السابق", piPrev);
        if (playing) {
            builder.addAction(R.drawable.ic_notif_pause, "إيقاف", piPause);
        } else {
            builder.addAction(R.drawable.ic_notif_play, "تشغيل", piPlay);
        }
        builder.addAction(R.drawable.ic_notif_next, "التالي", piNext);

        Notification notification = builder.build();

        if (!isForegroundActive) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification,
                        android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
            isForegroundActive = true;
        } else {
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) manager.notify(NOTIFICATION_ID, notification);
        }
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);

        if (isPlaying && exoPlayer != null && isPrepared) {
            return;
        }

        // الخدمة ستُقتل: بلّغ الغرفة بالإيقاف قبل الموت (المضيف فقط)
        try {
            if (RoomSyncManager.get().isInRoom() && RoomSyncManager.get().isHost()) {
                RoomSyncManager.get().publishHostPlaybackStopped();
            }
        } catch (Exception ignored) {}

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        isForegroundActive = false;
        stopSelf();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();

        // قبل تصفير الثوابت (الناشر يرفض النشر بعدها): آخر فرصة لإبلاغ الغرفة
        try {
            if (RoomSyncManager.get().isInRoom() && RoomSyncManager.get().isHost()
                    && (isPlaying || isPlayingStatic)) {
                RoomSyncManager.get().publishHostPlaybackStopped();
            }
        } catch (Exception ignored) {}

        isPrepared = false;
        isPreparedStatic = false;
        isPlaying = false;
        isPlayingStatic = false;

        // Let GC reclaim notification artwork safely without recycling a bitmap held by NotificationManager
        songBitmap = null;

        currentSongStatic = null;
        playbackStateStatic = Player.STATE_IDLE;
        isRequestingMix = false;
        preloadingUrls.clear();

        stopProgressUpdater();
        handler.removeCallbacks(bufferTimeoutRunnable);
        abandonAudioFocus();
        executor.shutdownNow();

        if (exoPlayer != null) {
            try { exoPlayer.release(); } catch (Exception ignored) {}
            exoPlayer = null;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && mediaSession != null) {
            mediaSession.release();
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        isForegroundActive = false;
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) manager.cancel(NOTIFICATION_ID);

        Intent stopIntent = new Intent(BROADCAST_STOPPED);
        stopIntent.setPackage(getPackageName());
        sendBroadcast(stopIntent);
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}