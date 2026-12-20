package org.totschnig.myexpenses.compose.transactions

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Parcelable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType.Companion.PrimaryNotEditable
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.booleanResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.activity.Action.SELECT_MAPPING
import org.totschnig.myexpenses.activity.ManageCategories
import org.totschnig.myexpenses.compose.AmountEdit
import org.totschnig.myexpenses.compose.AmountText
import org.totschnig.myexpenses.compose.LocalCurrencyFormatter
import org.totschnig.myexpenses.compose.LocalDateFormatter
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.compose.conditional
import org.totschnig.myexpenses.compose.currencies.EditCurrencyDialog
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model.CommodityType
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.provider.KEY_LABEL
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.util.calculateRealExchangeRate
import org.totschnig.myexpenses.util.toEpochMillis
import org.totschnig.myexpenses.viewmodel.data.CategoryRef
import org.totschnig.myexpenses.viewmodel.data.CostLeg
import org.totschnig.myexpenses.viewmodel.data.FullAccount
import org.totschnig.myexpenses.viewmodel.data.FundingSource
import org.totschnig.myexpenses.viewmodel.data.Trade
import org.totschnig.myexpenses.viewmodel.data.TradeIntent
import org.totschnig.myexpenses.viewmodel.data.TradeType
import org.totschnig.myexpenses.viewmodel.data.Transaction2

private val APPLICABLE_ROUNDING_MODES = listOf(
    RoundingMode.UP,
    RoundingMode.DOWN,
    RoundingMode.HALF_UP,
    RoundingMode.HALF_DOWN,
    RoundingMode.HALF_EVEN
)

@Parcelize
data class CostLegUiState(
    val amount: BigDecimal? = null,
    val category: CategoryRef? = null
) : Parcelable

@Stable
internal class TradeFormState(
    selectedSubaccountIdState: MutableState<Long?>,
    selectedAssetState: MutableState<CurrencyUnit?>,
    typeState: MutableState<TradeType>,
    dateMillisState: MutableLongState,
    quantityState: MutableState<BigDecimal?>,
    priceState: MutableState<BigDecimal?>,
    costLegsState: MutableState<List<CostLegUiState>>,
    fundingSourceState: MutableState<FundingSource>,
    peerAccountIdState: MutableState<Long?>,
    commentState: MutableState<String>,
    linkedTransactionIdState: MutableState<Long?>,
    errorMessageState: MutableState<Int?>
) {
    var selectedSubaccountId by selectedSubaccountIdState
    var selectedAsset by selectedAssetState
    var type by typeState
    var dateMillis by dateMillisState
    var quantity by quantityState
    var price by priceState
    var costLegs by costLegsState
    var fundingSource by fundingSourceState
    var peerAccountId by peerAccountIdState
    var comment by commentState
    var linkedTransactionId by linkedTransactionIdState
    var errorMessage by errorMessageState

    val isAssetTrade: Boolean
        get() = type is TradeType.AssetTrade || type is TradeType.Transfer

    val date: LocalDateTime by derivedStateOf {
        Instant.ofEpochMilli(dateMillis).atZone(ZoneId.systemDefault()).toLocalDateTime()
    }

    val canSave: Boolean
        get() = when {
            type is TradeType.Transfer ->
                selectedAsset != null && quantity != null &&
                    peerAccountId != null

            isAssetTrade -> selectedAsset != null && quantity != null

            else -> quantity != null
        }

    val rawPrincipal: BigDecimal
        get() = if (type is TradeType.CashMovement) {
            quantity.orZero
        } else {
            quantity.orZero.multiply(price.orZero)
        }

    val totalCostAmount: BigDecimal
        get() = costLegs.fold(BigDecimal.ZERO) { acc, leg -> acc.add(leg.amount.orZero) }

    fun selectType(tradeType: TradeType) {
        type = if (tradeType is TradeType.Transfer) {
            tradeType.copy(isIncoming = type.isIncoming)
        } else {
            tradeType
        }
        if (type is TradeType.CashMovement && fundingSource == FundingSource.PORTFOLIO) {
            fundingSource = FundingSource.EXTERNAL
        }
    }

    fun toggleTransferDirection() {
        val transfer = type as? TradeType.Transfer ?: return
        type = transfer.copy(isIncoming = !transfer.isIncoming)
    }

    fun selectFundingSource(source: FundingSource, accountId: Long?) {
        fundingSource = source
        peerAccountId = accountId
        linkedTransactionId = null
    }

    fun addCostLeg() {
        costLegs = costLegs + CostLegUiState()
    }

    fun updateCostLeg(index: Int, transform: (CostLegUiState) -> CostLegUiState) {
        if (index !in costLegs.indices) return
        costLegs = costLegs.toMutableList().apply { this[index] = transform(this[index]) }
    }

    fun removeCostLeg(index: Int) {
        if (index !in costLegs.indices) return
        costLegs = costLegs.toMutableList().apply { removeAt(index) }
    }

    fun resetForNewEntry(initialCostCategoryRefs: List<CategoryRef>) {
        quantity = null
        price = null
        costLegs = initialCostCategoryRefs.map { CostLegUiState(category = it) }
        comment = ""
        linkedTransactionId = null
    }

    fun buildTradeIntent(
        reportingCurrency: CurrencyUnit,
        principalAmount: BigDecimal,
        roundingMode: RoundingMode,
        initialTradeId: Long?
    ): Result<TradeIntent> = runCatching {
        val asset = if (isAssetTrade) selectedAsset!! else reportingCurrency
        val finalQuantity =
            Money.buildWithMajor(asset, quantity.orZero, roundingMode).getOrThrow()
        val finalPrice = if (isAssetTrade) price.orZero else BigDecimal.ONE
        val finalPrincipal =
            Money.buildWithMajor(reportingCurrency, principalAmount, roundingMode).getOrThrow()
        val finalAdditionalCosts = if (type is TradeType.Transfer) {
            emptyList()
        } else {
            costLegs.mapNotNull { leg ->
                val amt = leg.amount?.takeIf { it > BigDecimal.ZERO } ?: return@mapNotNull null
                val money = Money.buildWithMajor(reportingCurrency, amt, roundingMode)
                    .getOrNull() ?: return@mapNotNull null
                CostLeg(amount = money, category = leg.category)
            }
        }
        TradeIntent(
            type = type,
            date = date,
            targetAsset = asset,
            quantity = finalQuantity,
            price = finalPrice,
            principal = finalPrincipal,
            peerAccountId = peerAccountId,
            additionalCosts = finalAdditionalCosts,
            comment = comment,
            fundingSource = fundingSource,
            linkedTransactionId = linkedTransactionId,
            tradeId = initialTradeId
        )
    }
}

