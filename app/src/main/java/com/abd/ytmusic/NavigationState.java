package com.abd.ytmusic;

import java.util.Stack;

/**
 * ⭐ مدير الحالة الموحدة للتنقل (مُصحح)
 * يحتفظ بكل ما يحتاجه التطبيق ليعرف "أين هو" و "ماذا يعرض"
 */
public class NavigationState {

    // ⭐ أنواع الشاشات
    public static final int SCREEN_HOME = 0;
    public static final int SCREEN_SEARCH = 1;
    public static final int SCREEN_RADIO = 2;
    public static final int SCREEN_FAVORITES = 3;
    public static final int SCREEN_HISTORY = 4;
    public static final int SCREEN_DOWNLOADS = 5;
    public static final int SCREEN_QUEUE = 6;
    public static final int SCREEN_TRENDING_FULL = 7;
    public static final int SCREEN_CAPSULE = 8;

    // ⭐ الحالة الحالية
    private int currentScreen = SCREEN_HOME;
    private String activeCapsuleId = CapsuleManager.CAPSULE_TRENDING;
    private String currentQuery = YouTubeExtractorHelper.TRENDING_DEFAULT_QUERY;
    private boolean onlyLive = false;
    private String selectedCountryCode = "";
    private String searchInputText = "";

    // ⭐ Stack للرجوع
    private final Stack<ScreenSnapshot> backStack = new Stack<>();

    public static class ScreenSnapshot {
        public int screen;
        public String capsuleId;
        public String query;
        public boolean onlyLive;
        public String countryCode;
        public String searchText;

        public ScreenSnapshot(int screen, String capsuleId, String query,
                              boolean onlyLive, String countryCode, String searchText) {
            this.screen = screen;
            this.capsuleId = capsuleId;
            this.query = query;
            this.onlyLive = onlyLive;
            this.countryCode = countryCode;
            this.searchText = searchText;
        }
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Getters
    // ═══════════════════════════════════════════════════════════

    public int getCurrentScreen() { return currentScreen; }
    public String getActiveCapsuleId() { return activeCapsuleId; }
    public String getCurrentQuery() { return currentQuery; }
    public boolean isOnlyLive() { return onlyLive; }
    public String getSelectedCountryCode() { return selectedCountryCode; }
    public String getSearchInputText() { return searchInputText; }
    public boolean canGoBack() { return !backStack.isEmpty(); }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Setters
    // ═══════════════════════════════════════════════════════════

    public void setSelectedCountryCode(String code) {
        this.selectedCountryCode = code != null ? code : "";
    }

    public void setSearchInputText(String text) {
        this.searchInputText = text != null ? text : "";
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ هل نحن على الوضع الافتراضي تماماً؟
    // ═══════════════════════════════════════════════════════════

    public boolean isDefaultState() {
        return currentScreen == SCREEN_HOME
                && CapsuleManager.CAPSULE_TRENDING.equals(activeCapsuleId)
                && (searchInputText == null || searchInputText.isEmpty())
                && backStack.isEmpty();
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ الانتقالات (Transitions)
    // ═══════════════════════════════════════════════════════════

    public void goHome() {
        currentScreen = SCREEN_HOME;
        activeCapsuleId = CapsuleManager.CAPSULE_TRENDING;
        currentQuery = YouTubeExtractorHelper.TRENDING_DEFAULT_QUERY; // ⭐ ربط الاستعلام بالثابت الموحد
        onlyLive = false;
        searchInputText = "";
        backStack.clear();
    }

    public void goToCapsule(String capsuleId, String query, boolean onlyLive) {
        pushCurrentState();

        this.activeCapsuleId = capsuleId;
        this.currentQuery = query;
        this.onlyLive = onlyLive;
        this.searchInputText = "";

        if (CapsuleManager.CAPSULE_RADIO.equals(capsuleId)) {
            this.currentScreen = SCREEN_RADIO;
        } else if (CapsuleManager.CAPSULE_TRENDING.equals(capsuleId)) {
            this.currentScreen = SCREEN_HOME;
        } else {
            this.currentScreen = SCREEN_CAPSULE;
        }
    }

    public void goToSearch(String query) {
        pushCurrentState();

        this.currentScreen = SCREEN_SEARCH;
        this.currentQuery = query;
        this.searchInputText = query;
        this.onlyLive = false;
    }

    public void goToCustomScreen(int screen) {
        pushCurrentState();
        this.currentScreen = screen;
        this.searchInputText = "";
        this.onlyLive = false;
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ الرجوع (Back)
    // ═══════════════════════════════════════════════════════════

    public boolean goBack() {
        if (backStack.isEmpty()) return false;

        ScreenSnapshot previous = backStack.pop();
        this.currentScreen = previous.screen;
        this.activeCapsuleId = previous.capsuleId;
        this.currentQuery = previous.query;
        this.onlyLive = previous.onlyLive;
        this.selectedCountryCode = previous.countryCode;
        this.searchInputText = previous.searchText;
        return true;
    }

    private void pushCurrentState() {
        // ⭐ حماية: منع إضافة نفس الشاشة الحالية مرتين متتاليتين لمنع تضخم سجل الرجوع
        if (!backStack.isEmpty()) {
            ScreenSnapshot top = backStack.peek();
            if (top.screen == currentScreen 
                    && (top.capsuleId != null && top.capsuleId.equals(activeCapsuleId))
                    && (top.query != null && top.query.equals(currentQuery))) {
                return;
            }
        }
        backStack.push(new ScreenSnapshot(
                currentScreen, activeCapsuleId, currentQuery,
                onlyLive, selectedCountryCode, searchInputText
        ));
    }

    // ═══════════════════════════════════════════════════════════
    // ⭐ Helpers
    // ═══════════════════════════════════════════════════════════

    public boolean isRadioScreen() { return currentScreen == SCREEN_RADIO; }
    public boolean isSearchScreen() { return currentScreen == SCREEN_SEARCH; }
    public boolean isHomeScreen() { return currentScreen == SCREEN_HOME; }
    public boolean isCapsuleScreen() { return currentScreen == SCREEN_CAPSULE; }

    public String describe() {
        String screenName;
        switch (currentScreen) {
            case SCREEN_HOME: screenName = "HOME"; break;
            case SCREEN_SEARCH: screenName = "SEARCH"; break;
            case SCREEN_RADIO: screenName = "RADIO"; break;
            case SCREEN_FAVORITES: screenName = "FAVORITES"; break;
            case SCREEN_HISTORY: screenName = "HISTORY"; break;
            case SCREEN_DOWNLOADS: screenName = "DOWNLOADS"; break;
            case SCREEN_QUEUE: screenName = "QUEUE"; break;
            case SCREEN_TRENDING_FULL: screenName = "TRENDING"; break;
            case SCREEN_CAPSULE: screenName = "CAPSULE"; break;
            default: screenName = "UNKNOWN";
        }
        return "[" + screenName + "] capsule=" + activeCapsuleId
                + " query='" + currentQuery + "'"
                + " live=" + onlyLive
                + " country='" + selectedCountryCode + "'"
                + " backStack=" + backStack.size();
    }
}
