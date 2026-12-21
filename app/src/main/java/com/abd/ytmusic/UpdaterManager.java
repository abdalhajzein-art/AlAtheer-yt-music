package com.abd.ytmusic;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * محدّث داخلي: يفحص أحدث إصدار من GitHub Releases عند فتح التطبيق (بحد أقصى
 * فحص واحد كل 4 ساعات)، وينزّل التحديث بصمت في الخلفية إلى مجلد خاص بالتطبيق،
 * ثم يعرض نافذة سفلية بأناقة التطبيق لتثبيته بلمسة واحدة — التثبيت يحافظ
 * على كل البيانات لأن البناء من GitHub موقّع بنفس مفتاح النسخة المثبتة.
 *
 * ترقيم الإصدارات: الوسم على GitHub بصيغة "v{versionCode}" (مثل v16)،
 * والإصدار الجديد يُكتشف فقط عندما يزيد رقمه عن versionCode المثبت.
 */
public class UpdaterManager {

    /** المستودع على GitHub (صيغة owner/repo) — يملؤه سكربت النشر تلقائياً قبل الرفع. */
    private static final String GITHUB_REPO = "abdalhajzein-art/AlAtheer-yt-music";
    private static final String API_LATEST =
            "https://api.github.com/repos/" + GITHUB_REPO + "/releases/latest";
    private static final long CHECK_INTERVAL_MS = 4L * 60 * 60 * 1000L; // فحص كل 4 ساعات
    private static final long SNOOZE_MS = 24L * 60 * 60 * 1000L;      // "لاحقاً" = يوم كامل
    private static final long MIN_APK_BYTES = 100_000L;               // دليل سلامة الملف

    private static volatile UpdaterManager instance;

    private final Context appContext;
    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final OkHttpClient client = new OkHttpClient();

    private static final class ReleaseInfo {
        int versionCode;
        String title = "";
        String apkUrl = "";
        long apkSize = 0L;
    }

    private UpdaterManager(Context context) {
        appContext = context.getApplicationContext();
        prefs = appContext.getSharedPreferences("altheer_updater", Context.MODE_PRIVATE);
    }

    public static UpdaterManager get(Context context) {
        if (instance == null) {
            synchronized (UpdaterManager.class) {
                if (instance == null) instance = new UpdaterManager(context);
            }
        }
        return instance;
    }

    // ═══════════════════════════════════════════════════════════
    // نقطة الدخول: تُستدعى عند كل فتح للتطبيق
    // ═══════════════════════════════════════════════════════════

    /** يفحص التحديث عند فتح التطبيق (مضبوط داخلياً) وينزّله ثم يستأذن المستخدم للتثبيت. */
    public void onAppOpened(Activity activity) {
        if ("abdalhajzein-art/AlAtheer-yt-music".equals(GITHUB_REPO)) return; // المستودع لم يُضبط بعد — لا فحص
        long now = System.currentTimeMillis();
        if (now < prefs.getLong("snooze_until", 0L)) return;      // المستخدم قال "لاحقاً"
        if (now - prefs.getLong("last_check", 0L) < CHECK_INTERVAL_MS) return;
        prefs.edit().putLong("last_check", now).apply();
        executor.execute(() -> {
            ReleaseInfo info = fetchLatestRelease();
            if (info == null || info.versionCode <= ownVersionCode()) return;
            File apk = new File(updateDir(), "altheer-" + info.versionCode + ".apk");
            // نظّف ملفات تحديث قديمة من إصدارات سابقة
            File[] olds = updateDir().listFiles();
            if (olds != null) for (File f : olds) if (!f.getName().equals(apk.getName())) f.delete();
            // نزّل مرة واحدة فقط ثم اعرض التثبيت عند كل فتح حتى يثبّت
            if (!apk.exists() || apk.length() != info.apkSize) {
                if (!download(info.apkUrl, apk)) return;
            }
            main.post(() -> {
                if (isAlive(activity)) showUpdateSheet(activity, info, apk);
            });
        });
    }

    // ═══════════════════════════════════════════════════════════
    // جلب الإصدار الأحدث من GitHub Releases
    // ═══════════════════════════════════════════════════════════

