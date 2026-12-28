package com.coinchecker.android.data.language

enum class AppLanguage(val languageTag: String) {
    ENGLISH("en"),
    ROMANIAN("ro");

    companion object {
        val Default: AppLanguage = ENGLISH

        fun fromLanguageTag(languageTag: String?): AppLanguage =
            values().firstOrNull { it.languageTag == languageTag } ?: Default
    }
}
