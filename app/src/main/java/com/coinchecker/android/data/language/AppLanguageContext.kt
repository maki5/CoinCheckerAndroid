package com.coinchecker.android.data.language

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** Applies the saved app language without depending on the device language. */
object AppLanguageContext {
    fun wrap(context: Context): Context {
        val language = SharedPreferencesLanguageSettingsRepository(context).getLanguage()
        val locale = Locale.forLanguageTag(language.languageTag)

        val configuration = Configuration(context.resources.configuration)
        configuration.setLocale(locale)
        configuration.setLayoutDirection(locale)
        return context.createConfigurationContext(configuration)
    }
}
