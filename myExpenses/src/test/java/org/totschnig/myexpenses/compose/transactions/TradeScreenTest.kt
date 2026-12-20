package org.totschnig.myexpenses.compose.transactions

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model.CommodityType
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.provider.KEY_LABEL
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.PORTFOLIO_ASSET
import org.totschnig.myexpenses.provider.PORTFOLIO_CASH
import org.totschnig.myexpenses.provider.PORTFOLIO_CONTAINER
import org.totschnig.myexpenses.viewmodel.data.CategoryRef
import org.totschnig.myexpenses.viewmodel.data.CostLeg
import org.totschnig.myexpenses.viewmodel.data.FullAccount
import org.totschnig.myexpenses.viewmodel.data.FundingSource
import org.totschnig.myexpenses.viewmodel.data.Trade
import org.totschnig.myexpenses.viewmodel.data.TradeIntent
import org.totschnig.myexpenses.viewmodel.data.TradeType
import org.totschnig.myexpenses.viewmodel.data.Transaction2

@RunWith(AndroidJUnit4::class)
class TradeScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val eur = CurrencyUnit("EUR", "€", 2, "Euro", CommodityType.FIAT)
    private val aapl = CurrencyUnit("AAPL", "AAPL", 2, "Apple Inc.", CommodityType.SECURITY)
    private val btc = CurrencyUnit("BTC", "₿", 8, "Bitcoin", CommodityType.CRYPTO)

    private fun str(resId: Int): String = context.getString(resId)

    private fun createPortfolio(
        latestAaplRate: Double? = null,
        aaplBalanceMinor: Long = 500L,
        cashBalanceMinor: Long = 100000L
    ): FullAccount {
        val assetChild = FullAccount(
            id = 10L,
            label = "Apple Inc.",
            currencyUnit = aapl,
            type = AccountType.ASSET,
            currentBalance = aaplBalanceMinor,
            portfolioRole = PORTFOLIO_ASSET,
            latestExchangeRate = latestAaplRate?.let { LocalDate.of(2026, 6, 1) to it }
        )
        val cashChild = FullAccount(
            id = 11L,
            label = "Cash",
            currencyUnit = eur,
            type = AccountType.CASH,
            currentBalance = cashBalanceMinor,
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
    fun buyFlow_computesPrincipalAndTotal_andSavesTradeIntent() {
        var saved: Pair<TradeIntent, Boolean>? = null

        composeTestRule.setContent {
            TradeScreen(
                onDismiss = {},
                onSave = { intent, stayOpen -> saved = intent to stayOpen },
                portfolio = createPortfolio(),
                reportingCurrency = eur,
                assets = listOf(aapl, btc),
                fundingAccounts = listOf(20L to "Checking"),
                initialAction = Action.Buy
            )
        }

        // Save is disabled before quantity is entered
        composeTestRule.onNodeWithText(str(R.string.menu_save)).assertIsNotEnabled()

        composeTestRule.onNodeWithTag(TestTags.Trade.QUANTITY).performTextInput("2")
        composeTestRule.onNodeWithTag(TestTags.Trade.PRICE).performTextInput("150")
        composeTestRule.onNodeWithTag(TestTags.Trade.COMMENT).performScrollTo()
            .performTextInput("Monthly buy")

        composeTestRule.onNodeWithTag(TestTags.Trade.PRINCIPAL)
            .assertTextContains("300", substring = true)
        composeTestRule.onNodeWithTag(TestTags.Trade.TOTAL)
            .assertTextContains("300", substring = true)

        composeTestRule.onNodeWithText(str(R.string.menu_save)).assertIsEnabled().performClick()

        val (intent, stayOpen) = saved!!
        assertThat(stayOpen).isFalse()
        assertThat(intent.type).isEqualTo(TradeType.AssetTrade.BUY)
        assertThat(intent.targetAsset).isEqualTo(aapl)
        assertThat(intent.quantity.amountMinor).isEqualTo(200L)
        assertThat(intent.principal.amountMinor).isEqualTo(30000L)
        assertThat(intent.comment).isEqualTo("Monthly buy")
    }

    @Test
    fun saveAndNew_resetsFieldsAndKeepsDefaultCostCategories() {
        val defaultCat = CategoryRef(7L, "Brokerage")
        val saves = mutableListOf<Pair<TradeIntent, Boolean>>()

        composeTestRule.setContent {
            TradeScreen(
                onDismiss = {},
                onSave = { intent, stayOpen -> saves.add(intent to stayOpen) },
                portfolio = createPortfolio(),
                reportingCurrency = eur,
                assets = listOf(aapl),
                fundingAccounts = emptyList(),
                initialAction = Action.Buy,
                initialCostCategoryRefs = listOf(defaultCat)
            )
        }

        composeTestRule.onNodeWithTag(TestTags.Trade.QUANTITY).performTextInput("4")
        composeTestRule.onNodeWithTag(TestTags.Trade.PRICE).performTextInput("25")
        composeTestRule.onNodeWithTag(TestTags.Trade.COMMENT).performScrollTo()
            .performTextInput("First")

        composeTestRule.onNodeWithText(str(R.string.menu_save_and_new)).performClick()

        assertThat(saves).hasSize(1)
        assertThat(saves.single().second).isTrue()

        // After reset, Save is disabled again and default cost category chip remains
        composeTestRule.onNodeWithText(str(R.string.menu_save)).assertIsNotEnabled()
        composeTestRule.onNodeWithText("Brokerage").assertExists()
    }

    @Test
    fun modeSwitching_togglesAvailableBalancePriceCostsAndTransferRow() {
        composeTestRule.setContent {
            TradeScreen(
                onDismiss = {},
                onSave = { _, _ -> },
                portfolio = createPortfolio(),
                reportingCurrency = eur,
                assets = listOf(aapl, btc),
                fundingAccounts = listOf(20L to "Checking"),
                targetPortfolios = listOf(2L to "Second Portfolio"),
                initialAction = Action.Buy
            )
        }

        // Buy: price shown, available balance hidden
        composeTestRule.onNodeWithTag(TestTags.Trade.PRICE).assertExists()
        composeTestRule.onNodeWithTag(TestTags.Trade.AVAILABLE_BALANCE).assertDoesNotExist()

        // Sell: available balance shown
        composeTestRule.onNodeWithText(str(R.string.trade_sell)).performClick()
        composeTestRule.onNodeWithTag(TestTags.Trade.AVAILABLE_BALANCE).assertIsDisplayed()

        // Deposit: price hidden, target asset selector hidden
        composeTestRule.onNodeWithText(str(R.string.trade_deposit)).performClick()
        composeTestRule.onNodeWithTag(TestTags.Trade.PRICE).assertDoesNotExist()
        composeTestRule.onNodeWithText(str(R.string.trade_target_asset)).assertDoesNotExist()

        // Transfer: additional costs hidden, direction toggle flips to/from label
        composeTestRule.onNodeWithText(str(R.string.trade_transfer)).performClick()
        composeTestRule.onNodeWithText(str(R.string.trade_additional_costs)).assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription(str(R.string.transfer_from_account))
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithContentDescription(str(R.string.transfer_to_account))
            .assertIsDisplayed()
    }

    @Test
    fun editMode_restrictsSegmentedButtonsHidesSaveAndNewAndPreservesPrice() {
        val existing = Trade(
            id = 42L,
            type = TradeType.AssetTrade.BUY,
            date = ZonedDateTime.of(2026, 6, 15, 10, 30, 0, 0, ZoneOffset.UTC),
            quantity = Money(aapl, 300L),
            principal = Money(eur, 36000L),
            fee = null,
            additionalCosts = listOf(CostLeg(Money(eur, 500L), CategoryRef(3L, "Fee"))),
            assetSymbol = aapl.code,
            comment = "Existing trade",
            price = BigDecimal("120.00"),
            peerAccount = 20L to "Checking",
            currency = eur.code,
            portfolioId = 1L
        )

        var savedIntent: TradeIntent? = null
        composeTestRule.setContent {
            TradeScreen(
                onDismiss = {},
                onSave = { intent, _ -> savedIntent = intent },
                portfolio = createPortfolio(latestAaplRate = 250.0),
                reportingCurrency = eur,
                assets = listOf(aapl),
                fundingAccounts = listOf(20L to "Checking"),
                initialTrade = existing
            )
        }

        // Only Buy/Sell shown; Deposit/Withdraw/Transfer not shown; Save & New hidden
        composeTestRule.onNodeWithText(str(R.string.trade_buy)).assertExists()
        composeTestRule.onNodeWithText(str(R.string.trade_sell)).assertExists()
        composeTestRule.onNodeWithText(str(R.string.trade_deposit)).assertDoesNotExist()
        composeTestRule.onNodeWithText(str(R.string.menu_save_and_new)).assertDoesNotExist()

        // Existing price (120) must NOT be overwritten by latestExchangeRate (250)
        composeTestRule.onNodeWithTag(TestTags.Trade.PRINCIPAL)
            .assertTextContains("360", substring = true)
        composeTestRule.onNodeWithTag(TestTags.Trade.TOTAL)
            .assertTextContains("365", substring = true)

        composeTestRule.onNodeWithText(str(R.string.menu_save)).performClick()
        val intent = savedIntent!!
        assertThat(intent.tradeId).isEqualTo(42L)
        assertThat(intent.price.compareTo(BigDecimal("120"))).isEqualTo(0)
        assertThat(intent.fundingSource).isEqualTo(FundingSource.ACCOUNT)
    }

    @Test
    fun newTrade_autoFillsPriceFromLatestExchangeRate() {
        composeTestRule.setContent {
            TradeScreen(
                onDismiss = {},
                onSave = { _, _ -> },
                portfolio = createPortfolio(latestAaplRate = 185.5),
                reportingCurrency = eur,
                assets = listOf(aapl),
                fundingAccounts = emptyList(),
                initialAction = Action.Buy
            )
        }

        composeTestRule.onNodeWithTag(TestTags.Trade.QUANTITY).performTextInput("2")
        composeTestRule.onNodeWithTag(TestTags.Trade.PRINCIPAL)
            .assertTextContains("371", substring = true)
    }

    @Test
    fun roundingIcon_onlyVisibleWhenRoundingIsNecessary() {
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

        composeTestRule.onNodeWithTag(TestTags.Trade.QUANTITY).performTextInput("2")
        composeTestRule.onNodeWithTag(TestTags.Trade.PRICE).performTextInput("10")
        composeTestRule.onNodeWithContentDescription(str(R.string.rounding)).assertDoesNotExist()

        composeTestRule.onNodeWithTag(TestTags.Trade.PRICE).performTextClearance()
        composeTestRule.onNodeWithTag(TestTags.Trade.PRICE).performTextInput("0.333")
        composeTestRule.onNodeWithContentDescription(str(R.string.rounding))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun additionalCosts_proGateAndMultipleLegsCalculation() {
        var upgradeCalls = 0
        var allowMultiple by mutableStateOf(false)

        composeTestRule.setContent {
            TradeScreen(
                onDismiss = {},
                onSave = { _, _ -> },
                portfolio = createPortfolio(),
                reportingCurrency = eur,
                assets = listOf(aapl),
                fundingAccounts = emptyList(),
                initialAction = Action.Buy,
                canAddMultipleCostLegs = allowMultiple,
                onShowUpgrade = { upgradeCalls++ }
            )
        }

        composeTestRule.onNodeWithTag(TestTags.Trade.QUANTITY).performTextInput("1")
        composeTestRule.onNodeWithTag(TestTags.Trade.PRICE).performTextInput("100")

        // First cost leg allowed on free tier
        composeTestRule.onNodeWithText(str(R.string.trade_add_cost)).performScrollTo()
            .performClick()
        composeTestRule.onAllNodesWithTag(TestTags.Trade.COST_AMOUNT).assertCountEquals(1)
        composeTestRule.onNodeWithText(str(R.string.pro_badge)).assertExists()

        // Second click triggers upgrade instead of adding a leg
        composeTestRule.onNodeWithText(str(R.string.trade_add_cost)).performClick()
        assertThat(upgradeCalls).isEqualTo(1)
        composeTestRule.onAllNodesWithTag(TestTags.Trade.COST_AMOUNT).assertCountEquals(1)

        // Enabling Pro allows adding a second cost leg and summing both into Total
        allowMultiple = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(str(R.string.trade_add_cost)).performClick()
        composeTestRule.onAllNodesWithTag(TestTags.Trade.COST_AMOUNT).assertCountEquals(2)

        composeTestRule.onAllNodesWithTag(TestTags.Trade.COST_AMOUNT)[0].performTextInput("3")
        composeTestRule.onAllNodesWithTag(TestTags.Trade.COST_AMOUNT)[1].performTextInput("2")
        composeTestRule.onNodeWithTag(TestTags.Trade.TOTAL)
            .assertTextContains("105", substring = true)

        // Delete first leg -> total drops to 102
        composeTestRule.onAllNodesWithContentDescription(
            str(R.string.menu_delete)
        )[0].performClick()
        composeTestRule.onAllNodesWithTag(TestTags.Trade.COST_AMOUNT).assertCountEquals(1)
        composeTestRule.onNodeWithTag(TestTags.Trade.TOTAL)
            .assertTextContains("102", substring = true)
    }

    @Test
    fun lateArrivingInitialCostCategoryRefs_updatesNewTradeCostLegs() {
        var categoryRefs by mutableStateOf<List<CategoryRef>>(emptyList())

        composeTestRule.setContent {
            TradeScreen(
                onDismiss = {},
                onSave = { _, _ -> },
                portfolio = createPortfolio(),
                reportingCurrency = eur,
                assets = listOf(aapl),
                fundingAccounts = emptyList(),
                initialAction = Action.Buy,
                initialCostCategoryRefs = categoryRefs,
                canAddMultipleCostLegs = true
            )
        }

        composeTestRule.onAllNodesWithTag(TestTags.Trade.COST_AMOUNT).assertCountEquals(0)

        categoryRefs = listOf(CategoryRef(1L, "Commission"), CategoryRef(2L, "Stamp Duty"))
        composeTestRule.waitForIdle()

        composeTestRule.onAllNodesWithTag(TestTags.Trade.COST_AMOUNT).assertCountEquals(2)
        composeTestRule.onNodeWithText("Commission").assertExists()
        composeTestRule.onNodeWithText("Stamp Duty").assertExists()
    }

    @Test
    fun pickCategoryContract_assignsAndClearsCostCategory() {
        val fakeRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?
            ) {
                val resultIntent = Intent().apply {
                    putExtra(KEY_LABEL, "Brokerage Fee")
                    putExtra(KEY_ROWID, 88L)
                }
                dispatchResult(requestCode, Activity.RESULT_OK, resultIntent)
            }
        }
        val registryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = fakeRegistry
        }

        var savedIntent: TradeIntent? = null
        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) {
                TradeScreen(
                    onDismiss = {},
                    onSave = { intent, _ -> savedIntent = intent },
                    portfolio = createPortfolio(),
                    reportingCurrency = eur,
                    assets = listOf(aapl),
                    fundingAccounts = emptyList(),
                    initialAction = Action.Buy
                )
            }
        }

        composeTestRule.onNodeWithTag(TestTags.Trade.QUANTITY).performTextInput("1")
        composeTestRule.onNodeWithTag(TestTags.Trade.PRICE).performTextInput("10")
        composeTestRule.onNodeWithText(str(R.string.trade_add_cost)).performScrollTo()
            .performClick()
        composeTestRule.onAllNodesWithTag(TestTags.Trade.COST_AMOUNT)[0].performTextInput("1.50")

        composeTestRule.onNodeWithText(str(R.string.select_category)).performScrollTo()
            .performClick()
        composeTestRule.onNodeWithText("Brokerage Fee").assertExists()

        // Clear category and re-pick
        composeTestRule.onNodeWithContentDescription(
            str(R.string.content_description_clear_category)
        )
            .performClick()
        composeTestRule.onNodeWithText(str(R.string.select_category)).assertExists()

        composeTestRule.onNodeWithText(str(R.string.select_category)).performClick()
        composeTestRule.onNodeWithText(str(R.string.menu_save)).performClick()

        assertThat(savedIntent!!.additionalCosts).containsExactly(
            CostLeg(Money(eur, 150L), CategoryRef(88L, "Brokerage Fee"))
        )
    }

    @Test
    fun matchingTransactions_autoLinksSingleMatchAndAllowsManualToggle() {
        val tx1 = Transaction2(
            id = 501L,
            _date = 1781519400L,
            displayAmount = Money(eur, -10000L),
            accountId = 20L,
            accountType = null,
            year = 2026,
            month = 6,
            week = 25,
            day = 15,
            comment = "Broker wire"
        )
        val tx2 = Transaction2(
            id = 502L,
            _date = 1781519400L,
            displayAmount = Money(eur, -10000L),
            accountId = 20L,
            accountType = null,
            year = 2026,
            month = 6,
            week = 25,
            day = 15,
            comment = "Second wire"
        )
        val matchesFlow = MutableStateFlow(listOf(tx1))
        var savedIntent: TradeIntent? = null

        val existingAccountTrade = Trade(
            id = 12L,
            type = TradeType.AssetTrade.BUY,
            date = ZonedDateTime.of(2026, 6, 15, 10, 30, 0, 0, ZoneOffset.UTC),
            quantity = Money(aapl, 100L),
            principal = Money(eur, 10000L),
            fee = null,
            assetSymbol = aapl.code,
            comment = "",
            price = BigDecimal("100.00"),
            peerAccount = 20L to "Checking",
            currency = eur.code,
            portfolioId = 1L
        )

        composeTestRule.setContent {
            TradeScreen(
                onDismiss = {},
                onSave = { intent, _ -> savedIntent = intent },
                portfolio = createPortfolio(),
                reportingCurrency = eur,
                assets = listOf(aapl),
                fundingAccounts = listOf(20L to "Checking"),
                initialTrade = existingAccountTrade,
                onLookupMatchingTransactions = { _, _, _, _ -> matchesFlow }
            )
        }

        // Single match is auto-linked
        composeTestRule.onNodeWithText("Broker wire").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(str(R.string.menu_save)).performClick()
        assertThat(savedIntent!!.linkedTransactionId).isEqualTo(501L)

        // Toggle off manually
        composeTestRule.onNodeWithText("Broker wire").performClick()
        composeTestRule.onNodeWithText(str(R.string.menu_save)).performClick()
        assertThat(savedIntent.linkedTransactionId).isNull()

        // Emit 2 matches -> stays unlinked until one is tapped
        matchesFlow.value = listOf(tx1, tx2)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Second wire").performScrollTo().performClick()
        composeTestRule.onNodeWithText(str(R.string.menu_save)).performClick()
        assertThat(savedIntent.linkedTransactionId).isEqualTo(502L)
    }

    @Test
    fun overflowAmount_showsErrorDialogAndDoesNotCallOnSave() {
        var saveCalled = false

        composeTestRule.setContent {
            TradeScreen(
                onDismiss = {},
                onSave = { _, _ -> saveCalled = true },
                portfolio = createPortfolio(),
                reportingCurrency = eur,
                assets = listOf(aapl),
                fundingAccounts = emptyList(),
                initialAction = Action.Buy
            )
        }

        composeTestRule.onNodeWithTag(TestTags.Trade.QUANTITY)
            .performTextInput("999999999999999999")
        composeTestRule.onNodeWithTag(TestTags.Trade.PRICE)
            .performTextInput("999999999")

        composeTestRule.onNodeWithText(str(R.string.menu_save)).performClick()

        assertThat(saveCalled).isFalse()
        composeTestRule.onNodeWithText(str(R.string.number_too_large)).assertIsDisplayed()
        composeTestRule.onNodeWithText(str(android.R.string.ok)).performClick()
        composeTestRule.onNodeWithText(str(R.string.number_too_large)).assertDoesNotExist()
    }

    @Test
    fun stateRestoration_preservesEnteredTradeFields() {
        val restorationTester = StateRestorationTester(composeTestRule)
        var savedIntent: TradeIntent? = null

        restorationTester.setContent {
            TradeScreen(
                onDismiss = {},
                onSave = { intent, _ -> savedIntent = intent },
                portfolio = createPortfolio(),
                reportingCurrency = eur,
                assets = listOf(aapl),
                fundingAccounts = emptyList(),
                initialAction = Action.Buy
            )
        }

        composeTestRule.onNodeWithTag(TestTags.Trade.QUANTITY).performTextInput("5")
        composeTestRule.onNodeWithTag(TestTags.Trade.PRICE).performTextInput("40")
        composeTestRule.onNodeWithText(str(R.string.trade_add_cost)).performScrollTo()
            .performClick()
        composeTestRule.onAllNodesWithTag(TestTags.Trade.COST_AMOUNT)[0].performTextInput("2.50")
        composeTestRule.onNodeWithTag(TestTags.Trade.COMMENT).performScrollTo()
            .performTextInput("Persisted note")

        restorationTester.emulateSavedInstanceStateRestore()

        composeTestRule.onNodeWithText(str(R.string.menu_save)).performClick()

        val intent = savedIntent!!
        assertThat(intent.quantity.amountMinor).isEqualTo(500L)
        assertThat(intent.principal.amountMinor).isEqualTo(20000L)
        assertThat(intent.additionalCosts.single().amount.amountMinor).isEqualTo(250L)
        assertThat(intent.comment).isEqualTo("Persisted note")
    }
}
