package com.abd.ytmusic;

import java.util.ArrayList;
import java.util.List;

/**
 * RoomSyncCore — نواة بروتوكول مزامنة الغرف (Pure Java، بلا أي اعتماد على أندرويد أو الشبكة).
 *
 * هذه النواة هي "العقل" الذي يستخدمه RoomSyncManager داخل التطبيق، وتُستخدم
 * نفسها حرفياً في محاكاة السيناريوهات (SimMain)، فكل تحسين أو اختبار هنا
 * يتحقق بنفس المنطق الذي يعمل على الهاتف.
 *
 * المبادئ الهندسية للبروتوكول:
 *  1. كاتب أحيد (Single Writer): المضيف وحده يكتب حالة التشغيل. الضيوف
 *     المسموح لهم بالتحكم يرسلون "طلبات" يطبقها المضيف ثم ينشر الحالة.
 *     هذا يلغي سباقات "آخر كاتب يفوز" التي كانت تسبب اللوب والتبديل العشوائي.
 *  2. ترقيم الحالة (stateSeq): كل نشر يرفع العداد رتيباً، وأي جهاز يستقبل
 *     حالة أقدم من آخر ما طبقه يتجاهلها — فلا يمكن لقطة قديمة أو كتابة
 *     متأخرة أن تعيد الأغنية/البوستر السابقين.
 *  3. حقبة الغرفة (epoch): هوية الجلسة؛ إذا حُذفت الغرفة وأُنشئت بنفس كلمة
 *     السر يكتشف الضيف القديم تغير الحقبة ويعتبر نفسه خارج الجلسة.
 *  4. الناشر المُدمج (Coalescing Publisher): كتابة واحدة في الجو في أي لحظة،
 *     وأي طلبات نشر إضافية تُدمج وتُرسل لقطة واحدة طازجة (تُقرأ الحالة عند
 *     الإرسال لا عند الطلب) — فلا تتراكم كتابات قديمة خلف بعضها.
 *  5. نشر مرحلي للأغنية: عند تبديل أغنية يعلن المضيف أولاً {الأغنية الجديدة،
 *     متوقفة، موضع 0} فيجهّزها الضيوف بلا صوت وبالتوازي مع استخراج صوت
 *     المضيف، ثم عند بدء التشغيل الفعلي عنده ينشر {مشغّلة، الموضع الفعلي}
 *     فيبدأ الضيوف — لا يمكن أن تسبق أغنية الضيف صوت المضيف إطلاقاً.
 */
public final class RoomSyncCore {

    private RoomSyncCore() {}

    /** ثوابت البروتوكول */
    public static final long DRIFT_CORRECTION_THRESHOLD_MS = 1800L;
    public static final long DRIFT_COOLDOWN_MS = 3500L;
    public static final long SONG_SWITCH_SETTLE_MS = 4000L;
    /** نافذة الهبوط الدقيق: بعد لحظة الهبوط (أول تشغيل بعد التحضير) تُصحّح
     *  الانجرافات الصغيرة بعتبة أدق بكثير — كي يلتصق الضيف بموضع المضيف
     *  "بدون أي ذرة ارتباك" ثم يعود للتصحيح اللطيف المعتاد. */
    public static final long PRECISION_LANDING_WINDOW_MS = 6000L;
    public static final long PRECISION_LANDING_THRESHOLD_MS = 600L;

    // ═══════════════════════════════════════════════════════════
    // نموذج الحالة المشتركة
    // ═══════════════════════════════════════════════════════════

    /** حالة الغرفة كما تُخزَّن في قاعدة البيانات — أغنية+بوستر ذرّيان (نُشران معاً دائماً). */
    public static class CoreRoomState {
        public String roomKey = "";
        public long epoch = 0L;
        public long stateSeq = 0L;      // رتيب تصاعدي؛ الحارس يرفض ما دونه
        public String byId = "";        // كاتب الحالة (معرّف المضيف)
        public String hostId = "";
        public boolean allowGuestControl = false;
        public String videoId = "";
        public String title = "";
        public String artist = "";
        public String thumb = "";
        public String audioUrl = "";
        public boolean isLive = false;
        public boolean isPlaying = false;
        public long positionMs = 0L;
        public long updatedAt = 0L;     // بتوقيت الخادم

