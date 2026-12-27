package com.coinchecker.android.ui.welcome

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.coinchecker.android.data.SharedPreferencesWelcomeStateStore
import com.coinchecker.android.data.WelcomeStateStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class WelcomeViewModel(
    private val welcomeStateStore: WelcomeStateStore,
) : ViewModel() {

    private val _isWelcomeCompleted = MutableStateFlow(welcomeStateStore.isWelcomeCompleted)
    val isWelcomeCompleted: StateFlow<Boolean> = _isWelcomeCompleted.asStateFlow()

    fun completeWelcome() {
        if (_isWelcomeCompleted.value) return

        welcomeStateStore.markWelcomeCompleted()
        _isWelcomeCompleted.value = true
    }
}

class WelcomeViewModelFactory(
    private val context: Context,
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(WelcomeViewModel::class.java)) {
            "Unknown ViewModel class: ${modelClass.name}"
        }
        return WelcomeViewModel(SharedPreferencesWelcomeStateStore(context)) as T
    }
}
