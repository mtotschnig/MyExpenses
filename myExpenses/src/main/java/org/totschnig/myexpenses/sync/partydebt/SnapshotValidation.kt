package org.totschnig.myexpenses.sync.partydebt

import org.totschnig.myexpenses.sync.SequenceNumber

internal val SharedParty.key get() = RecordKey(RecordKind.PARTY, uuid)
internal val SharedDebt.key get() = RecordKey(RecordKind.DEBT, uuid)
internal val PaymentLink.key get() = RecordKey(RecordKind.LINK, transactionUuid, accountUuid)
internal val Tombstone.key
    get() = RecordKey(kind, requireNotNull(uuid ?: transactionUuid), accountUuid)

private const val MAX_PRECISION = 8
private const val MILLIS_PER_SECOND = 1000L
private const val LAST_SEQUENCE = 100
private val uuidPattern = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
private val sequencePattern = Regex("[0-9]{1,10}_[0-9]{1,3}")

private fun String.checkUuid() {
    require(uuidPattern.matches(this))
}

internal fun AccountDependency.number(): SequenceNumber {
    require(sequencePattern.matches(sequence))
    val shard = requireNotNull(sequence.substringBefore('_').toIntOrNull())
    val parsed = SequenceNumber(shard, sequence.substringAfter('_').toInt())
    require(parsed.shard >= 0 && parsed.number in 1..LAST_SEQUENCE && parsed.toString() == sequence)
    return parsed
}

internal fun PartyDebtSnapshot.validate() {
    if (version != 1) throw UnsupportedSnapshotVersion()
    documentUuid.checkUuid()
    require(revision > 0)
    val ids = mutableSetOf<RecordKey>()
    val streams = mutableSetOf<String>()
    accounts.forEach {
        it.accountUuid.checkUuid()
        require(it.generation in 0..revision)
        require(streams.add(it.accountUuid))
        it.number()
    }
    val parents = parties.associate { it.uuid to it.parentUuid }
    parties.forEach {
        it.uuid.checkUuid()
        require(ids.add(it.key) && it.name.isNotBlank())
        // The native hierarchy trigger flattens groups to a single level.
        it.parentUuid?.let { parent -> require(parent in parents && parents[parent] == null) }
    }
    val scales = mutableMapOf<String, Int>()
    debts.forEach {
        it.uuid.checkUuid()
        require(ids.add(it.key) && it.partyUuid in parents)
        require(it.date in Long.MIN_VALUE / MILLIS_PER_SECOND..Long.MAX_VALUE / MILLIS_PER_SECOND)
        scales.checkScale(it.currency, it.fractionDigits)
        it.equivalent?.let { money -> scales.checkScale(money.currency, money.fractionDigits) }
    }
    val owners = debts.associateBy { it.uuid }
    links.forEach {
        it.transactionUuid.checkUuid()
        require(ids.add(it.key) && it.accountUuid in streams)
        it.checkReferences(parents.keys, owners)
    }
    tombstones.forEach {
        it.checkDeletion(revision, streams)
        require(ids.add(it.key))
    }
    mergeTargets(parents.keys)
}

private fun MutableMap<String, Int>.checkScale(code: String, digits: Int) {
    require(code.isNotBlank() && code == code.trim().uppercase() && digits in 0..MAX_PRECISION)
    require(getOrPut(code) { digits } == digits)
}

private fun PaymentLink.checkReferences(parties: Set<String>, debts: Map<String, SharedDebt>) {
    require(partyUuid != Reference.Unmanaged || debtUuid != Reference.Unmanaged)
    if (partyUuid is Reference.Set) require(partyUuid.uuid in parties)
    val debt = if (debtUuid is Reference.Set) requireNotNull(debts[debtUuid.uuid]) else null
    if (deduction != null) {
        require(debt != null && deduction.currency == debt.currency)
        require(deduction.fractionDigits == debt.fractionDigits)
    }
}

private fun Tombstone.checkDeletion(current: Long, streams: Set<String>) {
    require(revision in 1..current)
    when (kind) {
        RecordKind.LINK -> {
            require(uuid == null && accountUuid in streams)
            requireNotNull(transactionUuid).checkUuid()
        }

        else -> {
            require(accountUuid == null && transactionUuid == null)
            requireNotNull(uuid).checkUuid()
        }
    }
    if (mergedIntoUuid != null) require(kind == RecordKind.PARTY)
}

// Resolve historical party merges iteratively. A survivor can itself be merged or deleted.
internal fun PartyDebtSnapshot.mergeTargets(
    live: Set<String> = parties.mapTo(mutableSetOf()) { it.uuid }
): Map<String, String> {
    val deleted = tombstones.filter { it.kind == RecordKind.PARTY }.associateBy { it.uuid }
    val resolved = mutableMapOf<String, String>()
    for (start in deleted.values) {
        val path = mutableSetOf<String>()
        var id = requireNotNull(start.uuid)
        while (id !in resolved) {
            val next = deleted[id]?.mergedIntoUuid ?: break
            require(path.add(id))
            id = next
        }
        require(id in live || id in deleted)
        path.forEach { resolved[it] = resolved[id] ?: id }
    }
    return resolved
}
