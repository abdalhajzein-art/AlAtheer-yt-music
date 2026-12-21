package com.abd.ytmusic;

/**
 * 🎯 نموذج الكبسولة (Capsule) — YouTube Music Style
 * كل كبسولة = عنوان + أيقونة + استعلام بحث
 */
public class HomeCapsule {

    private final String id;
    private final String emoji;      // 🔥 🎵 📻
    private final String title;      // "الرائج"
    private final String query;      // "أغاني عربية 2026"
    private final boolean isLive;    // ⭐ هل هذه الكبسولة بث مباشر؟

    public HomeCapsule(String id, String emoji, String title, String query) {
        this(id, emoji, title, query, false);
    }

    public HomeCapsule(String id, String emoji, String title, String query, boolean isLive) {
        this.id = id;
        this.emoji = emoji;
        this.title = title;
        this.query = query;
        this.isLive = isLive;
    }

    public String getId() {
        return id;
    }

    public String getEmoji() {
        return emoji;
    }

    public String getTitle() {
        return title;
    }

    public String getQuery() {
        return query;
    }

    public boolean isLive() {
        return isLive;
    }

    /**
     * 🎵 القائمة الافتراضية للكبسولات (YouTube Music-like)
     */
    public static HomeCapsule[] getDefaultCapsules() {
        return new HomeCapsule[] {
            new HomeCapsule("trending", "🔥", "الرائج", "أغاني عربية 2026", false),
            // ⭐ راديو الأثير: query فارغ → يعرض كل الإذاعات العربية
            new HomeCapsule("radio", "📻", "راديو الأثير", "", true),
            // ⭐ قرآن: كبسولة بحث عادية مثل باقي الكبسولات
            new HomeCapsule("quran", "📖", "قرآن", "قرآن كريم تلاوة", false),
            new HomeCapsule("charts", "🎵", "تصنيفات", "أفضل الأغاني العربية 2026", false),
            new HomeCapsule("moods", "🎸", "مزاج", "أغاني عربية هادئة", false),
            new HomeCapsule("party", "🎉", "حفلات", "أغاني حفلات عربية", false),
            new HomeCapsule("new", "✨", "جديد", "أغاني جديدة 2026", false),
            new HomeCapsule("relax", "🌙", "استرخاء", "موسيقى عربية هادئة", false),
            new HomeCapsule("workout", "💪", "رياضة", "أغاني رياضة حماسية", false),
            new HomeCapsule("focus", "🎯", "تركيز", "موسيقى للتركيز", false),
            new HomeCapsule("sleep", "😴", "نوم", "موسيقى للنوم", false)
        };
    }

    @Override
    public String toString() {
        return "HomeCapsule{" + id + ", " + title + ", live=" + isLive + "}";
    }
}