    private ReleaseInfo fetchLatestRelease() {
        try (Response resp = client.newCall(new Request.Builder()
                .url(API_LATEST)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "AlAtheer-Updater")
                .build()).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return null; // 404 = لا إصدارات
            JSONObject o = new JSONObject(resp.body().string());
            ReleaseInfo r = new ReleaseInfo();
            r.versionCode = parseVersionCode(o.optString("tag_name", ""));
            r.title = o.optString("name", o.optString("tag_name", ""));
            if (r.versionCode <= 0) return null;
            JSONArray assets = o.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (a.optString("name", "").endsWith(".apk")) {
                        r.apkUrl = a.optString("browser_download_url", "");
                        r.apkSize = a.optLong("size", 0L);
                        break;
                    }
                }
            }
            return r.apkUrl.isEmpty() ? null : r;
        } catch (Exception e) {
            return null; // فشل صامت — الفحص القادم عند الفتح التالي
        }
    }

    private static int parseVersionCode(String tag) {
        if (tag == null) return -1;
        StringBuilder sb = new StringBuilder();
        for (char c : tag.toCharArray()) if (c >= '0' && c <= '9') sb.append(c);
        return sb.length() == 0 ? -1 : Integer.parseInt(sb.toString());
    }

    private int ownVersionCode() {
        try {
            PackageInfo pi = appContext.getPackageManager()
                    .getPackageInfo(appContext.getPackageName(), 0);
            return (Build.VERSION.SDK_INT >= 28) ? (int) pi.getLongVersionCode() : pi.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return -1;
        }
    }

    // ═══════════════════════════════════════════════════════════
    // تنزيل التحديث بصمت
    // ═══════════════════════════════════════════════════════════

    private File updateDir() {
        File dir = new File(appContext.getExternalFilesDir(null), "updates");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private boolean download(String url, File out) {
        try (Response resp = client.newCall(new Request.Builder().url(url).build()).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return false;
            File tmp = new File(out.getAbsolutePath() + ".part");
            ResponseBody body = resp.body();
            try (InputStream in = body.byteStream(); FileOutputStream fos = new FileOutputStream(tmp)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
            }
            if (tmp.length() < MIN_APK_BYTES) { tmp.delete(); return false; } // صفحة خطأ لا APK
            return tmp.renameTo(out);
        } catch (IOException e) {
            return false;
        }
    }

    // ═══════════════════════════════════════════════════════════
    // واجهة الاستئذان — نافذة سفلية بنمط التطبيق
    // ═══════════════════════════════════════════════════════════

    private void showUpdateSheet(Activity activity, ReleaseInfo info, File apk) {
        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        LinearLayout outer = new LinearLayout(activity);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundResource(R.drawable.bg_sheet_dark);
        outer.setPadding(0, dp(activity, 10), 0, dp(activity, 18));

        View handle = new View(activity);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(activity, 42), dp(activity, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(activity, 12);
        handle.setLayoutParams(hlp);
        handle.setBackgroundResource(R.drawable.bg_drag_handle);
        outer.addView(handle);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 4));
        outer.addView(root);

        TextView title = new TextView(activity);
        title.setText("تحديث جديد جاهز للتثبيت 🎁");
        title.setTextColor(Color.parseColor("#F5F5F7"));
        title.setTextSize(17);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(0, 0, 0, dp(activity, 8));
        root.addView(title);

        TextView msg = new TextView(activity);
        msg.setText("الإصدار " + info.title + " متاح الآن (" + (info.apkSize / (1024 * 1024)) + " ميغابايت).\n"
                + "التثبيت يحافظ على كل بياناتك وقوائمك وإعداداتك.");
        msg.setTextColor(Color.parseColor("#B9B9C4"));
        msg.setTextSize(14);
        msg.setLineSpacing(dp(activity, 2), 1f);
        msg.setPadding(0, 0, 0, dp(activity, 16));
        root.addView(msg);

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(row);

        TextView later = new TextView(activity);
        later.setText("لاحقاً");
        later.setTextColor(Color.parseColor("#EAEAF0"));
        later.setTextSize(15);
        later.setGravity(Gravity.CENTER);
        later.setBackgroundResource(R.drawable.bg_chip_modern);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                dp(activity, 44), 1f);
        lp.setMarginEnd(dp(activity, 8));
        later.setLayoutParams(lp);
        later.setOnClickListener(v -> {
            prefs.edit().putLong("snooze_until", System.currentTimeMillis() + SNOOZE_MS).apply();
            dialog.dismiss();
        });
        row.addView(later);

        TextView install = new TextView(activity);
        install.setText("تثبيت الآن");
        install.setTextColor(Color.parseColor("#0B0B10"));
        install.setTextSize(15);
        install.setTypeface(null, Typeface.BOLD);
        install.setGravity(Gravity.CENTER);
        install.setBackgroundResource(R.drawable.bg_chip_active);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0,
                dp(activity, 44), 1.4f);
        install.setLayoutParams(ip);
        install.setOnClickListener(v -> {
            dialog.dismiss();
            promptInstall(activity, apk);
        });
        row.addView(install);

        dialog.setContentView(outer);
        dialog.show();
    }

    private void promptInstall(Activity activity, File apk) {
        // أندرويد 8+ يطلب إذن "تثبيت تطبيقات غير معروفة" لهذا التطبيق مرة واحدة
        if (Build.VERSION.SDK_INT >= 26
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(activity,
                    "اسمح للأثير بتثبيت التطبيقات من هذه الشاشة مرة واحدة، ثم اضغط \"تثبيت الآن\" مجدداً",
                    Toast.LENGTH_LONG).show();
            activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName())));
            return;
        }
        Uri uri = FileProvider.getUriForFile(activity,
                activity.getPackageName() + ".fileprovider", apk);
        Intent it = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            activity.startActivity(it);
        } catch (Exception e) {
            Toast.makeText(activity, "تعذر فتح المثبّت — أعد المحاولة", Toast.LENGTH_SHORT).show();
        }
    }

    // ═══════════════════════════════════════════════════════════

    private static boolean isAlive(Activity a) {
        return !a.isFinishing() && !a.isDestroyed();
    }

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}
