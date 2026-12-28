package de.thenfold.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.LocaleList;

import java.util.Locale;

enum AppLanguage {
    DEVICE(R.string.language_device, ""),
    GERMAN(R.string.language_german, "de"),
    ENGLISH(R.string.language_english, "en"),
    FRENCH(R.string.language_french, "fr");

    private static final String KEY = "language";

    final int label;
    private final String tag;

    AppLanguage(int label, String tag) {
        this.label = label;
        this.tag = tag;
    }

    static AppLanguage load(Context context) {
        String stored = preferences(context).getString(KEY, "");
        for (AppLanguage language : values()) {
            if (language.tag.equals(stored)) {
                return language;
            }
        }
        return DEVICE;
    }

    void save(Context context) {
        preferences(context).edit().putString(KEY, tag).apply();
    }

    Locale resolve(LocaleList deviceLocales) {
        if (this != DEVICE) {
            return Locale.forLanguageTag(tag);
        }
        for (int i = 0; i < deviceLocales.size(); i++) {
            Locale locale = deviceLocales.get(i);
            String language = locale.getLanguage();
            if (language.equals(GERMAN.tag) || language.equals(ENGLISH.tag) || language.equals(FRENCH.tag)) {
                return locale;
            }
        }
        return Locale.ENGLISH;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }
}