@Composable
private fun rememberTradeFormState(
    portfolio: FullAccount,
    assets: List<CurrencyUnit>,
    fundingAccounts: List<Pair<Long, String>>,
    initialAction: Action?,
    initialTrade: Trade?,
    initialCostCategoryRefs: List<CategoryRef>,
    canAddMultipleCostLegs: Boolean
): TradeFormState {
    val selectedSubaccountIdState = rememberSaveable {
        mutableStateOf(
            initialTrade?.let { trade ->
                portfolio.children.find { it.currencyUnit.code == trade.assetSymbol }?.id
            } ?: portfolio.children.find { it.isPortfolioAsset }?.id
        )
    }
    val selectedAssetState = rememberSaveable {
        mutableStateOf(
            initialTrade?.let { trade ->
                assets.find { it.code == trade.assetSymbol }
                    ?: portfolio.children.find {
                        it.currencyUnit.code == trade.assetSymbol
                    }?.currencyUnit
            } ?: portfolio.children.firstOrNull { !it.type.isCashAccount }?.currencyUnit
        )
    }
    val typeState = rememberSaveable {
        mutableStateOf(resolveInitialTradeType(initialTrade, initialAction))
    }
    val dateMillisState = rememberSaveable {
        mutableLongStateOf(
            (initialTrade?.date?.toEpochSecond()?.times(1000)) ?: Instant.now().toEpochMilli()
        )
    }
    val quantityState = rememberSaveable {
        mutableStateOf(initialTrade?.quantity?.amountMajor)
    }
    val priceState = rememberSaveable {
        mutableStateOf(initialTrade?.price)
    }
    val initialCostLegs = remember(
        initialTrade,
        if (initialTrade == null) initialCostCategoryRefs else null
    ) {
        computeInitialCostLegs(initialTrade, initialCostCategoryRefs, canAddMultipleCostLegs)
    }
    val costLegsState = rememberSaveable(initialCostLegs) { mutableStateOf(initialCostLegs) }
    val fundingSourceState = rememberSaveable {
        mutableStateOf(resolveInitialFundingSource(initialTrade, fundingAccounts))
    }
    val peerAccountIdState = rememberSaveable {
        mutableStateOf(initialTrade?.peerAccount?.first)
    }
    val commentState = rememberSaveable { mutableStateOf(initialTrade?.comment ?: "") }
    val linkedTransactionIdState = rememberSaveable { mutableStateOf<Long?>(null) }
    val errorMessageState = rememberSaveable { mutableStateOf<Int?>(null) }

    return remember(costLegsState) {
        TradeFormState(
            selectedSubaccountIdState = selectedSubaccountIdState,
            selectedAssetState = selectedAssetState,
            typeState = typeState,
            dateMillisState = dateMillisState,
            quantityState = quantityState,
            priceState = priceState,
            costLegsState = costLegsState,
            fundingSourceState = fundingSourceState,
            peerAccountIdState = peerAccountIdState,
            commentState = commentState,
            linkedTransactionIdState = linkedTransactionIdState,
            errorMessageState = errorMessageState
        )
    }
}

