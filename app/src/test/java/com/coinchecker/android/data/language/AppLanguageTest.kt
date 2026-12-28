package com.coinchecker.android.data.language

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageTest {
    @Test
    fun `english is the default for missing or unknown tags`() {
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromLanguageTag(null))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromLanguageTag("unsupported"))
    }

    @Test
    fun `romanian tag resolves to romanian`() {
        assertEquals(AppLanguage.ROMANIAN, AppLanguage.fromLanguageTag("ro"))
    }
}
