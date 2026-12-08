package org.totschnig.myexpenses.test.espresso

import android.content.Intent
import android.icu.util.Currency
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import org.totschnig.myexpenses.injector
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.provider.KEY_CODE
import org.totschnig.myexpenses.provider.KEY_FRACTION_DIGITS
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
        testScenario = ActivityScenario.launch(Intent(targetContext, OnboardingActivity::class.java))
    }

    @Test
    fun navigateButtonsAndBackKey() {
        checkWelcomePage()
        clickGetStarted()
        checkAccountSetupPage()
        pressBack()
        checkWelcomePage()
    }

    @Test
    fun getStarted() {
        Intents.init()
        checkWelcomePage()
        clickGetStarted()
        checkAccountSetupPage()
        clickFinishButton()

        Intents.intended(
            IntentMatchers.hasComponent(
                MyExpensesV2::class.java.name
            )
        )
        Intents.release()
    }

    @Test
    fun onboarding_storesCustomFractionDigitsInDatabase() {
        clickGetStarted()
        clickFinishButton()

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
        // Toggle database encryption switch on Welcome step before starting
        composeTestRule.onNodeWithText(getString(R.string.encrypt_database)).performClick()

        clickGetStarted()
        clickFinishButton()

        assertThat(prefHandler.encryptDatabase).isTrue()

        val dbNameProvider = targetContext.injector.databaseNameProvider()
        val unencryptedDb = targetContext.getDatabasePath(dbNameProvider(false))
        val encryptedDb = targetContext.getDatabasePath(dbNameProvider(true))

        assertThat(encryptedDb.exists()).isTrue()
        assertThat(unencryptedDb.exists()).isFalse()
    }

    private fun clickGetStarted() {
        composeTestRule.onNodeWithText(getString(R.string.onboarding_btn_get_started)).performClick()
    }

    private fun clickFinishButton() {
        val finishText = getString(R.string.onboarding_btn_finish, getString(R.string.app_name))
        composeTestRule.onNodeWithText(finishText).performClick()
    }

    private fun checkWelcomePage() {
        val titleText = getString(R.string.onboarding_welcome_title, getString(R.string.app_name))
        composeTestRule.onNodeWithText(titleText).assertExists()
    }

    private fun checkAccountSetupPage() {
        composeTestRule.onNodeWithText(getString(R.string.onboarding_data_title)).assertExists()
    }

    companion object {
        @JvmStatic
        @BeforeClass
        fun checkIsOrchestrated() {
            Assume.assumeTrue(isOrchestrated)
        }
    }
}