        public CoreRoomState copy() {
            CoreRoomState c = new CoreRoomState();
            c.roomKey = roomKey; c.epoch = epoch; c.stateSeq = stateSeq; c.byId = byId;
            c.hostId = hostId; c.allowGuestControl = allowGuestControl;
            c.videoId = videoId; c.title = title; c.artist = artist; c.thumb = thumb;
            c.audioUrl = audioUrl; c.isLive = isLive; c.isPlaying = isPlaying;
            c.positionMs = positionMs; c.updatedAt = updatedAt;
            return c;
        }
    }

    // ═══════════════════════════════════════════════════════════
    // حارس النضارة — قلب منع اللوب والعودة للماضي
    // ═══════════════════════════════════════════════════════════

    /** نتيجة فحص نضارة حالة واردة. */
    public enum ApplyVerdict { APPLY, IGNORE_STALE, EPOCH_CHANGED }

    /**
     * هل تُطبَّق هذه الحالة؟
     * - EPOCH_CHANGED: الغرفة أُنشئت من جديد (جلسة مختلفة بنفس كلمة السر).
     * - IGNORE_STALE: رقم تسلسل قديم/مكرر (لقطة متأخرة أو كتابة سبقت) — تُتجاهل.
     * - APPLY: حالة جديدة فعلاً.
     * ملاحظة: myEpoch == 0 يعني "لم نقفل على حقبة بعد" (أول استقبال).
     */
    public static ApplyVerdict shouldApply(long incomingSeq, long lastAppliedSeq,
                                           long incomingEpoch, long myEpoch) {
        if (myEpoch != 0L && incomingEpoch != 0L && incomingEpoch != myEpoch) {
            return ApplyVerdict.EPOCH_CHANGED;
        }
        if (incomingSeq <= lastAppliedSeq) {
            return ApplyVerdict.IGNORE_STALE;
        }
        return ApplyVerdict.APPLY;
    }

    // ═══════════════════════════════════════════════════════════
    // قرار الضيف — منطق تطبيق الحالة محلياً (دالة نقية عدا الذاكرة)
    // ═══════════════════════════════════════════════════════════

    /** أنواع أفعال التطبيق التي قد يطلبها القرار. */
    public enum ActionType {
        /** تبديل الأغنية: جهّز الأغنية الجديدة عند الموضع المطلوب ثم توقف حتى إعلان التشغيل. */
        SWITCH_SONG_PAUSED,
        /** ابدأ التشغيل. */
        PLAY,
        /** أوقف التشغيل. */
        PAUSE,
        /** ابحث إلى موضع معين. */
        SEEK,
        /** أغلق المضيف المشغّل كلياً: "لا أغنية في الغرفة" — أطفئ المشغّل عند الضيف
         *  (خدمة + واجهة) بدل إبقائه معلقاً متوقفاً على أغنية سابقة. */
        CLOSE_PLAYER
    }

    public static class GuestAction {
        public final ActionType type;
        public final long atMs;          // للمحاكاة: زمن محلي تقديري لتنفيذ الفعل
        public final long seekToMs;      // للـSEEK
        GuestAction(ActionType t, long at, long seek) { type = t; atMs = at; seekToMs = seek; }
        public static GuestAction none() { return null; }
        @Override public String toString() {
            return type + (type == ActionType.SEEK ? "@" + seekToMs : "");
        }
    }

