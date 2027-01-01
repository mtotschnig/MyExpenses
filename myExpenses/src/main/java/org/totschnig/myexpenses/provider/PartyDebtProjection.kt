package org.totschnig.myexpenses.provider

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.transaction
import java.util.UUID
import org.totschnig.myexpenses.model.CurrencyContext
import org.totschnig.myexpenses.sync.SequenceNumber
import org.totschnig.myexpenses.sync.partydebt.AccountDependency
import org.totschnig.myexpenses.sync.partydebt.Coverage
import org.totschnig.myexpenses.sync.partydebt.PartyDebtSnapshot
import org.totschnig.myexpenses.sync.partydebt.PaymentLink
import org.totschnig.myexpenses.sync.partydebt.RecordKey
import org.totschnig.myexpenses.sync.partydebt.RecordKind
import org.totschnig.myexpenses.sync.partydebt.Reference
import org.totschnig.myexpenses.sync.partydebt.SharedAmount
import org.totschnig.myexpenses.sync.partydebt.SharedDebt
import org.totschnig.myexpenses.sync.partydebt.SharedParty
import org.totschnig.myexpenses.sync.partydebt.Tombstone
import org.totschnig.myexpenses.sync.partydebt.key
import org.totschnig.myexpenses.sync.partydebt.number
import org.totschnig.myexpenses.sync.partydebt.validate

internal class PartyDebtProjection(
    val state: PartyDebtState,
    val currencies: CurrencyContext,
    private val dynamicRatesExpression: String,
    val streams: Map<String, SequenceNumber>
) {
    val db: SupportSQLiteDatabase get() = state.db
    val home = currencies.homeCurrencyString

    fun prepare(through: Long): PartyDebtPlan = db.transaction {
        check(state.watermark() == through && through >= 0)
        val base = state.base()
        val previous = base ?: PartyDebtSnapshot(
            1,
            UUID.randomUUID().toString(),
            1,
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList()
        )
        val changes = state.journal.pending()
        val parties = parties(state.scope("party") + previous.parties.map { it.uuid })
        val debts = debts(previous, changes)
        val projection = PaymentProjection(this@PartyDebtProjection, previous, parties, debts)
        val local = projection.snapshot(changes).canonical()
        local.validate()
        PartyDebtPlan(base, local, through)
    }

    private fun parties(ids: Set<String>) = db.query(
        """SELECT p.party_uuid, p.name, p.short_name, parent.party_uuid AS parent_uuid
            FROM payee p LEFT JOIN payee parent ON p.parent_id=parent._id WHERE p._id>0"""
    ).use { cursor ->
        cursor.asSequence.filter { it.getString(KEY_PARTY_UUID) in ids }.map {
            SharedParty(
                it.getString(KEY_PARTY_UUID),
                it.getString(KEY_PAYEE_NAME),
                it.getStringOrNull(KEY_SHORT_NAME),
                it.getStringOrNull("parent_uuid")
            )
        }.toList()
    }

    private fun debts(
        previous: PartyDebtSnapshot,
        changes: List<PartyDebtChange>
    ): List<SharedDebt> {
        val waiting = state.scope("waiting")
        val reportedHere = state.scope("private")
        val previousCoverage = previous.debts.associate { it.uuid to it.coverage }
        val edited = changes.filter { it.kind == "debt" }.mapTo(mutableSetOf()) { it.uuid }
        val allowed = state.scope("debt") + previous.debts.map { it.uuid }
        val staged = previous.debts.filter { it.uuid in waiting && it.uuid !in edited }
        val read = allowed - staged.map { it.uuid }.toSet()
        return staged + db.query(
            "SELECT d.*, p.party_uuid FROM debts d JOIN payee p ON d.payee_id=p._id"
        ).use { cursor ->
            cursor.asSequence.filter { it.getString(KEY_DEBT_UUID) in read }.map {
                val currency = it.getString(KEY_CURRENCY)
                val uuid = it.getString(KEY_DEBT_UUID)
                SharedDebt(
                    uuid = uuid,
                    partyUuid = it.getString(KEY_PARTY_UUID),
                    label = it.getString(KEY_LABEL),
                    description = it.getString(KEY_DESCRIPTION),
                    date = it.getLong(KEY_DATE),
                    amount = it.getLong(KEY_AMOUNT),
                    currency = currency,
                    fractionDigits = currencies[currency].fractionDigits,
                    equivalent = it.getLongOrNull(KEY_EQUIVALENT_AMOUNT)?.let(::homeAmount),
                    sealed = it.getBoolean(KEY_SEALED),
                    coverage = if (uuid in reportedHere) {
                        Coverage.COMPLETE
                    } else {
                        previousCoverage[uuid] ?: Coverage.COMPLETE
                    }
                )
            }.toList()
        }
    }

    private fun homeAmount(value: Long) =
        SharedAmount(value, home, currencies.homeCurrencyUnit.fractionDigits)

    // Use the native debt CTE, including the parent's conversion for a linked split child.
    fun payments(keys: Set<RecordKey>): List<LocalPayment> {
        val sql = """WITH ${amountCteForDebts(home, dynamicRatesExpression)}
            SELECT t._id, t.uuid, a.uuid AS account_uuid, a.sync_account_name,
                p.party_uuid, d.debt_uuid, v.currency, v.equivalent_amount
            FROM transactions t JOIN accounts a ON t.account_id=a._id
            LEFT JOIN payee p ON t.payee_id=p._id LEFT JOIN debts d ON t.debt_id=d._id
            LEFT JOIN $CTE_TRANSACTION_AMOUNTS v ON t._id=v._id
            WHERE t.status != $STATUS_UNCOMMITTED AND
                (t.debt_id IS NOT NULL OR a.sync_account_name=?)"""
        return db.query(sql, arrayOf(state.backend)).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val key = RecordKey(
                        RecordKind.LINK,
                        cursor.getString(KEY_UUID),
                        cursor.getString("account_uuid")
                    )
                    val debt = cursor.getStringOrNull(KEY_DEBT_UUID)
                    if (debt != null || key in keys) {
                        add(
                            LocalPayment(
                                cursor.getLong(KEY_ROWID),
                                key,
                                cursor.getStringOrNull(KEY_SYNC_ACCOUNT_NAME) == state.backend,
                                cursor.getStringOrNull(KEY_PARTY_UUID),
                                debt,
                                cursor.getString(KEY_CURRENCY),
                                cursor.getLongOrNull(KEY_EQUIVALENT_AMOUNT)?.let(::homeAmount)
                            )
                        )
                    }
                }
            }
        }
    }
}

