package com.coinchecker.android.ui.main

import org.junit.Assert.assertEquals
import org.junit.Test

class MainViewModelTest {

    @Test
    fun `MainUiState default title is CoinChecker`() {
        assertEquals("CoinChecker", MainUiState().title)
    }

    @Test
    fun `MainViewModel initial uiState has default title CoinChecker`() {
        val viewModel = MainViewModel()
        assertEquals("CoinChecker", viewModel.uiState.value.title)
    }
}
