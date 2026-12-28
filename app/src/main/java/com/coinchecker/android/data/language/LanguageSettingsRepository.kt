package com.coinchecker.android.data.language

import android.content.Context

interface LanguageSettingsRepository {
    fun getLanguage(): AppLanguage

    fun updateLanguage(language: AppLanguage)
}

class InMemoryLanguageSettingsRepository(
    initialLanguage: AppLanguage = AppLanguage.Default,
) : LanguageSettingsRepository {
    private var language = initialLanguage

    override fun getLanguage(): AppLanguage = language

    override fun updateLanguage(language: AppLanguage) {
        this.language = language
    }
}

/** Persists the app language independently of the device locale. */
class SharedPreferencesLanguageSettingsRepository(
    context: Context,
) : LanguageSettingsRepository {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    override fun getLanguage(): AppLanguage = AppLanguage.fromLanguageTag(
        preferences.getString(KEY_LANGUAGE, AppLanguage.Default.languageTag),
    )

    override fun updateLanguage(language: AppLanguage) {
        preferences.edit()
            .putString(KEY_LANGUAGE, language.languageTag)
            .apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "app_language_settings"
        const val KEY_LANGUAGE = "language"
    }
}
