package com.hfatech.artu

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.hfatech.artu.core.Settings
import java.util.Locale

/** The app's language: Automatic (the phone's), English or Français — per-app, without changing the phone. */
object LocaleHelper {
    /** "auto", "en" or "fr". Uses AppCompat (stored by the system on Android 13+, by AppCompat on 8–12). */
    fun apply(lang: String) {
        val list = if (lang == "en" || lang == "fr") LocaleListCompat.forLanguageTags(lang) else LocaleListCompat.getEmptyLocaleList()
        AppCompatDelegate.setApplicationLocales(list)
    }

    /** The language the interface is in now: "en" or "fr". */
    fun current(context: Context, settings: Settings): String {
        val chosen = settings.str("UI_LANG")
        if (chosen == "en" || chosen == "fr") return chosen
        val app = AppCompatDelegate.getApplicationLocales()
        val loc = if (!app.isEmpty) app[0] else if (Build.VERSION.SDK_INT >= 24) context.resources.configuration.locales[0] else Locale.getDefault()
        return if (loc?.language == "fr") "fr" else "en"
    }

    /** A context whose strings are in the chosen language (for messages written from background work). */
    fun localized(context: Context, settings: Settings): Context {
        val lang = current(context, settings)
        val config = Configuration(context.resources.configuration)
        config.setLocale(Locale(lang))
        return context.createConfigurationContext(config)
    }
}
