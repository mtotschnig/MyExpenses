package org.totschnig.myexpenses.test.espresso

import android.content.Intent
import android.icu.util.Currency
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.matcher.IntentMatchers
import com.google.common.truth.Truth.assertThat
import org.junit.Assume
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.activity.MyExpensesV2
import org.totschnig.myexpenses.activity.OnboardingActivity
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.injector
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.provider.KEY_CODE
import org.totschnig.myexpenses.provider.KEY_FRACTION_DIGITS
import org.totschnig.myexpenses.provider.KEY_LABEL
import org.totschnig.myexpenses.provider.KEY_OPENING_BALANCE
import org.totschnig.myexpenses.provider.TABLE_ACCOUNTS
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.testutils.BaseUiTest
import org.totschnig.myexpenses.testutils.TestShard4
import org.totschnig.myexpenses.testutils.isOrchestrated
import org.totschnig.shared_test.CursorSubject.Companion.useAndAssert

@TestShard4
class OnboardingTest : BaseUiTest<OnboardingActivity>() {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<OnboardingActivity>()

    @Before
    fun launch() {
        testScenario =
            ActivityScenario.launch(Intent(targetContext, OnboardingActivity::class.java))
    }

    @Test
    fun navigateButtonsAndBackKey() {
        checkWelcomePage()
        clickNextStep1()
        clickNextStep2()
        checkAccountSetupPage()
        pressBack()
        pressBack()
        checkWelcomePage()
    }

    @Test
    fun getStarted() {
        Intents.init()
        checkWelcomePage()
        navigateToAccountSetup()
        checkAccountSetupPage()
        clickGetStarted()

        Intents.intended(
            IntentMatchers.hasComponent(
                MyExpensesV2::class.java.name
            )
        )
        Intents.release()
    }

    @Test
    fun onboarding_opensRestoreBottomSheet() {
        // Click bottom-left restore icon button in fixed bottom bar
        composeTestRule.onNodeWithContentDescription(getString(R.string.onboarding_btn_restore))
            .performClick()

        // Verify bottom sheet options appear
        composeTestRule.onNodeWithText(getString(R.string.onboarding_restore_dialog_title))
            .assertExists()
        composeTestRule.onNodeWithText(getString(R.string.onboarding_restore_from_local))
            .assertExists()
    }

    @Test
    fun onboarding_createsAccountWithCustomDetails() {
        navigateToAccountSetup()

        // Type custom account label "Checking Account"
        composeTestRule.onNodeWithText(getString(R.string.default_account_name))
            .performTextClearance()
        composeTestRule.onNodeWithText(getString(R.string.label))
            .performTextInput("Checking Account")

        // Enter custom opening balance "1500"
        composeTestRule.onNodeWithText(getString(R.string.opening_balance))
            .performTextClearance()
        composeTestRule.onNodeWithText(getString(R.string.opening_balance))
            .performTextInput("1500")

        clickGetStarted()

        // Verify custom account label and balance in database
        targetContext.contentResolver.query(
            TransactionProvider.ACCOUNTS_URI,
            arrayOf(KEY_LABEL, KEY_OPENING_BALANCE),
            "$TABLE_ACCOUNTS.$KEY_LABEL = ?",
            arrayOf("Checking Account"),
            null
        ).useAndAssert {
            movesToFirst()
            hasString(0, "Checking Account")
            hasLong(1, 150000L) // 1500.00 in minor units
        }
    }

    @Test
    fun onboarding_preservesStateOnOrientationChange() {
        navigateToAccountSetup()

        // Type custom account label "My Wallet"
        composeTestRule.onNodeWithText(getString(R.string.default_account_name))
            .performTextClearance()
        composeTestRule.onNodeWithText(getString(R.string.label))
            .performTextInput("My Wallet")

        // Recreate activity to simulate orientation / configuration change
        testScenario.recreate()

        // Verify Step 3 remains open and custom label is preserved
        checkAccountSetupPage()
        composeTestRule.onNodeWithText("My Wallet").assertExists()
    }

    @Test
    fun onboarding_storesCustomFractionDigitsInDatabase() {
        navigateToAccountSetup()
        clickGetStarted()

        val homeCurrency = prefHandler.getString(PrefKey.HOME_CURRENCY, null)
        assertThat(homeCurrency).isNotNull()

        targetContext.contentResolver.query(
            TransactionProvider.CURRENCIES_URI,
            arrayOf(KEY_FRACTION_DIGITS),
            "$KEY_CODE = ?",
            arrayOf(homeCurrency),
            null
        ).useAndAssert {
            movesToFirst()
            hasInt(0, Currency.getInstance(homeCurrency).defaultFractionDigits)
        }
    }

    @Test
    fun onboardingWithEncryption_savesDataToEncryptedDatabase() {
        // Go to Step 2 where Database Encryption switch lives
        clickNextStep1()
        composeTestRule.onNodeWithText(getString(R.string.encrypt_database)).performClick()
        composeTestRule.waitForIdle()
        clickNextStep2()
        clickGetStarted()

        assertThat(prefHandler.encryptDatabase).isTrue()

        val dbNameProvider = targetContext.injector.databaseNameProvider()
        val unencryptedDb = targetContext.getDatabasePath(dbNameProvider(false))
        val encryptedDb = targetContext.getDatabasePath(dbNameProvider(true))

        assertThat(encryptedDb.exists()).isTrue()
        assertThat(unencryptedDb.exists()).isFalse()
    }

    private fun navigateToAccountSetup() {
        clickNextStep1()
        clickNextStep2()
    }

    private fun clickNextStep1() {
        composeTestRule.onNodeWithTag(TestTags.Onboarding.STEP_1_NEXT).performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
    }

    private fun clickNextStep2() {
        composeTestRule.onNodeWithTag(TestTags.Onboarding.STEP_2_NEXT).performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
    }

    private fun clickGetStarted() {
        composeTestRule.onNodeWithText(getString(R.string.onboarding_get_started))
            .performClick()
    }

    private fun checkWelcomePage() {
        val titleText = getString(R.string.onboarding_welcome_title, getString(R.string.app_name))
        composeTestRule.onNodeWithText(titleText).assertExists()
    }

    private fun checkAccountSetupPage() {
        composeTestRule.onNodeWithText(
            getString(R.string.onboarding_account_setup_intro)
        ).assertExists()
    }

    companion object {
        @JvmStatic
        @BeforeClass
        fun checkIsOrchestrated() {
            // when testing via am instrument, precondition of a clean state is not met
            Assume.assumeTrue(isOrchestrated)
        }
    }
}
