package org.totschnig.myexpenses.compose

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import org.totschnig.myexpenses.BuildConfig
import org.totschnig.myexpenses.model.Money

val amountProperty = SemanticsPropertyKey<Long>("amount")

val headerProperty = SemanticsPropertyKey<Int>("header")

fun Modifier.amountSemantics(money: Money) = amountSemantics(money.amountMinor)

fun Modifier.amountSemantics(amount: Long) = if (BuildConfig.DEBUG) {
    semantics { set(amountProperty, amount) }
} else {
    this
}

fun Modifier.headerSemantics(headerId: Int) = if (BuildConfig.DEBUG) {
    semantics(mergeDescendants = true) { set(headerProperty, headerId) }
} else {
    this
}
