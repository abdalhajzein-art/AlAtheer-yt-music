package com.abd.ytmusic;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Pro Real-Time Listen Together Engine — v2 (Single-Writer Versioned Protocol).
 *
 * البنية الهندسية الجديدة (انظر RoomSyncCore للمبادئ الكاملة):
 *  1. المضيف هو الكاتب الوحيد لحالة التشغيل؛ الضيوف المسموح لهم يرسلون
 *     "طلبات تحكم" (requests/*) يطبقها المضيف ثم ينشر الحالة الرسمية.
 *  2. كل نشر يحمل stateSeq رتيباً وepoch ثابتة للجلسة؛ أي استقبال أقدم
 *     أو من جلسة أخرى يُرفض — فلا لوب ولا عودة لأغنية/بوستر سابقين.
 *  3. الناشر مُدمج أحادي الطيران: لا تتراكم كتابات قديمة خلف شبكة بطيئة،
 *     وتُقرأ الحالة الطازجة لحظة الإرسال.
 *  4. معالجة أحداث SSE تتم على المنفّذ المتسلسل (وليس خيط القراءة)،
 *     فلا تُطبَّق لقطة قديمة أُخذت قبل تحديث أحدث.
 */
public class RoomSyncManager {

    private static final String FIREBASE_BASE_URL = "https://abd-alhajzein-default-rtdb.firebaseio.com/rooms/";
    private static final MediaType JSON_TYPE = MediaType.get("application/json; charset=utf-8");
    private static final long HOST_ANCHOR_HEARTBEAT_MS = 6000L;
    private static final long MEMBER_HEARTBEAT_MS = 8000L;
    private static final long MEMBER_STALE_MS = 28000L;
    private static final long MEMBERS_FULL_FETCH_DEBOUNCE_MS = 1500L;
    private static final long REQUEST_MAX_AGE_MS = 30_000L;
    private static final int CONSUMED_REQUESTS_CAP = 256;
    /** مراقب مرساة الضيف: إن لم تصل مرساة/تحديث خلال هذه المدة فالمضيف
     *  مات أو انقطع — يوقف الضيف التشغيل احترازياً بدل البقاء عازفاً للأبد. */
    private static final long ANCHOR_WATCHDOG_MS = 18_000L;
    /** حد أدنى بين تخطٍّ جماعي وآخر بناءً على بلاغ فشل ضيف — كي لا يفرغ
     *  جهاز ضيف معطّل قائمة المضيف بأكملها. */
    private static final long FAILURE_SKIP_MIN_INTERVAL_MS = 30_000L;

    public interface RoomStateListener {
        void onRoomStateUpdated(RoomState state);
        void onRoomMembersChanged(int count, String joinedName, String leftName);
        void onRoomDeletedOrClosed(String message);
        void onSyncError(String message);
        /** مرساة المضيف متأخرة جداً (المضيف مات أو انقطع) — أوقف التشغيل احترازياً. */
        void onHostAnchorStale();
        /** تغيّرت صلاحية تحكم الضيوف — حدث إداري شفاف لا يمس التشغيل. */
        void onRoomControlPermissionsChanged(boolean allowed, boolean changed);
    }

    public interface ActionCallback {
        void onSuccess(RoomState state);
        void onError(String message);
    }

    /** يطبّقه المضيف لتنفيذ طلبات الضيوف المسموح لهم بالتحكم. */
    public interface HostCommandApplier {
        void applySong(String videoId, String title, String artist, String thumb, String audioUrl, boolean isLive);
        void applyPlay();
        void applyPause();
        void applySeek(long positionMs);
        void applyNext();
        void applyPrev();
    }

    public static class RoomMember {
        public String id = "";
        public String name = "";
        public boolean isHost = false;
        public long lastSeen = 0L;
    }

    /** الحالة كما تُعرض للتطبيق — تحمل ترقيم التسلسل وحقبة الجلسة. */
    public static class RoomState {
        public String roomKey = "";
        public String name = "";
        public String hostId = "";
        public boolean allowGuestControl = false;
        public long epoch = 0L;
        public long stateSeq = 0L;
        public String byId = "";
        public String videoId = "";
        public String title = "";
        public String artist = "";
        public String thumb = "";
        public String audioUrl = "";
        public boolean isLive = false;
        public boolean isPlaying = false;
        public long positionMs = 0L;
        public long updatedAt = 0L;
        public List<RoomMember> members = new ArrayList<>();

        public SongItem toSongItem() {
            return new SongItem(videoId, title, artist, thumb, "", audioUrl, isLive);
        }
    }

    private static RoomSyncManager instance;

    private final OkHttpClient apiClient = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build();

    private final OkHttpClient streamClient = new OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS) // infinite read timeout for SSE stream
            .retryOnConnectionFailure(true)
            .build();

    /** منفّذ متسلسل واحد: كل الكتابات ومعالجة الأحداث تتم بترتيب وصولها — بلا سباقات. */
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private final String deviceId = "dev_" + UUID.randomUUID().toString().substring(0, 12);
    private volatile long serverTimeOffsetMs = 0L;
    // ── مزامنة ساعة بنمط NTP: تبنّى الإزاحة فقط من عينات سريعة (RTT صغير)
    //    فخطأ الإزاحة ≤ RTT/2 — أما عينة بطيئة فخطؤها قد يتجاوز ثانية كاملة
    private volatile long bestClockRttMs = Long.MAX_VALUE;
    private volatile long bestClockAtMs = 0L;
    // ── آخر لقطة منشورة (لاستردادها عند إطفاء المضيف: الناشر يرفض النشر
    //    بعد تصفير أغنية الخدمة — فيبقى الضيوف على "مشغّلة" للأبد)
    private volatile SongItem lastPublishedSong = null;
    private volatile long lastPublishedPositionMs = 0L;
    private volatile long lastFailureSkipAtMs = 0L;
    /** آخر لحظة أعلن فيها المضيف "لا أغنية في الغرفة" (إغلاق المشغّل) —
     *  تُحيّد نشرَ الإيقاف في onDestroy كي لا تعود الأغنية الأخيرة فوق الإخلاء. */
    private volatile long playerClearedAtMs = 0L;
    private volatile String activeRoomKey = null;
    private volatile boolean isHost = false;
    private volatile String myDisplayName = "مستمع";
    private volatile RoomState currentState = null;
    private volatile boolean streaming = false;
    private volatile Call activeStreamCall = null;
    private Thread streamThread = null;
    private Runnable heartbeatRunnable = null;
    private final Set<String> knownMemberIds = new HashSet<>();
    private RoomStateListener listener;

    // ── نواة البروتوكول ──
    private final RoomSyncCore.GuestSync guestSync = new RoomSyncCore.GuestSync();
    private final RoomSyncCore.Publisher publisher = new RoomSyncCore.Publisher();
    private final LinkedHashMap<String, Boolean> consumedRequests = new LinkedHashMap<>();
    private volatile HostCommandApplier hostCommandApplier = null;
    /** آخر طلب تحكم أرسله هذا الجهاز كضيف — لكتم "المرحلة 1" على طلبه هو */
    // ── تحمّل الطلب الذاتي (ضيف متحكم): نيّة المستخدم تُحمى من المرسيات
    //    العابرة التي كُتبت قبل علم المضيف بطلبه، في كلا الاتجاهين
    private volatile long selfRequestAtMs = 0L;
    /** نيّة آخر طلب تشغيل/إيقاف: true=عزف، false=أوقف — null=لا نيّة */
    private volatile Boolean selfRequestPlayIntent = null;
    private volatile long selfRequestSeekAtMs = 0L;

    /** تجاوزات آخر نية نشر (تُستهلك مرة واحدة عند الإرسال): الأحدث يستبدل الأقدم. */
    private static class PublishOverrides {
        final SongItem song; final Boolean isPlaying; final Long positionMs;
        PublishOverrides(SongItem s, Boolean p, Long m) { song = s; isPlaying = p; positionMs = m; }
    }
    private volatile PublishOverrides pendingOverrides = null;

    private RoomSyncManager() {}

    public static synchronized RoomSyncManager get() {
        if (instance == null) instance = new RoomSyncManager();
        return instance;
    }

    public void setListener(RoomStateListener listener) { this.listener = listener; }

    public void setHostCommandApplier(HostCommandApplier applier) { this.hostCommandApplier = applier; }

    public boolean isInRoom() { return activeRoomKey != null && !activeRoomKey.isEmpty(); }

    public boolean isHost() { return isHost && isInRoom(); }

    public boolean canControlPlayback() {
        if (!isInRoom()) return true;
        if (isHost) return true;
        return currentState != null && currentState.allowGuestControl;
    }

    public RoomState getCurrentState() { return currentState; }

    public int getActiveMemberCount() {
        return currentState != null ? currentState.members.size() : 0;
    }

    public String getDeviceId() { return deviceId; }

    /** Server-synchronized epoch ms (eliminates clock skew between host and guest devices). */
    public long serverNowMs() { return System.currentTimeMillis() + serverTimeOffsetMs; }

    /** Computes exact expected playback position compensated by server-synchronized elapsed time. */
    public long computeTargetPositionMs(RoomState state) {
        if (state == null) return 0L;
        RoomSyncCore.CoreRoomState cs = toCore(state);
        return RoomSyncCore.GuestSync.targetPositionMs(cs, serverNowMs());
    }

    /**
     * قرارات تطبيق الضيف للحالة الواردة — تُستدعى من onRoomStateUpdated.
     * تعيد قائمة أفعال (تبديل أغنية متوقفة/تشغيل/إيقاف/بحث) ينفذها النشاط.
     */
    public List<RoomSyncCore.GuestAction> computeGuestDecisions(RoomState state) {
        SongItem local = MusicService.currentSongStatic;
        RoomSyncCore.CoreRoomState cs = toCore(state);
        List<RoomSyncCore.GuestAction> actions = guestSync.onRemoteState(cs, serverNowMs(),
                local != null ? local.getVideoId() : "",
                MusicService.isPreparedStatic,
                MusicService.isPlayingStatic,
                MusicService.getCurrentPositionStatic());
        // تحمّل واعٍ بالنيّة بعد طلب محلي: الضيف المتحكم فعَل شيئاً بنيّة واضحة،
        // فالمسنة العابرة التي كُتبت قبل علم المضيف بطلبه يجب ألا تعكس فعله:
        //  - طلب إيقافاً → لا مرساة {مشغّلة} عابرة تعيد تشغيله
        //  - طلب تشغيلاً → لا إعلان المرحلة 1 المتوقف يقطعه
        //  - طلب تمريراً → لا تصحيح انجراف بمواضع ما قبل الطلب يجرّه للخلف
        // القرار الرسمي يصل من المضيف بعد تطبيق الطلب فتتطابق الحالتان.
        long nowMs = serverNowMs();
        boolean sameSong = local != null && local.getVideoId() != null
                && local.getVideoId().equals(cs.videoId);
        if (sameSong) {
            boolean playIntentWindow = selfRequestAtMs > 0L
                    && (nowMs - selfRequestAtMs) < 8000L && selfRequestPlayIntent != null;
            boolean seekWindow = selfRequestSeekAtMs > 0L
                    && (nowMs - selfRequestSeekAtMs) < 8000L
                    && !guestSync.isAwaitingSong();
            Iterator<RoomSyncCore.GuestAction> it = actions.iterator();
            while (it.hasNext()) {
                RoomSyncCore.GuestAction a = it.next();
                if (playIntentWindow && selfRequestPlayIntent
                        && a.type == RoomSyncCore.ActionType.PAUSE) { it.remove(); continue; }
                if (playIntentWindow && !selfRequestPlayIntent
                        && a.type == RoomSyncCore.ActionType.PLAY) { it.remove(); continue; }
                if (seekWindow && a.type == RoomSyncCore.ActionType.SEEK) { it.remove(); continue; }
            }
        }
        return actions;
    }

    /** هل الضيف ينتظر جاهزية مشغله ليتابع إكمال التحضير (بحث+تشغيل)؟ */
    public boolean isGuestAwaitingSong() {
        return !isHost && guestSync.isAwaitingSong();
    }

    /** عند جاهزية مشغل الضيف (STATE_READY) — أكمل التحضير المعلّق (بحث دقيق + تشغيل). */
    public List<RoomSyncCore.GuestAction> onGuestPlayerPrepared() {
        RoomState st = currentState;
        if (st == null || isHost) return new ArrayList<>();
        RoomSyncCore.CoreRoomState cs = toCore(st);
        return guestSync.onLocalPrepared(cs, serverNowMs(), MusicService.isPlayingStatic);
    }

    /**
     * نسخة "الهبوط الدقيق" من الجاهزية: قبل حساب موضع الهبوط تُجلب حالة
     * طازجة من الخادم مباشرة (GET) بدل الاعتماد على آخر دفعة SSE — فلا
     * يهبط الضيف على استنباط من حالة عمرها ثوانٍ ثم يقفز بعدها.
     * (الجلب يُحدّث ساعة الجهاز أيضاً عبر ترويسة Date)
     */
    public List<RoomSyncCore.GuestAction> onGuestPlayerPreparedFresh() {
        String key = activeRoomKey;
        if (key == null || isHost) return onGuestPlayerPrepared();
        try {
            long t0 = System.currentTimeMillis();
            Request req = new Request.Builder().url(roomUrl(key)).get().build();
            try (Response resp = apiClient.newCall(req).execute()) {
                syncClockFromResponse(resp, t0);
                if (resp.isSuccessful() && resp.body() != null) {
                    String body = resp.body().string();
                    if (body != null && !body.trim().equals("null") && !body.trim().isEmpty()) {
                        RoomState st = parseState(key, new JSONObject(body));
                        RoomSyncCore.ApplyVerdict verdict = RoomSyncCore.shouldApply(
                                st.stateSeq, guestSync.lastAppliedSeq(), st.epoch, guestSync.lockedEpoch());
                        if (verdict == RoomSyncCore.ApplyVerdict.APPLY) currentState = st;
                    }
                }
            }
        } catch (Exception ignored) {}
        // احسب من أحدث حالة معروفة (المجلوبة أو المخبأة)
        return onGuestPlayerPrepared();
    }

    /** Updates serverTimeOffsetMs using the HTTP Date header returned by Firebase (min-RTT NTP-style). */
    private void syncClockFromResponse(Response resp, long reqStartLocalMs) {
        try {
            Date serverDate = resp.headers().getDate("Date");
            if (serverDate != null) {
                long reqEndLocalMs = System.currentTimeMillis();
                long midpointLocal = (reqStartLocalMs + reqEndLocalMs) / 2L;
                long rtt = reqEndLocalMs - reqStartLocalMs;
                long nowLocal = System.currentTimeMillis();
                // تبنَّ فقط: عينة أسرع من الأفضل، أو أفضلية قديمة (تسمح بانجراف الساعة)
                boolean adopt = rtt < bestClockRttMs
                        || (bestClockAtMs == 0L || nowLocal - bestClockAtMs > 300_000L);
                if (adopt) {
                    serverTimeOffsetMs = serverDate.getTime() - midpointLocal;
                    if (rtt < bestClockRttMs) bestClockRttMs = rtt;
                    bestClockAtMs = nowLocal;
                }
            }
        } catch (Exception ignored) {}
    }

    private String hashPasswordToKey(String password) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(password.trim().getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            return "rm_" + sb.toString();
        } catch (Exception e) {
            return "rm_" + Integer.toHexString(password.trim().hashCode());
        }
    }

    private String roomUrl(String key) { return FIREBASE_BASE_URL + key + ".json"; }

    private String requestsUrl(String key) { return FIREBASE_BASE_URL + key + "/requests.json"; }

    private String memberUrl(String key, String devId) {
        return FIREBASE_BASE_URL + key + "/members/" + devId + ".json";
    }

    // ═══════════════════════════════════════════════════════════
    // إنشاء الغرفة (بفحص وجود جلسة قائمة — لا استبدال صامت لمضيف آخر)
    // ═══════════════════════════════════════════════════════════

    public void createRoom(String roomName, String password, String displayName,
                           SongItem initialSong, boolean isPlaying, long posMs, ActionCallback cb) {
        if (roomName == null || roomName.trim().isEmpty()) { cb.onError("أدخل اسم الغرفة"); return; }
        if (password == null || password.trim().length() < 3) {
            cb.onError("كلمة السر يجب أن تكون 3 أحرف على الأقل"); return;
        }
        String key = hashPasswordToKey(password);
        String nameToUse = (displayName != null && !displayName.trim().isEmpty()) ? displayName.trim() : "المضيف";
        myDisplayName = nameToUse;

        executor.execute(() -> {
            try {
                // 1) هل توجد جلسة قائمة بكلمة السر نفسها؟ (كان الإنشاء يستبدلها بصمت
                //    فيتحارب مضيفان على نفس الغرفة — مصدر "خلل المضيف")
                long t0 = System.currentTimeMillis();
                Request check = new Request.Builder().url(roomUrl(key)).get().build();
                boolean conflict = false;
                try (Response resp = apiClient.newCall(check).execute()) {
                    syncClockFromResponse(resp, t0);
                    if (resp.isSuccessful() && resp.body() != null) {
                        String body = resp.body().string();
                        if (body != null && !body.trim().equals("null") && !body.trim().isEmpty()) {
                            RoomState existing = parseState(key, new JSONObject(body));
                            for (RoomMember m : existing.members) {
                                if (serverNowMs() - m.lastSeen <= MEMBER_STALE_MS) {
                                    conflict = true; // عضو حي داخل جلسة قائمة — لا تلمسها
                                    break;
                                }
                            }
                        }
                    }
                }
                if (conflict) {
                    String msg = "كلمة السر مستخدمة في غرفة نشطة — اختر كلمة سر أخرى أو انتظر انتهاءها";
                    main.post(() -> cb.onError(msg));
                    return;
                }

                // 2) إنشاء الجلسة بحقبة جديدة وتسلسل = 1
                long now = serverNowMs();
                JSONObject json = new JSONObject();
                json.put("name", roomName.trim());
                json.put("hostId", deviceId);
                json.put("allowGuestControl", false);
                json.put("epoch", now);
                json.put("stateSeq", 1L);
                json.put("byId", deviceId);
                json.put("videoId", initialSong != null ? initialSong.getVideoId() : "");
                json.put("title", initialSong != null ? initialSong.getTitle() : "");
                json.put("artist", initialSong != null ? initialSong.getChannel() : "");
                json.put("thumb", initialSong != null ? initialSong.getThumbnailUrl() : "");
                json.put("audioUrl", initialSong != null ? initialSong.getAudioUrl() : "");
                json.put("isLive", initialSong != null && initialSong.isLive());
                json.put("isPlaying", isPlaying);
                json.put("positionMs", Math.max(0L, posMs));
                json.put("updatedAt", now);

                JSONObject membersObj = new JSONObject();
                JSONObject me = new JSONObject();
                me.put("name", nameToUse);
                me.put("isHost", true);
                me.put("lastSeen", now);
                membersObj.put(deviceId, me);
                json.put("members", membersObj);

                Request req = new Request.Builder()
                        .url(roomUrl(key))
                        .put(RequestBody.create(json.toString(), JSON_TYPE))
                        .build();
                try (Response resp = apiClient.newCall(req).execute()) {
                    syncClockFromResponse(resp, t0);
                    if (!resp.isSuccessful()) {
                        main.post(() -> cb.onError("فشل إنشاء الغرفة (HTTP " + resp.code() + ")"));
                        return;
                    }
                    RoomState st = parseState(key, json);
                    activeRoomKey = key;
                    isHost = true;
                    currentState = st;
                    guestSync.reset();
                    publisher.reset();
                    publisher.syncSeqFromServer(1L);
                    knownMemberIds.clear();
                    knownMemberIds.add(deviceId);
                    startRealTimeStream(key);
                    startHeartbeats(key);
                    main.post(() -> cb.onSuccess(st));
                }
            } catch (Exception e) {
                main.post(() -> cb.onError("تعذر الاتصال بقاعدة البيانات"));
            }
        });
    }

    // ═══════════════════════════════════════════════════════════
    // الانضمام للغرفة
    // ═══════════════════════════════════════════════════════════

    public void joinRoomByPassword(String password, String displayName, ActionCallback cb) {
        if (password == null || password.trim().isEmpty()) {
            cb.onError("أدخل كلمة سر الغرفة"); return;
        }
        String key = hashPasswordToKey(password);
        String nameToUse = (displayName != null && !displayName.trim().isEmpty()) ? displayName.trim() : "ضيف";
        myDisplayName = nameToUse;

        executor.execute(() -> {
            try {
                long t0 = System.currentTimeMillis();
                Request req = new Request.Builder().url(roomUrl(key)).get().build();
                try (Response resp = apiClient.newCall(req).execute()) {
                    syncClockFromResponse(resp, t0);
                    if (!resp.isSuccessful() || resp.body() == null) {
                        main.post(() -> cb.onError("تعذر الاتصال بقاعدة البيانات"));
                        return;
                    }
                    String body = resp.body().string();
                    if (body == null || body.trim().equals("null") || body.trim().isEmpty()) {
                        main.post(() -> cb.onError("لا توجد غرفة نشطة بكلمة السر هذه"));
                        return;
                    }
                    JSONObject json = new JSONObject(body);
                    RoomState st = parseState(key, json);
                    activeRoomKey = key;
                    isHost = deviceId.equals(st.hostId);
                    currentState = st;
                    guestSync.reset();
                    publisher.reset();
                    knownMemberIds.clear();
                    for (RoomMember m : st.members) knownMemberIds.add(m.id);
                    knownMemberIds.add(deviceId);
                    upsertHeartbeat(key);
                    startRealTimeStream(key);
                    startHeartbeats(key);
                    // تطبيق فوري للحالة الأولى: الضيف الداخل وسط أغنية يبدأ من
                    // الموضع الصحيح مباشرة دون انتظار أول حدث SSE
                    if (!isHost) dispatchState(st);
                    main.post(() -> cb.onSuccess(st));
                }
            } catch (Exception e) {
                main.post(() -> cb.onError("تعذر الانضمام للغرفة"));
            }
        });
    }

    private void upsertHeartbeat(String key) {
        try {
            long t0 = System.currentTimeMillis();
            JSONObject me = new JSONObject();
            me.put("name", myDisplayName);
            me.put("isHost", isHost);
            me.put("lastSeen", serverNowMs());
            Request req = new Request.Builder()
                    .url(memberUrl(key, deviceId))
                    .put(RequestBody.create(me.toString(), JSON_TYPE))
                    .build();
            try (Response resp = apiClient.newCall(req).execute()) {
                syncClockFromResponse(resp, t0);
            }
        } catch (Exception ignored) {}
    }

    // ═══════════════════════════════════════════════════════════
    // النشر (المضيف فقط) — مُدمج أحادي الطيران يقرأ الحالة لحظة الإرسال
    // ═══════════════════════════════════════════════════════════

    /**
     * اطلب نشر الحالة الآن. للضيف المتحكم: يحوَّل تلقائياً إلى طلب تحكم للمضيف.
     * التجاوزات (نية المستخدم) تُستهلك عند الإرسال — الأحدث يستبدل الأقدم.
     */
    public void publishStateNow(SongItem songOverride, Boolean isPlayingOverride, Long positionOverride) {
        if (!isInRoom()) return;
        if (!isHost) {
            if (canControlPlayback()) {
                requestControlAction(songOverride, isPlayingOverride, positionOverride);
            }
            return;
        }
        if (songOverride == null && isPlayingOverride == null && positionOverride == null) {
            publisher.requestPublish();
        } else {
            pendingOverrides = new PublishOverrides(songOverride, isPlayingOverride, positionOverride);
            publisher.requestPublish();
        }
        executor.execute(this::publishLoop);
    }

    private void publishLoop() {
        while (isInRoom() && isHost) {
            final PublishOverrides ov = pendingOverrides;
            final SongItem[] publishedSongRef = new SongItem[1];
            final long[] publishedPosRef = new long[1];
            RoomSyncCore.CoreRoomState snap = publisher.tryStartWrite(
                    (playIntent) -> {
                        PublishOverrides o = ov;
                        SongItem s = (o != null && o.song != null) ? o.song : MusicService.currentSongStatic;
                        if (s == null) return null;
                        boolean playing = (o != null && o.isPlaying != null)
                                ? o.isPlaying : MusicService.isPlayingStatic;
                        long pos = (o != null && o.positionMs != null)
                                ? o.positionMs : Math.max(0L, MusicService.getCurrentPositionStatic());
                        publishedSongRef[0] = s;
                        publishedPosRef[0] = pos;
                        RoomSyncCore.CoreRoomState cs = new RoomSyncCore.CoreRoomState();
                        cs.videoId = s.getVideoId(); cs.title = s.getTitle();
                        cs.artist = s.getChannel(); cs.thumb = s.getThumbnailUrl();
                        cs.audioUrl = s.getAudioUrl(); cs.isLive = s.isLive();
                        cs.isPlaying = playing; cs.positionMs = pos;
                        return cs;
                    }, false);
            if (snap == null) return;
            if (publishedSongRef[0] != null) {
                lastPublishedSong = publishedSongRef[0];
                lastPublishedPositionMs = publishedPosRef[0];
            }
            pendingOverrides = null; // استُهلكت في هذه الكتابة
            String key = activeRoomKey;
            if (key == null) return;
            try {
                JSONObject patch = new JSONObject();
                patch.put("epoch", currentState != null ? currentState.epoch : 0L);
                patch.put("stateSeq", snap.stateSeq);
                patch.put("byId", deviceId);
                patch.put("videoId", snap.videoId);
                patch.put("title", snap.title);
                patch.put("artist", snap.artist);
                patch.put("thumb", snap.thumb);
                patch.put("audioUrl", snap.audioUrl);
                patch.put("isLive", snap.isLive);
                patch.put("isPlaying", snap.isPlaying);
                patch.put("positionMs", snap.positionMs);
                patch.put("updatedAt", serverNowMs());
                long t0 = System.currentTimeMillis();
                Request req = new Request.Builder()
                        .url(roomUrl(key))
                        .patch(RequestBody.create(patch.toString(), JSON_TYPE))
                        .build();
                try (Response resp = apiClient.newCall(req).execute()) {
                    syncClockFromResponse(resp, t0);
                }
            } catch (Exception ignored) {}
            if (!publisher.onWriteResult()) return; // لا طلبات أحدث — انتهى
        }
    }

    // ═══════════════════════════════════════════════════════════
    // طلبات التحكم (ضيف لديه صلاحية) — المضيف يطبقها ثم ينشر الحالة
    // ═══════════════════════════════════════════════════════════

    private void requestControlAction(SongItem song, Boolean isPlaying, Long position) {
        String key = activeRoomKey;
        if (key == null) return;
        executor.execute(() -> {
            try {
                long now = serverNowMs();
                JSONObject req = new JSONObject();
                req.put("ts", now);
                if (song != null) {
                    req.put("type", "song");
                    JSONObject so = new JSONObject();
                    so.put("videoId", song.getVideoId());
                    so.put("title", song.getTitle());
                    so.put("artist", song.getChannel());
                    so.put("thumb", song.getThumbnailUrl());
                    so.put("audioUrl", song.getAudioUrl());
                    so.put("isLive", song.isLive());
                    req.put("song", so);
                } else if (isPlaying != null) {
                    req.put("type", isPlaying ? "play" : "pause");
                } else if (position != null) {
                    req.put("type", "seek");
                    req.put("position", Math.max(0L, position));
                } else {
                    return;
                }
                // نيّة الطلب الذاتي: تُحمى من المرسيات العابرة في كلا الاتجاهين —
                // مرساة كُتبت قبل علم المضيف بالطلب يجب ألا تعكس فعل المستخدم
                selfRequestAtMs = now;
                if (song != null) {
                    selfRequestPlayIntent = Boolean.TRUE; // الطالب يشغّل أغنيته فعلاً محلياً
                    selfRequestSeekAtMs = 0L;
                } else if (isPlaying != null) {
                    selfRequestPlayIntent = isPlaying;
                } else {
                    selfRequestSeekAtMs = now; // طلب تمرير: لا يجرّه تصحيح انجراف قديم
                }
                long t0 = System.currentTimeMillis();
                Request put = new Request.Builder()
                        .url(FIREBASE_BASE_URL + key + "/requests/" + deviceId + "/r" + now + ".json")
                        .put(RequestBody.create(req.toString(), JSON_TYPE))
                        .build();
                try (Response resp = apiClient.newCall(put).execute()) {
                    syncClockFromResponse(resp, t0);
                }
            } catch (Exception ignored) {}
        });
    }

    public void requestNext() { requestTypedCommand("next"); }
    public void requestPrev() { requestTypedCommand("prev"); }

    private void requestTypedCommand(String type) {
        if (!isInRoom() || isHost || !canControlPlayback()) return;
        String key = activeRoomKey;
        executor.execute(() -> {
            try {
                long now = serverNowMs();
                JSONObject req = new JSONObject();
                req.put("ts", now);
                req.put("type", type);
                long t0 = System.currentTimeMillis();
                Request put = new Request.Builder()
                        .url(FIREBASE_BASE_URL + key + "/requests/" + deviceId + "/r" + now + ".json")
                        .put(RequestBody.create(req.toString(), JSON_TYPE))
                        .build();
                try (Response resp = apiClient.newCall(put).execute()) {
                    syncClockFromResponse(resp, t0);
                }
            } catch (Exception ignored) {}
        });
    }

    /**
     * المضيف أطفأ التشغيل (إشعار/إغلاق/موت الخدمة): انشر فوراً {نفس الأغنية،
     * متوقفة، آخر موضع} قبل أن تُصفَّر ثوابت الخدمة — كان الناشر يرفض النشر
     * بعد ذلك (أغنية == null) فيبقى الضيوف عازفين إلى الأبد على حالة متجمدة.
     */
    public void publishHostPlaybackStopped() {
        if (!isInRoom() || !isHost) return;
        // إغلاق المشغّل أعلن حديثاً حالة الإخلاء — لا تدع إيقاف onDestroy
        // (سباق وصول) يعيد الأغنية الأخيرة فوقها فيبقى مشغّل الضيف معلقاً
        if (System.currentTimeMillis() - playerClearedAtMs < 8000L) return;
        SongItem song = (lastPublishedSong != null) ? lastPublishedSong : MusicService.currentSongStatic;
        long pos = (lastPublishedSong != null)
                ? lastPublishedPositionMs
                : Math.max(0L, MusicService.getCurrentPositionStatic());
        if (song == null) return;
        publishStateNow(song, Boolean.FALSE, pos);
    }

    /**
     * المضيف أغلق المشغّل كلياً: انشر حالة "لا أغنية في الغرفة" (videoId فارغ)
     * فيُطفئ الضيوف مشغّلهم كلياً (خدمة + واجهة) كما انطفأ عند المضيف —
     * كان الضيف يتوقف فقط ويبقى مشغّله معلقاً على الأغنية السابقة.
     */
    public void publishHostPlayerCleared() {
        if (!isInRoom() || !isHost) return;
        playerClearedAtMs = System.currentTimeMillis();
        SongItem empty = new SongItem("", "", "", "", "", "", false);
        publishStateNow(empty, Boolean.FALSE, 0L);
    }

    /**
     * بلاغ صحي من ضيف (بلا حاجة لصلاحية تحكم — ليس فعلاً بل تقرير عطل):
     * "لا أستطيع تشغيل هذه الأغنية إطلاقاً". يقرر المضيف: تخطٍّ جماعي
     * إن كانت أغنية الغرفة الحالية (بحد أدنى بين التخطيات كي لا يفرغ جهاز
     * معطّل قائمة المضيف)، وإلا يتجاهل.
     */
    public void reportGuestSongFailed(String videoId) {
        if (!isInRoom() || isHost || videoId == null || videoId.isEmpty()) return;
        String key = activeRoomKey;
        if (key == null) return;
        executor.execute(() -> {
            try {
                long now = serverNowMs();
                JSONObject req = new JSONObject();
                req.put("ts", now);
                req.put("type", "song_failed");
                req.put("videoId", videoId);
                long t0 = System.currentTimeMillis();
                Request put = new Request.Builder()
                        .url(FIREBASE_BASE_URL + key + "/requests/" + deviceId + "/f" + now + ".json")
                        .put(RequestBody.create(req.toString(), JSON_TYPE))
                        .build();
                try (Response ignored = apiClient.newCall(put).execute()) {}
            } catch (Exception ignored) {}
        });
    }

    /** المضيف: استهلاك طلبات الضيوف (على المنفّذ) وتطبيقها ثم نشر حالة واحدة. */
    private void consumePendingRequests(String key) {
        if (!isHost) return;
        try {
            long t0 = System.currentTimeMillis();
            Request req = new Request.Builder().url(requestsUrl(key)).get().build();
            List<String> appliedIds = new ArrayList<>();
            List<Runnable> mainActions = new ArrayList<>();
            try (Response resp = apiClient.newCall(req).execute()) {
                syncClockFromResponse(resp, t0);
                if (!resp.isSuccessful() || resp.body() == null) return;
                String body = resp.body().string();
                if (body == null || body.trim().equals("null") || body.trim().isEmpty()) return;
                JSONObject requestsRoot = new JSONObject(body);
                long now = serverNowMs();
                Iterator<String> devs = requestsRoot.keys();
                while (devs.hasNext()) {
                    String devId = devs.next();
                    JSONObject devReqs = requestsRoot.optJSONObject(devId);
                    if (devReqs == null) continue;
                    Iterator<String> ids = devReqs.keys();
                    while (ids.hasNext()) {
                        String reqId = ids.next();
                        JSONObject r = devReqs.optJSONObject(reqId);
                        if (r == null) continue;
                        String fullId = devId + "/" + reqId;
                        if (consumedRequests.containsKey(fullId)) continue;
                        long ts = r.optLong("ts", 0L);
                        if (now - ts > REQUEST_MAX_AGE_MS) { markConsumed(fullId); appliedIds.add(fullId); continue; }
                        String type = r.optString("type", "");
                        switch (type) {
                            case "play":  mainActions.add(() -> { HostCommandApplier a = hostCommandApplier; if (a != null) a.applyPlay(); }); break;
                            case "pause": mainActions.add(() -> { HostCommandApplier a = hostCommandApplier; if (a != null) a.applyPause(); }); break;
                            case "seek": {
                                final long pos = r.optLong("position", 0L);
                                mainActions.add(() -> { HostCommandApplier a = hostCommandApplier; if (a != null) a.applySeek(pos); });
                                break;
                            }
                            case "next":  mainActions.add(() -> { HostCommandApplier a = hostCommandApplier; if (a != null) a.applyNext(); }); break;
                            case "prev":  mainActions.add(() -> { HostCommandApplier a = hostCommandApplier; if (a != null) a.applyPrev(); }); break;
                            case "song_failed": {
                                // قرار جماعي: ضيف أثبت تعذر التشغيل بعد كل المحاولات —
                                // إن كانت أغنية الغرفة الحالية فتخطَّ (بمعدل محدود)
                                final String failedId = r.optString("videoId", "");
                                if (!failedId.isEmpty()
                                        && currentState != null && failedId.equals(currentState.videoId)
                                        && (now - lastFailureSkipAtMs) > FAILURE_SKIP_MIN_INTERVAL_MS) {
                                    lastFailureSkipAtMs = now;
                                    mainActions.add(() -> { HostCommandApplier a = hostCommandApplier; if (a != null) a.applyNext(); });
                                }
                                break;
                            }
                            case "song": {
                                JSONObject so = r.optJSONObject("song");
                                if (so != null) {
                                    final String videoId = so.optString("videoId", "");
                                    final String title = so.optString("title", "");
                                    final String artist = so.optString("artist", "");
                                    final String thumb = so.optString("thumb", "");
                                    final String audioUrl = so.optString("audioUrl", "");
                                    final boolean live = so.optBoolean("isLive", false);
                                    if (!videoId.isEmpty()) {
                                        mainActions.add(() -> {
                                            HostCommandApplier a = hostCommandApplier;
                                            if (a != null) a.applySong(videoId, title, artist, thumb, audioUrl, live);
                                        });
                                    }
                                }
                                break;
                            }
                            default: break;
                        }
                        markConsumed(fullId);
                        appliedIds.add(fullId);
                    }
                }
            }
            if (appliedIds.isEmpty()) return;
            // طبّق الأفعال على الخيط الرئيسي ثم انشر حالة رسمية واحدة
            main.post(() -> {
                for (Runnable r : mainActions) r.run();
                // إعلان النشر يتأخر قليلاً حتى يطبّق المشغل النية محلياً
                main.postDelayed(this::scheduleAnchorPublish, 250L);
            });
            for (String fullId : appliedIds) {
                try {
                    Request del = new Request.Builder()
                            .url(FIREBASE_BASE_URL + key + "/requests/" + fullId + ".json")
                            .delete()
                            .build();
                    try (Response ignored = apiClient.newCall(del).execute()) {}
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    private void scheduleAnchorPublish() {
        if (isHost()) publisher.requestPublish();
        String key = activeRoomKey;
        if (key != null) executor.execute(this::publishLoop);
    }

    private void markConsumed(String fullId) {
        consumedRequests.put(fullId, Boolean.TRUE);
        if (consumedRequests.size() > CONSUMED_REQUESTS_CAP) {
            Iterator<String> it = consumedRequests.keySet().iterator();
            if (it.hasNext()) { it.next(); it.remove(); }
        }
    }

    // ═══════════════════════════════════════════════════════════
    // صلاحية تحكم الضيوف (تُدمج مع التسلسل دون المساس بحالة التشغيل)
    // ═══════════════════════════════════════════════════════════

    public void setGuestControlAllowed(boolean allowed, ActionCallback cb) {
        if (!isHost || activeRoomKey == null) return;
        String key = activeRoomKey;
        executor.execute(() -> {
            try {
                long t0 = System.currentTimeMillis();
                JSONObject patch = new JSONObject();
                patch.put("allowGuestControl", allowed);
                // قناة وصفية صرفة: بلا stateSeq ولا موضع ولا updatedAt —
                // المنح/السحب شفافان تماماً لمجرى المرساة. (كان كتابة seq
                // يدوية تسرق رقم المرساة التالية فتُتجاهل عند الضيف ويرتبك
                // التموضع إلى أن تصل مرساة سليمة بعدها)
                Request req = new Request.Builder()
                        .url(roomUrl(key))
                        .patch(RequestBody.create(patch.toString(), JSON_TYPE))
                        .build();
                try (Response resp = apiClient.newCall(req).execute()) {
                    syncClockFromResponse(resp, t0);
                    if (resp.isSuccessful() && currentState != null) {
                        currentState.allowGuestControl = allowed;
                        RoomState st = currentState;
                        main.post(() -> { if (cb != null) cb.onSuccess(st); });
                    } else {
                        main.post(() -> { if (cb != null) cb.onError("تعذر تحديث الصلاحية"); });
                    }
                }
            } catch (Exception e) {
                main.post(() -> { if (cb != null) cb.onError("تعذر تحديث الصلاحية"); });
            }
        });
    }

    // ═══════════════════════════════════════════════════════════
    // الخروج وإنهاء الغرفة
    // ═══════════════════════════════════════════════════════════

    public void leaveRoomLocal() {
        String key = activeRoomKey;
        stopRealTimeStream();
        stopHeartbeats();
        activeRoomKey = null;
        isHost = false;
        currentState = null;
        guestSync.reset();
        publisher.reset();
        knownMemberIds.clear();
        if (key != null) {
            executor.execute(() -> {
                try {
                    Request req = new Request.Builder().url(memberUrl(key, deviceId)).delete().build();
                    try (Response ignored = apiClient.newCall(req).execute()) {}
                } catch (Exception ignored) {}
            });
        }
    }

    public void endAndDeleteRoom(ActionCallback cb) {
        String key = activeRoomKey;
        boolean wasHost = isHost;
        stopRealTimeStream();
        stopHeartbeats();
        activeRoomKey = null;
        isHost = false;
        currentState = null;
        guestSync.reset();
        publisher.reset();
        knownMemberIds.clear();
        if (key == null || !wasHost) {
            if (cb != null) cb.onSuccess(null);
            return;
        }
        executor.execute(() -> {
            try {
                Request req = new Request.Builder().url(roomUrl(key)).delete().build();
                try (Response resp = apiClient.newCall(req).execute()) {
                    if (resp.isSuccessful()) {
                        main.post(() -> { if (cb != null) cb.onSuccess(null); });
                    } else {
                        main.post(() -> { if (cb != null) cb.onError("فشل حذف الغرفة من الخادم"); });
                    }
                }
            } catch (Exception e) {
                main.post(() -> { if (cb != null) cb.onError("تعذر حذف الغرفة"); });
            }
        });
    }

    // ═══════════════════════════════════════════════════════════
    // بثّ Firebase SSE — القراءة على خيط مستقل والمعالجة على المنفّذ
    // ═══════════════════════════════════════════════════════════

    private void startRealTimeStream(String key) {
        stopRealTimeStream();
        streaming = true;
        streamThread = new Thread(() -> {
            long retryDelayMs = 1000L;
            while (streaming && key.equals(activeRoomKey)) {
                try {
                    Request req = new Request.Builder()
                            .url(roomUrl(key))
                            .header("Accept", "text/event-stream")
                            .build();
                    Call call = streamClient.newCall(req);
                    activeStreamCall = call;
                    try (Response resp = call.execute()) {
                        if (!resp.isSuccessful() || resp.body() == null) {
                            Thread.sleep(retryDelayMs);
                            retryDelayMs = Math.min(8000L, retryDelayMs * 2);
                            continue;
                        }
                        retryDelayMs = 1000L;
                        BufferedReader reader = new BufferedReader(
                                new InputStreamReader(resp.body().byteStream(), StandardCharsets.UTF_8));
                        String eventType = null;
                        StringBuilder dataBuf = new StringBuilder();
                        String line;
                        while (streaming && key.equals(activeRoomKey) && (line = reader.readLine()) != null) {
                            if (line.startsWith("event:")) {
                                eventType = line.substring(6).trim();
                            } else if (line.startsWith("data:")) {
                                dataBuf.append(line.substring(5).trim());
                            } else if (line.isEmpty()) {
                                if (eventType != null && dataBuf.length() > 0) {
                                    final String et = eventType;
                                    final String raw = dataBuf.toString();
                                    final String k = key;
                                    // المعالجة على المنفّذ المتسلسل — لا حجب لخيط القراءة
                                    executor.execute(() -> handleSseEvent(k, et, raw));
                                }
                                eventType = null;
                                dataBuf.setLength(0);
                            }
                        }
                    }
                } catch (Exception ignored) {
                    if (!streaming) break;
                    try { Thread.sleep(retryDelayMs); } catch (InterruptedException ie) { break; }
                    retryDelayMs = Math.min(8000L, retryDelayMs * 2);
                }
            }
        }, "RoomSSE-" + key);
        streamThread.setDaemon(true);
        streamThread.start();
    }

    /** يعمل على المنفّذ المتسلسل: كل الأحداث تُعالج بترتيب وصولها وبلا سباقات. */
    private void handleSseEvent(String key, String eventType, String rawData) {
        if (!streaming || !key.equals(activeRoomKey)) return;
        if ("keep-alive".equals(eventType) || "cancel".equals(eventType) || "auth_revoked".equals(eventType)) {
            return;
        }
        try {
            JSONObject envelope = new JSONObject(rawData);
            String path = envelope.optString("path", "/");
            Object dataObj = envelope.opt("data");

            // 1) حُذفت الغرفة بالكامل
            if ("/".equals(path) && (dataObj == null || dataObj == JSONObject.NULL)) {
                stopRealTimeStream();
                stopHeartbeats();
                activeRoomKey = null;
                isHost = false;
                currentState = null;
                guestSync.reset();
                knownMemberIds.clear();
                main.post(() -> {
                    if (listener != null) listener.onRoomDeletedOrClosed("قام المضيف بإنهاء الغرفة");
                });
                return;
            }

            // 2) أحداث الأعضاء: دمج محلي فوري + إشعار، وجلب كامل مُرَدَّد للدقة
            if (path.startsWith("/members")) {
                handleMemberPatch(key, path, dataObj);
                return;
            }

            // 3) طلبات التحكم: المضيف يستهلكها ويطبقها
            if (path.startsWith("/requests")) {
                if (isHost) consumePendingRequests(key);
                return;
            }

            // 4) حالة التشغيل (جذر أو حقول) — عبر حارس النضارة
            if (dataObj instanceof JSONObject) {
                JSONObject data = (JSONObject) dataObj;
                // 4-أ) بيانات وصفية فقط (صلاحية الضيوف): تُطبَّق فوراً بلا حارس
                //       تسلسل وبلا أي قرار تموضع — المنح/السحب شفافان للتشغيل
                if (data.has("allowGuestControl") && !data.has("stateSeq")
                        && !data.has("positionMs") && !data.has("isPlaying")
                        && !data.has("videoId") && !data.has("updatedAt")) {
                    if (currentState != null) {
                        final boolean allowed = data.optBoolean("allowGuestControl",
                                currentState.allowGuestControl);
                        final boolean changed = allowed != currentState.allowGuestControl;
                        currentState.allowGuestControl = allowed;
                        main.post(() -> {
                            if (listener != null)
                                listener.onRoomControlPermissionsChanged(allowed, changed);
                        });
                    }
                    return;
                }
                RoomState merged;
                if ("/".equals(path) && "put".equals(eventType)) {
                    RoomState st = parseState(key, data);
                    merged = st;
                } else {
                    merged = applyPatch(currentState, data);
                    merged.roomKey = key;
                }
                RoomSyncCore.ApplyVerdict verdict = RoomSyncCore.shouldApply(
                        merged.stateSeq, guestSync.lastAppliedSeq(), merged.epoch, guestSync.lockedEpoch());
                if (verdict == RoomSyncCore.ApplyVerdict.EPOCH_CHANGED) {
                    // الجلسة أُنشئت من جديد بنفس كلمة السر — لسنا ضمنها بعد الآن
                    stopRealTimeStream();
                    stopHeartbeats();
                    activeRoomKey = null;
                    isHost = false;
                    currentState = null;
                    guestSync.reset();
                    knownMemberIds.clear();
                    main.post(() -> {
                        if (listener != null)
                            listener.onRoomDeletedOrClosed("أُعيد إنشاء الغرفة بجلسة جديدة");
                    });
                    return;
                }
                if (verdict == RoomSyncCore.ApplyVerdict.APPLY) {
                    guestSync.lockedEpochFirst(merged.epoch);
                    dispatchState(merged);
                } else {
                    // حالة قديمة: تجاهل حقول التشغيل لكن حدّث الأعضاء إن تغيروا
                    maybeDispatchMembersOnly(merged);
                }
            }
        } catch (Exception ignored) {}
    }

    private void handleMemberPatch(String key, String path, Object dataObj) {
        boolean joined = false;
        String joinName = "ضيف";
        try {
            if (dataObj instanceof JSONObject) {
                JSONObject mo = (JSONObject) dataObj;
                String id = path.startsWith("/members/") ? path.substring("/members/".length()) : "";
                if (!id.isEmpty() && mo.has("lastSeen")) {
                    long ls = mo.optLong("lastSeen", 0L);
                    joined = !deviceId.equals(id) && !knownMemberIds.contains(id);
                    if (joined) joinName = mo.optString("name", "ضيف");
                    if (currentState != null) {
                        boolean found = false;
                        for (RoomMember m : currentState.members) {
                            if (m.id.equals(id)) { found = true; m.lastSeen = ls; m.name = mo.optString("name", m.name); break; }
                        }
                        if (!found && serverNowMs() - ls <= MEMBER_STALE_MS) {
                            RoomMember m = new RoomMember();
                            m.id = id; m.name = mo.optString("name", "مستمع");
                            m.isHost = mo.optBoolean("isHost", false); m.lastSeen = ls;
                            currentState.members.add(m);
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        // لقطة كاملة مُرَدَّدة: تصحح المغادرين والمنتهيين صلاحيتهم
        long now = System.currentTimeMillis();
        if (now - lastMembersFetchAt > MEMBERS_FULL_FETCH_DEBOUNCE_MS) {
            lastMembersFetchAt = now;
            executor.execute(() -> fetchFullSnapshot(key));
        }
        if (joined) {
            // انضم ضيف: المضيف ينشر مرساة طازجة فوراً ليبدأ من موضع دقيق
            if (isHost) {
                publisher.requestPublish();
                executor.execute(this::publishLoop);
            }
            int count = currentState != null ? currentState.members.size() : 0;
            final String name = joinName;
            main.post(() -> {
                if (listener != null && streaming)
                    listener.onRoomMembersChanged(count, name, null);
            });
        }
    }

    private long lastMembersFetchAt = 0L;

    private void fetchFullSnapshot(String key) {
        try {
            long t0 = System.currentTimeMillis();
            Request req = new Request.Builder().url(roomUrl(key)).get().build();
            try (Response resp = apiClient.newCall(req).execute()) {
                syncClockFromResponse(resp, t0);
                if (!resp.isSuccessful() || resp.body() == null) return;
                String body = resp.body().string();
                if (body == null || body.trim().equals("null")) return;
                RoomState st = parseState(key, new JSONObject(body));
                RoomSyncCore.ApplyVerdict verdict = RoomSyncCore.shouldApply(
                        st.stateSeq, guestSync.lastAppliedSeq(), st.epoch, guestSync.lockedEpoch());
                if (verdict == RoomSyncCore.ApplyVerdict.APPLY) {
                    guestSync.lockedEpochFirst(st.epoch);
                    dispatchState(st);
                } else {
                    maybeDispatchMembersOnly(st);
                }
            }
        } catch (Exception ignored) {}
    }

    private void maybeDispatchMembersOnly(RoomState st) {
        if (currentState == null || st == null) return;
        boolean changed = st.members.size() != currentState.members.size();
        if (!changed) {
            for (RoomMember m : st.members) {
                boolean known = false;
                for (RoomMember o : currentState.members) { if (o.id.equals(m.id)) { known = true; break; } }
                if (!known) { changed = true; break; }
            }
        }
        if (!changed) return;
        currentState = st;
        int count = st.members.size();
        main.post(() -> {
            if (listener != null && streaming) listener.onRoomMembersChanged(count, null, null);
        });
    }

    // ═══════════════════════════════════════════════════════════
    // التوزيع والإشعارات
    // ═══════════════════════════════════════════════════════════

    private void dispatchState(RoomState st) {
        currentState = st;
        Set<String> activeIds = new HashSet<>();
        String joined = null;
        String left = null;
        for (RoomMember m : st.members) {
            activeIds.add(m.id);
            if (!knownMemberIds.contains(m.id) && !deviceId.equals(m.id)) {
                joined = m.name;
            }
        }
        for (String oldId : knownMemberIds) {
            if (!activeIds.contains(oldId) && !deviceId.equals(oldId)) {
                left = "ضيف";
            }
        }
        knownMemberIds.clear();
        knownMemberIds.addAll(activeIds);

        final String jName = joined;
        final String lName = left;
        final int count = st.members.size();
        main.post(() -> {
            if (listener != null && streaming) {
                if (jName != null || lName != null) {
                    listener.onRoomMembersChanged(count, jName, lName);
                }
                listener.onRoomStateUpdated(st);
            }
        });
    }

    // ═══════════════════════════════════════════════════════════
    // نبضات القلب — حضور الأعضاء + مرساة المضيف (مُدمجة)
    // ═══════════════════════════════════════════════════════════

    private void startHeartbeats(String key) {
        stopHeartbeats();
        heartbeatRunnable = new Runnable() {
            @Override
            public void run() {
                if (!streaming || !key.equals(activeRoomKey)) return;
                final String k = key;
                executor.execute(() -> {
                    upsertHeartbeat(k);
                    if (isHost) {
                        // مرساة دورية عبر الناشر المُدمج: تُقرأ الحالة لحظة الإرسال
                        publisher.requestPublish();
                        publishLoop();
                    } else {
                        // مراقب المرساة: المضيف الحي يحدّث الحالة كل ≤6 ث؛
                        // إن تجاوزت 18 ث بلا تحديث فهو ميت/منقطع — إيقاف احترازي
                        RoomState st = currentState;
                        if (streaming && st != null && st.isPlaying
                                && MusicService.isPlayingStatic
                                && (serverNowMs() - st.updatedAt) > ANCHOR_WATCHDOG_MS) {
                            main.post(() -> {
                                if (listener != null) listener.onHostAnchorStale();
                            });
                        }
                    }
                });
                main.postDelayed(this, isHost ? HOST_ANCHOR_HEARTBEAT_MS : MEMBER_HEARTBEAT_MS);
            }
        };
        main.postDelayed(heartbeatRunnable, isHost ? HOST_ANCHOR_HEARTBEAT_MS : MEMBER_HEARTBEAT_MS);
    }

    private void stopHeartbeats() {
        if (heartbeatRunnable != null) {
            main.removeCallbacks(heartbeatRunnable);
            heartbeatRunnable = null;
        }
    }

    private void stopRealTimeStream() {
        streaming = false;
        Call c = activeStreamCall;
        activeStreamCall = null;
        if (c != null) {
            try { c.cancel(); } catch (Exception ignored) {}
        }
        Thread t = streamThread;
        streamThread = null;
        if (t != null) t.interrupt();
    }

    // ═══════════════════════════════════════════════════════════
    // التحويل والتحليل
    // ═══════════════════════════════════════════════════════════

    private static RoomSyncCore.CoreRoomState toCore(RoomState st) {
        RoomSyncCore.CoreRoomState cs = new RoomSyncCore.CoreRoomState();
        cs.roomKey = st.roomKey; cs.epoch = st.epoch; cs.stateSeq = st.stateSeq; cs.byId = st.byId;
        cs.hostId = st.hostId; cs.allowGuestControl = st.allowGuestControl;
        cs.videoId = st.videoId; cs.title = st.title; cs.artist = st.artist; cs.thumb = st.thumb;
        cs.audioUrl = st.audioUrl; cs.isLive = st.isLive; cs.isPlaying = st.isPlaying;
        cs.positionMs = st.positionMs; cs.updatedAt = st.updatedAt;
        return cs;
    }

    private RoomState applyPatch(RoomState existing, JSONObject patch) {
        RoomState st = existing != null ? copyState(existing) : new RoomState();
        if (patch.has("name")) st.name = patch.optString("name", st.name);
        if (patch.has("hostId")) st.hostId = patch.optString("hostId", st.hostId);
        if (patch.has("epoch")) st.epoch = patch.optLong("epoch", st.epoch);
        if (patch.has("stateSeq")) st.stateSeq = patch.optLong("stateSeq", st.stateSeq);
        if (patch.has("byId")) st.byId = patch.optString("byId", st.byId);
        if (patch.has("allowGuestControl")) st.allowGuestControl = patch.optBoolean("allowGuestControl", st.allowGuestControl);
        if (patch.has("videoId")) st.videoId = patch.optString("videoId", st.videoId);
        if (patch.has("title")) st.title = patch.optString("title", st.title);
        if (patch.has("artist")) st.artist = patch.optString("artist", st.artist);
        if (patch.has("thumb")) st.thumb = patch.optString("thumb", st.thumb);
        if (patch.has("audioUrl")) st.audioUrl = patch.optString("audioUrl", st.audioUrl);
        if (patch.has("isLive")) st.isLive = patch.optBoolean("isLive", st.isLive);
        if (patch.has("isPlaying")) st.isPlaying = patch.optBoolean("isPlaying", st.isPlaying);
        if (patch.has("positionMs")) st.positionMs = patch.optLong("positionMs", st.positionMs);
        if (patch.has("updatedAt")) st.updatedAt = patch.optLong("updatedAt", st.updatedAt);
        return st;
    }

    private static RoomState copyState(RoomState src) {
        RoomState st = new RoomState();
        st.roomKey = src.roomKey; st.name = src.name; st.hostId = src.hostId;
        st.allowGuestControl = src.allowGuestControl; st.epoch = src.epoch;
        st.stateSeq = src.stateSeq; st.byId = src.byId;
        st.videoId = src.videoId; st.title = src.title; st.artist = src.artist;
        st.thumb = src.thumb; st.audioUrl = src.audioUrl; st.isLive = src.isLive;
        st.isPlaying = src.isPlaying; st.positionMs = src.positionMs; st.updatedAt = src.updatedAt;
        st.members = new ArrayList<>(src.members);
        return st;
    }

    private RoomState parseState(String key, JSONObject o) {
        RoomState st = new RoomState();
        st.roomKey = key;
        st.name = o.optString("name", "غرفة استماع");
        st.hostId = o.optString("hostId", "");
        st.epoch = o.optLong("epoch", 0L);
        st.stateSeq = o.optLong("stateSeq", 0L);
        st.byId = o.optString("byId", "");
        st.allowGuestControl = o.optBoolean("allowGuestControl", false);
        st.videoId = o.optString("videoId", "");
        st.title = o.optString("title", "");
        st.artist = o.optString("artist", "");
        st.thumb = o.optString("thumb", "");
        st.audioUrl = o.optString("audioUrl", "");
        st.isLive = o.optBoolean("isLive", false);
        st.isPlaying = o.optBoolean("isPlaying", false);
        st.positionMs = o.optLong("positionMs", 0L);
        st.updatedAt = o.optLong("updatedAt", 0L);

        long now = serverNowMs();
        JSONObject membersObj = o.optJSONObject("members");
        if (membersObj != null) {
            Iterator<String> it = membersObj.keys();
            while (it.hasNext()) {
                String id = it.next();
                JSONObject mo = membersObj.optJSONObject(id);
                if (mo == null) continue;
                long ls = mo.optLong("lastSeen", 0L);
                if (now - ls <= MEMBER_STALE_MS) {
                    RoomMember m = new RoomMember();
                    m.id = id;
                    m.name = mo.optString("name", "مستمع");
                    m.isHost = mo.optBoolean("isHost", false);
                    m.lastSeen = ls;
                    st.members.add(m);
                }
            }
        }
        return st;
    }
}
