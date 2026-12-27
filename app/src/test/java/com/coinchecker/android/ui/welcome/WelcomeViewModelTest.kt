package com.coinchecker.android.ui.welcome

import com.coinchecker.android.data.WelcomeStateStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WelcomeViewModelTest {

    @Test
    fun `welcome is shown when it has not been completed`() {
        val viewModel = WelcomeViewModel(FakeWelcomeStateStore())

        assertFalse(viewModel.isWelcomeCompleted.value)
    }

    @Test
    fun `completing welcome persists the completed state`() {
        val store = FakeWelcomeStateStore()
        val viewModel = WelcomeViewModel(store)

        viewModel.completeWelcome()

        assertTrue(store.isWelcomeCompleted)
        assertTrue(viewModel.isWelcomeCompleted.value)
        assertEquals(1, store.markCount)
    }

    @Test
    fun `completing welcome more than once does not write again`() {
        val store = FakeWelcomeStateStore(isWelcomeCompleted = true)
        val viewModel = WelcomeViewModel(store)

        viewModel.completeWelcome()

        assertEquals(0, store.markCount)
    }

    @Test
    fun `completed welcome state is restored`() {
        val viewModel = WelcomeViewModel(FakeWelcomeStateStore(isWelcomeCompleted = true))

        assertTrue(viewModel.isWelcomeCompleted.value)
    }

    private class FakeWelcomeStateStore(
        override var isWelcomeCompleted: Boolean = false,
    ) : WelcomeStateStore {
        var markCount: Int = 0
            private set

        override fun markWelcomeCompleted() {
            markCount += 1
            isWelcomeCompleted = true
        }
    }
}
