package org.totschnig.myexpenses

import androidx.lifecycle.LifecycleOwner
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.model.CurrencyContext
import org.totschnig.myexpenses.preference.isOnboardingCompleted

@RunWith(RobolectricTestRunner::class)
class MyApplicationPreloadTest {

    @Test
    fun preloadsCurrenciesOnceOnForegroundStartOnlyAfterOnboarding() {
        val app = ApplicationProvider.getApplicationContext<TestMyApplication>()
        val originalCurrencyContext = app.currencyContext
        val mockCurrencyContext: CurrencyContext = mock()
        val owner: LifecycleOwner = mock()

        try {
            app.currencyContext = mockCurrencyContext
            app.prefHandler.isOnboardingCompleted = false

            // Background / pre-onboarding start does not preload
            app.onStart(owner)
            verify(mockCurrencyContext, never()).preload()

            // First foreground start after onboarding preloads once
            app.prefHandler.isOnboardingCompleted = true
            app.onStart(owner)
            verify(mockCurrencyContext, times(1)).preload()

            // Subsequent foreground starts do not preload again
            app.onStart(owner)
            verify(mockCurrencyContext, times(1)).preload()
        } finally {
            app.currencyContext = originalCurrencyContext
        }
    }
}