@Composable
fun TradeScreen(
    onDismiss: () -> Unit,
    onSave: (TradeIntent, Boolean) -> Unit,
    portfolio: FullAccount,
    reportingCurrency: CurrencyUnit,
    assets: List<CurrencyUnit>,
    fundingAccounts: List<Pair<Long, String>>, // ID to Label
    targetPortfolios: List<Pair<Long, String>> = emptyList(), // ID to Label
    initialAction: Action? = null,
    initialTrade: Trade? = null,
    initialCostCategoryRefs: List<CategoryRef> = emptyList(),
    canAddMultipleCostLegs: Boolean = false,
    onShowUpgrade: () -> Unit = {},
    onCreateAsset: suspend (
        code: String,
        symbol: String,
        fractionDigits: Int,
        label: String?,
        commodityType: CommodityType
    ) -> CurrencyUnit? = { _, _, _, _, _ -> null },
    isCurrencyUsed: suspend (String) -> Boolean = { false },
    onLookupMatchingTransactions: (
        accountId: Long,
        total: BigDecimal,
        date: LocalDateTime,
        isBuy: Boolean
    ) -> Flow<List<Transaction2>> = { _, _, _, _ -> emptyFlow() },
    roundingMode: RoundingMode = RoundingMode.HALF_UP,
    onRoundingModeChange: (RoundingMode) -> Unit = {}
) {
    val state = rememberTradeFormState(
        portfolio = portfolio,
        assets = assets,
        fundingAccounts = fundingAccounts,
        initialAction = initialAction,
        initialTrade = initialTrade,
        initialCostCategoryRefs = initialCostCategoryRefs,
        canAddMultipleCostLegs = canAddMultipleCostLegs
    )

    val coroutineScope = rememberCoroutineScope()
    var activeCategoryRowIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var showAddAsset by rememberSaveable { mutableStateOf<Pair<String, CommodityType>?>(null) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showTimePicker by rememberSaveable { mutableStateOf(false) }

    val categoryLauncher = rememberLauncherForActivityResult(PickCategoryContract()) { pair ->
        val index = activeCategoryRowIndex
        if (pair != null && index != null) {
            state.updateCostLeg(index) { it.copy(category = CategoryRef(pair.second, pair.first)) }
        }
        activeCategoryRowIndex = null
    }

    LaunchedEffect(state.selectedAsset) {
        if (initialTrade != null && state.selectedAsset?.code == initialTrade.assetSymbol) {
            return@LaunchedEffect
        }
        val assetAccount = portfolio.children.find {
            it.currencyUnit.code == state.selectedAsset?.code
        } ?: return@LaunchedEffect
        val rate = assetAccount.latestExchangeRate?.second ?: return@LaunchedEffect
        state.price = calculateRealExchangeRate(rate, assetAccount.currencyUnit, reportingCurrency)
    }

    val isRoundingNecessary = remember(state.quantity, state.price, state.type, reportingCurrency) {
        state.rawPrincipal
            .movePointRight(reportingCurrency.fractionDigits)
            .stripTrailingZeros()
            .scale() > 0
    }

    val principalAmount = remember(state.quantity, state.price, state.type, roundingMode) {
        val raw = state.rawPrincipal
        Money.buildWithMajor(reportingCurrency, raw, roundingMode).getOrNull()?.amountMajor ?: raw
    }

    val totalAmount = remember(state.type, principalAmount, state.totalCostAmount, roundingMode) {
        val raw = if (state.type.isIncoming) {
            principalAmount.add(state.totalCostAmount)
        } else {
            principalAmount.subtract(state.totalCostAmount)
        }
        Money.buildWithMajor(reportingCurrency, raw, roundingMode).getOrNull()?.amountMajor ?: raw
    }

    val matchingTransactions by remember(
        state.peerAccountId,
        totalAmount,
        state.date,
        state.isAssetTrade,
        state.type
    ) {
        state.peerAccountId?.let {
            onLookupMatchingTransactions(it, totalAmount, state.date, state.type.isIncoming)
        } ?: flowOf(emptyList())
    }.collectAsState(emptyList())

    LaunchedEffect(matchingTransactions) {
        if (matchingTransactions.none { it.id == state.linkedTransactionId }) {
            state.linkedTransactionId = matchingTransactions.singleOrNull()?.id
        }
    }

    val onSaveClick: (Boolean) -> Unit = { stayOpen ->
        state.buildTradeIntent(
            reportingCurrency = reportingCurrency,
            principalAmount = principalAmount,
            roundingMode = roundingMode,
            initialTradeId = initialTrade?.id
        ).onSuccess { intent ->
            onSave(intent, stayOpen)
            if (stayOpen) {
                state.resetForNewEntry(initialCostCategoryRefs)
            }
        }.onFailure {
            state.errorMessage = R.string.number_too_large
        }
    }

    val isLarge = booleanResource(R.bool.isLarge)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = isLarge)
    ) {
        Surface(
            modifier = Modifier
                .testTag(TestTags.Dialog.DIALOG)
                .conditional(
                    isLarge,
                    ifTrue = {
                        widthIn(max = 560.dp)
                            .heightIn(max = 800.dp) // Limit maximum height
                            .fillMaxHeight(0.95f) // Take up to 95% of screen height
                    },
                    ifFalse = { fillMaxSize() }
                ),
            shape = if (isLarge) MaterialTheme.shapes.extraLarge else RectangleShape
        ) {
            TradeScreenContent(
                state = state,
                portfolio = portfolio,
                reportingCurrency = reportingCurrency,
                assets = assets,
                fundingAccounts = fundingAccounts,
                targetPortfolios = targetPortfolios,
                initialTrade = initialTrade,
                canAddMultipleCostLegs = canAddMultipleCostLegs,
                principalAmount = principalAmount,
                totalAmount = totalAmount,
                isRoundingNecessary = isRoundingNecessary,
                roundingMode = roundingMode,
                matchingTransactions = matchingTransactions,
                onDismiss = onDismiss,
                onSaveClick = onSaveClick,
                onShowDatePicker = { showDatePicker = true },
                onShowTimePicker = { showTimePicker = true },
                onCreateAsset = { showAddAsset = it },
                onRoundingModeChange = onRoundingModeChange,
                onShowUpgrade = onShowUpgrade,
                onPickCostCategory = { index ->
                    activeCategoryRowIndex = index
                    categoryLauncher.launch(Unit)
                }
            )
        }
    }

    showAddAsset?.let { (codeToEdit, typeToEdit) ->
        EditCurrencyDialog(
            currency = null,
            initialCode = codeToEdit,
            defaultType = typeToEdit,
            onDismiss = { showAddAsset = null },
            onConfirm = { code, symbol, fractionDigits, label, commodityType, _ ->
                coroutineScope.launch {
                    val newAsset = onCreateAsset(code, symbol, fractionDigits, label, commodityType)
                    if (newAsset != null) {
                        state.selectedAsset = newAsset
                        state.selectedSubaccountId = null
                    }
                    showAddAsset = null
                }
            },
            isCurrencyUsed = isCurrencyUsed,
            allowedTypes = listOf(CommodityType.SECURITY, CommodityType.CRYPTO)
        )
    }

    if (showDatePicker) {
        TradeDatePickerDialog(
            initialDateMillis = state.dateMillis,
            currentDate = state.date,
            onDismiss = { showDatePicker = false },
            onConfirm = { newDateMillis ->
                state.dateMillis = newDateMillis
                showDatePicker = false
            }
        )
    }

    if (showTimePicker) {
        TradeTimePickerDialog(
            currentDate = state.date,
            onDismiss = { showTimePicker = false },
            onConfirm = { newDateMillis ->
                state.dateMillis = newDateMillis
                showTimePicker = false
            }
        )
    }

    state.errorMessage?.let { messageResId ->
        AlertDialog(
            onDismissRequest = { state.errorMessage = null },
            confirmButton = {
                TextButton(onClick = { state.errorMessage = null }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            text = { Text(stringResource(messageResId)) }
        )
    }
}

@Composable
private fun TradeScreenContent(
    state: TradeFormState,
    portfolio: FullAccount,
    reportingCurrency: CurrencyUnit,
    assets: List<CurrencyUnit>,
    fundingAccounts: List<Pair<Long, String>>,
    targetPortfolios: List<Pair<Long, String>>,
    initialTrade: Trade?,
    canAddMultipleCostLegs: Boolean,
    principalAmount: BigDecimal,
    totalAmount: BigDecimal,
    isRoundingNecessary: Boolean,
    roundingMode: RoundingMode,
    matchingTransactions: List<Transaction2>,
    onDismiss: () -> Unit,
    onSaveClick: (Boolean) -> Unit,
    onShowDatePicker: () -> Unit,
    onShowTimePicker: () -> Unit,
    onCreateAsset: (Pair<String, CommodityType>) -> Unit,
    onRoundingModeChange: (RoundingMode) -> Unit,
    onShowUpgrade: () -> Unit,
    onPickCostCategory: (Int) -> Unit
) {
    val currencyFormatter = LocalCurrencyFormatter.current

    Scaffold(
        topBar = {
            TradeTopBar(
                initialTrade = initialTrade,
                selectedType = state.type,
                onSelectType = state::selectType,
                onDismiss = onDismiss
            )
        },
        bottomBar = {
            TradeBottomBar(
                showSaveAndNew = initialTrade == null,
                canSave = state.canSave,
                onSaveClick = onSaveClick
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
                .fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            TradeDateTimeRow(
                date = state.date,
                onDateClick = onShowDatePicker,
                onTimeClick = onShowTimePicker
            )

            if (state.isAssetTrade) {
                AssetSelector(
                    label = stringResource(R.string.trade_target_asset),
                    selectedAsset = state.selectedAsset,
                    subaccounts = portfolio.children,
                    assets = assets,
                    onSelectionChanged = { asset, accountId ->
                        state.selectedAsset = asset
                        state.selectedSubaccountId = accountId
                    },
                    onCreateAsset = onCreateAsset
                )
            }

            QuantityAndPriceRow(
                state = state,
                portfolio = portfolio,
                reportingCurrency = reportingCurrency,
                initialTrade = initialTrade
            )

            PrincipalRow(
                principalAmount = principalAmount,
                reportingCurrency = reportingCurrency,
                isRoundingNecessary = isRoundingNecessary,
                roundingMode = roundingMode,
                onRoundingModeChange = onRoundingModeChange
            )

            if (state.type !is TradeType.Transfer) {
                AdditionalCostsSection(
                    costLegs = state.costLegs,
                    reportingCurrency = reportingCurrency,
                    canAddMultipleCostLegs = canAddMultipleCostLegs,
                    onAddCost = state::addCostLeg,
                    onShowUpgrade = onShowUpgrade,
                    onAmountChange = { index, newAmount ->
                        state.updateCostLeg(index) { it.copy(amount = newAmount) }
                    },
                    onPickCategory = onPickCostCategory,
                    onClearCategory = { index ->
                        state.updateCostLeg(index) { it.copy(category = null) }
                    },
                    onRemoveCost = state::removeCostLeg
                )
            }

            // Total Display
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    stringResource(R.string.menu_aggregates),
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    currencyFormatter.formatCurrency(totalAmount, reportingCurrency),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.testTag(TestTags.Trade.TOTAL)
                )
            }

            if (state.type is TradeType.Transfer) {
                TransferPeerRow(
                    isIncoming = state.type.isIncoming,
                    selectedPortfolioId = state.peerAccountId,
                    targetPortfolios = targetPortfolios,
                    enabled = initialTrade == null,
                    onToggleDirection = state::toggleTransferDirection,
                    onSelectionChanged = { state.peerAccountId = it }
                )
            } else {
                FundingSourceSelector(
                    label = stringResource(R.string.trade_funding_source),
                    portfolio = portfolio,
                    selectedSource = state.fundingSource,
                    selectedAccountId = state.peerAccountId,
                    accounts = fundingAccounts,
                    onSourceSelected = state::selectFundingSource,
                    showPortfolio = state.isAssetTrade
                )
            }

            if (state.fundingSource == FundingSource.ACCOUNT && matchingTransactions.isNotEmpty()) {
                MatchingTransactionsSection(
                    matchingTransactions = matchingTransactions,
                    linkedTransactionId = state.linkedTransactionId,
                    reportingCurrency = reportingCurrency,
                    onToggleLink = { transactionId ->
                        state.linkedTransactionId =
                            if (state.linkedTransactionId == transactionId) null else transactionId
                    }
                )
            }

            OutlinedTextField(
                value = state.comment,
                onValueChange = { state.comment = it },
                label = { Text(stringResource(R.string.notes)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.Trade.COMMENT)
            )
        }
    }
}

@Composable
private fun TradeTopBar(
    initialTrade: Trade?,
    selectedType: TradeType,
    onSelectType: (TradeType) -> Unit,
    onDismiss: () -> Unit
) {
    val applicableTypes = remember(initialTrade) { applicableTradeTypes(initialTrade) }
    TopAppBar(
        title = {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                applicableTypes.forEachIndexed { index, tradeType ->
                    SegmentedButton(
                        enabled = applicableTypes.size > 1,
                        selected = when (selectedType) {
                            is TradeType.Transfer -> tradeType is TradeType.Transfer
                            else -> selectedType == tradeType
                        },
                        onClick = { onSelectType(tradeType) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = applicableTypes.size
                        ),
                        icon = {}
                    ) {
                        Text(
                            stringResource(tradeType.label),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        },
        navigationIcon = {
            IconButton(onClick = onDismiss) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.menu_back)
                )
            }
        },
        actions = {}
    )
}

@Composable
private fun TradeBottomBar(
    showSaveAndNew: Boolean,
    canSave: Boolean,
    onSaveClick: (Boolean) -> Unit
) {
    Surface(tonalElevation = 2.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (showSaveAndNew) {
                OutlinedButton(
                    onClick = { onSaveClick(true) },
                    modifier = Modifier.weight(1f),
                    enabled = canSave
                ) {
                    Text(stringResource(R.string.menu_save_and_new))
                }
            }
            Button(
                onClick = { onSaveClick(false) },
                modifier = Modifier.weight(1f),
                enabled = canSave
            ) {
                Text(stringResource(R.string.menu_save))
            }
        }
    }
}

