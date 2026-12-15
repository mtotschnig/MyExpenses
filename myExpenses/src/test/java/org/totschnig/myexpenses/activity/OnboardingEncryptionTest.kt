package org.totschnig.myexpenses.activity

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.feature.Feature
import org.totschnig.myexpenses.feature.FeatureManager
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.isOnboardingCompleted

@RunWith(AndroidJUnit4::class)
class OnboardingEncryptionTest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private val targetContext: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun togglingEncryptionDefersSqlCryptRequestUntilGetStartedAndRecoversOnError() {
        val requestedFeatures = mutableListOf<Feature>()
        val fakeFeatureManager = object : FeatureManager() {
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
                activity.featureManager = fakeFeatureManager
            }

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
            }

            // Error clears pending action so user can retry or disable encryption
            scenario.onActivity { activity ->
                activity.onFeatureError(RuntimeException("Download failed"))
            }
            composeTestRule.waitForIdle()
            getStartedButton.assertIsEnabled()

            // Re-clicking queues pending action again; recreating with SQLCRYPT installed resumes it
            getStartedButton.performClick()
            composeTestRule.waitForIdle()
            getStartedButton.assertIsNotEnabled()

            scenario.recreate()
            composeTestRule.waitForIdle()
            getStartedButton.assertIsEnabled()
        }
    }

    @Test
    fun setupFromBackupAndSyncAccountsRequestSqlCryptAndDeferExecution() {
        val requestedFeatures = mutableListOf<Feature>()
        val fakeFeatureManager = object : FeatureManager() {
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
                activity.featureManager = fakeFeatureManager
                activity.accountName = "test-sync-account"
                activity.prefHandler.putBoolean(PrefKey.ENCRYPT_DATABASE, true)

                activity.setupFromBackup("backup.zip", null)
                assertThat(activity.prefHandler.isOnboardingCompleted).isFalse()
                assertThat(requestedFeatures).containsExactly(Feature.SQLCRYPT)

                requestedFeatures.clear()
                activity.setupFromSyncAccounts(emptyList())
                assertThat(activity.prefHandler.isOnboardingCompleted).isFalse()
                assertThat(requestedFeatures).containsExactly(Feature.SQLCRYPT)
            }
        }
    }
}
