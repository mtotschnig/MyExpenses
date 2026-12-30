package org.totschnig.myexpenses

import android.content.Context
import androidx.lifecycle.LifecycleOwner
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.feature.Feature
import org.totschnig.myexpenses.feature.FeatureManager
import org.totschnig.myexpenses.model.CurrencyContext
import org.totschnig.myexpenses.preference.PrefKey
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

    @Test
    fun skipsPreloadWhileSqlCryptIsMissingAndPreloadsOnceAvailable() {
        val app = ApplicationProvider.getApplicationContext<TestMyApplication>()
        val originalCurrencyContext = app.currencyContext
        val mockCurrencyContext: CurrencyContext = mock()
        val owner: LifecycleOwner = mock()
        var sqlCryptInstalled = false

        try {
            app.currencyContext = mockCurrencyContext
            app.featureManagerDelegate = object : FeatureManager() {
                override fun isFeatureInstalled(feature: Feature, context: Context) =
                    feature != Feature.SQLCRYPT || sqlCryptInstalled
            }
            app.prefHandler.putInt(PrefKey.CURRENT_VERSION, 904)
            app.prefHandler.isOnboardingCompleted = true
            app.prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, true)

            // Foreground start with missing :sqlcrypt must not touch the encrypted DB
            app.onStart(owner)
            verify(mockCurrencyContext, never()).preload()

            // Once :sqlcrypt becomes available, preload runs once
            sqlCryptInstalled = true
            app.preloadCurrenciesIfReady()
            verify(mockCurrencyContext, times(1)).preload()

            app.preloadCurrenciesIfReady()
            verify(mockCurrencyContext, times(1)).preload()
        } finally {
            app.featureManagerDelegate = null
            app.currencyContext = originalCurrencyContext
        }
    }
}