@Composable
private fun TradeDateTimeRow(
    date: LocalDateTime,
    onDateClick: () -> Unit,
    onTimeClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ReadOnlyPickerField(
            value = LocalDateFormatter.current.format(date.toLocalDate()),
            label = stringResource(R.string.date),
            onClick = onDateClick,
            modifier = Modifier
                .weight(1f)
                .testTag(TestTags.Trade.DATE_FIELD)
        )
        ReadOnlyPickerField(
            value = date.toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)),
            label = stringResource(R.string.time),
            onClick = onTimeClick,
            modifier = Modifier
                .weight(1f)
                .testTag(TestTags.Trade.TIME_FIELD)
        )
    }
}

@Composable
private fun ReadOnlyPickerField(
    value: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = {},
        readOnly = true,
        label = { Text(label) },
        modifier = modifier.clickable(onClick = onClick),
        enabled = false,
        colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(
            disabledTextColor = MaterialTheme.colorScheme.onSurface,
            disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            disabledBorderColor = MaterialTheme.colorScheme.outline
        )
    )
}

@Composable
private fun TradeDatePickerDialog(
    initialDateMillis: Long,
    currentDate: LocalDateTime,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialDateMillis)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                datePickerState.selectedDateMillis?.let { millis ->
                    val updated = Instant.ofEpochMilli(millis)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDateTime()
                        .withHour(currentDate.hour)
                        .withMinute(currentDate.minute)
                        .toEpochMillis()
                    onConfirm(updated)
                } ?: onDismiss()
            }) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        }
    ) {
        DatePicker(state = datePickerState)
    }
}

