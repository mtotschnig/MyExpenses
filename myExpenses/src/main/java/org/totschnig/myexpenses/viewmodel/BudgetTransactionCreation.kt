package org.totschnig.myexpenses.viewmodel

import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.totschnig.myexpenses.db2.loadAccount
import org.totschnig.myexpenses.model.Grouping
import org.totschnig.myexpenses.provider.PORTFOLIO_NONE
import org.totschnig.myexpenses.provider.filter.asSet
import org.totschnig.myexpenses.util.GroupingNavigator
import org.totschnig.myexpenses.viewmodel.data.Budget
import org.totschnig.myexpenses.viewmodel.data.Category

/**
 * Whether a new transaction for [category] would count towards the period of [budget] that is shown.
 */
suspend fun BudgetViewModel2.canCreateTransaction(budget: Budget, category: Category): Boolean =
    category.level != 0 &&
        category.id > 0L &&
        budget.accountId > 0L &&
        whereFilter.value.asSet.isEmpty() &&
        isCurrentPeriod(budget) &&
        acceptsTransactions(budget.accountId)

private suspend fun BudgetViewModel2.acceptsTransactions(accountId: Long): Boolean =
    withContext(coroutineDispatcher) {
        repository.loadAccount(accountId)?.let { account ->
            !account.isSealed &&
                account.portfolioRole == PORTFOLIO_NONE &&
                account.parentId == null
        } == true
    }

private suspend fun BudgetViewModel2.isCurrentPeriod(budget: Budget): Boolean {
    val groupingInfo = groupingInfo ?: return false
    return if (groupingInfo.grouping == Grouping.NONE) {
        val today = LocalDate.now()
        val start = budget.start
        val end = budget.end
        start != null && end != null && !today.isBefore(start) && !today.isAfter(end)
    } else {
        val current = GroupingNavigator.current(groupingInfo.grouping, dateInfo.first())
        groupingInfo.year == current.year &&
            (groupingInfo.grouping == Grouping.YEAR || groupingInfo.second == current.second)
    }
}
