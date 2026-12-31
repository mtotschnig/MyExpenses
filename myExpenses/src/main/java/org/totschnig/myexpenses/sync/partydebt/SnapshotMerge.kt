package org.totschnig.myexpenses.sync.partydebt

import org.totschnig.myexpenses.sync.SequenceNumber

internal enum class ConflictReason {
    MISSING_DOCUMENT,
    REPLACED_DOCUMENT,
    STALE_REVISION,
    LOST_HISTORY,
    AMBIGUOUS_IDENTITY,
    COMPETING_EDIT,
    EDIT_AFTER_DELETE,
    CURRENCY_CHANGE,
    OWNER_CHANGE,
    INCOMPATIBLE_REFERENCES
}

internal class SnapshotConflict(
    val reason: ConflictReason,
    val key: RecordKey? = null
) : IllegalArgumentException(reason.name)

private fun conflict(reason: ConflictReason, key: RecordKey? = null): Nothing =
    throw SnapshotConflict(reason, key)

internal data class ReconciledSnapshot(val snapshot: PartyDebtSnapshot, val needsWrite: Boolean)

/**
 * Local is a full projection of the acknowledged snapshot plus selected edits, at the base
 * revision. New local markers use that revision until we allocate the next remote revision.
 * On concurrent creation the successful creator owns the document ID. A missing established
 * document always requires recovery. Callers must only acknowledge after successful storage.
 */
internal fun reconcile(
    base: PartyDebtSnapshot?,
    local: PartyDebtSnapshot,
    remote: PartyDebtSnapshot?
): ReconciledSnapshot {
    base?.validate()
    local.validate()
    remote?.validate()
    if (base != null) {
        if (remote == null) conflict(ConflictReason.MISSING_DOCUMENT)
        checkHistory(base, local, remote)
    } else {
        require(local.revision == 1L)
    }
    if (remote == null) return ReconciledSnapshot(local.canonical(), true)
    val candidate = SnapshotMerge(base, local, remote).combine()
    return prepareWrite(candidate, remote)
}

private fun prepareWrite(
    candidate: PartyDebtSnapshot,
    remote: PartyDebtSnapshot
): ReconciledSnapshot {
    if (candidate == remote.canonical()) return ReconciledSnapshot(candidate, false)
    if (remote.revision == Long.MAX_VALUE) conflict(ConflictReason.STALE_REVISION)
    val revision = remote.revision + 1
    val existing = remote.tombstones.mapTo(mutableSetOf()) { it.key }
    val result = candidate.copy(
        revision = revision,
        tombstones = candidate.tombstones.map {
            if (it.key in existing) it else it.copy(revision = revision)
        }
    )
    try {
        result.validate()
    } catch (_: IllegalArgumentException) {
        conflict(ConflictReason.INCOMPATIBLE_REFERENCES)
    }
    return ReconciledSnapshot(result, true)
}

private fun checkHistory(
    base: PartyDebtSnapshot,
    local: PartyDebtSnapshot,
    remote: PartyDebtSnapshot
) {
    if (local.documentUuid != base.documentUuid || remote.documentUuid != base.documentUuid) {
        conflict(ConflictReason.REPLACED_DOCUMENT)
    }
    val changed = remote.revision == base.revision && remote.canonical() != base.canonical()
    if (local.revision != base.revision || remote.revision < base.revision || changed) {
        conflict(ConflictReason.STALE_REVISION)
    }
    val old = base.tombstones.associateBy { it.key }
    for (snapshot in listOf(local, remote)) {
        val retained = snapshot.tombstones.associateBy { it.key }
        old.forEach { (key, marker) ->
            if (retained[key] != marker) conflict(ConflictReason.LOST_HISTORY, key)
        }
        checkStreams(base, snapshot)
        checkEdits(base, snapshot)
    }
    for (marker in remote.tombstones) {
        if (marker.key !in old && marker.revision <= base.revision) {
            conflict(ConflictReason.STALE_REVISION, marker.key)
        }
    }
}

private fun checkStreams(base: PartyDebtSnapshot, snapshot: PartyDebtSnapshot) {
    val streams = snapshot.accounts.associateBy { it.accountUuid }
    for (stream in base.accounts) {
        val current = streams[stream.accountUuid]?.number()
        if (current == null || SequenceNumber.max(current, stream.number()) != current) {
            conflict(ConflictReason.LOST_HISTORY)
        }
    }
}

private fun checkEdits(base: PartyDebtSnapshot, snapshot: PartyDebtSnapshot) {
    val debts = base.debts.associateBy { it.uuid }
    val targets = snapshot.mergeTargets()
    for (debt in snapshot.debts) {
        val before = debts[debt.uuid] ?: continue
        if (debt.currency != before.currency || debt.fractionDigits != before.fractionDigits) {
            conflict(ConflictReason.CURRENCY_CHANGE, debt.key)
        }
        if (debt.partyUuid != before.partyUuid && targets[before.partyUuid] != debt.partyUuid) {
            conflict(ConflictReason.OWNER_CHANGE, debt.key)
        }
    }
    val links = base.links.associateBy { it.key }
    for (link in snapshot.links) {
        val before = links[link.key] ?: continue
        if (link.omitsReference(before)) {
            conflict(ConflictReason.LOST_HISTORY, link.key)
        }
    }
}

private fun PaymentLink.omitsReference(before: PaymentLink) =
    (partyUuid == Reference.Unmanaged && before.partyUuid != Reference.Unmanaged) ||
        (debtUuid == Reference.Unmanaged && before.debtUuid != Reference.Unmanaged)

