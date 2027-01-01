package org.totschnig.myexpenses.provider

import android.content.ContentValues
import androidx.sqlite.db.transaction
import org.totschnig.myexpenses.sync.partydebt.Coverage
import org.totschnig.myexpenses.sync.partydebt.PartyDebtSnapshot
import org.totschnig.myexpenses.sync.partydebt.PaymentLink
import org.totschnig.myexpenses.sync.partydebt.PendingDependencies
import org.totschnig.myexpenses.sync.partydebt.RecordKey
import org.totschnig.myexpenses.sync.partydebt.Reference
import org.totschnig.myexpenses.sync.partydebt.SharedDebt
import org.totschnig.myexpenses.sync.partydebt.SharedParty
import org.totschnig.myexpenses.sync.partydebt.key
import org.totschnig.myexpenses.sync.partydebt.mergeTargets
import org.totschnig.myexpenses.sync.partydebt.pendingDependencies
import org.totschnig.myexpenses.sync.partydebt.validate
import org.totschnig.myexpenses.util.Utils

/** The network runs outside this transaction. Never overwrite an edit made during the PUT. */
internal fun PartyDebtProjection.applySnapshot(
    plan: PartyDebtPlan,
    saved: PartyDebtSnapshot,
    changed: () -> Unit = {}
): Boolean = db.transaction {
    saved.validate()
    check(state.watermark() == plan.through && state.base() == plan.base)
    val keys = saved.links.mapTo(mutableSetOf()) { it.key }
    plan.base?.links?.mapTo(keys) { it.key }
    val rows = payments(keys)
    val shared = rows.filter { it.shared }.associateBy { it.key }
    check(shared.size == rows.count { it.shared })
    val unresolved = pending(saved, shared)
    val waiting = unresolved.debts.toMutableSet()
    val old = plan.base?.links.orEmpty().associateBy { it.key }
    for (key in unresolved.links) {
        (old[key]?.debtUuid as? Reference.Set)?.let { waiting.add(it.uuid) }
    }
    val complete = waiting.isEmpty() && unresolved.accounts.isEmpty() && unresolved.links.isEmpty()
    val localOnly = rows.filterNot { it.shared }.mapNotNull { it.debt }.toSet()
    val hidden = waiting - localOnly
    if (plan.through == 0L && saved == plan.base && hidden == state.scope("waiting")) {
        return@transaction complete
    }

    val apply = PartyDebtApply(state, saved, shared)
    changed()
    TransactionProvider.pauseChangeTrigger(db)
    try {
        db.safeUpdateWithSealed {
            apply.write(plan, waiting, unresolved.links)
        }
        state.replaceWaiting(hidden)
        db.delete(
            "party_debt_scope",
            "backend=? AND kind IN ('reset','removed')",
            arrayOf(state.backend)
        )
        state.rememberPrivatePayments(plan, saved, localOnly)
        state.journal.acknowledge(saved.documentUuid, saved.revision, plan.through, saved.records())
    } finally {
        TransactionProvider.resumeChangeTrigger(db)
    }
    complete
}

private fun PartyDebtState.rememberPrivatePayments(
    plan: PartyDebtPlan,
    saved: PartyDebtSnapshot,
    localOnly: Set<String>
) {
    val prior = plan.base?.debts.orEmpty().associateBy { it.uuid }
    val reportedHere = scope("private")
    val owned = saved.debts.filter {
        it.uuid in localOnly && it.coverage == Coverage.INCOMPLETE &&
            (it.uuid in reportedHere || prior[it.uuid]?.coverage != Coverage.INCOMPLETE)
    }
    db.delete("party_debt_scope", "backend=? AND kind='private'", arrayOf(backend))
    owned.forEach { include("private", it.uuid) }
}

private fun PartyDebtProjection.pending(
    saved: PartyDebtSnapshot,
    rows: Map<RecordKey, LocalPayment>
): PendingDependencies {
    val debts = saved.debts.associateBy { it.uuid }
    val scales = (saved.debts.map { it.currency } + home).associateWith {
        currencies[it].fractionDigits
    }
    return saved.pendingDependencies(streams, scales, home) { link ->
        val row = rows[link.key] ?: return@pendingDependencies false
        val debt = debts[(link.debtUuid as? Reference.Set)?.uuid]
        if (debt?.currency == home && row.currency != home) {
            link.deduction != null && link.deduction == row.equivalent
        } else {
            link.deduction == null || link.deduction == row.equivalent
        }
    }
}

