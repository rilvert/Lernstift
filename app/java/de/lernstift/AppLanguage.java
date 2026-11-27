package de.lernstift;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import java.util.Locale;

final class AppLanguage {
    static final String ENGLISH = "english";

    private AppLanguage() {
    }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("language", Context.MODE_PRIVATE);
    }

    static void toggle(Context context) {
        SharedPreferences preferences = preferences(context);
        preferences.edit().putBoolean(ENGLISH, !isEnglish(preferences)).apply();
    }

    static Context localized(Context context) {
        Locale locale = isEnglish(preferences(context)) ? Locale.ENGLISH : Locale.GERMAN;
        Configuration configuration = new Configuration();
        configuration.setLocale(locale);
        return context.createConfigurationContext(configuration);
    }

    private static boolean isEnglish(SharedPreferences preferences) {
        return preferences.getBoolean(ENGLISH, true);
    }
}
