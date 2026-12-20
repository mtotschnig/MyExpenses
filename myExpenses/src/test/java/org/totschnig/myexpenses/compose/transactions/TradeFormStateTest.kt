package org.totschnig.myexpenses.compose.transactions

import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import com.google.common.truth.Truth.assertThat
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Test
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model.CommodityType
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.provider.PORTFOLIO_ASSET
import org.totschnig.myexpenses.provider.PORTFOLIO_CASH
import org.totschnig.myexpenses.provider.PORTFOLIO_CONTAINER
import org.totschnig.myexpenses.viewmodel.data.CategoryRef
import org.totschnig.myexpenses.viewmodel.data.CostLeg
import org.totschnig.myexpenses.viewmodel.data.FullAccount
import org.totschnig.myexpenses.viewmodel.data.FundingSource
import org.totschnig.myexpenses.viewmodel.data.Trade
import org.totschnig.myexpenses.viewmodel.data.TradeType

class TradeFormStateTest {

    private val eur = CurrencyUnit("EUR", "€", 2, "Euro", CommodityType.FIAT)
    private val aapl = CurrencyUnit("AAPL", "AAPL", 2, "Apple Inc.", CommodityType.SECURITY)
    private val btc = CurrencyUnit("BTC", "₿", 8, "Bitcoin", CommodityType.CRYPTO)

    private fun createState(
        selectedSubaccountId: Long? = 10L,
        selectedAsset: CurrencyUnit? = aapl,
        type: TradeType = TradeType.AssetTrade.BUY,
        dateMillis: Long = Instant.parse("2026-06-15T10:30:00Z").toEpochMilli(),
        quantity: BigDecimal? = null,
        price: BigDecimal? = null,
        costLegs: List<CostLegUiState> = emptyList(),
        fundingSource: FundingSource = FundingSource.EXTERNAL,
        peerAccountId: Long? = null,
        comment: String = "",
        linkedTransactionId: Long? = null,
        errorMessage: Int? = null
    ) = TradeFormState(
        selectedSubaccountIdState = mutableStateOf(selectedSubaccountId),
        selectedAssetState = mutableStateOf(selectedAsset),
        typeState = mutableStateOf(type),
        dateMillisState = mutableLongStateOf(dateMillis),
        quantityState = mutableStateOf(quantity),
        priceState = mutableStateOf(price),
        costLegsState = mutableStateOf(costLegs),
        fundingSourceState = mutableStateOf(fundingSource),
        peerAccountIdState = mutableStateOf(peerAccountId),
        commentState = mutableStateOf(comment),
        linkedTransactionIdState = mutableStateOf(linkedTransactionId),
        errorMessageState = mutableStateOf(errorMessage)
    )