private class PartyDebtApply(
    private val state: PartyDebtState,
    private val saved: PartyDebtSnapshot,
    private val rows: Map<RecordKey, LocalPayment>
) {
    private val db = state.db
    private val parties = mutableMapOf<String, Long>()
    private val debts = mutableMapOf<String, Long>()
    private val placeholders = state.scope("legacy")
    private val matches = state.pendingMatches().mapTo(mutableSetOf()) { it.remote }

    fun write(plan: PartyDebtPlan, waiting: Set<String>, delayed: Set<RecordKey>) {
        val existing = plan.local.parties.associateBy { it.uuid }
        val displaced = displaceLegacyParties(delayed)
        saved.parties.sortedBy { it.parentUuid != null }.forEach {
            parties[it.uuid] = saveParty(it, existing[it.uuid])
        }
        val managedDebts = plan.local.debts.mapTo(mutableSetOf()) { it.uuid }
        for (debt in saved.debts) {
            if (debt.uuid !in waiting) {
                debts[debt.uuid] = saveDebt(debt, debt.uuid in managedDebts)
            }
        }
        val before = plan.base?.links.orEmpty().associateBy { it.key }
        for (link in saved.links) {
            if (link.key in delayed) continue
            val target = (link.debtUuid as? Reference.Set)?.uuid
            val ready = if (target in waiting) link.copy(debtUuid = Reference.Unmanaged) else link
            applyLink(ready, before[link.key])
        }
        for (marker in saved.tombstones) {
            val retired = before[marker.key]
            if (retired != null) clearRetiredLink(retired)
        }
        displaced.forEach { deleteParty(it) }
        applyDeletions(plan)
        saved.debts.filter { it.sealed && it.uuid in debts }.forEach {
            db.execSQL("UPDATE debts SET sealed=1 WHERE debt_uuid=?", arrayOf(it.uuid))
        }
    }

    // Only a stable payment key can identify a replaceable legacy placeholder.
    private fun displaceLegacyParties(delayed: Set<RecordKey>): Set<String> {
        val displaced = mutableSetOf<String>()
        for (link in saved.links.filter { it.partyUuid is Reference.Set }) {
            val target = link.partyUuid as Reference.Set
            val old = rows[link.key]?.party ?: continue
            if (old in placeholders && old != target.uuid && link.key !in delayed) {
                db.execSQL(
                    """UPDATE payee SET name=party_uuid WHERE party_uuid=?
                        AND iban IS NULL AND bic IS NULL AND parent_id IS NULL""",
                    arrayOf(old)
                )
                displaced.add(old)
            }
        }
        return displaced
    }

    private fun saveParty(party: SharedParty, local: SharedParty?): Long {
        val id = find(TABLE_PAYEES, KEY_PARTY_UUID, party.uuid)
        if (id != null && party == local) return id
        check(id == null || local != null || party.uuid in matches)
        val values = ContentValues().apply {
            put(KEY_PAYEE_NAME, party.name)
            put(KEY_PAYEE_NAME_NORMALIZED, Utils.normalize(party.name))
            put(KEY_SHORT_NAME, party.shortName)
            put(KEY_PARENTID, party.parentUuid?.let { parties.getValue(it) })
        }
        return if (id == null) {
            values.put(KEY_PARTY_UUID, party.uuid)
            db.insert(TABLE_PAYEES, values)
        } else {
            if (party.parentUuid != null) {
                // The native grouping trigger reparents all children, including private ones.
                check(!referenced("payee", "parent_id", id))
            }
            db.update(TABLE_PAYEES, values, "_id=?", arrayOf(id))
            id
        }
    }

    private fun saveDebt(debt: SharedDebt, managed: Boolean): Long {
        val values = ContentValues().apply {
            put(KEY_PAYEEID, parties.getValue(debt.partyUuid))
            put(KEY_DATE, debt.date)
            put(KEY_AMOUNT, debt.amount)
            put(KEY_EQUIVALENT_AMOUNT, debt.equivalent?.amount)
            put(KEY_CURRENCY, debt.currency)
            put(KEY_LABEL, debt.label)
            put(KEY_DESCRIPTION, debt.description)
            put(KEY_SEALED, 0)
        }
        val id = find(TABLE_DEBTS, KEY_DEBT_UUID, debt.uuid)
        if (id == null) {
            values.put(KEY_DEBT_UUID, debt.uuid)
            return db.insert(TABLE_DEBTS, values)
        }
        check(managed)
        db.update(TABLE_DEBTS, values, "_id=?", arrayOf(id))
        return id
    }

    private fun clearRetiredLink(link: PaymentLink) {
        val row = rows[link.key] ?: return
        val debt = link.debtUuid as? Reference.Set ?: return
        if (row.debt == debt.uuid) {
            db.execSQL("UPDATE transactions SET debt_id=NULL WHERE _id=?", arrayOf(row.id))
        }
    }

    private fun applyLink(link: PaymentLink, before: PaymentLink?) {
        val row = rows.getValue(link.key)
        val values = ContentValues()
        val priorParty = (before?.partyUuid as? Reference.Set)?.uuid
        if (row.party in placeholders || row.party == null || row.party == priorParty) {
            values.assign(KEY_PAYEEID, link.partyUuid, row.party, parties)
        } else if (link.partyUuid is Reference.Set) {
            check(row.party == link.partyUuid.uuid)
        }
        val managed = (before?.debtUuid as? Reference.Set)?.uuid
        if (row.debt != null && row.debt != managed) {
            check(link.debtUuid !is Reference.Set || link.debtUuid.uuid == row.debt)
        } else {
            values.assign(KEY_DEBT_ID, link.debtUuid, row.debt, debts)
        }
        if (values.size() > 0) db.update(TABLE_TRANSACTIONS, values, "_id=?", arrayOf(row.id))
    }

    private fun applyDeletions(plan: PartyDebtPlan) {
        val markers = saved.tombstones.mapTo(mutableSetOf()) { it.key }
        for (debt in plan.local.debts) {
            if (debt.key in markers) {
                db.delete(TABLE_DEBTS, "debt_uuid=?", arrayOf(debt.uuid))
            }
        }
        val survivors = saved.mergeTargets()
        plan.local.parties.filter { it.key in markers }
            .sortedBy { it.parentUuid == null }.forEach {
                val target = survivors[it.uuid]?.takeIf { id -> id in parties }
                if (target == null) deleteParty(it.uuid) else mergeParty(it.uuid, target)
            }
    }

    private fun mergeParty(uuid: String, target: String) {
        val old = find(TABLE_PAYEES, KEY_PARTY_UUID, uuid) ?: return
        val survivor = parties.getValue(target)
        for (table in listOf(TABLE_TRANSACTIONS, TABLE_TEMPLATES)) {
            db.execSQL(
                "UPDATE $table SET payee_id=? WHERE payee_id=?",
                arrayOf(survivor, old)
            )
        }
        if (referenced(TABLE_DEBTS, KEY_PAYEEID, old) ||
            referenced(TABLE_PAYEES, KEY_PARENTID, old)
        ) {
            return
        }
        db.delete(TABLE_PAYEES, "_id=? AND iban IS NULL AND bic IS NULL", arrayOf(old))
    }

    private fun deleteParty(uuid: String) {
        val id = find(TABLE_PAYEES, KEY_PARTY_UUID, uuid) ?: return
        check(!referenced(TABLE_PAYEES, KEY_PARENTID, id))
        for (table in listOf(TABLE_DEBTS, TABLE_TRANSACTIONS, TABLE_TEMPLATES)) {
            check(!referenced(table, KEY_PAYEEID, id))
        }
        val count = db.delete(
            TABLE_PAYEES,
            "party_uuid=? AND iban IS NULL AND bic IS NULL",
            arrayOf(uuid)
        )
        check(count == 1)
    }

    private fun find(table: String, key: String, uuid: String) =
        db.query("SELECT _id FROM $table WHERE $key=?", arrayOf(uuid)).useAndMapToOne {
            it.getLong(0)
        }

    private fun referenced(table: String, key: String, id: Long) =
        db.query("SELECT 1 FROM $table WHERE $key=? LIMIT 1", arrayOf(id)).use { it.moveToFirst() }
}

private fun ContentValues.assign(
    column: String,
    reference: Reference,
    current: String?,
    ids: Map<String, Long>
) {
    when (reference) {
        is Reference.Set -> if (current != reference.uuid) put(column, ids.getValue(reference.uuid))
        Reference.Clear -> if (current != null) putNull(column)
        Reference.Unmanaged -> Unit
    }
}
