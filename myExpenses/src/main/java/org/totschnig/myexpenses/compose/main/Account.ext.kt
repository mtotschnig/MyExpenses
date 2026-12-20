package org.totschnig.myexpenses.compose.main

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.ChangeHistory
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Functions
import kotlin.math.absoluteValue
import kotlin.math.sign
import myiconpack.Equal
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.model.BalanceType
import org.totschnig.myexpenses.viewmodel.data.AggregateAccount
import org.totschnig.myexpenses.viewmodel.data.BaseAccount
import org.totschnig.myexpenses.viewmodel.data.FullAccount

val BaseAccount.validatedBalanceType
    get() = balanceType.takeIf {
        when (it) {
            BalanceType.CURRENT -> true

            BalanceType.DELTA -> (this as? FullAccount)?.criterion != null

            BalanceType.TOTAL -> (total ?: equivalentTotal) != null

            BalanceType.CLEARED, BalanceType.RECONCILED ->
                this is FullAccount &&
                    type.supportsReconciliation

            BalanceType.VALUATION -> this is FullAccount && isPortfolio
        }
    } ?: BalanceType.CURRENT

val BaseAccount.balanceForType: Long
    get() {
        val type = validatedBalanceType
        return when (this) {
            is FullAccount -> when (type) {
                BalanceType.CURRENT -> currentBalance
                BalanceType.TOTAL -> total!!
                BalanceType.CLEARED -> clearedTotal
                BalanceType.RECONCILED -> reconciledTotal
                BalanceType.DELTA -> delta
                BalanceType.VALUATION -> effectiveBalance
            }

            is AggregateAccount -> when (type) {
                BalanceType.CURRENT -> currentBalance ?: equivalentCurrentBalance

                BalanceType.TOTAL -> total ?: equivalentTotal!!

                else -> throw IllegalStateException(
                    "Unsupported balance type for aggregate account: $type"
                )
            }
        }
    }

fun BaseAccount.getBalanceContentDescription(type: BalanceType): Int = when (type) {
    BalanceType.CURRENT -> R.string.current_balance
    BalanceType.TOTAL -> R.string.menu_aggregates
    BalanceType.CLEARED -> R.string.total_cleared
    BalanceType.RECONCILED -> R.string.total_reconciled
    BalanceType.DELTA -> (this as FullAccount).deltaLabel
    BalanceType.VALUATION -> R.string.total_value
}

val FullAccount.delta: Long
    get() = currentBalance - criterion!!

val FullAccount.deltaLabel: Int
    get() {
        require(criterion != null)
        val isSavingGoal = criterion.sign > 0
        val hasReached = criterion.sign == currentBalance.sign &&
            currentBalance.absoluteValue >= criterion.absoluteValue
        return when {
            hasReached -> R.string.overage
            isSavingGoal -> R.string.saving_goal_short_fall
            else -> R.string.credit_limit_available_credit
        }
    }

val BalanceType.icon
    get() = when (this) {
        BalanceType.CURRENT -> Equal
        BalanceType.TOTAL -> Icons.Default.Functions
        BalanceType.CLEARED -> Icons.Default.Check
        BalanceType.RECONCILED -> Icons.Default.DoneAll
        BalanceType.DELTA -> Icons.Default.ChangeHistory
        BalanceType.VALUATION -> Icons.AutoMirrored.Default.TrendingUp
    }
