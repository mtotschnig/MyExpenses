package org.totschnig.myexpenses.activity

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import java.lang.reflect.Modifier
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.robolectric.Robolectric
import org.robolectric.Shadows
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.TestMyApplication
import org.totschnig.myexpenses.feature.Feature
import org.totschnig.myexpenses.feature.FeatureManager
import org.totschnig.myexpenses.model.CurrencyContext
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.isOnboardingCompleted
import org.totschnig.myexpenses.util.distrib.DistributionHelper.marketSelfUri
import org.totschnig.myexpenses.widget.EXTRA_START_FROM_WIDGET_DATA_ENTRY

@RunWith(AndroidJUnit4::class)
class SqlCryptRecoveryTest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private val targetContext: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val testApp: TestMyApplication
        get() = targetContext.applicationContext as TestMyApplication

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(testApp)
    }

    @After
    fun tearDown() {
        testApp.featureManagerDelegate = null
        ViewModelProvider.AndroidViewModelFactory::class.java.declaredFields
            .firstOrNull {
                Modifier.isStatic(it.modifiers) &&
                    ViewModelProvider.AndroidViewModelFactory::class.java.isAssignableFrom(
                        it.type
                    )
            }?.apply {
                isAccessible = true
                set(null, null)
            }
    }

    @Test
    fun splashActivityRoutesCompletedEncryptedUserToRecoveryWhenSqlCryptMissing() {
        testApp.featureManagerDelegate = object : FeatureManager() {
            override fun isFeatureInstalled(feature: Feature, context: Context) =
                feature != Feature.SQLCRYPT
        }
        testApp.prefHandler.putInt(PrefKey.CURRENT_VERSION, 904)
        testApp.prefHandler.isOnboardingCompleted = true
        testApp.prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, true)

        val controller = Robolectric.buildActivity(
            SplashActivity::class.java,
            Intent(targetContext, SplashActivity::class.java).apply {
                putExtra(EXTRA_START_FROM_WIDGET_DATA_ENTRY, true)
            }
        ).create()

        val nextIntent = Shadows.shadowOf(controller.get()).nextStartedActivity
        assertThat(nextIntent).isNotNull()
        assertThat(nextIntent.component?.className)
            .isEqualTo(OnboardingActivity::class.java.name)
        assertThat(nextIntent.getBooleanExtra(EXTRA_START_FROM_WIDGET_DATA_ENTRY, false)).isTrue()
        assertThat(controller.get().isFinishing).isTrue()
        // Existing encrypted installation metadata must be preserved
        assertThat(testApp.prefHandler.isOnboardingCompleted).isTrue()
        assertThat(testApp.prefHandler.getInt(PrefKey.CURRENT_VERSION, -1)).isEqualTo(904)
        assertThat(testApp.prefHandler.encryptDatabase).isTrue()
    }

    @Test
    fun defaultFeatureManagerDetectsMissingSqlCryptClassWithoutPlaySplitManager() {
        testApp.featureManagerDelegate = null
        testApp.prefHandler.putInt(PrefKey.CURRENT_VERSION, 904)
        testApp.prefHandler.isOnboardingCompleted = true
        testApp.prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, true)

        assertThat(testApp.featureManager.isFeatureInstalled(Feature.SQLCRYPT, testApp)).isFalse()
        assertThat(testApp.isMissingSqlCrypt).isTrue()
    }

    @Test
    fun myExpensesV2RedirectsToRecoveryWhenSqlCryptMissing() {
        testApp.featureManagerDelegate = object : FeatureManager() {
            override fun isFeatureInstalled(feature: Feature, context: Context) =
                feature != Feature.SQLCRYPT
        }
        testApp.prefHandler.putInt(PrefKey.CURRENT_VERSION, 904)
        testApp.prefHandler.isOnboardingCompleted = true
        testApp.prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, true)

        val controller = Robolectric.buildActivity(MyExpensesV2::class.java).create()
        val activity = controller.get()

        val nextIntent = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(nextIntent).isNotNull()
        assertThat(nextIntent.component?.className)
            .isEqualTo(OnboardingActivity::class.java.name)
        assertThat(activity.isFinishing).isTrue()
    }

    @Test
    fun expenseEditRedirectsToRecoveryWhenSqlCryptMissing() {
        testApp.featureManagerDelegate = object : FeatureManager() {
            override fun isFeatureInstalled(feature: Feature, context: Context) =
                feature != Feature.SQLCRYPT
        }
        testApp.prefHandler.putInt(PrefKey.CURRENT_VERSION, 904)
        testApp.prefHandler.isOnboardingCompleted = true
        testApp.prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, true)

        val controller = Robolectric.buildActivity(
            ExpenseEdit::class.java,
            Intent(targetContext, ExpenseEdit::class.java).apply {
                putExtra(EXTRA_START_FROM_WIDGET_DATA_ENTRY, true)
            }
        ).create()
        val activity = controller.get()

        val nextIntent = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(nextIntent).isNotNull()
        assertThat(nextIntent.component?.className)
            .isEqualTo(OnboardingActivity::class.java.name)
        assertThat(nextIntent.getBooleanExtra(EXTRA_START_FROM_WIDGET_DATA_ENTRY, false)).isTrue()
        assertThat(activity.isFinishing).isTrue()
    }

    @Test
    fun manageTemplatesRedirectsToRecoveryWhenSqlCryptMissing() {
        testApp.featureManagerDelegate = object : FeatureManager() {
            override fun isFeatureInstalled(feature: Feature, context: Context) =
                feature != Feature.SQLCRYPT
        }
        testApp.prefHandler.putInt(PrefKey.CURRENT_VERSION, 904)
        testApp.prefHandler.isOnboardingCompleted = true
        testApp.prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, true)

        val controller = Robolectric.buildActivity(ManageTemplates::class.java).create()
        val activity = controller.get()

        val nextIntent = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(nextIntent).isNotNull()
        assertThat(nextIntent.component?.className)
            .isEqualTo(OnboardingActivity::class.java.name)
        assertThat(activity.isFinishing).isTrue()
    }

    @Test
    fun recoveryHandlesDownloadFailureAndCompletesWhenSqlCryptBecomesAvailable() {
        var sqlCryptInstalled = false
        var initActivityCalls = 0
        val requestedFeatures = mutableListOf<Feature>()
        val originalCurrencyContext = testApp.currencyContext
        val mockCurrencyContext: CurrencyContext = mock()
        testApp.currencyContext = mockCurrencyContext
        testApp.featureManagerDelegate = object : FeatureManager() {
            override fun initActivity(activity: Activity) {
                initActivityCalls++
            }

            override fun isFeatureInstalled(feature: Feature, context: Context) =
                feature != Feature.SQLCRYPT || sqlCryptInstalled

            override fun requestFeature(feature: Feature, context: Context) {
                requestedFeatures.add(feature)
            }
        }
        testApp.prefHandler.putInt(PrefKey.CURRENT_VERSION, 904)
        testApp.prefHandler.isOnboardingCompleted = true
        testApp.prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, true)

        try {
            ActivityScenario.launch<OnboardingActivity>(
                OnboardingActivity.createSqlCryptRecoveryIntent(targetContext)
            ).use { scenario ->
                val downloadButton = composeTestRule.onNodeWithText(
                    targetContext.getString(R.string.onboarding_sqlcrypt_download_title)
                )
                downloadButton.performScrollTo().assertIsDisplayed().assertIsEnabled()
                    .performClick()
                composeTestRule.waitForIdle()

                assertThat(requestedFeatures).containsExactly(Feature.SQLCRYPT)
                downloadButton.assertIsNotEnabled()
                verify(mockCurrencyContext, never()).preload()

                // Simulate Play Store download failure (e.g. APP_NOT_OWNED / API_NOT_AVAILABLE)
                scenario.onActivity { activity ->
                    activity.onFeatureError(RuntimeException("APP_NOT_OWNED"), Feature.SQLCRYPT)
                }
                composeTestRule.waitForIdle()

                downloadButton.performScrollTo().assertIsEnabled()
                composeTestRule.onNodeWithText("APP_NOT_OWNED").performScrollTo()
                    .assertIsDisplayed()
                composeTestRule.onNodeWithText(
                    targetContext.getString(R.string.sqlcrypt_recovery_reinstall_hint)
                ).performScrollTo().assertIsDisplayed()
                composeTestRule.onNodeWithText(
                    targetContext.getString(R.string.sqlcrypt_recovery_open_store_button)
                ).performScrollTo().assertIsDisplayed()

                // Simulate :sqlcrypt becoming installed
                sqlCryptInstalled = true
                initActivityCalls = 0
                var launchedClassName: String? = null
                var finishing = false
                scenario.onActivity { activity ->
                    activity.onFeatureAvailable(Feature.SQLCRYPT)
                    launchedClassName = Shadows.shadowOf(activity).nextStartedActivity
                        ?.component?.className
                    finishing = activity.isFinishing
                }

                assertThat(initActivityCalls).isGreaterThan(0)
                assertThat(finishing).isTrue()
                assertThat(launchedClassName).isEqualTo(MyExpensesV2::class.java.name)
                verify(mockCurrencyContext, times(1)).preload()
            }
        } finally {
            testApp.currencyContext = originalCurrencyContext
        }
    }

    @Test
    fun recoveryShowsThirdPartyInstallerHintAndOpensStore() {
        Shadows.shadowOf(targetContext.packageManager).setInstallSourceInfo(
            targetContext.packageName,
            "com.heytap.market",
            "com.heytap.market"
        )

        testApp.featureManagerDelegate = object : FeatureManager() {
            override fun isFeatureInstalled(feature: Feature, context: Context) =
                feature != Feature.SQLCRYPT
        }
        testApp.prefHandler.putInt(PrefKey.CURRENT_VERSION, 904)
        testApp.prefHandler.isOnboardingCompleted = true
        testApp.prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, true)

        ActivityScenario.launch<OnboardingActivity>(
            OnboardingActivity.createSqlCryptRecoveryIntent(targetContext)
        ).use { scenario ->
            composeTestRule.onNodeWithText(
                targetContext.getString(
                    R.string.sqlcrypt_recovery_third_party_installer_hint,
                    "com.heytap.market"
                )
            ).performScrollTo().assertIsDisplayed()

            composeTestRule.onNodeWithText(
                targetContext.getString(R.string.sqlcrypt_recovery_open_store_button)
            ).performScrollTo().assertIsDisplayed().performClick()
            composeTestRule.waitForIdle()

            var launchedIntent: Intent? = null
            scenario.onActivity { activity ->
                launchedIntent = Shadows.shadowOf(activity).nextStartedActivity
            }
            assertThat(launchedIntent).isNotNull()
            assertThat(launchedIntent?.action).isEqualTo(Intent.ACTION_VIEW)
            assertThat(launchedIntent?.dataString).isEqualTo(marketSelfUri)
        }
    }
}
