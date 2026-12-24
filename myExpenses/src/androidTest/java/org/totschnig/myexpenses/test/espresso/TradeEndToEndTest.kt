package org.totschnig.myexpenses.test.espresso

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.db2.deleteAccount
import org.totschnig.myexpenses.db2.deleteCategory
import org.totschnig.myexpenses.db2.findAccountType
import org.totschnig.myexpenses.db2.insertCurrency
import org.totschnig.myexpenses.db2.loadTrades
import org.totschnig.myexpenses.db2.loadTransactions
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model.CommodityType
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.provider.PORTFOLIO_CONTAINER
import org.totschnig.myexpenses.testutils.BaseMyExpensesTest
import org.totschnig.myexpenses.testutils.TestShard4
import org.totschnig.myexpenses.testutils.cleanup
import org.totschnig.myexpenses.viewmodel.data.TradeType

/**
 * End-to-end connected test exercising [org.totschnig.myexpenses.compose.transactions.TradeScreen]
 * from [org.totschnig.myexpenses.activity.MyExpensesV2], including real
 * [org.totschnig.myexpenses.activity.ManageCategories] category picking, database persistence,
 * TradeList display, and edit round-trip.
 */
@TestShard4
class TradeEndToEndTest : BaseMyExpensesTest() {

    private lateinit var portfolio: Account
    private var feeCategoryId: Long = 0L

    @Before
    fun fixture() {
        runBlocking {
            repository.insertCurrency(
                code = "AAPL",
                symbol = "AAPL",
                label = "Apple Inc.",
                fractionDigits = 2,
                type = CommodityType.SECURITY
            )
        }
        feeCategoryId = writeCategory("Brokerage Fee")
        val investmentType = repository.findAccountType(AccountType.INVESTMENT.name)!!
        portfolio = Account(
            label = "E2E Portfolio",
            currency = homeCurrency.code,
            type = investmentType,
            portfolioRole = PORTFOLIO_CONTAINER
        ).createIn(repository)
        launch(portfolio.id)
        composeTestRule.waitUntilAtLeastOneExists(
            hasTestTag(TestTags.Transactions.FAB),
            timeoutMillis = 5_000
        )
    }

    @After
    fun clearDb() {
        cleanup {
            repository.deleteAccount(portfolio.id)
            if (feeCategoryId > 0L) {
                repository.deleteCategory(feeCategoryId)
            }
        }
    }

    @Test
    fun createTradeWithCategoryAndEditRoundTrip() {
        // Open TradeScreen via Portfolio FAB
        composeTestRule.onNodeWithTag(TestTags.Transactions.FAB).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithTag(TestTags.Dialog.DIALOG)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Select AAPL asset
        composeTestRule.onNodeWithText(getString(R.string.trade_target_asset)).performClick()
        composeTestRule.waitUntilAtLeastOneExists(
            hasText("Apple Inc. (AAPL)"),
            timeoutMillis = 5_000
        )
        composeTestRule.onNodeWithText("Apple Inc. (AAPL)").performClick()

        // Enter quantity, price, and an additional cost with category picked from ManageCategories
        composeTestRule.onNodeWithTag(TestTags.Trade.QUANTITY).performTextInput("2")
        composeTestRule.onNodeWithTag(TestTags.Trade.PRICE).performTextInput("150")
        composeTestRule.onNodeWithText(getString(R.string.trade_add_cost))
            .performScrollTo()
            .performClick()
        composeTestRule.onAllNodesWithTag(TestTags.Trade.COST_AMOUNT)[0].performTextInput("5")
        composeTestRule.onNodeWithText(getString(R.string.select_category))
            .performScrollTo()
            .performClick()

        // Pick category in ManageCategories activity
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithTag(TestTags.LIST).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Brokerage Fee").performClick()

        // Back in TradeScreen with category applied; enter comment and Save
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithTag(TestTags.Dialog.DIALOG)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Brokerage Fee").assertIsDisplayed()
        composeTestRule.onNodeWithTag(TestTags.Trade.COMMENT)
            .performScrollTo()
            .performTextInput("Initial E2E buy")
        composeTestRule.onNodeWithText(getString(R.string.menu_save)).performClick()

        fun loadPortfolioTrades() = runBlocking {
            repository.loadTrades(repository.loadTransactions(portfolio.id).map { it.id })
        }

        // Verify persisted in DB
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            loadPortfolioTrades().isNotEmpty()
        }
        val created = loadPortfolioTrades().single()
        assertThat(created.type).isEqualTo(TradeType.AssetTrade.BUY)
        assertThat(created.assetSymbol).isEqualTo("AAPL")
        assertThat(created.quantity.amountMinor).isEqualTo(200L)
        assertThat(created.principal.amountMinor).isEqualTo(30000L)
        assertThat(created.additionalCosts.single().category?.id).isEqualTo(feeCategoryId)
        assertThat(created.comment).isEqualTo("Initial E2E buy")

        // Reopen trade from TradeList for editing and update comment
        composeTestRule.waitUntilAtLeastOneExists(
            hasText("Apple Inc."),
            timeoutMillis = 5_000
        )
        composeTestRule.onNodeWithText("Apple Inc.").performClick()
        composeTestRule.onNodeWithText(getString(R.string.menu_edit)).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithTag(TestTags.Dialog.DIALOG)
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag(TestTags.Trade.COMMENT)
            .performScrollTo()
            .apply {
                performTextClearance()
                performTextInput("Updated E2E buy")
            }
        composeTestRule.onNodeWithText(getString(R.string.menu_save)).performClick()

        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            loadPortfolioTrades().singleOrNull()?.comment == "Updated E2E buy"
        }
    }
}