@Composable
private fun TradeTimePickerDialog(
    currentDate: LocalDateTime,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    val timePickerState = rememberTimePickerState(
        initialHour = currentDate.hour,
        initialMinute = currentDate.minute
    )
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                TimePicker(state = timePickerState)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(android.R.string.cancel))
                    }
                    TextButton(onClick = {
                        val updated = currentDate
                            .withHour(timePickerState.hour)
                            .withMinute(timePickerState.minute)
                            .toEpochMillis()
                        onConfirm(updated)
                    }) {
                        Text(stringResource(android.R.string.ok))
                    }
                }
            }
        }
    }
}

@Composable
private fun QuantityAndPriceRow(
    state: TradeFormState,
    portfolio: FullAccount,
    reportingCurrency: CurrencyUnit,
    initialTrade: Trade?
) {
    val isAssetTrade = state.isAssetTrade
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(if (isAssetTrade) R.string.trade_quantity else R.string.amount),
                style = MaterialTheme.typography.labelMedium
            )
            AmountEdit(
                value = state.quantity,
                onValueChange = { state.quantity = it },
                modifier = Modifier.testTag(TestTags.Trade.QUANTITY),
                fractionDigits = (if (isAssetTrade) state.selectedAsset else reportingCurrency)
                    ?.fractionDigits ?: 2,
                enabled = !isAssetTrade || state.selectedAsset != null
            )
            if (!state.type.isIncoming) {
                val (available, currency) = remember(
                    isAssetTrade,
                    state.selectedSubaccountId,
                    state.selectedAsset,
                    portfolio.children,
                    reportingCurrency,
                    initialTrade
                ) {
                    calculateAvailableBalance(
                        portfolio = portfolio,
                        isAssetTrade = isAssetTrade,
                        selectedSubaccountId = state.selectedSubaccountId,
                        selectedAsset = state.selectedAsset,
                        reportingCurrency = reportingCurrency,
                        initialTrade = initialTrade
                    )
                }
                currency?.let { currencyUnit ->
                    AvailableBalanceHint(
                        available = available,
                        currency = currencyUnit,
                        quantity = state.quantity
                    )
                }
            }
        }
        if (isAssetTrade) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.trade_price),
                    style = MaterialTheme.typography.labelMedium
                )
                AmountEdit(
                    value = state.price,
                    onValueChange = { state.price = it },
                    modifier = Modifier.testTag(TestTags.Trade.PRICE),
                    fractionDigits = 10
                )
            }
        }
    }
}

@Composable
private fun AvailableBalanceHint(
    available: Long?,
    currency: CurrencyUnit,
    quantity: BigDecimal?
) {
    val availableMajor = remember(available, currency) {
        BigDecimal.valueOf(available ?: 0L).movePointLeft(currency.fractionDigits)
    }
    val isOverLimit = quantity?.let { it > availableMajor } == true
    val color = if (isOverLimit) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier.testTag(TestTags.Trade.AVAILABLE_BALANCE),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = stringResource(R.string.available) + ":",
            style = MaterialTheme.typography.labelSmall,
            color = color
        )
        AmountText(
            amount = available ?: 0L,
            currency = currency,
            fontSize = MaterialTheme.typography.labelSmall.fontSize,
            fontWeight = MaterialTheme.typography.labelSmall.fontWeight,
            color = color
        )
    }
}

@Composable
private fun PrincipalRow(
    principalAmount: BigDecimal,
    reportingCurrency: CurrencyUnit,
    isRoundingNecessary: Boolean,
    roundingMode: RoundingMode,
    onRoundingModeChange: (RoundingMode) -> Unit
) {
    val currencyFormatter = LocalCurrencyFormatter.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.value),
            style = MaterialTheme.typography.bodyMedium
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                currencyFormatter.formatCurrency(principalAmount, reportingCurrency),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.testTag(TestTags.Trade.PRINCIPAL)
            )
            RoundingModeMenu(
                isRoundingNecessary = isRoundingNecessary,
                roundingMode = roundingMode,
                onRoundingModeChange = onRoundingModeChange
            )
        }
    }
}

