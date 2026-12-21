#!/usr/bin/env bash
# ═══════════════════════════════════════════════════════════════
# نشر الأثير إلى GitHub وتفعيل البناء والإصدارات والتحديث الداخلي
# ───────────────────────────────────────────────────────────────
# شغّل هذا السكربت مرة واحدة من جذر مجلد المشروع على جهازك:
#   chmod +x deploy-to-github.sh && ./deploy-to-github.sh
#
# يتطلب:  git + GitHub CLI (تيرموكس: pkg install git gh)
#         ودخولاً مفعّلاً:      gh auth login
#
# يقوم بكل شيء: إنشاء المستودع، رفع أسرار التوقيع (من ملفك المحلي)،
# رفع الكود، وسم الإصدار، انتظار البناء، والتحقق من الإصدار النهائي.
# ═══════════════════════════════════════════════════════════════
set -euo pipefail

REPO_NAME="AlAtheer-yt-music"
say()  { printf '\n\033[1;36m════ %s ════\033[0m\n' "$1"; }
ok()   { printf '\033[1;32m✅ %s\033[0m\n' "$1"; }
die()  { printf '\033[1;31m❌ %s\033[0m\n' "$1" >&2; exit 1; }

# 0) يجب أن نكون في جذر المشروع
[ -f app/build.gradle ] || die "شغّل السكربت من جذر مجلد المشروع (المجلد الذي يحوي app/build.gradle)"

# 1) أدوات النشر
command -v git >/dev/null 2>&1 || die "ثبّت git أولاً (تيرموكس: pkg install git)"
command -v gh  >/dev/null 2>&1 || die "ثبّت GitHub CLI أولاً (تيرموكس: pkg install gh)"
gh auth status >/dev/null 2>&1 || die "سجّل الدخول إلى حسابك أولاً: gh auth login"
gh auth setup-git >/dev/null 2>&1 || true
ok "الأدوات جاهزة والحساب مفعّل"

# 2) اسم المستودع الكامل
OWNER="$(gh api user --jq .login)"
FULL="$OWNER/$REPO_NAME"
say "النشر إلى $FULL"

# 3) إنشاء المستودع إن لم يوجد (عام: المحدّث الداخلي ينزّل الإصدارات دون رموز دخول)
if gh repo view "$FULL" >/dev/null 2>&1; then
  ok "المستودع موجود أصلاً"
else
  gh repo create "$REPO_NAME" --public \
    --description "الأثير — مشغل موسيقى يوتيوب مع مزامنة غرف جماعية" >/dev/null
  ok "أُنشئ المستودع"
fi

# 4) أسرار التوقيع — من ملفك المحلي كي يطابق البناء توقيع نسختك المثبتة
#    (التحديث يُثبَّت فوق الحالي دون فقدان البيانات فقط بنفس المفتاح)
[ -f keystore.properties ] || die "أنشئ keystore.properties في جذر المشروع (انسخه من keystore.properties.example واملأ مسار ملف مفتاحك)"
KS_FILE="$(sed -n 's/^storeFile=//p' keystore.properties | head -1 | tr -d '\r')"
[ -n "$KS_FILE" ] && [ -f "$KS_FILE" ] || die "ملف المفتاح غير موجود: $KS_FILE"
base64 < "$KS_FILE" | tr -d '\n' > /tmp/alatheer-ks.b64
gh secret set ALTHEER_KEYSTORE_BASE64 --repo "$FULL" < /tmp/alatheer-ks.b64
gh secret set ALTHEER_STORE_PASSWORD --repo "$FULL" < <(sed -n 's/^storePassword=//p' keystore.properties | head -1 | tr -d '\r')
gh secret set ALTHEER_KEY_ALIAS      --repo "$FULL" < <(sed -n 's/^keyAlias=//p' keystore.properties | head -1 | tr -d '\r')
gh secret set ALTHEER_KEY_PASSWORD   --repo "$FULL" < <(sed -n 's/^keyPassword=//p' keystore.properties | head -1 | tr -d '\r')
rm -f /tmp/alatheer-ks.b64
ok "أسرار التوقيع الأربعة رُفعت (لن تُنشر في الكود)"