    /**
     * متتبع حالة الطرف المستقبِل (ضيف). يعطي قرارات تطبيق حتمية اعتماداً على:
     * حالة الغرفة الواردة + الحالة المحلية. لا يلمس الشبكة ولا يشغّل شيئاً.
     * نفس الكائن يُستخدم في التطبيق (عبر RoomSyncManager) وفي المحاكاة.
     */
    public static final class GuestSync {
        private long lastAppliedSeq = 0L;
        private long lockedEpoch = 0L;
        private String syncedVideoId = "";
        private boolean awaitingSong = false;    // الأغنية قيد التحضير (غير جاهزة بعد)
        private long pendingSeekMs = -1L;
        private long lastSeekAtMs = 0L;   // ليس MIN_VALUE: الطرح كان يفيض فيقتل أول تصحيح انجراف
        private long lastRemotePlayingAtMs = Long.MIN_VALUE;
        private long lastLandedAtServerMs = Long.MIN_VALUE; // لحظة الهبوط (أول تشغيل بعد التحضير)

        public long lastAppliedSeq() { return lastAppliedSeq; }
        public long lockedEpoch() { return lockedEpoch; }
        public String syncedVideoId() { return syncedVideoId; }
        public boolean isAwaitingSong() { return awaitingSong; }

        /** يقفل الحقبة عند أول استقبال (للاستخدام من طبقة النقل بعد فحص shouldApply). */
        public void lockedEpochFirst(long epoch) {
            if (lockedEpoch == 0L && epoch != 0L) lockedEpoch = epoch;
        }