@Composable
private fun RoundingModeMenu(
    isRoundingNecessary: Boolean,
    roundingMode: RoundingMode,
    onRoundingModeChange: (RoundingMode) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        if (isRoundingNecessary) {
            IconButton(
                onClick = { expanded = true },
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = stringResource(R.string.rounding),
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            Text(
                text = stringResource(R.string.rounding),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(start = 12.dp)
            )
            APPLICABLE_ROUNDING_MODES.forEach { mode ->
                val isSelected = mode == roundingMode
                DropdownMenuItem(
                    modifier = Modifier.semantics { selected = isSelected },
                    text = { Text(mode.displayLabel()) },
                    onClick = {
                        onRoundingModeChange(mode)
                        expanded = false
                    },
                    trailingIcon = {
                        if (isSelected) {
                            Icon(Icons.Default.Check, contentDescription = null)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun AdditionalCostsSection(
    costLegs: List<CostLegUiState>,
    reportingCurrency: CurrencyUnit,
    canAddMultipleCostLegs: Boolean,
    onAddCost: () -> Unit,
    onShowUpgrade: () -> Unit,
    onAmountChange: (Int, BigDecimal?) -> Unit,
    onPickCategory: (Int) -> Unit,
    onClearCategory: (Int) -> Unit,
    onRemoveCost: (Int) -> Unit
) {
    val allowAddCost = costLegs.isEmpty() || canAddMultipleCostLegs
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.trade_additional_costs),
                style = MaterialTheme.typography.labelMedium
            )
            TextButton(onClick = { if (allowAddCost) onAddCost() else onShowUpgrade() }) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    stringResource(R.string.trade_add_cost),
                    style = MaterialTheme.typography.labelSmall
                )
                if (!allowAddCost) {
                    Spacer(Modifier.width(4.dp))
                    ProBadge()
                }
            }
        }

        costLegs.forEachIndexed { index, leg ->
            CostLegRow(
                leg = leg,
                fractionDigits = reportingCurrency.fractionDigits,
                onAmountChange = { onAmountChange(index, it) },
                onPickCategory = { onPickCategory(index) },
                onClearCategory = { onClearCategory(index) },
                onRemove = { onRemoveCost(index) }
            )
        }
    }
}

@Composable
private fun ProBadge() {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MaterialTheme.shapes.extraSmall
    ) {
        Text(
            text = stringResource(R.string.pro_badge),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            ),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun CostLegRow(
    leg: CostLegUiState,
    fractionDigits: Int,
    onAmountChange: (BigDecimal?) -> Unit,
    onPickCategory: () -> Unit,
    onClearCategory: () -> Unit,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.weight(1f)) {
            AmountEdit(
                value = leg.amount,
                onValueChange = onAmountChange,
                modifier = Modifier.testTag(TestTags.Trade.COST_AMOUNT),
                fractionDigits = fractionDigits
            )
        }

        FilterChip(
            selected = leg.category != null,
            onClick = onPickCategory,
            label = {
                Text(
                    leg.category?.path ?: stringResource(R.string.select_category),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            trailingIcon = if (leg.category != null) {
                {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = stringResource(
                            R.string.content_description_clear_category
                        ),
                        modifier = Modifier
                            .size(16.dp)
                            .clickable(onClick = onClearCategory)
                    )
                }
            } else {
                null
            }
        )

        IconButton(onClick = onRemove) {
            Icon(
                Icons.Default.Delete,
                contentDescription = stringResource(R.string.menu_delete)
            )
        }
    }
}

@Composable
private fun TransferPeerRow(
    isIncoming: Boolean,
    selectedPortfolioId: Long?,
    targetPortfolios: List<Pair<Long, String>>,
    enabled: Boolean,
    onToggleDirection: () -> Unit,
    onSelectionChanged: (Long) -> Unit
) {
    val directionLabel = stringResource(
        if (isIncoming) R.string.transfer_from_account else R.string.transfer_to_account
    )
    val clickLabel = stringResource(R.string.menu_invert_transfer)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        IconButton(
            modifier = Modifier.semantics {
                // Provide the interaction hint
                onClick(label = clickLabel, action = null)
            },
            onClick = onToggleDirection
        ) {
            Icon(
                if (isIncoming) {
                    Icons.AutoMirrored.Filled.ArrowBack
                } else {
                    Icons.AutoMirrored.Filled.ArrowForward
                },
                contentDescription = directionLabel
            )
        }
        TargetPortfolioSelector(
            label = directionLabel,
            selectedPortfolioId = selectedPortfolioId,
            portfolios = targetPortfolios,
            onSelectionChanged = onSelectionChanged,
            modifier = Modifier.weight(1f),
            enabled = enabled
        )
    }
}

@Composable
private fun MatchingTransactionsSection(
    matchingTransactions: List<Transaction2>,
    linkedTransactionId: Long?,
    reportingCurrency: CurrencyUnit,
    onToggleLink: (Long) -> Unit
) {
    val currencyFormatter = LocalCurrencyFormatter.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.trade_matching_transaction_found),
            style = MaterialTheme.typography.labelMedium
        )
        matchingTransactions.forEach { transaction ->
            val isLinked = linkedTransactionId == transaction.id
            FilterChip(
                selected = isLinked,
                onClick = { onToggleLink(transaction.id) },
                label = {
                    Column {
                        (transaction.party?.name ?: transaction.comment)?.let { Text(it) }
                        Text(
                            currencyFormatter.formatCurrency(
                                transaction.displayAmount.amountMajor,
                                reportingCurrency
                            ),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                },
                leadingIcon = if (isLinked) {
                    { Icon(Icons.Default.Check, null, modifier = Modifier.size(16.dp)) }
                } else {
                    null
                }
            )
        }
    }
}

