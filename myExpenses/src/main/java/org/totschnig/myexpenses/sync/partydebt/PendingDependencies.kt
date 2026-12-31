package org.totschnig.myexpenses.sync.partydebt

import org.totschnig.myexpenses.sync.SequenceNumber

internal data class PendingDependencies(
    val accounts: Set<String>,
    val links: Set<RecordKey>,
    val debts: Set<String>
)

// Inspect a validated snapshot without dropping unresolved links or publishing a partial balance.
// The provider must verify the committed transaction and native deduction even for newer streams.
internal fun PartyDebtSnapshot.pendingDependencies(
    sequences: Map<String, SequenceNumber>,
    scales: Map<String, Int>,
    homeCurrency: String,
    verified: (PaymentLink) -> Boolean
): PendingDependencies {
    val waiting = mutableSetOf<String>()
    for (account in accounts) {
        val current = sequences[account.accountUuid]
        if (current == null || SequenceNumber.max(current, account.number()) != current) {
            waiting.add(account.accountUuid)
        }
    }
    val unresolved = mutableSetOf<RecordKey>()
    val incomplete = mutableSetOf<String>()
    debts.filterNot { it.compatible(scales, homeCurrency) }.mapTo(incomplete) { it.uuid }
    for (link in links) {
        val foreign = link.deduction != null && link.deduction.currency != homeCurrency
        if (link.accountUuid in waiting || foreign || !verified(link)) {
            unresolved.add(link.key)
            if (link.debtUuid is Reference.Set) incomplete.add(link.debtUuid.uuid)
        }
    }
    return PendingDependencies(waiting, unresolved, incomplete)
}

private fun SharedDebt.compatible(scales: Map<String, Int>, homeCurrency: String): Boolean {
    val compatibleOpening = equivalent?.let {
        it.currency == homeCurrency && scales[homeCurrency] == it.fractionDigits
    } ?: true
    return coverage == Coverage.COMPLETE && scales[currency] == fractionDigits && compatibleOpening
}