    private fun createPortfolio(
        assetBalanceMinor: Long = 500L,
        cashBalanceMinor: Long = 100000L
    ): FullAccount {
        val assetChild = FullAccount(
            id = 10L,
            label = "Apple Inc.",
            currencyUnit = aapl,
            type = AccountType.ASSET,
            currentBalance = assetBalanceMinor,
            portfolioRole = PORTFOLIO_ASSET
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

    private fun sampleTrade(
        type: TradeType = TradeType.AssetTrade.BUY,
        quantityMinor: Long = 200L,
        feeMinor: Long? = null,
        additionalCosts: List<CostLeg> = emptyList(),
        peerAccount: Pair<Long, String>? = null
    ) = Trade(
        id = 99L,
        type = type,
        date = ZonedDateTime.of(2026, 6, 15, 10, 30, 0, 0, ZoneOffset.UTC),
        quantity = Money(aapl, quantityMinor),
        principal = Money(eur, 20000L),
        fee = feeMinor?.let { Money(eur, it) },
        additionalCosts = additionalCosts,
        assetSymbol = aapl.code,
        comment = "Initial note",
        price = BigDecimal("100.00"),
        peerAccount = peerAccount,
        currency = eur.code,
        portfolioId = 1L
    )

    @Test
    fun canSave_dependsOnTradeTypeRequirements() {
        val buy = createState(
            type = TradeType.AssetTrade.BUY,
            selectedAsset = null,
            quantity = BigDecimal.ONE
        )
        assertThat(buy.canSave).isFalse()
        buy.selectedAsset = aapl
        assertThat(buy.canSave).isTrue()
        buy.quantity = null
        assertThat(buy.canSave).isFalse()

        val transfer = createState(
            type = TradeType.Transfer(false),
            selectedAsset = aapl,
            quantity = BigDecimal.TEN,
            peerAccountId = null
        )
        assertThat(transfer.canSave).isFalse()
        transfer.peerAccountId = 2L
        assertThat(transfer.canSave).isTrue()

        val deposit = createState(
            type = TradeType.CashMovement.DEPOSIT,
            selectedAsset = null,
            quantity = null
        )
        assertThat(deposit.canSave).isFalse()
        deposit.quantity = BigDecimal("50")
        assertThat(deposit.canSave).isTrue()
    }

    @Test
    fun rawPrincipal_andTotalCostAmount_calculateCorrectly() {
        val assetState = createState(
            type = TradeType.AssetTrade.BUY,
            quantity = BigDecimal("2.5"),
            price = BigDecimal("10.40"),
            costLegs = listOf(
                CostLegUiState(amount = BigDecimal("1.50")),
                CostLegUiState(amount = null),
                CostLegUiState(amount = BigDecimal("2.25"))
            )
        )
        assertThat(assetState.rawPrincipal.compareTo(BigDecimal("26.00"))).isEqualTo(0)
        assertThat(assetState.totalCostAmount.compareTo(BigDecimal("3.75"))).isEqualTo(0)

        val cashState = createState(
            type = TradeType.CashMovement.DEPOSIT,
            quantity = BigDecimal("125.50"),
            price = BigDecimal("999")
        )
        assertThat(cashState.rawPrincipal.compareTo(BigDecimal("125.50"))).isEqualTo(0)
    }

    @Test
    fun selectType_resetsPortfolioFundingForCashMovement_andPreservesTransferDirection() {
        val state = createState(
            type = TradeType.AssetTrade.BUY,
            fundingSource = FundingSource.PORTFOLIO
        )
        state.selectType(TradeType.CashMovement.DEPOSIT)
        assertThat(state.type).isEqualTo(TradeType.CashMovement.DEPOSIT)
        assertThat(state.fundingSource).isEqualTo(FundingSource.EXTERNAL)

        // Switching from incoming Deposit to Transfer preserves isIncoming = true
        state.selectType(TradeType.Transfer(false))
        assertThat(state.type).isEqualTo(TradeType.Transfer(true))

        state.toggleTransferDirection()
        assertThat(state.type).isEqualTo(TradeType.Transfer(false))
    }

    @Test
    fun costLegMutations_andOutOfBoundsGuards() {
        val state = createState()
        state.addCostLeg()
        state.addCostLeg()
        assertThat(state.costLegs).hasSize(2)

        val feeCat = CategoryRef(7L, "Fees")
        state.updateCostLeg(1) { it.copy(amount = BigDecimal("5.00"), category = feeCat) }
        assertThat(state.costLegs[1]).isEqualTo(CostLegUiState(BigDecimal("5.00"), feeCat))

        // Out-of-bounds operations should be no-ops
        state.updateCostLeg(99) { it.copy(amount = BigDecimal.ONE) }
        state.removeCostLeg(-1)
        assertThat(state.costLegs).hasSize(2)

        state.removeCostLeg(0)
        assertThat(state.costLegs).containsExactly(CostLegUiState(BigDecimal("5.00"), feeCat))
    }

    @Test
    fun resetForNewEntry_clearsTransientInputsAndRestoresDefaultCategories() {
        val defaultCat = CategoryRef(5L, "Commission")
        val state = createState(
            quantity = BigDecimal("10"),
            price = BigDecimal("50"),
            costLegs = listOf(CostLegUiState(BigDecimal("2.50"), defaultCat)),
            comment = "Order #1",
            linkedTransactionId = 77L
        )

        state.resetForNewEntry(listOf(defaultCat))

        assertThat(state.quantity).isNull()
        assertThat(state.price).isNull()
        assertThat(state.comment).isEmpty()
        assertThat(state.linkedTransactionId).isNull()
        assertThat(state.costLegs).containsExactly(
            CostLegUiState(
                amount = null,
                category = defaultCat
            )
        )
    }

    @Test
    fun buildTradeIntent_filtersNonPositiveCosts_andBuildsBuyIntent() {
        val feeCat = CategoryRef(3L, "Fee")
        val taxCat = CategoryRef(4L, "Tax")
        val state = createState(
            type = TradeType.AssetTrade.BUY,
            selectedAsset = aapl,
            quantity = BigDecimal("3"),
            price = BigDecimal("100.00"),
            costLegs = listOf(
                CostLegUiState(BigDecimal("4.95"), feeCat),
                CostLegUiState(BigDecimal.ZERO, taxCat),
                CostLegUiState(null, taxCat)
            ),
            fundingSource = FundingSource.ACCOUNT,
            peerAccountId = 20L,
            comment = "Long-term",
            linkedTransactionId = 55L
        )

        val intent = state.buildTradeIntent(
            reportingCurrency = eur,
            principalAmount = BigDecimal("300.00"),
            roundingMode = RoundingMode.HALF_UP,
            initialTradeId = 99L
        ).getOrThrow()

        assertThat(intent.targetAsset).isEqualTo(aapl)
        assertThat(intent.quantity.amountMinor).isEqualTo(300L)
        assertThat(intent.price).isEqualTo(BigDecimal("100.00"))
        assertThat(intent.principal.amountMinor).isEqualTo(30000L)
        assertThat(intent.additionalCosts).containsExactly(
            CostLeg(Money(eur, 495L), feeCat)
        )
        assertThat(intent.fundingSource).isEqualTo(FundingSource.ACCOUNT)
        assertThat(intent.peerAccountId).isEqualTo(20L)
        assertThat(intent.linkedTransactionId).isEqualTo(55L)
        assertThat(intent.comment).isEqualTo("Long-term")
        assertThat(intent.tradeId).isEqualTo(99L)
    }

    @Test
    fun buildTradeIntent_cashMovementUsesReportingCurrencyAndUnitPrice() {
        val state = createState(
            type = TradeType.CashMovement.WITHDRAW,
            selectedAsset = aapl,
            quantity = BigDecimal("50.00"),
            price = BigDecimal("123.45")
        )

        val intent = state.buildTradeIntent(
            reportingCurrency = eur,
            principalAmount = BigDecimal("50.00"),
            roundingMode = RoundingMode.HALF_UP,
            initialTradeId = null
        ).getOrThrow()

        assertThat(intent.targetAsset).isEqualTo(eur)
        assertThat(intent.price).isEqualTo(BigDecimal.ONE)
        assertThat(intent.quantity.amountMinor).isEqualTo(5000L)
    }

    @Test
    fun buildTradeIntent_transferDropsAdditionalCosts() {
        val state = createState(
            type = TradeType.Transfer(false),
            selectedAsset = aapl,
            quantity = BigDecimal("2"),
            price = BigDecimal("10"),
            peerAccountId = 2L,
            costLegs = listOf(CostLegUiState(BigDecimal("5.00")))
        )

        val intent = state.buildTradeIntent(
            reportingCurrency = eur,
            principalAmount = BigDecimal("20.00"),
            roundingMode = RoundingMode.HALF_UP,
            initialTradeId = null
        ).getOrThrow()

        assertThat(intent.additionalCosts).isEmpty()
    }

    @Test
    fun buildTradeIntent_overflowReturnsFailure() {
        val state = createState(
            type = TradeType.AssetTrade.BUY,
            selectedAsset = aapl,
            quantity = BigDecimal("99999999999999999999999"),
            price = BigDecimal.ONE
        )

        val result = state.buildTradeIntent(
            reportingCurrency = eur,
            principalAmount = BigDecimal.ONE,
            roundingMode = RoundingMode.HALF_UP,
            initialTradeId = null
        )

        assertThat(result.isFailure).isTrue()
    }

    @Test
    fun resolveInitialTradeType_prefersInitialTradeOverAction() {
        assertThat(resolveInitialTradeType(sampleTrade(TradeType.AssetTrade.SELL), Action.Buy))
            .isEqualTo(TradeType.AssetTrade.SELL)
        assertThat(resolveInitialTradeType(null, Action.Sell)).isEqualTo(TradeType.AssetTrade.SELL)
        assertThat(
            resolveInitialTradeType(
                null,
                Action.AssetTransfer
            )
        ).isEqualTo(TradeType.Transfer(false))
        assertThat(
            resolveInitialTradeType(
                null,
                Action.Deposit
            )
        ).isEqualTo(TradeType.CashMovement.DEPOSIT)
        assertThat(
            resolveInitialTradeType(
                null,
                Action.Withdraw
            )
        ).isEqualTo(TradeType.CashMovement.WITHDRAW)
        assertThat(resolveInitialTradeType(null, null)).isEqualTo(TradeType.AssetTrade.BUY)
    }

    @Test
    fun resolveInitialFundingSource_distinguishesExternalAccountAndPortfolio() {
        val fundingAccounts = listOf(20L to "Checking")
        assertThat(resolveInitialFundingSource(null, fundingAccounts))
            .isEqualTo(FundingSource.EXTERNAL)
        assertThat(resolveInitialFundingSource(sampleTrade(peerAccount = null), fundingAccounts))
            .isEqualTo(FundingSource.EXTERNAL)
        assertThat(
            resolveInitialFundingSource(
                sampleTrade(peerAccount = 20L to "Checking"),
                fundingAccounts
            )
        )
            .isEqualTo(FundingSource.ACCOUNT)
        assertThat(
            resolveInitialFundingSource(
                sampleTrade(peerAccount = 11L to "Cash"),
                fundingAccounts
            )
        )
            .isEqualTo(FundingSource.PORTFOLIO)
    }

    @Test
    fun computeInitialCostLegs_coversEditLegacyFeeAndFreeTierLimit() {
        val cat1 = CategoryRef(1L, "Brokerage")
        val cat2 = CategoryRef(2L, "Tax")

        val tradeWithLegs = sampleTrade(
            additionalCosts = listOf(
                CostLeg(Money(eur, 350L), cat1),
                CostLeg(Money(eur, 120L), cat2)
            )
        )
        assertThat(
            computeInitialCostLegs(
                tradeWithLegs,
                listOf(cat1),
                canAddMultipleCostLegs = false
            )
        )
            .containsExactly(
                CostLegUiState(BigDecimal("3.50"), cat1),
                CostLegUiState(BigDecimal("1.20"), cat2)
            )
            .inOrder()

        val tradeWithLegacyFee = sampleTrade(feeMinor = 250L)
        assertThat(
            computeInitialCostLegs(
                tradeWithLegacyFee,
                emptyList(),
                canAddMultipleCostLegs = false
            )
        )
            .containsExactly(CostLegUiState(BigDecimal("2.50"), null))

        val tradeWithZeroFee = sampleTrade(feeMinor = 0L)
        assertThat(
            computeInitialCostLegs(
                tradeWithZeroFee,
                listOf(cat1),
                canAddMultipleCostLegs = true
            )
        )
            .isEmpty()

        assertThat(computeInitialCostLegs(null, listOf(cat1, cat2), canAddMultipleCostLegs = false))
            .containsExactly(CostLegUiState(null, cat1))

        assertThat(computeInitialCostLegs(null, listOf(cat1, cat2), canAddMultipleCostLegs = true))
            .containsExactly(CostLegUiState(null, cat1), CostLegUiState(null, cat2))
            .inOrder()
    }

    @Test
    fun applicableTradeTypes_restrictsFamilyWhenEditing() {
        assertThat(applicableTradeTypes(null)).isEqualTo(TradeType.entries)
        assertThat(applicableTradeTypes(sampleTrade(TradeType.AssetTrade.BUY)))
            .containsExactly(TradeType.AssetTrade.BUY, TradeType.AssetTrade.SELL)
            .inOrder()
        assertThat(applicableTradeTypes(sampleTrade(TradeType.CashMovement.WITHDRAW)))
            .containsExactly(TradeType.CashMovement.DEPOSIT, TradeType.CashMovement.WITHDRAW)
            .inOrder()
        assertThat(applicableTradeTypes(sampleTrade(TradeType.Transfer(false))))
            .containsExactly(TradeType.Transfer(true))
    }

    @Test
    fun calculateAvailableBalance_adjustsForExistingTradeAndCashAccount() {
        val portfolio = createPortfolio(assetBalanceMinor = 500L, cashBalanceMinor = 100000L)

        // New Sell: raw subaccount balance
        assertThat(
            calculateAvailableBalance(portfolio, true, 10L, aapl, eur, initialTrade = null)
        ).isEqualTo(500L to aapl)

        // Editing an existing Sell of 2.00 shares adds them back as available (5.00 + 2.00 = 7.00)
        assertThat(
            calculateAvailableBalance(
                portfolio,
                true,
                10L,
                aapl,
                eur,
                initialTrade = sampleTrade(TradeType.AssetTrade.SELL, quantityMinor = 200L)
            )
        ).isEqualTo(700L to aapl)

        // Editing an existing Buy of 2.00 shares subtracts them from available (5.00 - 2.00 = 3.00)
        assertThat(
            calculateAvailableBalance(
                portfolio,
                true,
                10L,
                aapl,
                eur,
                initialTrade = sampleTrade(TradeType.AssetTrade.BUY, quantityMinor = 200L)
            )
        ).isEqualTo(300L to aapl)

        // Cash withdrawal uses cash subaccount and reportingCurrency
        assertThat(
            calculateAvailableBalance(portfolio, false, 10L, btc, eur, initialTrade = null)
        ).isEqualTo(100000L to eur)
    }

    @Test
    fun toggleCommodityType_neverLeavesEmptySet() {
        val both = setOf(CommodityType.SECURITY, CommodityType.CRYPTO)
        assertThat(toggleCommodityType(both, CommodityType.SECURITY))
            .containsExactly(CommodityType.CRYPTO)

        // Toggling off the only remaining type switches to the other non-FIAT type(s)
        assertThat(toggleCommodityType(setOf(CommodityType.CRYPTO), CommodityType.CRYPTO))
            .containsExactly(CommodityType.SECURITY, CommodityType.COMMODITY)

        assertThat(toggleCommodityType(setOf(CommodityType.SECURITY), CommodityType.CRYPTO))
            .containsExactly(CommodityType.SECURITY, CommodityType.CRYPTO)
    }

    @Test
    fun roundingModeDisplayLabel_coversAllSupportedModes() {
        assertThat(RoundingMode.UP.displayLabel()).contains("0.1 → 1")
        assertThat(RoundingMode.DOWN.displayLabel()).contains("0.9 → 0")
        assertThat(RoundingMode.HALF_UP.displayLabel()).contains("0.5 → 1")
        assertThat(RoundingMode.HALF_DOWN.displayLabel()).contains("0.5 → 0")
        assertThat(RoundingMode.HALF_EVEN.displayLabel()).contains("0.5 → 2n")
    }
}