        /**
         * @param state          الحالة الواردة (بعد فحص shouldApply)
         * @param serverNowMs     "الآن" بتوقيت الخادم (لحساب الموضع المستهدف)
         * @param localVideoId   الأغنية المشغلة محلياً حالياً
         * @param localPrepared  هل المشغل المحلي جاهز (انتهى التحميل)؟
         * @param localPlaying   هل يعمل الآن؟
         * @param localPosMs     الموضع المحلي الحالي
         */
        public List<GuestAction> onRemoteState(CoreRoomState state, long serverNowMs,
                                               String localVideoId, boolean localPrepared,
                                               boolean localPlaying, long localPosMs) {
            List<GuestAction> out = new ArrayList<>();

            // 1) قفل الحقبة أول مرة
            if (lockedEpoch == 0L && state.epoch != 0L) lockedEpoch = state.epoch;

            // 2) تبديل أغنية: فوري، بلا مهلات تبريد (التسلسل يضمن النضارة)
            boolean songChanged = state.videoId != null && !state.videoId.isEmpty()
                    && !state.videoId.equals(syncedVideoId);
            // الضيف المتحكم طلب هذه الأغنية أصلاً وهو يشغلها الآن: لا تعد
            // تحضيرها (وإلا قطعتها المرحلة 1 المتوقفة لحظة طلبها) — اكتفِ
            // بمزامنة التشغيل/الإيقاف عليها
            if (songChanged && state.videoId.equals(localVideoId) && !awaitingSong) {
                songChanged = false;
                syncedVideoId = state.videoId;
            }
            if (songChanged) {
                syncedVideoId = state.videoId;
                awaitingSong = true;              // يبدأ "قيد التحضير"
                long target = state.isLive ? -1L : targetPositionMs(state, serverNowMs);
                pendingSeekMs = target;
                lastAppliedSeq = state.stateSeq;
                out.add(new GuestAction(ActionType.SWITCH_SONG_PAUSED, 0L, Math.max(0L, target)));
                return out;   // التشغيل/الإيقاف يأتيان من تحديث لاحق بعد الجاهزية
            }

            // 3) الحالة نفسها وصلت متأخرة (نفس الأغنية): حدّث العداد فقط
            lastAppliedSeq = Math.max(lastAppliedSeq, state.stateSeq);

            // 3-ب) إخلاء الغرفة: أغلق المضيف المشغّل ("لا أغنية في الغرفة") —
            //      أطفئ مشغّل الضيف كلياً (خدمة + واجهة) بدل إبقائه معلقاً
            //      متوقفاً على الأغنية السابقة. ولا شيء لو لم تكن هناك أغنية أصلاً.
            if (state.videoId == null || state.videoId.isEmpty()) {
                if (syncedVideoId != null && !syncedVideoId.isEmpty()) {
                    syncedVideoId = "";
                    awaitingSong = false;
                    pendingSeekMs = -1L;
                    out.add(new GuestAction(ActionType.CLOSE_PLAYER, 0L, 0L));
                }
                return out;
            }

            // 4) الأغنية المحلية غريبة (تقديم تلقائي محلي انحرف عن المضيف؟) — صحّح فوراً
            if (!awaitingSong && localVideoId != null && !localVideoId.isEmpty()
                    && !localVideoId.equals(state.videoId)) {
                awaitingSong = true;
                long target = state.isLive ? -1L : targetPositionMs(state, serverNowMs);
                pendingSeekMs = target;
                out.add(new GuestAction(ActionType.SWITCH_SONG_PAUSED, 0L, Math.max(0L, target)));
                return out;
            }

            // 5) أثناء التحضير: انتظر الجاهزية، واحفظ الطلب إن كان تشغيلاً
            if (awaitingSong) {
                if (!localPrepared) {
                    if (state.isPlaying) lastRemotePlayingAtMs = serverNowMs;
                    return out;
                }
                awaitingSong = false;
                // هبوط دقيق: الهدف يُستنبط من هذه الحالة لحظة الجاهزية.
                // (pendingSeekMs محسوب لحظة الإرسال وقد تقدّم المضيف أو أوقف
                // منذ ذلك — الاستنباط الطازج هو الصحيح دائماً)
                if (!state.isLive) {
                    out.add(new GuestAction(ActionType.SEEK, 0L, Math.max(0L, targetPositionMs(state, serverNowMs))));
                }
                pendingSeekMs = -1L;
                if (state.isPlaying != localPlaying) {
                    if (state.isPlaying) {
                        lastLandedAtServerMs = serverNowMs;
                        out.add(new GuestAction(ActionType.PLAY, 0L, 0L));
                    } else {
                        out.add(new GuestAction(ActionType.PAUSE, 0L, 0L));
                    }
                }
                return out;
            }

            // 6) مزامنة تشغيل/إيقاف لحظية
            if (state.isPlaying != localPlaying) {
                out.add(state.isPlaying
                        ? new GuestAction(ActionType.PLAY, 0L, 0L)
                        : new GuestAction(ActionType.PAUSE, 0L, 0L));
            }

            // 7) تصحيح انجراف لطيف (فقط أثناء التشغيل ولمباشر حديث عن المضيف)
            //    في نافذة الهبوط الدقيق (بعد أول تشغيل) تُستخدم عتبة أدق بكثير
            //    كي يلتصق موضع الضيف بموضع المضيف منذ اللحظة الأولى
            if (!state.isLive && state.isPlaying && localPrepared && localPlaying) {
                long target = targetPositionMs(state, serverNowMs);
                long drift = localPosMs - target;
                boolean precisionWindow = lastLandedAtServerMs != Long.MIN_VALUE
                        && (serverNowMs - lastLandedAtServerMs) < PRECISION_LANDING_WINDOW_MS;
                long threshold = precisionWindow ? PRECISION_LANDING_THRESHOLD_MS : DRIFT_CORRECTION_THRESHOLD_MS;
                boolean seekCooldownPassed = (serverNowMs - lastSeekAtMs) > DRIFT_COOLDOWN_MS;
                if (Math.abs(drift) > threshold && seekCooldownPassed) {
                    lastSeekAtMs = serverNowMs;
                    out.add(new GuestAction(ActionType.SEEK, 0L, target));
                }
            }
            return out;
        }

        /** يُستدعى عندما يصبح المشغل جاهزاً فعلاً (STATE_READY) لإكمال التحضير المعلّق. */
        public List<GuestAction> onLocalPrepared(CoreRoomState state, long serverNowMs,
                                                 boolean localPlaying) {
            List<GuestAction> out = new ArrayList<>();
            if (!awaitingSong || state == null) return out;
            awaitingSong = false;
            // هبوط دقيق: الهدف من هذه الحالة لحظة الجاهزية (لا من قيمة الإرسال القديمة)
            if (!state.isLive) {
                out.add(new GuestAction(ActionType.SEEK, 0L, Math.max(0L, targetPositionMs(state, serverNowMs))));
            }
            pendingSeekMs = -1L;
            if (state.isPlaying != localPlaying) {
                if (state.isPlaying) {
                    lastLandedAtServerMs = serverNowMs;
                    out.add(new GuestAction(ActionType.PLAY, 0L, 0L));
                } else {
                    out.add(new GuestAction(ActionType.PAUSE, 0L, 0L));
                }
            }
            return out;
        }