internal data class LocalPayment(
    val id: Long,
    val key: RecordKey,
    val shared: Boolean,
    val party: String?,
    val debt: String?,
    val currency: String,
    val equivalent: SharedAmount?
)

private class PaymentProjection(
    private val source: PartyDebtProjection,
    private val previous: PartyDebtSnapshot,
    private val parties: List<SharedParty>,
    debts: List<SharedDebt>
) {
    private val owners = parties.mapTo(mutableSetOf()) { it.uuid }
    private val live = debts.associateBy { it.uuid }
    private val accounts = previous.accounts.associateBy { it.accountUuid }.toMutableMap()
    private val links = previous.links.associateBy { it.key }.toMutableMap()
    private val deleted = previous.tombstones.associateBy { it.key }.toMutableMap()
    private val privateDebts = mutableSetOf<String>()

    private fun restartStreams() {
        for (account in source.state.scope("reset")) {
            if (account in accounts) {
                val restarted = checkNotNull(source.streams[account])
                accounts[account] = AccountDependency(
                    account,
                    restarted.toString(),
                    previous.revision
                )
            }
        }
    }

    fun snapshot(changes: List<PartyDebtChange>): PartyDebtSnapshot {
        restartStreams()
        val edits = changes.filter { it.kind == "link" }.associateBy {
            RecordKey(RecordKind.LINK, it.uuid, it.accountUuid)
        }
        val waiting = source.state.scope("waiting")
        val dirtyDebts = changes.filter { it.kind == "debt" }.mapTo(mutableSetOf()) { it.uuid }
        val rows = source.payments(links.keys)
        val seen = mutableSetOf<RecordKey>()
        for (row in rows) {
            if (row.shared) check(seen.add(row.key))
            // Only a journalled local edit can supersede a staged payment.
            val staged = (links[row.key]?.debtUuid as? Reference.Set)?.uuid
            if ((row.debt in waiting || staged in waiting) && row.key !in edits) continue
            project(row, row.key in edits, row.debt in dirtyDebts)
        }
        // A local account cascade cannot authorize deletion of another device's payment links.
        val linked = source.db.query(
            "SELECT uuid FROM accounts WHERE sync_account_name=?",
            arrayOf(source.state.backend)
        ).useAndMapToSet { it.getString(0) }
        val removals = source.state.scope("removed")
        val removed = edits.filterValues { it.deleted }.keys +
            links.keys.filter { it.removal() in removals }
        for (key in removed) {
            if (key !in seen && key.account in linked && links.remove(key) != null) {
                val account = requireNotNull(key.account)
                dependOn(account)
                deleted[key] = Tombstone(
                    RecordKind.LINK,
                    previous.revision,
                    accountUuid = account,
                    transactionUuid = key.uuid
                )
            }
        }
        recordDeletions()
        return previous.copy(
            parties = parties,
            debts = live.values.map {
                if (it.uuid in privateDebts) it.copy(coverage = Coverage.INCOMPLETE) else it
            },
            accounts = accounts.values.toList(),
            links = links.values.toList(),
            tombstones = deleted.values.toList()
        )
    }

    private fun project(row: LocalPayment, edited: Boolean, recalculate: Boolean) {
        val debt = live[row.debt]
        val before = links[row.key]
        if (debt == null && (before == null || !edited)) return
        val account = requireNotNull(row.key.account)
        if (!isShared(row, account, debt)) return
        // A legacy account import can change a payee by name. It cannot revoke a managed
        // UUID or replace the other client's deduction without a local edit.
        val party = if (before != null && !edited) {
            before.partyUuid
        } else {
            payee(row.party, before?.partyUuid)
        }
        updateLink(row, debt, party, edited || recalculate)
    }

    private fun isShared(row: LocalPayment, account: String, debt: SharedDebt?): Boolean {
        val visible = row.shared && row.key.uuid.isNotBlank() && account.isNotBlank()
        if (!visible && debt != null) privateDebts.add(debt.uuid)
        return visible
    }

    private fun updateLink(
        row: LocalPayment,
        debt: SharedDebt?,
        party: Reference,
        edited: Boolean
    ) {
        val account = requireNotNull(row.key.account)
        val before = links[row.key]
        if (before != null && !edited) return
        val deduction = if (debt?.currency == source.home && row.currency != source.home) {
            requireNotNull(row.equivalent)
        } else {
            null
        }
        val link = PaymentLink(
            account,
            row.key.uuid,
            party,
            debt?.let { Reference.Set(it.uuid) } ?: Reference.Clear,
            deduction
        )
        dependOn(account)
        links[row.key] = link
    }

    private fun payee(uuid: String?, previous: Reference?) = when {
        uuid != null && uuid in owners -> Reference.Set(uuid)
        previous != null && previous != Reference.Unmanaged -> Reference.Clear
        else -> Reference.Unmanaged
    }

    private fun dependOn(account: String) {
        val number = checkNotNull(source.streams[account]) { "Account sync pending" }
        val old = accounts[account]?.number()
        check(old == null || SequenceNumber.max(old, number) == number)
        val generation = accounts[account]?.generation ?: 0
        accounts[account] = AccountDependency(account, number.toString(), generation)
    }

    private fun recordDeletions() {
        for (debt in previous.debts) {
            if (debt.uuid !in live) {
                deleted[debt.key] = Tombstone(RecordKind.DEBT, previous.revision, debt.uuid)
            }
        }
        for (party in previous.parties) {
            if (party.uuid in owners) continue
            val survivor = previous.debts.filter { it.partyUuid == party.uuid }
                .mapNotNull { live[it.uuid]?.partyUuid }.distinct().singleOrNull()
            deleted[party.key] = Tombstone(
                RecordKind.PARTY,
                previous.revision,
                party.uuid,
                survivor
            )
        }
    }
}
