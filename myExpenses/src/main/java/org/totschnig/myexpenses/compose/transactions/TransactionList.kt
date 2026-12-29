package org.totschnig.myexpenses.compose.transactions

import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Loupe
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Collections
import kotlin.math.absoluteValue
import kotlinx.coroutines.launch
import myiconpack.IcActionTemplateAdd
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.activity.BaseActivity
import org.totschnig.myexpenses.compose.DonutInABox
import org.totschnig.myexpenses.compose.ExpansionHandle
import org.totschnig.myexpenses.compose.HierarchicalMenu
import org.totschnig.myexpenses.compose.LocalColors
import org.totschnig.myexpenses.compose.LocalCurrencyFormatter
import org.totschnig.myexpenses.compose.MenuEntry
import org.totschnig.myexpenses.compose.MenuEntry.Companion.delete
import org.totschnig.myexpenses.compose.MenuEntry.Companion.edit
import org.totschnig.myexpenses.compose.MenuEntry.Companion.select
import org.totschnig.myexpenses.compose.PagingErrorItem
import org.totschnig.myexpenses.compose.PagingErrorPage
import org.totschnig.myexpenses.compose.SubMenuEntry
import org.totschnig.myexpenses.compose.SumDetails
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.compose.UiText
import org.totschnig.myexpenses.compose.amountSemantics
import org.totschnig.myexpenses.compose.conditional
import org.totschnig.myexpenses.compose.headerSemantics
import org.totschnig.myexpenses.compose.optional
import org.totschnig.myexpenses.compose.rememberMutableStateMapOf
import org.totschnig.myexpenses.compose.scrollbar.LazyColumnWithScrollbar
import org.totschnig.myexpenses.compose.scrollbar.STICKY_HEADER_CONTENT_TYPE
import org.totschnig.myexpenses.model.CrStatus
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.Grouping
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.model.PreDefinedPaymentMethod.Companion.translateIfPredefined
import org.totschnig.myexpenses.model.sort.SortDirection
import org.totschnig.myexpenses.util.ICurrencyFormatter
import org.totschnig.myexpenses.util.crashreporting.CrashHandler.Companion.report
import org.totschnig.myexpenses.util.formatMoney
import org.totschnig.myexpenses.util.toEpoch
import org.totschnig.myexpenses.viewmodel.ResolvedExtraInfo
import org.totschnig.myexpenses.viewmodel.data.BudgetData
import org.totschnig.myexpenses.viewmodel.data.DateInfo
import org.totschnig.myexpenses.viewmodel.data.HeaderData
import org.totschnig.myexpenses.viewmodel.data.HeaderDataEmpty
import org.totschnig.myexpenses.viewmodel.data.HeaderDataError
import org.totschnig.myexpenses.viewmodel.data.HeaderDataResult
import org.totschnig.myexpenses.viewmodel.data.HeaderRow
import org.totschnig.myexpenses.viewmodel.data.PageAccount
import org.totschnig.myexpenses.viewmodel.data.Transaction2
import timber.log.Timber

const val TL_TAG = "TransactionList"

private fun log(message: String, vararg args: Any?) {
    Timber.tag(TL_TAG).i(message, *args)
}

data class ScrollCalculationResult(
    val index: Int,
    val visibleIndex: Int,
    val lastHeaderId: Int?,
    val found: Boolean
) {
    companion object {
        val INITIAL = ScrollCalculationResult(0, 0, null, false)
    }
}

private inline fun LazyPagingItems<Transaction2>.getPositionByPredicate(
    start: ScrollCalculationResult,
    headerData: HeaderData,
    predicate: (Transaction2) -> Boolean
): ScrollCalculationResult {
    var (index, visibleIndex, lastHeaderId) = start
    var found = false
    while (index < itemCount) {
        val transaction2 = get(index) ?: break
        log("Comparing: %d (%d)", index, transaction2.id)
        if (predicate(transaction2)) {
            found = true
            break
        }
        val headerId = headerData.calculateGroupId(transaction2)
        if (headerId != lastHeaderId) {
            visibleIndex++
            log("increasing visibleIndex %d for header: %d", visibleIndex, headerId)
            lastHeaderId = headerId
        }
        index++
        visibleIndex++
    }
    log("index/visibleIndex: %d/%d; found %b", index, visibleIndex, found)
    return ScrollCalculationResult(index, visibleIndex, lastHeaderId, found)
}

