package com.coinchecker.android.data

import android.content.Context
import android.content.SharedPreferences

interface WelcomeStateStore {
    val isWelcomeCompleted: Boolean
    fun markWelcomeCompleted()
}

class SharedPreferencesWelcomeStateStore(context: Context) : WelcomeStateStore {
    private val preferences: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override val isWelcomeCompleted: Boolean
        get() = preferences.getBoolean(KEY_WELCOME_COMPLETED, false)

    override fun markWelcomeCompleted() {
        preferences.edit().putBoolean(KEY_WELCOME_COMPLETED, true).apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "coin_checker_welcome"
        const val KEY_WELCOME_COMPLETED = "welcome_completed"
    }
}