private class SnapshotMerge(
    private val base: PartyDebtSnapshot?,
    private val local: PartyDebtSnapshot,
    private val remote: PartyDebtSnapshot
) {
    private val deleted = remote.tombstones.associateBy { it.key }.toMutableMap()

    fun combine(): PartyDebtSnapshot {
        for (marker in local.tombstones) {
            val other = deleted.getOrPut(marker.key) { marker }
            if (other.mergedIntoUuid != marker.mergedIntoUuid) {
                conflict(ConflictReason.COMPETING_EDIT, marker.key)
            }
        }
        checkIdentities(local.parties, remote.parties, SharedParty::key) {
            it.name.trim().lowercase()
        }
        checkIdentities(local.debts, remote.debts, SharedDebt::key) {
            Triple(it.partyUuid, it.label.trim().lowercase(), it.date)
        }
        return remote.copy(
            accounts = mergeAccounts(),
            parties = records(SharedParty::key, { it.parties }, ::mergeParty),
            debts = records(SharedDebt::key, { it.debts }, ::mergeDebt),
            links = records(PaymentLink::key, { it.links }, ::mergeLink),
            tombstones = deleted.values.toList()
        ).canonical()
    }

    private fun mergeAccounts(): List<AccountDependency> {
        val streams = remote.accounts.associateBy { it.accountUuid }.toMutableMap()
        for (account in local.accounts) {
            val previous = streams[account.accountUuid]?.number()
            if (previous == null || SequenceNumber.max(previous, account.number()) != previous) {
                streams[account.accountUuid] = account
            }
        }
        return streams.values.toList()
    }

    // Independently migrated records may have different UUIDs. Never coalesce by display text.
    private fun <T, K> checkIdentities(
        mine: List<T>,
        theirs: List<T>,
        keyOf: (T) -> RecordKey,
        identity: (T) -> K
    ) {
        val myKeys = mine.mapTo(mutableSetOf(), keyOf)
        val theirKeys = theirs.mapTo(mutableSetOf(), keyOf)
        val incoming = theirs.filter { keyOf(it) !in myKeys }.mapTo(mutableSetOf(), identity)
        for (record in mine) {
            if (keyOf(record) !in theirKeys && identity(record) in incoming) {
                conflict(ConflictReason.AMBIGUOUS_IDENTITY, keyOf(record))
            }
        }
    }

    private fun <T : Any> records(
        keyOf: (T) -> RecordKey,
        select: (PartyDebtSnapshot) -> List<T>,
        merge: (T, T, T) -> T
    ): List<T> {
        val original = base?.let(select).orEmpty().associateBy(keyOf)
        val mine = select(local).associateBy(keyOf)
        val theirs = select(remote).associateBy(keyOf)
        return (original.keys + mine.keys + theirs.keys).mapNotNull { key ->
            val before = original[key]
            val left = mine[key]
            val right = theirs[key]
            when {
                key in deleted -> {
                    checkDeletion(key, before, left, right)
                    null
                }

                before != null && (left == null || right == null) ->
                    conflict(ConflictReason.LOST_HISTORY, key)

                left == right || before == right -> left

                before == left -> right

                before == null -> conflict(ConflictReason.COMPETING_EDIT, key)

                else -> merge(before, requireNotNull(left), requireNotNull(right))
            }
        }
    }

    private fun <T> checkDeletion(key: RecordKey, before: T?, left: T?, right: T?) {
        val edited = left != null && left != before
        if (edited || (right != null && right != before)) {
            conflict(ConflictReason.EDIT_AFTER_DELETE, key)
        }
    }
}

private fun <T> RecordKey.field(base: T, local: T, remote: T): T = when {
    local == remote || remote == base -> local
    local == base -> remote
    else -> conflict(ConflictReason.COMPETING_EDIT, this)
}

private fun mergeParty(
    base: SharedParty,
    local: SharedParty,
    remote: SharedParty
) = with(base.key) {
    base.copy(
        name = field(base.name, local.name, remote.name),
        shortName = field(base.shortName, local.shortName, remote.shortName),
        parentUuid = field(base.parentUuid, local.parentUuid, remote.parentUuid)
    )
}

private fun mergeDebt(base: SharedDebt, local: SharedDebt, remote: SharedDebt) = with(base.key) {
    // An opening and its converted equivalent must describe the same edit.
    val opening = field(
        base.amount to base.equivalent,
        local.amount to local.equivalent,
        remote.amount to remote.equivalent
    )
    base.copy(
        partyUuid = field(base.partyUuid, local.partyUuid, remote.partyUuid),
        label = field(base.label, local.label, remote.label),
        description = field(base.description, local.description, remote.description),
        date = field(base.date, local.date, remote.date),
        amount = opening.first,
        equivalent = opening.second,
        sealed = field(base.sealed, local.sealed, remote.sealed),
        coverage = field(base.coverage, local.coverage, remote.coverage)
    )
}

private fun mergeLink(base: PaymentLink, local: PaymentLink, remote: PaymentLink) = with(base.key) {
    val payment = field(
        base.debtUuid to base.deduction,
        local.debtUuid to local.deduction,
        remote.debtUuid to remote.deduction
    )
    base.copy(
        partyUuid = field(base.partyUuid, local.partyUuid, remote.partyUuid),
        debtUuid = payment.first,
        deduction = payment.second
    )
}
