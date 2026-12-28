package com.coinchecker.android.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.coinchecker.android.data.language.AppLanguage
import com.coinchecker.android.data.language.AppLanguageContext
import com.coinchecker.android.data.language.SharedPreferencesLanguageSettingsRepository
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LanguageSettingsRepositoryTest {
    @Test
    fun languageSurvivesNewRepositoryInstance() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = SharedPreferencesLanguageSettingsRepository(context)
        val originalLanguage = repository.getLanguage()
        val expectedLanguage = if (originalLanguage == AppLanguage.ROMANIAN) {
            AppLanguage.ENGLISH
        } else {
            AppLanguage.ROMANIAN
        }

        try {
            repository.updateLanguage(expectedLanguage)

            assertEquals(
                expectedLanguage,
                SharedPreferencesLanguageSettingsRepository(context).getLanguage(),
            )
        } finally {
            repository.updateLanguage(originalLanguage)
        }
    }

    @Test
    fun savedLanguageIsAppliedToResources() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = SharedPreferencesLanguageSettingsRepository(context)
        val originalLanguage = repository.getLanguage()

        try {
            repository.updateLanguage(AppLanguage.ROMANIAN)
            assertEquals(
                "ro",
                AppLanguageContext.wrap(context).resources.configuration.locales[0].language,
            )

            repository.updateLanguage(AppLanguage.ENGLISH)
            assertEquals(
                "en",
                AppLanguageContext.wrap(context).resources.configuration.locales[0].language,
            )
        } finally {
            repository.updateLanguage(originalLanguage)
        }
    }
}
