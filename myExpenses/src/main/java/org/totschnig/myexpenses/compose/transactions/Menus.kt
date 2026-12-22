package org.totschnig.myexpenses.compose.transactions

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.CheckableMenuEntry
import org.totschnig.myexpenses.compose.Menu
import org.totschnig.myexpenses.compose.MenuEntry
import org.totschnig.myexpenses.compose.OverFlowMenu
import org.totschnig.myexpenses.compose.SubMenuEntry
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.compose.TooltipIconMenu
import org.totschnig.myexpenses.compose.UiText
import org.totschnig.myexpenses.compose.main.AppEvent
import org.totschnig.myexpenses.compose.main.AppEventHandler
import org.totschnig.myexpenses.dialog.MenuItem
import org.totschnig.myexpenses.model.AccountGroupingKey
import org.totschnig.myexpenses.model.CrStatus
import org.totschnig.myexpenses.model.Grouping
import org.totschnig.myexpenses.model.sort.TransactionSort
import org.totschnig.myexpenses.provider.KEY_DATE
import org.totschnig.myexpenses.viewmodel.MyExpensesViewModel
import org.totschnig.myexpenses.viewmodel.data.BaseAccount
import org.totschnig.myexpenses.viewmodel.data.FullAccount

@Composable
fun AccountFilterMenu(
    activeFilter: AccountGroupingKey?,
    availableFilters: List<AccountGroupingKey>,
    onFilterChange: (AccountGroupingKey?) -> Unit
) {
    val context = LocalContext.current

    TooltipIconMenu(
        tooltip = stringResource(R.string.filter),
        imageVector = Icons.Default.FilterAlt,
        menu = listOf(
            CheckableMenuEntry(
                label = UiText.StringResource(R.string.show_all),
                isChecked = activeFilter == null,
                command = "RESET_FILTER",
                isRadio = true
            ) { onFilterChange(null) }
        ) + availableFilters.map { filter ->
            CheckableMenuEntry(
                label = UiText.StringValue(filter.title(context)),
                isChecked = activeFilter == filter,
                command = "CHANGE_FILTER",
                isRadio = true
            ) { onFilterChange(filter) }
        }
    )
}

@Composable
private fun viewOptions(currentAccount: BaseAccount, onEvent: AppEventHandler) =
    listOfNotNull(
        SubMenuEntry(
            label = R.string.display_options_sort_list_by,
            subMenu = TransactionSort.entries.map {
                CheckableMenuEntry(
                    label = UiText.StringValue(
                        "${stringResource(it.label)} / ${
                            stringResource(
                                it.sortDirection.label
                            )
                        }"
                    ),
                    isChecked =
                        currentAccount.sortDirection == it.sortDirection &&
                            currentAccount.sortBy == it.column,
                    isRadio = true
                ) { onEvent(AppEvent.SetTransactionSort(it)) }
            },
            icon = Icons.Default.SortByAlpha
        ),
        if ((currentAccount as? FullAccount)?.isPortfolio != true &&
            currentAccount.sortBy == KEY_DATE
        ) {
            SubMenuEntry(
                label = R.string.menu_grouping,
                subMenu = Grouping.entries.map { grouping ->
                    CheckableMenuEntry(
                        label = UiText.StringResource(grouping.label),
                        isChecked = grouping == currentAccount.grouping,
                        isRadio = true
                    ) { onEvent(AppEvent.SetTransactionGrouping(grouping)) }
                },
                icon = Icons.Default.DateRange
            )
        } else {
            null
        }
    )

@Composable
fun ViewOptionsMenu(
    currentAccount: BaseAccount,
    onEvent: AppEventHandler
) {
    TooltipIconMenu(
        imageVector = Icons.Default.Tune,
        tooltip = stringResource(R.string.options),
        menu = viewOptions(currentAccount, onEvent)
    )
}

@Composable
fun ActionMenu(
    currentAccount: BaseAccount,
    items: List<MenuItem>,
    onEvent: AppEventHandler,
    isChecked: @Composable (MenuItem) -> Boolean
) {
    if (items.isNotEmpty()) {
        OverFlowMenu(
            testTag = TestTags.Transactions.OVERFLOW_MENU,
            menu = items
                .map {
                    when {
                        it == MenuItem.Tune -> SubMenuEntry(
                            label = UiText.StringValue(it.getLabel(LocalContext.current)),
                            icon = { it.painter },
                            subMenu = viewOptions(currentAccount, onEvent),
                            command = it.testTag
                        )

                        it.isCheckable -> {
                            val isChecked = isChecked(it)
                            CheckableMenuEntry(
                                label = UiText.StringValue(it.getLabel(LocalContext.current)),
                                isChecked = isChecked,
                                command = it.testTag
                            ) {
                                onEvent(AppEvent.MenuItemClicked(it.id, !isChecked))
                            }
                        }

                        else -> MenuEntry(
                            label = UiText.StringValue(it.getLabel(LocalContext.current)),
                            icon = { it.painter },
                            command = it.testTag
                        ) { onEvent(AppEvent.MenuItemClicked(it.id)) }
                    }
                }
        )
    }
}

