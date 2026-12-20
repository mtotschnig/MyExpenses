package org.totschnig.myexpenses.test.espresso

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import java.math.RoundingMode
import org.junit.Rule
import org.junit.Test
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.compose.transactions.Action
import org.totschnig.myexpenses.compose.transactions.TradeScreen
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model.CommodityType
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.provider.PORTFOLIO_ASSET
import org.totschnig.myexpenses.provider.PORTFOLIO_CASH
import org.totschnig.myexpenses.provider.PORTFOLIO_CONTAINER
import org.totschnig.myexpenses.testutils.TestShard4
import org.totschnig.myexpenses.viewmodel.data.FullAccount
import org.totschnig.myexpenses.viewmodel.data.FundingSource
import org.totschnig.myexpenses.viewmodel.data.TradeIntent

/**
 * Connected Compose tests verifying real-window popup/dialog/dropdown interactions inside
 * [TradeScreen] that are sensitive to multi-window dispatch on Robolectric.
 */
@TestShard4
class TradeScreenConnectedTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun str(resId: Int): String = context.getString(resId)

    private val eur = CurrencyUnit("EUR", "€", 2, "Euro", CommodityType.FIAT)
    private val aapl = CurrencyUnit("AAPL", "AAPL", 2, "Apple Inc.", CommodityType.SECURITY)
    private val btc = CurrencyUnit("BTC", "₿", 8, "Bitcoin", CommodityType.CRYPTO)

    private fun createPortfolio(): FullAccount {
        val assetChild = FullAccount(
            id = 10L,
            label = "Apple Inc.",
            currencyUnit = aapl,
            type = AccountType.ASSET,
            currentBalance = 500L,
            portfolioRole = PORTFOLIO_ASSET
        )
        val cashChild = FullAccount(
            id = 11L,
            label = "Cash",
            currencyUnit = eur,
            type = AccountType.CASH,
            currentBalance = 100000L,
            portfolioRole = PORTFOLIO_CASH
        )
        return FullAccount(
            id = 1L,
            label = "Main Portfolio",
            currencyUnit = eur,
            type = AccountType.INVESTMENT,
            portfolioRole = PORTFOLIO_CONTAINER,
            children = listOf(assetChild, cashChild)
        )
    }

    @Test
    fun nestedDateAndTimePickerDialogs_openAndDismissCleanly() {
        composeTestRule.setContent {
            TradeScreen(
                onDismiss = {},
                onSave = { _, _ -> },
                portfolio = createPortfolio(),
                reportingCurrency = eur,
                assets = listOf(aapl),
                fundingAccounts = emptyList(),
                initialAction = Action.Buy
            )
        }

        // Open and confirm DatePickerDialog inside TradeScreen Dialog
        composeTestRule.onNodeWithTag(TestTags.Trade.DATE_FIELD).performClick()
        composeTestRule.onNodeWithText(str(android.R.string.ok)).assertIsDisplayed().performClick()

        // Open and confirm TradeTimePickerDialog inside TradeScreen Dialog
        composeTestRule.onNodeWithTag(TestTags.Trade.TIME_FIELD).performClick()
        composeTestRule.onNodeWithText(str(android.R.string.ok)).assertIsDisplayed().performClick()

        // TradeScreen remains displayed after nested pickers close
        composeTestRule.onNodeWithTag(TestTags.Dialog.DIALOG).assertIsDisplayed()
    }

    @Test
    fun assetSelector_filtersTypes_createsNewAsset_andUpdatesSelection() {
        var createdAsset: CurrencyUnit? = null
        var savedIntent: TradeIntent? = null

        composeTestRule.setContent {
            TradeScreen(
                onDismiss = {},
                onSave = { intent, _ -> savedIntent = intent },
                portfolio = createPortfolio(),
                reportingCurrency = eur,
                assets = listOf(aapl, btc),
                fundingAccounts = emptyList(),
                initialAction = Action.Buy,
                onCreateAsset = { code, symbol, fractionDigits, label, commodityType ->
                    CurrencyUnit(code, symbol, fractionDigits, label ?: code, commodityType).also {
                        createdAsset = it
                    }
                }
            )
        }

        // Open AssetSelector dropdown, toggle Security off -> only Crypto (BTC) remains
        composeTestRule.onNodeWithText(str(R.string.trade_target_asset)).performClick()
        composeTestRule.onNodeWithText("Security").performClick()
        composeTestRule.onNodeWithText("Bitcoin (BTC)").assertIsDisplayed()

        // Tap Add to open EditCurrencyDialog
        composeTestRule.onNodeWithText(str(R.string.menu_add)).performClick()
        composeTestRule.onNodeWithText(str(R.string.dialog_title_new_currency)).assertIsDisplayed()
        composeTestRule.onNodeWithText(str(R.string.label)).performTextInput("Ethereum")
        composeTestRule.onNodeWithText(str(R.string.currency_code)).performTextInput("ETH")
        composeTestRule.onNodeWithText(str(android.R.string.ok)).performClick()

        composeTestRule.waitForIdle()
        assertThat(createdAsset?.code).isEqualTo("ETH")

        // Save with newly created asset selected
        composeTestRule.onNodeWithTag(TestTags.Trade.QUANTITY).performTextInput("1")
        composeTestRule.onNodeWithTag(TestTags.Trade.PRICE).performTextInput("2500")
        composeTestRule.onNodeWithText(str(R.string.menu_save)).performClick()

        assertThat(savedIntent!!.targetAsset.code).isEqualTo("ETH")
    }

    @Test
    fun roundingModeMenu_changesRoundingModeAndUpdatesDisplayedPrincipal() {
        var roundingMode by mutableStateOf(RoundingMode.DOWN)

        composeTestRule.setContent {
            TradeScreen(
                onDismiss = {},
                onSave = { _, _ -> },
                portfolio = createPortfolio(),
                reportingCurrency = eur,
                assets = listOf(aapl),
                fundingAccounts = emptyList(),
                initialAction = Action.Buy,
                roundingMode = roundingMode,
                onRoundingModeChange = { roundingMode = it }
            )
        }

        // 1 * 1.004 -> DOWN = 1.00, UP = 1.01
        composeTestRule.onNodeWithTag(TestTags.Trade.QUANTITY).performTextInput("1")
        composeTestRule.onNodeWithTag(TestTags.Trade.PRICE).performTextInput("1.004")

        composeTestRule.onNodeWithTag(TestTags.Trade.PRINCIPAL)
            .assertTextContains("1", substring = true)

        composeTestRule.onNodeWithContentDescription(str(R.string.rounding)).performClick()
        composeTestRule.onNodeWithText("↑↑ (0.1 → 1)").performClick()

        assertThat(roundingMode).isEqualTo(RoundingMode.UP)
        composeTestRule.onNodeWithTag(TestTags.Trade.PRINCIPAL)
            .assertTextContains("1.01", substring = true)
    }

    @Test
    fun fundingSourceSelector_selectsAccountAndPortfolio() {
        var savedIntent: TradeIntent? = null

        composeTestRule.setContent {
            TradeScreen(
                onDismiss = {},
                onSave = { intent, _ -> savedIntent = intent },
                portfolio = createPortfolio(),
                reportingCurrency = eur,
                assets = listOf(aapl),
                fundingAccounts = listOf(20L to "Checking Account"),
                initialAction = Action.Buy
            )
        }

        composeTestRule.onNodeWithTag(TestTags.Trade.QUANTITY).performTextInput("1")
        composeTestRule.onNodeWithTag(TestTags.Trade.PRICE).performTextInput("50")

        composeTestRule.onNodeWithText(str(R.string.trade_funding_source))
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithText("Checking Account").performClick()

        composeTestRule.onNodeWithText(str(R.string.menu_save)).performClick()

        val intent = savedIntent!!
        assertThat(intent.fundingSource).isEqualTo(FundingSource.ACCOUNT)
        assertThat(intent.peerAccountId).isEqualTo(20L)
    }
}
