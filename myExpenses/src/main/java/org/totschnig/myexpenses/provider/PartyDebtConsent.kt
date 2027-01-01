package org.totschnig.myexpenses.provider

import androidx.sqlite.db.transaction
import kotlinx.serialization.json.Json
import org.totschnig.myexpenses.sync.partydebt.Reference
import org.totschnig.myexpenses.sync.partydebt.SharedDebt

internal enum class SharingStatus {
    OFF,
    PENDING,
    COMPLETE,
    INCOMPLETE,
    CONFLICT,
    IDENTITY,
    HISTORY,
    UNSUPPORTED,
    FAILED
}

internal data class SharingRecord(
    val uuid: String,
    val label: String,
    val dependency: String?,
    val debt: Boolean
)

internal data class SharingSettings(
    val enabled: Boolean,
    val status: SharingStatus,
    val conflict: String?,
    val linkedAccounts: Int,
    val records: List<SharingRecord>,
    val selected: Set<String>,
    val acknowledged: Set<String>,
    val matches: Set<PartyMatch> = emptySet(),
    val incompleteDebts: List<String> = emptyList()
) {
    fun withDependencies(choices: Set<String>): Set<String> {
        val recordsById = records.associateBy { it.uuid }
        val result = choices.toMutableSet()
        for (choice in choices) {
            var parent = recordsById[choice]?.dependency
            while (parent != null && result.add(parent)) {
                parent = recordsById[parent]?.dependency
            }
        }
        return result
    }
}

internal fun PartyDebtState.authorized(grant: String): Boolean = db.query(
    """SELECT 1 FROM party_debt_consent JOIN party_debt_sync USING(backend)
        WHERE backend=? AND enabled=1 AND grant_id=?""",
    arrayOf(backend, grant)
).use { it.moveToFirst() }

internal fun PartyDebtState.settings(grant: String?): SharingSettings = db.transaction {
    val consent = query(
        "SELECT grant_id,status,conflict_uuid FROM party_debt_consent WHERE backend=?",
        arrayOf(backend)
    ).useAndMapToOne { Triple(it.getString(0), it.getString(1), it.getString(2)) }
    val same = grant != null && grant == consent?.first
    val enabled = same && watermark() >= 0
    val records = query(
        """SELECT p.party_uuid AS id,p.name AS label,parent.party_uuid,0
            FROM payee p LEFT JOIN payee parent ON parent._id=p.parent_id WHERE p._id>0
            UNION ALL
            SELECT d.debt_uuid,d.label,p.party_uuid,1 FROM debts d JOIN payee p ON p._id=d.payee_id
            ORDER BY 4 DESC,2 COLLATE NOCASE"""
    ).useAndMapToList {
        SharingRecord(it.getString(0), it.getString(1), it.getString(2), it.getInt(3) == 1)
    }
    val known = query(
        "SELECT uuid FROM party_debt_base WHERE backend=? AND kind IN ('party','debt')",
        arrayOf(backend)
    ).useAndMapToSet { it.getString(0) }
    val selected = if (same) scope("party") + scope("debt") else emptySet()
    val available = records.mapTo(mutableSetOf()) { it.uuid }
    SharingSettings(
        enabled,
        if (enabled) SharingStatus.valueOf(checkNotNull(consent).second) else SharingStatus.OFF,
        if (enabled) consent.third else null,
        linkedAccounts(),
        records,
        selected.intersect(available) - known,
        known,
        if (enabled) pendingMatches() else emptySet(),
        if (enabled) incompleteDebts() else emptyList()
    )
}

private fun PartyDebtState.incompleteDebts() = db.query(
    """SELECT payload FROM party_debt_base b WHERE backend=? AND kind='debt'
        AND EXISTS (SELECT 1 FROM party_debt_scope s WHERE s.backend=b.backend
            AND s.kind IN ('waiting','private') AND s.uuid=b.uuid)""",
    arrayOf(backend)
).useAndMapToList { Json.decodeFromString<SharedDebt>(it.getString(0)).label }

private fun PartyDebtState.linkedAccounts() = db.query(
    "SELECT count(*) FROM accounts WHERE sync_account_name=?",
    arrayOf(backend)
).useAndMapToOne { it.getInt(0) } ?: 0

internal fun PartyDebtState.enableSharing(
    grant: String,
    choices: Set<String>,
    previousGrant: String? = grant,
    confirmed: Set<PartyMatch> = emptySet()
) = db.transaction {
    val options = settings(previousGrant)
    require(grant.isNotBlank() && options.linkedAccounts > 0)
    val ids = choices + options.acknowledged
    require(options.withDependencies(ids) == ids)
    require(confirmed == options.matches)
    if (confirmed.isNotEmpty()) {
        execSQL("UPDATE party_debt_matches SET approved=1 WHERE backend=?", arrayOf(backend))
    } else {
        delete("party_debt_matches", "backend=?", arrayOf(backend))
    }
    val available = options.records.mapTo(mutableSetOf()) { it.uuid }
    require(available.containsAll(choices - options.acknowledged))
    val resuming = !options.enabled
    journal.setEnabled(true)
    execSQL(
        """INSERT OR REPLACE INTO party_debt_consent(backend,grant_id,status) VALUES (?,?,?)""",
        arrayOf(backend, grant, SharingStatus.PENDING.name)
    )
    delete("party_debt_scope", "backend=? AND kind IN ('party','debt')", arrayOf(backend))
    options.records.filter { it.uuid in choices && it.uuid !in options.acknowledged }.forEach {
        include(if (it.debt) "debt" else "party", it.uuid)
    }
    if (resuming) resumePayments()
}

// Neither staged links nor missing account data prove that a payment was deleted while off.
private fun PartyDebtState.resumePayments() {
    val previous = base() ?: return
    val waiting = scope("waiting")
    for (link in previous.links) {
        val debt = link.debtUuid as? Reference.Set
        if (debt?.uuid in waiting) continue
        db.execSQL(
            """INSERT INTO party_debt_changes(backend,kind,account_uuid,uuid)
                SELECT ?, 'link', a.uuid, t.uuid FROM accounts a
                JOIN transactions t ON t.account_id=a._id
                WHERE a.sync_account_name=? AND a.uuid=? AND t.uuid=?""",
            arrayOf(backend, backend, link.accountUuid, link.transactionUuid)
        )
    }
}

internal fun PartyDebtState.disableSharing() = journal.setEnabled(false)

internal fun PartyDebtState.report(grant: String, status: SharingStatus, conflict: String? = null) {
    db.execSQL(
        """UPDATE party_debt_consent SET status=?, conflict_uuid=?
            WHERE backend=? AND grant_id=? AND (status!=? OR conflict_uuid IS NOT ?) AND EXISTS (
                SELECT 1 FROM party_debt_sync WHERE backend=? AND enabled=1)""",
        arrayOf(status.name, conflict, backend, grant, status.name, conflict, backend)
    )
}