# 5) املأ اسم المستودع في المحدّث الداخلي إن لم يُملأ بعد
UPDATER="app/src/main/java/com/abd/ytmusic/UpdaterManager.java"
if grep -q 'OWNER/REPO' "$UPDATER"; then
  sed -i "s#OWNER/REPO#$FULL#" "$UPDATER"
  ok "المحدّث الداخلي صار يشير إلى $FULL"
else
  grep -q "GITHUB_REPO = \"$FULL\"" "$UPDATER" || die "اسم المستودع في UpdaterManager لا يطابق — راجعه يدوياً"
  ok "المحدّث الداخلي مضبوط أصلاً"
fi

# 6) رفع الكود
if [ ! -d .git ]; then git init -b main >/dev/null; fi
git config user.email  >/dev/null 2>&1 || git config user.email  "alatheer@local"
git config user.name   >/dev/null 2>&1 || git config user.name   "AlAtheer Builder"
git add -A
git commit -m "الأثير v16: مزامنة الغرف (الجولة الرابعة) + محدّث داخلي عبر GitHub Releases" >/dev/null 2>&1 || true
git remote remove origin >/dev/null 2>&1 || true
git remote add origin "https://github.com/$FULL.git"
git push -u origin main >/dev/null 2>&1 || die "فشل رفع الكود — تأكد من gh auth login ومن صلاحية push"
ok "الكود مرفوع إلى main"

# 7) وسم الإصدار الحالي (v{versionCode}) وتشغيل بناء الإصدار
VC="$(sed -n 's/.*versionCode[[:space:]]\+\([0-9]\+\).*/\1/p' app/build.gradle | head -1)"
[ -n "$VC" ] || die "لم أجد versionCode في app/build.gradle"
TAG="v$VC"
if git rev-parse "$TAG" >/dev/null 2>&1; then
  ok "الوسم $TAG موجود أصلاً"
else
  git tag "$TAG"
fi
git push origin "$TAG" >/dev/null 2>&1 || die "فشل رفع الوسم $TAG"
say "بناء الإصدار $TAG جارٍ على GitHub Actions..."

# 8) انتظار انتهاء البناء والتحقق من الإصدار
sleep 10
for i in $(seq 1 60); do
  STATUS="$(gh run list --repo "$FULL" --limit 1 --json status,conclusion --jq '.[0].status + "/" + (.[0].conclusion // "")')"
  case "$STATUS" in
    completed/success) break ;;
    completed/*) gh run list --repo "$FULL" --limit 1; die "فشل البناء — راجع السجل: gh run view --repo $FULL --log-failed" ;;
  esac
  [ $((i % 6)) -eq 0 ] && echo "   ما زال البناء جارياً... ($((i * 15)) ثانية)"
  sleep 15
done
ASSET="$(gh release view "$TAG" --repo "$FULL" --json assets --jq '.assets[].name' | head -1)"
[ -n "$ASSET" ] || die "اكتمل البناء لكن الإصدار بلا مرفق APK — راجع صفحة الإصدارات"
ok "الإصدار $TAG جاهز بمرفق: $ASSET"

say "تم النشر بالكامل 🎉"
echo "   صفحة التطبيق:   https://github.com/$FULL"
echo "   رابط التثبيت:   https://github.com/$FULL/releases/latest"
echo ""
echo "   للتحديث مستقبلاً: ارفع versionCode في app/build.gradle ثم:"
echo "     git add -A && git commit -m '...' && git push"
echo "     git tag v17 && git push origin v17"
echo "   وسيصل التحديث تلقائياً داخل التطبيق عند فتحه."