enum class SelectionAction(
    @param:StringRes val label: Int,
    val icon: ImageVector? = null
) {
    LinkTransfer(R.string.menu_create_transfer, Icons.Filled.Link),
    Delete(R.string.menu_delete, Icons.Filled.Delete),
    MapTag(R.string.menu_tag, Icons.AutoMirrored.Outlined.Label),
    Split(R.string.menu_split_transaction, Icons.AutoMirrored.Filled.CallSplit),
    UnDelete(R.string.menu_undelete_transaction, Icons.Filled.RestoreFromTrash),
    RemapCategory(R.string.category),
    RemapPayee(R.string.payer_or_payee),
    RemapMethod(R.string.method),
    RemapAccount(R.string.account),
    RemapDate(R.string.date),
    RemapAmount(R.string.amount),
    MarkCleared(R.string.mark_as_cleared, Icons.Filled.Check),
    MarkUnreconciled(R.string.mark_as_unreconciled, Icons.AutoMirrored.Filled.Undo),
    SelectAll(android.R.string.selectAll, Icons.Filled.SelectAll);

    val testTag: String
        get() = name

    fun toMenuEntry(onAction: (SelectionAction) -> Unit) = MenuEntry(
        label = label,
        command = testTag,
        icon = icon
    ) { onAction(this) }

    companion object {
        const val REMAP_TEST_TAG = "Remap"
    }
}

fun selectionMenu(
    selectionState: List<MyExpensesViewModel.SelectionInfo>,
    currentAccount: BaseAccount,
    accountCount: Int,
    canLinkSelection: () -> Boolean,
    onAction: (SelectionAction) -> Unit
): Menu = buildList {
    val hasSplit = selectionState.any { it.isSplit }
    val hasVoid = selectionState.any { it.crStatus == CrStatus.VOID }

    if (canLinkSelection()) add(SelectionAction.LinkTransfer.toMenuEntry(onAction))
    add(SelectionAction.Delete.toMenuEntry(onAction))
    add(SelectionAction.MapTag.toMenuEntry(onAction))
    if (!hasSplit && !hasVoid) add(SelectionAction.Split.toMenuEntry(onAction))
    if (hasVoid) add(SelectionAction.UnDelete.toMenuEntry(onAction))
    add(remapSubMenu(selectionState, currentAccount, accountCount, onAction))
    addAll(crStatusMenuEntries(selectionState, currentAccount, onAction))
    add(SelectionAction.SelectAll.toMenuEntry(onAction))
}

private fun remapSubMenu(
    selectionState: List<MyExpensesViewModel.SelectionInfo>,
    currentAccount: BaseAccount,
    accountCount: Int,
    onAction: (SelectionAction) -> Unit
): SubMenuEntry {
    val hasTransfer = selectionState.any { it.isTransfer }
    val hasSplit = selectionState.any { it.isSplit }
    val hasTrade = selectionState.any { it.isPortfolio }
    val entries = buildList {
        if (!hasSplit) add(SelectionAction.RemapCategory.toMenuEntry(onAction))
        if (!hasTransfer && !hasTrade) {
            add(SelectionAction.RemapPayee.toMenuEntry(onAction))
            add(SelectionAction.RemapMethod.toMenuEntry(onAction))
        }
        if (accountCount > 1 && !hasTrade) add(SelectionAction.RemapAccount.toMenuEntry(onAction))
        add(SelectionAction.RemapDate.toMenuEntry(onAction))
        if (selectionState.canRemapAmount(currentAccount, hasSplit, hasTrade, hasTransfer)) {
            add(SelectionAction.RemapAmount.toMenuEntry(onAction))
        }
    }
    return SubMenuEntry(
        label = R.string.menu_remap,
        subMenu = entries,
        command = SelectionAction.REMAP_TEST_TAG,
        icon = Icons.AutoMirrored.Filled.Redo
    )
}

private fun List<MyExpensesViewModel.SelectionInfo>.canRemapAmount(
    currentAccount: BaseAccount,
    hasSplit: Boolean,
    hasTrade: Boolean,
    hasTransfer: Boolean
): Boolean {
    if (hasSplit || hasTrade) return false
    val hasPositive = any { it.amount.amountMinor > 0 }
    val hasNegative = any { it.amount.amountMinor < 0 }
    return !(hasPositive && hasNegative) &&
        map { it.currency }.distinct().size == 1 &&
        (
            !hasTransfer || (
                !currentAccount.isAggregate &&
                    all {
                        !it.isTransfer ||
                            (it.isSameCurrency && it.isTransferPeerRemappable)
                    }
                )
            )
}

private fun crStatusMenuEntries(
    selectionState: List<MyExpensesViewModel.SelectionInfo>,
    currentAccount: BaseAccount,
    onAction: (SelectionAction) -> Unit
): List<MenuEntry> {
    val canReconcile = (currentAccount as? FullAccount)?.let {
        it.reconciliationAvailable && !it.isPortfolio
    } == true
    val hasNonToggleable = selectionState.any {
        it.crStatus == CrStatus.RECONCILED || it.crStatus == CrStatus.VOID
    }
    if (!canReconcile || hasNonToggleable) return emptyList()
    return buildList {
        if (selectionState.any { it.crStatus == CrStatus.UNRECONCILED }) {
            add(SelectionAction.MarkCleared.toMenuEntry(onAction))
        }
        if (selectionState.any { it.crStatus == CrStatus.CLEARED }) {
            add(SelectionAction.MarkUnreconciled.toMenuEntry(onAction))
        }
    }
}
