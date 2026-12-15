package org.totschnig.myexpenses.activity

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.TestMyApplication
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.feature.Feature
import org.totschnig.myexpenses.feature.FeatureManager
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.isOnboardingCompleted
import org.totschnig.myexpenses.viewmodel.OnboardingViewModel

@RunWith(AndroidJUnit4::class)
class OnboardingEncryptionTest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private val targetContext: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val testApp: TestMyApplication
        get() = targetContext.applicationContext as TestMyApplication

    @After
    fun tearDown() {
        testApp.featureManagerDelegate = null
    }

    @Test
    @Suppress("LongMethod")
    fun togglingEncryptionDefersSqlCryptRequestUntilGetStartedAndResumesOnce() {
        var sqlCryptInstalled = false
        var initActivityCalls = 0
        val requestedFeatures = mutableListOf<Feature>()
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

        ActivityScenario.launch<OnboardingActivity>(
            Intent(targetContext, OnboardingActivity::class.java)
        ).use { scenario ->
            composeTestRule.onNodeWithTag(TestTags.Onboarding.STEP_1_NEXT)
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText(targetContext.getString(R.string.encrypt_database))
                .performClick()
            composeTestRule.waitForIdle()

            assertThat(requestedFeatures).isEmpty()

            composeTestRule.onNodeWithTag(TestTags.Onboarding.STEP_2_NEXT)
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()

            scenario.onActivity { activity ->
                ViewModelProvider(activity)[OnboardingViewModel::class.java]
                    .setSelectedCurrencyCode("USD")
            }
            composeTestRule.waitForIdle()

            val getStartedButton =
                composeTestRule.onNodeWithText(
                    targetContext.getString(R.string.onboarding_get_started)
                )
            getStartedButton.performClick()
            composeTestRule.waitForIdle()

            assertThat(requestedFeatures).containsExactly(Feature.SQLCRYPT)
            getStartedButton.assertIsNotEnabled()
            scenario.onActivity { activity ->
                assertThat(activity.prefHandler.isOnboardingCompleted).isFalse()
                assertThat(activity.prefHandler.getString(PrefKey.HOME_CURRENCY, null)).isNull()
            }

            // Error for an unrelated feature does not clear pending SQLCRYPT action
            scenario.onActivity { activity ->
                activity.onFeatureError(RuntimeException("Dropbox failed"), Feature.DROPBOX)
            }
            composeTestRule.waitForIdle()
            getStartedButton.assertIsNotEnabled()

            // SQLCRYPT error clears pending action so user can retry or disable encryption
            scenario.onActivity { activity ->
                activity.onFeatureError(RuntimeException("Download failed"), Feature.SQLCRYPT)
            }
            composeTestRule.waitForIdle()
            getStartedButton.assertIsEnabled()

            // Re-clicking queues pending action again; recreating while SQLCRYPT is still missing keeps it queued
            getStartedButton.performClick()
            composeTestRule.waitForIdle()
            getStartedButton.assertIsNotEnabled()

            initActivityCalls = 0
            scenario.recreate()
            composeTestRule.waitForIdle()
            assertThat(initActivityCalls).isEqualTo(1) // attachBaseContext only
            getStartedButton.assertIsNotEnabled()
            scenario.onActivity { activity ->
                assertThat(activity.prefHandler.getString(PrefKey.HOME_CURRENCY, null)).isNull()
            }

            // Once SQLCRYPT is installed, recreating resumes the queued GetStarted action exactly once
            sqlCryptInstalled = true
            initActivityCalls = 0
            scenario.recreate()
            composeTestRule.waitForIdle()

            // 1 from attachBaseContext + 1 from onSqlCryptReady().
            // :sqlcrypt is absent from the unit-test classpath, so saveAccountAndComplete() writes
            // HOME_CURRENCY before failing on DB open and leaves the activity open for the
            // non-replay checks below.
            assertThat(initActivityCalls).isEqualTo(2)
            scenario.onActivity { activity ->
                assertThat(activity.prefHandler.getString(PrefKey.HOME_CURRENCY, null))
                    .isEqualTo("USD")

                // Reset sentinel and trigger feature callback again; action must not replay
                activity.prefHandler.putString(PrefKey.HOME_CURRENCY, "SENTINEL")
                initActivityCalls = 0
                activity.onFeatureAvailable(Feature.SQLCRYPT)
                assertThat(initActivityCalls).isEqualTo(1) // BaseActivity.onFeatureAvailable only
                assertThat(activity.prefHandler.getString(PrefKey.HOME_CURRENCY, null))
                    .isEqualTo("SENTINEL")
            }

            // Recreating again must also not replay the already-consumed action
            initActivityCalls = 0
            scenario.recreate()
            composeTestRule.waitForIdle()
            assertThat(initActivityCalls).isEqualTo(1) // attachBaseContext only
            scenario.onActivity { activity ->
                assertThat(activity.prefHandler.getString(PrefKey.HOME_CURRENCY, null))
                    .isEqualTo("SENTINEL")
            }
        }
    }

    @Test
    fun setupFromBackupAndSyncAccountsRequestSqlCryptAndDeferExecution() {
        val requestedFeatures = mutableListOf<Feature>()
        testApp.featureManagerDelegate = object : FeatureManager() {
            override fun isFeatureInstalled(feature: Feature, context: Context) =
                feature != Feature.SQLCRYPT

            override fun requestFeature(feature: Feature, context: Context) {
                requestedFeatures.add(feature)
            }
        }

        ActivityScenario.launch<OnboardingActivity>(
            Intent(targetContext, OnboardingActivity::class.java)
        ).use { scenario ->
            scenario.onActivity { activity ->
                activity.accountName = "test-sync-account"
            }

            composeTestRule.onNodeWithTag(TestTags.Onboarding.STEP_1_NEXT)
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText(targetContext.getString(R.string.encrypt_database))
                .performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag(TestTags.Onboarding.STEP_2_NEXT)
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()

            val getStartedButton =
                composeTestRule.onNodeWithText(
                    targetContext.getString(R.string.onboarding_get_started)
                )
            getStartedButton.assertIsEnabled()

            scenario.onActivity { activity ->
                activity.setupFromBackup("backup.zip", null)
                assertThat(activity.prefHandler.isOnboardingCompleted).isFalse()
                assertThat(requestedFeatures).containsExactly(Feature.SQLCRYPT)
            }
            composeTestRule.waitForIdle()
            getStartedButton.assertIsNotEnabled()

            scenario.onActivity { activity ->
                activity.onFeatureError(RuntimeException("Download failed"), Feature.SQLCRYPT)
            }
            composeTestRule.waitForIdle()
            getStartedButton.assertIsEnabled()

            requestedFeatures.clear()
            scenario.onActivity { activity ->
                activity.setupFromSyncAccounts(emptyList())
                assertThat(activity.prefHandler.isOnboardingCompleted).isFalse()
                assertThat(requestedFeatures).containsExactly(Feature.SQLCRYPT)
            }
            composeTestRule.waitForIdle()
            getStartedButton.assertIsNotEnabled()
        }
    }

    @Test
    fun persistedEncryptionPreferenceInitializesToggleAndDefersGetStarted() {
        val requestedFeatures = mutableListOf<Feature>()
        testApp.featureManagerDelegate = object : FeatureManager() {
            override fun isFeatureInstalled(feature: Feature, context: Context) =
                feature != Feature.SQLCRYPT

            override fun requestFeature(feature: Feature, context: Context) {
                requestedFeatures.add(feature)
            }
        }

        testApp.appComponent.prefHandler().putBoolean(PrefKey.ENCRYPT_DATABASE, true)

        ActivityScenario.launch<OnboardingActivity>(
            Intent(targetContext, OnboardingActivity::class.java)
        ).use { scenario ->
            scenario.onActivity { activity ->
                val vm = ViewModelProvider(activity)[OnboardingViewModel::class.java]
                assertThat(vm.uiState.value.sqlEncrypt).isTrue()
            }

            composeTestRule.onNodeWithTag(TestTags.Onboarding.STEP_1_NEXT)
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag(TestTags.Onboarding.STEP_2_NEXT)
                .performScrollTo()
                .performClick()
            composeTestRule.waitForIdle()

            val getStartedButton =
                composeTestRule.onNodeWithText(
                    targetContext.getString(R.string.onboarding_get_started)
                )
            getStartedButton.performClick()
            composeTestRule.waitForIdle()

            assertThat(requestedFeatures).containsExactly(Feature.SQLCRYPT)
            getStartedButton.assertIsNotEnabled()
            scenario.onActivity { activity ->
                assertThat(activity.prefHandler.encryptDatabase).isTrue()
                assertThat(activity.prefHandler.isOnboardingCompleted).isFalse()
            }
        }
    }
}