private fun LazyPagingItems<Transaction2>.getCurrentPosition(
    start: ScrollCalculationResult,
    headerData: HeaderData
): ScrollCalculationResult {
    val sortDirection = headerData.account.sortDirection
    val limit = when (sortDirection) {
        SortDirection.ASC -> LocalDateTime.now()
            .truncatedTo(ChronoUnit.DAYS)
            .toEpoch()

        // startOfToday
        SortDirection.DESC -> LocalDateTime.now()
            .truncatedTo(ChronoUnit.DAYS)
            .plusDays(1)
            .toEpoch() // endOfToday
    }
    log("limit: %d", limit)
    return getPositionByPredicate(start, headerData) { transaction2 ->
        val comparisonResult = transaction2._date.compareTo(limit)
        (sortDirection == SortDirection.ASC && comparisonResult > 0) ||
            (sortDirection == SortDirection.DESC && comparisonResult < 0)
    }
}

private fun LazyPagingItems<Transaction2>.getPositionForTransaction(
    start: ScrollCalculationResult,
    headerData: HeaderData,
    transactionId: Long
): ScrollCalculationResult = getPositionByPredicate(start, headerData) { it.id == transactionId }

const val COMMENT_SEPARATOR = " / "

enum class FutureCriterion {
    EndOfDay,
    Current
}

enum class TransactionEvent {
    ShowDetails,
    UnArchive,
    Delete,
    Edit,
    Clone,
    CreateTemplate,
    UnDelete,
    Select,
    Ungroup,
    Unlink,
    TransformToTransfer,
    AddFilterCategory,
    AddFilterPayee,
    AddFilterAmount,
    AddFilterMethod,
    AddFilterTag,
    AddFilterComment
}

interface TransactionEventHandler {
    operator fun invoke(event: TransactionEvent, transaction: Transaction2)
}

enum class HeaderEvent {
    Distribution
    // Print
}

interface HeaderEventHandler {
    operator fun invoke(event: HeaderEvent, row: HeaderRow)
}