@Composable
private fun SelectableDropdownMenuItem(
    selected: Boolean,
    text: @Composable () -> Unit,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        modifier = Modifier.semantics { this.selected = selected },
        text = text,
        leadingIcon = if (selected) {
            { Icon(Icons.Default.Check, contentDescription = null) }
        } else {
            null
        },
        onClick = onClick
    )
}

@Composable
fun AssetSelector(
    label: String,
    selectedAsset: CurrencyUnit?,
    subaccounts: List<FullAccount>,
    assets: List<CurrencyUnit>,
    onSelectionChanged: (CurrencyUnit, Long?) -> Unit,
    onCreateAsset: (Pair<String, CommodityType>) -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var selectedTypes by rememberSaveable {
        mutableStateOf(setOf(CommodityType.SECURITY, CommodityType.CRYPTO))
    }

    val filteredSubaccounts = remember(selectedTypes, subaccounts) {
        subaccounts.filter { it.currencyUnit.commodityType in selectedTypes }
    }
    val filteredAssets = remember(selectedTypes, assets, subaccounts) {
        val subaccountCodes = subaccounts.map { it.currencyUnit.code }
        assets.filter { asset ->
            asset.commodityType in selectedTypes && asset.code !in subaccountCodes
        }.take(20)
    }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded }
    ) {
        OutlinedTextField(
            value = selectedAsset?.description ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(PrimaryNotEditable)
                .fillMaxWidth(),
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            CommodityTypeFilterRow(
                selectedTypes = selectedTypes,
                onToggleType = { type -> selectedTypes = toggleCommodityType(selectedTypes, type) }
            )

            filteredSubaccounts.forEach { account ->
                SelectableDropdownMenuItem(
                    selected = account.currencyUnit.code == selectedAsset?.code,
                    text = {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text("${account.label} (${account.currencyUnit.code})")
                            AmountText(
                                amount = account.currentBalance,
                                currency = account.currencyUnit,
                                currencySymbol = ""
                            )
                        }
                    },
                    onClick = {
                        onSelectionChanged(account.currencyUnit, account.id)
                        expanded = false
                    }
                )
            }

            if (filteredAssets.isNotEmpty()) {
                HorizontalDivider()
                filteredAssets.forEach { asset ->
                    SelectableDropdownMenuItem(
                        selected = asset.code == selectedAsset?.code,
                        text = { Text("${asset.description} (${asset.code})") },
                        onClick = {
                            onSelectionChanged(asset, null)
                            expanded = false
                        }
                    )
                }
            }

            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_add)) },
                leadingIcon = { Icon(Icons.Default.Add, contentDescription = null) },
                onClick = {
                    onCreateAsset("" to (selectedTypes.firstOrNull() ?: CommodityType.SECURITY))
                    expanded = false
                }
            )
        }
    }
}

@Composable
private fun CommodityTypeFilterRow(
    selectedTypes: Set<CommodityType>,
    onToggleType: (CommodityType) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CommodityType.entries.filter { it != CommodityType.FIAT }.forEach { type ->
            val isSelected = type in selectedTypes
            FilterChip(
                modifier = Modifier.weight(1f, fill = false),
                selected = isSelected,
                onClick = { onToggleType(type) },
                label = { Text(type.name.lowercase().replaceFirstChar { it.uppercase() }) },
                leadingIcon = if (isSelected) {
                    { Icon(Icons.Default.Check, null, modifier = Modifier.size(16.dp)) }
                } else {
                    null
                }
            )
        }
    }
}

