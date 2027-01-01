package org.totschnig.myexpenses.provider

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.transaction
import org.totschnig.myexpenses.sync.partydebt.PartyDebtSnapshot
import org.totschnig.myexpenses.sync.partydebt.Reference
import org.totschnig.myexpenses.sync.partydebt.key

internal data class PartyMatch(
    val document: String,
    val local: String,
    val remote: String,
    val localName: String,
    val remoteName: String
)

internal fun SupportSQLiteDatabase.createPartyMatchSchema() {
    execSQL(
        """CREATE TABLE IF NOT EXISTS party_debt_matches (
            backend TEXT NOT NULL REFERENCES party_debt_sync(backend) ON DELETE CASCADE,
            document TEXT NOT NULL, local TEXT NOT NULL, remote TEXT NOT NULL,
            local_name TEXT NOT NULL, remote_name TEXT NOT NULL,
            approved INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY (backend,local), UNIQUE (backend,remote)
        )"""
    )
    execSQL("DROP TRIGGER payee_protect_identity")
    execSQL(
        """CREATE TRIGGER payee_protect_identity BEFORE UPDATE OF party_uuid ON payee
            WHEN old.party_uuid IS NOT NULL AND old.party_uuid IS NOT new.party_uuid
            AND NOT (
                EXISTS (SELECT 1 FROM _sync_state)
                AND EXISTS (SELECT 1 FROM party_debt_matches WHERE approved=1
                    AND local=old.party_uuid AND remote=new.party_uuid)
                AND NOT EXISTS (SELECT 1 FROM party_debt_base
                    WHERE kind IN ('party','deleted-party') AND uuid=old.party_uuid)
            )
            BEGIN SELECT RAISE(ABORT, 'Cannot change sync identity'); END"""
    )
}

internal fun PartyDebtState.pendingMatches() = db.query(
    """SELECT document,local,remote,local_name,remote_name
        FROM party_debt_matches WHERE backend=? ORDER BY local_name""",
    arrayOf(backend)
).useAndMapToSet {
    PartyMatch(
        it.getString("document"),
        it.getString("local"),
        it.getString("remote"),
        it.getString("local_name"),
        it.getString("remote_name")
    )
}

// Matching is local and precedes any conditional upload of the selected records.
internal fun PartyDebtProjection.reviewJoin(remote: PartyDebtSnapshot): SharingStatus? =
    db.transaction {
        check(state.base() == null)
        if (state.resumeDocument(remote)) return@transaction SharingStatus.PENDING
        val candidates = findMatches(remote)
        val previous = state.pendingMatches()
        if (candidates != previous) {
            state.replaceMatches(candidates)
        }
        when {
            candidates.isEmpty() -> null

            !state.matchesApproved() -> SharingStatus.IDENTITY

            else -> {
                adoptMatches(remote, candidates)
                SharingStatus.PENDING
            }
        }
    }

private fun PartyDebtProjection.findMatches(remote: PartyDebtSnapshot): Set<PartyMatch> {
    val placeholders = state.scope("legacy")
    val names = db.query("SELECT party_uuid,name FROM payee WHERE _id>0").useAndMapToList {
        it.getString(0) to it.getString(1)
    }.toMap()
    val byName = names.keys.groupBy { names.getValue(it).trim().lowercase() }
    val targets = remote.links.associate { it.key to (it.partyUuid as? Reference.Set)?.uuid }
    val byPayment = payments(targets.keys).filter { it.shared && it.party != null }
        .groupBy({ targets[it.key] }, { checkNotNull(it.party) })
    val result = mutableSetOf<PartyMatch>()
    for (party in remote.parties.filterNot { it.uuid in names }) {
        val candidates = byPayment[party.uuid].orEmpty().toSet() +
            byName[party.name.trim().lowercase()].orEmpty() - placeholders
        require(candidates.size <= 1)
        val local = candidates.singleOrNull() ?: continue
        result.add(
            PartyMatch(remote.documentUuid, local, party.uuid, names.getValue(local), party.name)
        )
    }
    require(result.map { it.local }.distinct().size == result.size)
    return result
}

private fun PartyDebtState.replaceMatches(matches: Set<PartyMatch>) {
    db.delete("party_debt_matches", "backend=?", arrayOf(backend))
    matches.forEach {
        db.execSQL(
            """INSERT INTO party_debt_matches
                (backend,document,local,remote,local_name,remote_name) VALUES (?,?,?,?,?,?)""",
            arrayOf(backend, it.document, it.local, it.remote, it.localName, it.remoteName)
        )
    }
}

private fun PartyDebtState.matchesApproved() = db.query(
    "SELECT 1 FROM party_debt_matches WHERE backend=? AND approved=0",
    arrayOf(backend)
).use { !it.moveToFirst() }

private fun PartyDebtProjection.adoptMatches(
    remote: PartyDebtSnapshot,
    matches: Set<PartyMatch>
) {
    TransactionProvider.pauseChangeTrigger(db)
    try {
        for (match in matches) {
            db.execSQL(
                "UPDATE payee SET party_uuid=? WHERE party_uuid=?",
                arrayOf(match.remote, match.local)
            )
            db.delete(
                "party_debt_scope",
                "backend=? AND kind='party' AND uuid=?",
                arrayOf(state.backend, match.local)
            )
        }
    } finally {
        TransactionProvider.resumeChangeTrigger(db)
    }
    val empty = remote.copy(parties = emptyList(), debts = emptyList(), links = emptyList())
    applySnapshot(PartyDebtPlan(null, empty, state.watermark()), remote)
    state.replaceMatches(emptySet())
}

// A renamed backend can resume its acknowledged document only after a new opt-in.
private fun PartyDebtState.resumeDocument(remote: PartyDebtSnapshot): Boolean {
    val previous = db.query(
        """SELECT backend FROM party_debt_sync WHERE enabled=0 AND document_uuid=?
            AND revision<=? AND backend!=?""",
        arrayOf<Any>(remote.documentUuid, remote.revision, backend)
    ).useAndMapToList { it.getString(0) }.singleOrNull() ?: return false
    val args = arrayOf(backend, previous)
    db.execSQL(
        """UPDATE party_debt_sync SET document_uuid=?,revision=(
            SELECT revision FROM party_debt_sync WHERE backend=?) WHERE backend=?""",
        arrayOf(remote.documentUuid, previous, backend)
    )
    for (table in listOf(TABLE_PARTY_DEBT_BASE, TABLE_PARTY_DEBT_CHANGES)) {
        db.execSQL("UPDATE $table SET backend=? WHERE backend=?", args)
    }
    db.execSQL(
        """UPDATE OR IGNORE party_debt_scope SET backend=?
            WHERE backend=? AND kind IN ('waiting','private','legacy','removed')""",
        args
    )
    db.delete(TABLE_PARTY_DEBT_SYNC, "backend=?", arrayOf(previous))
    replaceMatches(emptySet())
    return true
}