@Composable
fun TransactionList(
    modifier: Modifier = Modifier,
    lazyPagingItems: LazyPagingItems<Transaction2>,
    headerData: HeaderDataResult,
    budgetData: State<BudgetData?>,
    selectionHandler: SelectionHandler?,
    onEvent: TransactionEventHandler,
    onHeaderEvent: HeaderEventHandler? = null,
    futureCriterion: FutureCriterion,
    expansionHandler: org.totschnig.myexpenses.compose.ExpansionHandler?,
    onBudgetClick: (Long, Int) -> Unit,
    showSumDetails: Boolean,
    scrollToCurrentDate: MutableState<Boolean>,
    renderer: ItemRenderer,
    isFiltered: Boolean,
    modificationsAllowed: Boolean,
    windowInsets: WindowInsets = WindowInsets(),
    splitInfoResolver: suspend (Transaction2) -> ResolvedExtraInfo? = { null },
    accountCount: Int,
    highlightedTransactionId: Long? = null,
    onClearHighlight: (() -> Unit)? = null
) {
    val listState = rememberLazyListState()
    val collapsedIds = if (expansionHandler != null) {
        expansionHandler.state.collectAsState(initial = null).value
    } else {
        emptySet()
    }

    val splitInfoCache = remember(lazyPagingItems.loadState.refresh) {
        Collections.synchronizedMap(mutableMapOf<Long, ResolvedExtraInfo?>())
    }
    val scope = rememberCoroutineScope()

    if (lazyPagingItems.itemCount == 0) {
        val refreshState = lazyPagingItems.loadState.refresh
        if (refreshState is LoadState.Error) {
            PagingErrorPage(
                modifier = modifier,
                message = "Data loading failed"
            )
        } else if (refreshState != LoadState.Loading) {
            Text(
                modifier = modifier
                    .fillMaxWidth()
                    .wrapContentSize(),
                text = stringResource(
                    id = if (isFiltered) R.string.no_matches_found else R.string.no_expenses
                )
            )
        }
    } else {
        val futureBackgroundColor = colorResource(id = R.color.future_background)
        val scrollToCurrentDateStartIndex = remember(scrollToCurrentDate.value) {
            mutableStateOf(if (scrollToCurrentDate.value) ScrollCalculationResult.INITIAL else null)
        }
        val scrollToCurrentDateResultIndex = remember {
            mutableIntStateOf(0)
        }
        val scrollToHighlightStartIndex = remember(highlightedTransactionId) {
            mutableStateOf(
                if (highlightedTransactionId != null) {
                    ScrollCalculationResult.INITIAL
                } else {
                    null
                }
            )
        }
        val scrollToHighlightResultIndex = remember {
            mutableIntStateOf(-1)
        }

        if (collapsedIds != null && headerData is HeaderData) {
            LaunchedEffect(scrollToCurrentDateStartIndex.value, lazyPagingItems.loadState.append) {
                scrollToCurrentDateStartIndex.value?.let {
                    val scrollCalculationResult = lazyPagingItems.getCurrentPosition(
                        start = it,
                        headerData = headerData
                    )
                    scrollToCurrentDateStartIndex.value =
                        if (scrollCalculationResult.found ||
                            lazyPagingItems.loadState.append.endOfPaginationReached
                        ) {
                            scrollToCurrentDateResultIndex.intValue =
                                scrollCalculationResult.visibleIndex
                            null
                        } else {
                            scrollCalculationResult
                        }
                }
            }

            if (highlightedTransactionId != null) {
                LaunchedEffect(
                    highlightedTransactionId,
                    scrollToHighlightStartIndex.value,
                    lazyPagingItems.loadState.refresh,
                    lazyPagingItems.loadState.prepend,
                    lazyPagingItems.loadState.append,
                    collapsedIds
                ) {
                    Timber.d(
                        "Highlight archive %d (refresh=%s, prepend=%s, append=%s)",
                        highlightedTransactionId,
                        lazyPagingItems.loadState.refresh,
                        lazyPagingItems.loadState.prepend,
                        lazyPagingItems.loadState.append
                    )
                    if (lazyPagingItems.loadState.refresh is LoadState.Loading) {
                        scrollToHighlightStartIndex.value = ScrollCalculationResult.INITIAL
                        return@LaunchedEffect
                    }
                    if (lazyPagingItems.loadState.prepend is LoadState.Loading ||
                        lazyPagingItems.loadState.append is LoadState.Loading
                    ) {
                        return@LaunchedEffect
                    }

                    val start = scrollToHighlightStartIndex.value ?: return@LaunchedEffect
                    val snapshot = lazyPagingItems.itemSnapshotList
                    val loadedIndex = snapshot.indexOfFirst { it?.id == highlightedTransactionId }
                    if (loadedIndex >= 0) {
                        val groupId = snapshot[loadedIndex]?.headerId?.toString()
                        if (groupId != null && groupId in collapsedIds) {
                            expansionHandler?.toggle(groupId)
                            return@LaunchedEffect
                        }
                    }

                    val result = lazyPagingItems.getPositionForTransaction(
                        start = start,
                        headerData = headerData,
                        transactionId = highlightedTransactionId
                    )
                    if (result.found) {
                        scrollToHighlightResultIndex.intValue = result.visibleIndex
                        scrollToHighlightStartIndex.value = null
                    } else if (result.index >= lazyPagingItems.itemCount ||
                        (
                            lazyPagingItems.loadState.prepend.endOfPaginationReached &&
                                lazyPagingItems.loadState.append.endOfPaginationReached
                            )
                    ) {
                        scrollToHighlightStartIndex.value = null
                    } else {
                        scrollToHighlightStartIndex.value = result
                    }
                }
            }
        }
        val headerCorrection = remember { mutableStateOf<Int?>(null) }
        if (scrollToCurrentDateStartIndex.value == null) {
            if (scrollToCurrentDate.value) {
                LaunchedEffect(Unit) {
                    log(
                        "Scroll to current date result: %d",
                        scrollToCurrentDateResultIndex.intValue
                    )
                    listState.scrollToItem(
                        scrollToCurrentDateResultIndex.intValue,
                        headerCorrection.value ?: 0
                    )
                    scrollToCurrentDate.value = false
                }
            }
            if (scrollToHighlightStartIndex.value == null &&
                scrollToHighlightResultIndex.intValue >= 0
            ) {
                LaunchedEffect(scrollToHighlightResultIndex.intValue) {
                    val viewportHeight = listState.layoutInfo.viewportSize.height
                    val averageItemSize = listState.layoutInfo.visibleItemsInfo
                        .map { it.size }
                        .average()
                        .toInt()
                        .takeIf { it > 0 } ?: 150
                    val centerOffset =
                        -((viewportHeight - averageItemSize) / 2).coerceAtLeast(0)

                    listState.animateScrollToItem(
                        index = scrollToHighlightResultIndex.intValue,
                        scrollOffset = centerOffset
                    )
                    scrollToHighlightResultIndex.intValue = -1
                }
            }
            val headersWithSumDetails =
                rememberMutableStateMapOf<Int, Boolean>(
                    defaultValue = showSumDetails,
                    showSumDetails
                )

            val nestedScrollInterop = rememberNestedScrollInteropConnection()
            val context = LocalContext.current
            val amountFormatter = LocalCurrencyFormatter.current

            LazyColumnWithScrollbar(
                modifier = modifier.nestedScroll(nestedScrollInterop),
                state = listState,
                fastScroll = true,
                contentPadding = windowInsets
                    .add(
                        WindowInsets(bottom = dimensionResource(R.dimen.fab_related_bottom_padding))
                    )
                    .asPaddingValues(),
                itemsAvailable = lazyPagingItems.itemCount,
                groupCount = (headerData as? HeaderData)?.groups?.size ?: 0
            ) {
                val snapshot = lazyPagingItems.itemSnapshotList
                val firstLoadedIndex = snapshot.indexOfFirst { it != null }.coerceAtLeast(0)
                val lastLoadedIndex = snapshot.indexOfLast { it != null }

                val prependState = lazyPagingItems.loadState.prepend
                if (prependState is LoadState.Error) {
                    item(key = "prepend_error") {
                        PagingErrorItem(
                            message = "Data loading failed"
                        )
                    }
                }

                if (firstLoadedIndex > 0) {
                    items(count = firstLoadedIndex, key = { "p_$it" }) {}
                }

                var lastHeader: Int? = null

                for (index in firstLoadedIndex..lastLoadedIndex) {
                    val item = snapshot[index] ?: continue

                    val headerId = item.headerId
                    // paging library requires a stable number of items in order to keep up with refreshes in the middle of the list
                    // so we add here placeholders for all headers that fall in the unloaded prepend region
                    if (lastHeader == null) {
                        (headerData as? HeaderData)?.groups?.count {
                            if (headerData.account.sortDirection == SortDirection.DESC) {
                                it.key > headerId
                            } else {
                                it.key < headerId
                            }
                        }?.let { placeholderCount ->
                            repeat(placeholderCount) {
                                stickyHeader(key = "placeholder_header_$it") {}
                            }
                        }
                    }
                    val isExpanded = collapsedIds?.contains(headerId.toString()) != true

                    val isFirstInGroup = headerId != lastHeader

                    if (isFirstInGroup) {
                        stickyHeader(
                            key = "header_$headerId",
                            contentType = STICKY_HEADER_CONTENT_TYPE
                        ) {
                            when (headerData) {
                                is HeaderData -> {
                                    val headerRow = headerData.groups[headerId]
                                    if (headerRow != null) {
                                        val budget = budgetData.value?.let { data ->
                                            val amount =
                                                (
                                                    data.data.find {
                                                        it.headerId == headerId &&
                                                            it.amount != null
                                                    }
                                                        ?: data.data.lastOrNull {
                                                            !it.oneTime &&
                                                                it.headerId < headerId &&
                                                                it.amount != null
                                                        }
                                                    )?.amount ?: 0L
                                            val rollOverPrevious =
                                                data.data.find { it.headerId == headerId }
                                                    ?.rollOverPrevious
                                                    ?: 0L
                                            data.budgetId to amount + rollOverPrevious
                                        }

                                        HeaderRenderer(
                                            account = headerData.account,
                                            headerId = headerId,
                                            headerRow = headerRow,
                                            dateInfo = headerData.dateInfo,
                                            budget = budget,
                                            isExpanded = isExpanded,
                                            toggle = expansionHandler?.let {
                                                { expansionHandler.toggle(headerId.toString()) }
                                            },
                                            onBudgetClick = onBudgetClick,
                                            showSumDetails = headersWithSumDetails.getValue(
                                                headerId
                                            ),
                                            showOnlyDelta =
                                                !headerData.account.isSingCurrency ||
                                                    headerData.isFiltered,
                                            onHeaderSize = if (headerCorrection.value == null) {
                                                {
                                                    headerCorrection.value = -it
                                                }
                                            } else {
                                                null
                                            },
                                            onHeaderEvent = onHeaderEvent
                                        ) {
                                            headersWithSumDetails[headerId] = it
                                        }
                                    } else {
                                        Text(
                                            "Error loading group header data for ${item.date.toLocalDate()}",
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }

                                is HeaderDataEmpty -> {}

                                is HeaderDataError -> {
                                    val context = LocalActivity.current as? BaseActivity
                                    Text(
                                        "Error loading group header data. Click to start safe mode.",
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.clickable {
                                            context?.dispatchCommand(
                                                R.id.SAFE_MODE_COMMAND,
                                                null
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }

                    val futureCriterionDate = when (futureCriterion) {
                        FutureCriterion.Current -> ZonedDateTime.now(ZoneId.systemDefault())

                        FutureCriterion.EndOfDay -> LocalDate.now().plusDays(1).atStartOfDay()
                            .atZone(ZoneId.systemDefault())
                    }

                    item(key = "trans_${item.id}") {
                        val nextItem = if (index + 1 < lazyPagingItems.itemCount) {
                            lazyPagingItems.peek(index + 1)
                        } else {
                            null
                        }
                        val isLastInGroup =
                            nextItem == null || nextItem.headerId != headerId
                        if (isExpanded) {
                            lazyPagingItems[index]?.let { transaction ->
                                val resolvedExtraInfoState = remember {
                                    mutableStateOf(splitInfoCache[transaction.id])
                                }

                                if (transaction.isSplit &&
                                    !splitInfoCache.containsKey(transaction.id)
                                ) {
                                    LaunchedEffect(Unit) {
                                        scope.launch {
                                            resolvedExtraInfoState.value =
                                                splitInfoResolver(transaction).also { info ->
                                                    splitInfoCache[transaction.id] = info
                                                }
                                        }
                                    }
                                }

                                val isHighlighted = transaction.id == highlightedTransactionId
                                val highlightAlpha =
                                    remember(highlightedTransactionId) { Animatable(0f) }

                                if (isHighlighted) {
                                    LaunchedEffect(highlightedTransactionId) {
                                        // Pulse 1: rise to 0.85, dip to 0.25
                                        highlightAlpha.animateTo(0.85f, animationSpec = tween(300))
                                        highlightAlpha.animateTo(0.25f, animationSpec = tween(300))
                                        // Pulse 2: rise to 0.85
                                        highlightAlpha.animateTo(0.85f, animationSpec = tween(300))
                                        // Fade out to 0
                                        highlightAlpha.animateTo(0f, animationSpec = tween(500))
                                        onClearHighlight?.invoke()
                                    }
                                }

                                val highlightColor = if (highlightAlpha.value > 0f) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(
                                        alpha = highlightAlpha.value
                                    )
                                } else {
                                    Color.Transparent
                                }

                                renderer.Render(
                                    transaction = transaction,
                                    modifier = Modifier
                                        .conditional(transaction.date >= futureCriterionDate) {
                                            background(futureBackgroundColor)
                                        }
                                        .conditional(highlightColor != Color.Transparent) {
                                            background(highlightColor)
                                        }
                                        .semantics {
                                            collectionItemInfo = CollectionItemInfo(
                                                rowIndex = index,
                                                columnIndex = 1,
                                                rowSpan = 1,
                                                columnSpan = 1
                                            )
                                        },
                                    selectionHandler = selectionHandler,
                                    menuGenerator = {
                                        transactionMenu(
                                            modificationsAllowed,
                                            accountCount,
                                            context,
                                            amountFormatter,
                                            it,
                                            onEvent
                                        )
                                    },
                                    resolvedExtraInfo = resolvedExtraInfoState.value
                                )

                                if (isLastInGroup) {
                                    HorizontalDivider(
                                        thickness = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    HorizontalDivider()
                                }
                            }
                        } else if (isFirstInGroup || isLastInGroup) {
                            // touch the first and last item in group to trigger next page load
                            log("item: $index (first:$isFirstInGroup/last:$isLastInGroup in group)")
                            lazyPagingItems[index]
                        }
                    }

                    lastHeader = headerId
                }

                val appendState = lazyPagingItems.loadState.append
                if (appendState is LoadState.Error) {
                    item(key = "append_error") {
                        PagingErrorItem(
                            message = "Data loading failed"
                        )
                    }
                }
            }
        } else {
            Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = listOf(
                        stringResource(id = R.string.pref_scroll_to_current_date_title),
                        stringResource(id = R.string.loading),
                        "(${scrollToCurrentDateStartIndex.value?.index})"
                    ).joinToString("\n"),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun HeaderData(
    displayTitle: String,
    headerRow: HeaderRow,
    showSumDetails: Boolean,
    showOnlyDelta: Boolean,
    updateShowSumDetails: (Boolean) -> Unit,
    alignStart: Boolean = false
) {
    val amountFormatter = LocalCurrencyFormatter.current

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (alignStart) Alignment.Start else Alignment.CenterHorizontally
    ) {
        Text(
            text = displayTitle,
            style = MaterialTheme.typography.titleMedium
        )
        val delta = " " +
            (if (headerRow.delta.amountMinor >= 0) "+" else "\u2212") + " " +
            amountFormatter.formatMoney(
                Money(
                    headerRow.delta.currencyUnit,
                    headerRow.delta.amountMinor.absoluteValue
                )
            )
        FlowRow(
            modifier = Modifier
                .testTag(TestTags.Transactions.GROUP_SUMMARY)
                .fillMaxWidth(),
            horizontalArrangement = if (alignStart) Arrangement.Start else Arrangement.Center
        ) {
            if (!showOnlyDelta) {
                Text(
                    modifier = Modifier.amountSemantics(headerRow.previousBalance),
                    text = amountFormatter.formatMoney(headerRow.previousBalance)
                )
            }
            Text(
                modifier = Modifier
                    .amountSemantics(headerRow.delta)
                    .padding(horizontal = 6.dp)
                    .clearAndSetSemantics {
                        contentDescription = delta
                    }
                    .clickable {
                        updateShowSumDetails(!showSumDetails)
                    },
                text = delta
            )
            if (!showOnlyDelta) {
                Text(
                    modifier = Modifier.amountSemantics(headerRow.interimBalance),
                    text = " = " + amountFormatter.formatMoney(headerRow.interimBalance)
                )
            }
        }
        if (showSumDetails) {
            SumDetails(
                headerRow.incomeSum,
                headerRow.expenseSum,
                headerRow.transferSum,
                alignStart
            )
        }
    }
}

@Composable
fun HeaderRenderer(
    account: PageAccount,
    headerId: Int,
    headerRow: HeaderRow,
    dateInfo: DateInfo,
    budget: Pair<Long, Long>?,
    isExpanded: Boolean,
    toggle: (() -> Unit)?,
    onBudgetClick: (Long, Int) -> Unit,
    showSumDetails: Boolean,
    showOnlyDelta: Boolean,
    onHeaderSize: ((Int) -> Unit)? = null,
    onHeaderEvent: HeaderEventHandler? = null,
    updateShowSumDetails: (Boolean) -> Unit = {}
) {
    val showMenu = remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .headerSemantics(headerId)
            .optional(onHeaderSize) { onHeaderSize ->
                onGloballyPositioned { layoutCoordinates ->
                    onHeaderSize(layoutCoordinates.size.height)
                }
            }
            .conditional(onHeaderEvent != null && account.grouping != Grouping.NONE) {
                clickable { showMenu.value = true }
            },
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp, // Adds a subtle primary-themed tint
        shadowElevation = if (isExpanded) 0.dp else 1.dp
    ) {
        Column {
            Box {
                val context = LocalContext.current
                val displayTitle = account.grouping.getDisplayTitle(
                    context,
                    headerRow.year,
                    headerRow.second,
                    dateInfo,
                    headerRow.weekStart
                )
                toggle?.let {
                    ExpansionHandle(
                        modifier = Modifier.align(Alignment.TopEnd),
                        contentDescription = displayTitle,
                        isExpanded = isExpanded,
                        toggle = toggle
                    )
                }
                if (budget?.second != null && budget.second != 0L) {
                    val progress = (-headerRow.expenseSum.amountMinor * 100F / budget.second)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DonutInABox(
                            modifier = Modifier
                                .padding(horizontal = mainScreenPadding)
                                .clickable { onBudgetClick(budget.first, headerId) }
                                .size(42.dp),
                            progress = progress,
                            fontSize = 12.sp,
                            color = Color(account.color),
                            excessColor = LocalColors.current.expense
                        )

                        HeaderData(
                            displayTitle,
                            headerRow,
                            showSumDetails,
                            showOnlyDelta,
                            updateShowSumDetails,
                            alignStart = true
                        )
                    }
                } else {
                    HeaderData(
                        displayTitle,
                        headerRow,
                        showSumDetails,
                        showOnlyDelta,
                        updateShowSumDetails
                    )
                }
                onHeaderEvent?.let {
                    HierarchicalMenu(
                        expanded = showMenu,
                        menu = buildList {
                            add(
                                MenuEntry(
                                    label = R.string.menu_distribution,
                                    command = "distribution",
                                    icon = Icons.Default.Search,
                                    action = {
                                        onHeaderEvent(
                                            HeaderEvent.Distribution,
                                            headerRow
                                        )
                                    }
                                )
                            )
                        }
                    )
                }
            }
            HorizontalDivider(
                thickness = if (isExpanded) 1.dp else 2.dp,
                color = if (isExpanded) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                } else {
                    MaterialTheme.colorScheme.primary
                }
            )
        }
    }
}

val mainScreenPadding
    @Composable get() = dimensionResource(id = R.dimen.padding_main_screen)

interface SelectionHandler {
    fun toggle(transaction: Transaction2)

    fun isSelected(transaction: Transaction2): Boolean

    fun select(transaction: Transaction2)

    val selectionCount: Int

    fun isSelectable(transaction: Transaction2): Boolean

    fun selectConditional(transaction: Transaction2) {
        if (isSelectable(transaction)) select(transaction)
    }
}

private fun transactionMenu(
    modificationAllowed: Boolean,
    accountCount: Int,
    context: Context,
    currencyFormatter: ICurrencyFormatter,
    transaction: Transaction2,
    onEvent: TransactionEventHandler
) = buildList {
    add(
        MenuEntry(
            label = R.string.details,
            command = "DETAILS",
            icon = Icons.Filled.Loupe
        ) {
            onEvent(TransactionEvent.ShowDetails, transaction)
        }
    )
    if (modificationAllowed) {
        if (transaction.isArchive) {
            add(
                MenuEntry(
                    label = R.string.menu_unpack,
                    command = "UNPACK_ARCHIVE",
                    icon = Icons.Filled.Unarchive
                ) {
                    onEvent(TransactionEvent.UnArchive, transaction)
                }
            )
            add(
                delete("DELETE_ARCHIVE") {
                    onEvent(TransactionEvent.Delete, transaction)
                }
            )
        } else {
            if (!transaction.isTrade) {
                add(
                    MenuEntry(
                        label = R.string.menu_clone_transaction,
                        command = "CLONE",
                        icon = Icons.Filled.ContentCopy
                    ) {
                        onEvent(TransactionEvent.Clone, transaction)
                    }
                )
                add(
                    MenuEntry(
                        label = R.string.menu_create_template_from_transaction,
                        command = "CREATE_TEMPLATE_FROM_TRANSACTION",
                        icon = IcActionTemplateAdd
                    ) { onEvent(TransactionEvent.CreateTemplate, transaction) }
                )
            }
            if (transaction.crStatus == CrStatus.VOID) {
                add(
                    MenuEntry(
                        label = R.string.menu_undelete_transaction,
                        command = "UNDELETE_TRANSACTION",
                        icon = Icons.Filled.RestoreFromTrash
                    ) {
                        onEvent(TransactionEvent.UnDelete, transaction)
                    }
                )
            } else {
                add(
                    edit("EDIT_TRANSACTION") {
                        onEvent(TransactionEvent.Edit, transaction)
                    }
                )
            }
            add(
                delete("DELETE_TRANSACTION") {
                    onEvent(TransactionEvent.Delete, transaction)
                }
            )
            add(
                select("SELECT_TRANSACTION") {
                    onEvent(TransactionEvent.Select, transaction)
                }
            )
            when {
                transaction.isSplit && !transaction.isPortfolio -> {
                    add(
                        MenuEntry(
                            label = R.string.menu_ungroup_split_transaction,
                            command = "UNGROUP_SPLIT",
                            icon = Icons.AutoMirrored.Filled.CallSplit
                        ) {
                            onEvent(TransactionEvent.Ungroup, transaction)
                        }
                    )
                }

                transaction.isTransfer -> {
                    add(
                        MenuEntry(
                            label = R.string.menu_unlink_transfer,
                            command = "UNLINK_TRANSFER",
                            icon = Icons.Filled.LinkOff
                        ) {
                            onEvent(TransactionEvent.Unlink, transaction)
                        }
                    )
                }

                else -> {
                    if (accountCount >= 2 && !transaction.isTrade) {
                        add(
                            MenuEntry(
                                label = R.string.menu_transform_to_transfer,
                                command = "TRANSFORM_TRANSFER",
                                icon = Icons.Filled.Link
                            ) {
                                onEvent(TransactionEvent.TransformToTransfer, transaction)
                            }
                        )
                    }
                }
            }
        }
    }
    if (!transaction.isTrade) {
        add(
            SubMenuEntry(
                label = R.string.filter,
                subMenu = buildList {
                    if (transaction.catId != null && !transaction.isSplit) {
                        if (transaction.categoryPath != null) {
                            add(
                                MenuEntry(
                                    label = UiText.StringValue(
                                        transaction.categoryPath
                                    ),
                                    command = "FILTER_FOR_CATEGORY"
                                ) {
                                    onEvent(TransactionEvent.AddFilterCategory, transaction)
                                }
                            )
                        } else {
                            report(
                                IllegalStateException(
                                    "Category path is null for ${transaction.id} / ${transaction.catId}"
                                )
                            )
                        }
                    }
                    if (transaction.party?.id != null) {
                        add(
                            MenuEntry(
                                label = UiText.StringValue(
                                    transaction.party.name
                                ),
                                command = "FILTER_FOR_PAYEE"
                            ) {
                                onEvent(TransactionEvent.AddFilterPayee, transaction)
                            }
                        )
                    }
                    if (transaction.methodId != null) {
                        val label =
                            transaction.methodLabel!!.translateIfPredefined(context)
                        add(
                            MenuEntry(
                                label = UiText.StringValue(
                                    label
                                ),
                                command = "FILTER_FOR_METHOD"
                            ) {
                                onEvent(TransactionEvent.AddFilterMethod, transaction)
                            }
                        )
                    }
                    if (transaction.tagList.isNotEmpty()) {
                        val label =
                            transaction.tagList.joinToString { it.label }
                        add(
                            MenuEntry(
                                label = UiText.StringValue(
                                    label
                                ),
                                command = "FILTER_FOR_METHOD"
                            ) {
                                onEvent(TransactionEvent.AddFilterTag, transaction)
                            }
                        )
                    }
                    add(
                        MenuEntry(
                            label = UiText.StringValue(
                                currencyFormatter.formatMoney(
                                    transaction.displayAmount
                                )
                            ),
                            command = "FILTER_FOR_AMOUNT"
                        ) {
                            onEvent(TransactionEvent.AddFilterAmount, transaction)
                        }
                    )
                    if (!transaction.comment.isNullOrEmpty()) {
                        add(
                            MenuEntry(
                                label = UiText.StringValue(
                                    transaction.comment
                                ),
                                command = "FILTER_FOR_AMOUNT"
                            ) {
                                onEvent(TransactionEvent.AddFilterComment, transaction)
                            }
                        )
                    }
                },
                icon = Icons.Filled.Search
            )
        )
    }
}

@Preview(locale = "ar")
@Composable
private fun RowRTL() {
    Column {
        Row {
            Text("1")
            Text("2")
            Text("3")
        }
        FlowRow {
            Text("1")
            Text("2")
            Text("3")
        }
    }
}

@Preview(locale = "ar")
@Composable
private fun Header() {
    val amount = Money(CurrencyUnit.DebugInstance, 1234)
    val headerRow = HeaderRow(
        2022, 11, amount, amount, amount, amount, amount, amount, LocalDate.now()
    )
    HeaderRenderer(
        account = PageAccount(
            id = 1,
            currencyUnit = CurrencyUnit.DebugInstance,
            openingBalance = 1234,
            label = "ar"
        ),
        headerId = 2022001,
        headerRow = headerRow,
        dateInfo = DateInfo.EMPTY,
        budget = null,
        isExpanded = true,
        toggle = { },
        onBudgetClick = { _, _ -> },
        showSumDetails = true,
        showOnlyDelta = false
    )
}

@Preview(name = "Tablet", device = "spec:width=1280dp,height=800dp,dpi=240", locale = "en")
@Composable
private fun HeaderWithBudgetProgress() {
    val amount = Money(CurrencyUnit.DebugInstance, 1234)
    val headerRow = HeaderRow(
        2022, 11, amount, amount, amount, amount, amount, amount, LocalDate.now()
    )
    HeaderRenderer(
        account = PageAccount(
            id = 1,
            currencyUnit = CurrencyUnit.DebugInstance,
            openingBalance = 1234,
            label = "ar"
        ),
        headerId = 2022001,
        headerRow = headerRow,
        dateInfo = DateInfo.EMPTY,
        budget = 1L to 75L,
        isExpanded = true,
        toggle = { },
        onBudgetClick = { _, _ -> },
        showSumDetails = true,
        showOnlyDelta = false
    )
}