        /** الموضع المستهدف بتعويض الزمن المنقضي منذ آخر تحديث (بمقياس خادم). */
        public static long targetPositionMs(CoreRoomState state, long serverNowMs) {
            if (state == null) return 0L;
            if (!state.isPlaying || state.isLive) return Math.max(0L, state.positionMs);
            long elapsed = serverNowMs - state.updatedAt;
            if (elapsed < 0 || elapsed > 60_000L) elapsed = 0L;
            return Math.max(0L, state.positionMs + elapsed);
        }

        public void reset() {
            lastAppliedSeq = 0L;
            lockedEpoch = 0L;
            syncedVideoId = "";
            awaitingSong = false;
            pendingSeekMs = -1L;
            lastSeekAtMs = 0L;
            lastLandedAtServerMs = Long.MIN_VALUE;
        }
    }

    // ═══════════════════════════════════════════════════════════
    // الناشر المُدمج — آلة حالة نقية لكتابة واحدة في الجو
    // ═══════════════════════════════════════════════════════════

    /** لقطة النشر: تُقرأ من مصدر الحقيقة لحظة الإرسال (لا لحظة الطلب). */
    public interface StateSource {
        CoreRoomState readCurrentState(boolean playIntent); // playIntent: هل النية تشغيل؟
    }

    /**
     * آلة نشر أحادية الطيران مع دمج:
     * - requestPublish(): علّم "متسخ" فقط — لا تصطف الطلبات خلف بعضها.
     * - tryStartWrite(): يُسأل قبل الإرسال؛ يعيد اللقطة الطازجة أو null.
     * - onWriteResult(): بعد اكتمال الكتابة؛ إن كان متسخاً يعيد جدولة كتابة.
     * الدمج يضمن أن أسوأ ما يمكن أن يحدث: كتابة قديمة تليها كتابة طازجة
     * واحدة — لا سلسلة كتابات قديمة تتراكم خلف شبكة بطيئة.
     */
    public static final class Publisher {
        private boolean inFlight = false;
        private boolean dirty = false;
        private long seqCounter = 0L;

        public void requestPublish() { dirty = true; }

        public boolean isBusy() { return inFlight || dirty; }

        /** يقرأ العداد الحالي (للمزامنة مع آخر تسلسل معروف من الخادم). */
        public long currentSeq() { return seqCounter; }

        /** يُعاد ضبط العداد بعد استقبال حالة أحدث من الخادم. */
        public void syncSeqFromServer(long serverSeq) {
            if (serverSeq > seqCounter) seqCounter = serverSeq;
        }

        /**
         * يحاول بدء كتابة. إن لم تكن هناك كتابة جارية ووُجد طلب معلّق:
         * يقرأ لقطة طازجة من المصدر، يرقّمها بتسلسل جديد ويُعيدها للإرسال.
         */
        public CoreRoomState tryStartWrite(StateSource source, boolean playIntent) {
            if (inFlight || !dirty || source == null) return null;
            dirty = false;
            inFlight = true;
            CoreRoomState snap = source.readCurrentState(playIntent);
            if (snap == null) { inFlight = false; return null; }
            snap.stateSeq = ++seqCounter;
            return snap;
        }

        /** بعد اكتمال الكتابة (نجاحاً أو فشلاً): إن وُجد طلب أحدث أعِد الجدولة. */
        public boolean onWriteResult() {
            inFlight = false;
            return dirty; // true = يوجد طلب أحدث؛ أعد المحاولة فوراً بلقطة طازجة
        }

        public void reset() {
            inFlight = false;
            dirty = false;
        }
    }
}