@Composable
fun TargetPortfolioSelector(
    label: String,
    selectedPortfolioId: Long?,
    portfolios: List<Pair<Long, String>>,
    onSelectionChanged: (Long) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedText = portfolios.find { it.first == selectedPortfolioId }?.second ?: ""

    ExposedDropdownMenuBox(
        expanded = expanded && enabled,
        onExpandedChange = { if (enabled) expanded = !expanded },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = selectedText,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = {
                if (enabled) ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            },
            modifier = Modifier
                .menuAnchor(PrimaryNotEditable)
                .fillMaxWidth(),
            enabled = enabled
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            portfolios.forEach { portfolio ->
                SelectableDropdownMenuItem(
                    selected = selectedPortfolioId == portfolio.first,
                    text = { Text(portfolio.second) },
                    onClick = {
                        onSelectionChanged(portfolio.first)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
fun FundingSourceSelector(
    label: String,
    portfolio: FullAccount,
    selectedSource: FundingSource,
    selectedAccountId: Long?,
    accounts: List<Pair<Long, String>>,
    onSourceSelected: (FundingSource, Long?) -> Unit,
    showPortfolio: Boolean = true
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedText = when (selectedSource) {
        FundingSource.PORTFOLIO -> stringResource(R.string.trade_funding_portfolio) +
            " (${portfolio.label})"

        FundingSource.EXTERNAL -> stringResource(R.string.trade_funding_external_description)

        FundingSource.ACCOUNT -> accounts.find { it.first == selectedAccountId }?.second ?: ""
    }

    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
        OutlinedTextField(
            value = selectedText,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(PrimaryNotEditable)
                .fillMaxWidth()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (showPortfolio) {
                val cashBalance = portfolio.children
                    .find { it.type.isCashAccount }
                    ?.currentBalance ?: 0L
                SelectableDropdownMenuItem(
                    selected = selectedSource == FundingSource.PORTFOLIO,
                    text = {
                        Row(
                            Modifier.fillMaxWidth(),
                            Arrangement.SpaceBetween,
                            Alignment.CenterVertically
                        ) {
                            Column {
                                Text(stringResource(R.string.trade_funding_portfolio))
                                Text(portfolio.label, style = MaterialTheme.typography.labelSmall)
                            }
                            AmountText(amount = cashBalance, currency = portfolio.currencyUnit)
                        }
                    },
                    onClick = {
                        onSourceSelected(FundingSource.PORTFOLIO, null)
                        expanded = false
                    }
                )
            }
            SelectableDropdownMenuItem(
                selected = selectedSource == FundingSource.EXTERNAL,
                text = {
                    Text(
                        stringResource(R.string.trade_funding_external_description),
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                onClick = {
                    onSourceSelected(FundingSource.EXTERNAL, null)
                    expanded = false
                }
            )
            HorizontalDivider()
            accounts.forEach { account ->
                SelectableDropdownMenuItem(
                    selected = selectedSource == FundingSource.ACCOUNT &&
                        selectedAccountId == account.first,
                    text = { Text(account.second) },
                    onClick = {
                        onSourceSelected(FundingSource.ACCOUNT, account.first)
                        expanded = false
                    }
                )
            }
        }
    }
}

internal fun resolveInitialTradeType(initialTrade: Trade?, initialAction: Action?): TradeType =
    initialTrade?.type ?: when (initialAction) {
        Action.Sell -> TradeType.AssetTrade.SELL
        Action.AssetTransfer -> TradeType.Transfer(false)
        Action.Deposit -> TradeType.CashMovement.DEPOSIT
        Action.Withdraw -> TradeType.CashMovement.WITHDRAW
        else -> TradeType.AssetTrade.BUY
    }

internal fun resolveInitialFundingSource(
    initialTrade: Trade?,
    fundingAccounts: List<Pair<Long, String>>
): FundingSource {
    val peerId = initialTrade?.peerAccount?.first ?: return FundingSource.EXTERNAL
    return if (fundingAccounts.any { it.first == peerId }) {
        FundingSource.ACCOUNT
    } else {
        FundingSource.PORTFOLIO
    }
}

internal fun computeInitialCostLegs(
    initialTrade: Trade?,
    initialCostCategoryRefs: List<CategoryRef>,
    canAddMultipleCostLegs: Boolean
): List<CostLegUiState> = when {
    initialTrade != null && initialTrade.additionalCosts.isNotEmpty() ->
        initialTrade.additionalCosts.map { leg ->
            CostLegUiState(amount = leg.amount.amountMajor, category = leg.category)
        }

    initialTrade?.fee?.amountMajor?.let { it > BigDecimal.ZERO } == true ->
        listOf(CostLegUiState(amount = initialTrade.fee.amountMajor))

    initialTrade != null -> emptyList()

    else -> (
        if (canAddMultipleCostLegs) {
            initialCostCategoryRefs
        } else {
            initialCostCategoryRefs.take(1)
        }
        ).map { ref -> CostLegUiState(category = ref) }
}

internal fun applicableTradeTypes(initialTrade: Trade?): List<TradeType> =
    when (initialTrade?.type) {
        null -> TradeType.entries

        is TradeType.AssetTrade -> listOf(TradeType.AssetTrade.BUY, TradeType.AssetTrade.SELL)

        is TradeType.CashMovement -> listOf(
            TradeType.CashMovement.DEPOSIT,
            TradeType.CashMovement.WITHDRAW
        )

        else -> listOf(TradeType.Transfer(true))
    }

internal fun calculateAvailableBalance(
    portfolio: FullAccount,
    isAssetTrade: Boolean,
    selectedSubaccountId: Long?,
    selectedAsset: CurrencyUnit?,
    reportingCurrency: CurrencyUnit,
    initialTrade: Trade?
): Pair<Long?, CurrencyUnit?> {
    if (!isAssetTrade) {
        val cashBalance = portfolio.children.find { it.type.isCashAccount }?.currentBalance
        return cashBalance to reportingCurrency
    }
    val subaccountBalance = portfolio.children
        .find { it.id == selectedSubaccountId }
        ?.currentBalance ?: 0L
    val initialAdjustment = initialTrade?.let { initial ->
        val minor = initial.quantity.amountMinor
        if (initial.type.isIncoming) -minor else minor
    } ?: 0L
    return (subaccountBalance + initialAdjustment) to selectedAsset
}

internal fun toggleCommodityType(
    selectedTypes: Set<CommodityType>,
    type: CommodityType
): Set<CommodityType> = when {
    type !in selectedTypes -> selectedTypes + type

    selectedTypes.size > 1 -> selectedTypes - type

    // If toggling off the only selected type, switch to the other types
    else -> CommodityType.entries.filterTo(mutableSetOf()) {
        it != CommodityType.FIAT && it != type
    }
}

internal fun RoundingMode.displayLabel(): String = when (this) {
    RoundingMode.UP -> "↑↑ (0.1 → 1)"
    RoundingMode.DOWN -> "↓↓ (0.9 → 0)"
    RoundingMode.HALF_UP -> "½↑ (0.5 → 1)"
    RoundingMode.HALF_DOWN -> "½↓ (0.5 → 0)"
    RoundingMode.HALF_EVEN -> "½⚖ (0.5 → 2n)"
    else -> name
}

val BigDecimal?.orZero: BigDecimal
    get() = this ?: BigDecimal.ZERO

private class PickCategoryContract :
    ActivityResultContract<Unit, Pair<String, Long>?>() {
    override fun createIntent(context: Context, input: Unit) =
        Intent(
            context,
            ManageCategories::class.java
        ).apply {
            action = SELECT_MAPPING.name
        }

    override fun parseResult(
        resultCode: Int,
        intent: Intent?
    ): Pair<String, Long>? = intent.takeIf { resultCode == Activity.RESULT_OK }?.extras?.let {
        it.getString(KEY_LABEL)!! to it.getLong(KEY_ROWID)
    }
}

@Preview
@Composable
fun TradeScreenPreview() {
    TradeScreen(
        onDismiss = {},
        onSave = { _, _ -> },
        portfolio = FullAccount(
            id = 1,
            label = "Portfolio",
            currencyUnit = CurrencyUnit.DebugInstance,
            type = AccountType.CASH
        ),
        reportingCurrency = CurrencyUnit("EUR", "€", 2),
        assets = listOf(
            CurrencyUnit("AAPL", "AAPL", 2),
            CurrencyUnit("BTC", "₿", 8)
        ),
        fundingAccounts = listOf(
            1L to "Cash",
            2L to "Bank Account"
        ),
        initialAction = Action.Buy
    )
}
