package com.abd.ytmusic;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;

import java.util.ArrayList;
import java.util.LinkedHashMap;

public class CountryManager {

    private static final String TAG = "CountryManager";
    private static final String PREFS_NAME = "country_prefs";
    private static final String KEY_SELECTED_COUNTRY = "selected_country_code";

    public interface OnCountrySelectedListener {
        void onCountrySelected(String countryCode);
    }

    private final Context context;
    private final Spinner countrySpinner;
    private final OnCountrySelectedListener listener;

    private final LinkedHashMap<String, String> countryMap = new LinkedHashMap<>();
    private ArrayList<String> countryDisplayNames = new ArrayList<>();
    private ArrayAdapter<String> countryAdapter;
    private String selectedCountryCode = "";
    private boolean isUpdatingSpinner = false;

    public CountryManager(Context context, Spinner spinner, OnCountrySelectedListener listener) {
        this.context = context;
        this.countrySpinner = spinner;
        this.listener = listener;
    }

    public String getSelectedCountryCode() {
        return selectedCountryCode;
    }

    public void initialize() {
        // ⭐ حمّل الدولة المحفوظة أولاً
        loadSavedCountry();
        initFallbackData();
        setupSpinner();
        loadDynamicCountries();
    }

    /**
     * ⭐ تحميل الدولة المحفوظة (حل #12)
     */
    private void loadSavedCountry() {
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String saved = prefs.getString(KEY_SELECTED_COUNTRY, "");
            if (saved != null && !saved.isEmpty()) {
                selectedCountryCode = saved;
                Log.d(TAG, "📍 Loaded saved country: " + saved);
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to load saved country: " + e.getMessage());
        }
    }

    /**
     * ⭐ حفظ الدولة المختارة (حل #12)
     */
    private void saveCountry(String code) {
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            prefs.edit().putString(KEY_SELECTED_COUNTRY, code != null ? code : "").apply();
            Log.d(TAG, "💾 Saved country: " + code);
        } catch (Exception e) {
            Log.w(TAG, "Failed to save country: " + e.getMessage());
        }
    }

    private void initFallbackData() {
        countryMap.clear();
        countryMap.put("جميع الدول 🌍", "");
        countryMap.put("سوريا 🇸🇾", "sy");
        countryMap.put("مصر 🇪🇬", "eg");
        countryMap.put("السعودية 🇸🇦", "sa");
        countryMap.put("الإمارات 🇦🇪", "ae");
        countryMap.put("العراق 🇮🇶", "iq");
        countryMap.put("الأردن 🇯🇴", "jo");
        countryMap.put("لبنان 🇱🇧", "lb");
        countryMap.put("فلسطين 🇵🇸", "ps");
        countryMap.put("الكويت 🇰🇼", "kw");
        countryMap.put("قطر 🇶🇦", "qa");
        countryMap.put("عُمان 🇴🇲", "om");
        countryMap.put("البحرين 🇧🇭", "bh");
        countryMap.put("اليمن 🇾🇪", "ye");
        countryMap.put("الجزائر 🇩🇿", "dz");
        countryMap.put("المغرب 🇲🇦", "ma");
        countryMap.put("تونس 🇹🇳", "tn");
        countryMap.put("ليبيا 🇱🇾", "ly");
        countryMap.put("السودان 🇸🇩", "sd");
        countryMap.put("الصومال 🇸🇴", "so");
        countryMap.put("موريتانيا 🇲🇷", "mr");
    }

    private void setupSpinner() {
        if (countrySpinner == null) return;

        countryDisplayNames = new ArrayList<>(countryMap.keySet());
        countryAdapter = new ArrayAdapter<>(context,
                android.R.layout.simple_spinner_item, countryDisplayNames);
        countryAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        countrySpinner.setAdapter(countryAdapter);

        // ⭐ استعد الدولة المحفوظة في الـ Spinner
        if (!selectedCountryCode.isEmpty()) {
            for (int i = 0; i < countryDisplayNames.size(); i++) {
                String code = countryMap.get(countryDisplayNames.get(i));
                if (selectedCountryCode.equals(code)) {
                    isUpdatingSpinner = true;
                    countrySpinner.setSelection(i, false);
                    isUpdatingSpinner = false;
                    break;
                }
            }
        }

        countrySpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (isUpdatingSpinner) return;
                if (position < 0 || position >= countryDisplayNames.size()) return;

                String selectedName = countryDisplayNames.get(position);
                String newCode = countryMap.get(selectedName);
                if (newCode == null) newCode = "";

                if (!newCode.equals(selectedCountryCode)) {
                    selectedCountryCode = newCode;
                    saveCountry(newCode);  // ⭐ جديد
                    if (listener != null) listener.onCountrySelected(selectedCountryCode);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void loadDynamicCountries() {
        RadioExtractorHelper.fetchCountries(new RadioExtractorHelper.CountriesCallback() {
            @Override
            public void onSuccess(ArrayList<RadioExtractorHelper.CountryItem> countries) {
                if (countries == null || countries.isEmpty()) return;

                LinkedHashMap<String, String> newMap = new LinkedHashMap<>();
                newMap.put("جميع الدول 🌍", "");

                for (RadioExtractorHelper.CountryItem c : countries) {
                    if (c.stationCount <= 0) continue;
                    String displayName = c.name + " (" + c.stationCount + ")";
                    newMap.put(displayName, c.code);
                }

                updateSpinner(newMap);
            }

            @Override
            public void onError(Exception e) {
                Log.w(TAG, "Failed to fetch countries: " + e.getMessage());
            }
        });
    }

    private void updateSpinner(LinkedHashMap<String, String> newMap) {
        if (countrySpinner == null) return;

        isUpdatingSpinner = true;
        try {
            String previouslySelected = selectedCountryCode;

            countryMap.clear();
            countryMap.putAll(newMap);
            countryDisplayNames = new ArrayList<>(countryMap.keySet());

            if (countryAdapter == null) {
                countryAdapter = new ArrayAdapter<>(context,
                        android.R.layout.simple_spinner_item, countryDisplayNames);
                countryAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                countrySpinner.setAdapter(countryAdapter);
            } else {
                countryAdapter.clear();
                countryAdapter.addAll(countryDisplayNames);
                countryAdapter.notifyDataSetChanged();
            }

            int restoreIndex = 0;
            if (!previouslySelected.isEmpty()) {
                for (int i = 0; i < countryDisplayNames.size(); i++) {
                    String code = countryMap.get(countryDisplayNames.get(i));
                    if (previouslySelected.equals(code)) { restoreIndex = i; break; }
                }
            }
            countrySpinner.setSelection(restoreIndex, false);
        } finally {
            isUpdatingSpinner = false;  // ⭐ مضمون
        }
    }

    /**
     * ⭐ تنظيف (اختياري، للاستدعاء من onDestroy)
     */
    public void destroy() {
        Log.d(TAG, "CountryManager destroyed");
    }
}