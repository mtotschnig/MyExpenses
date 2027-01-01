package org.totschnig.myexpenses.provider

import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.totschnig.myexpenses.provider.PartyDebtJournal.BaseRecord
import org.totschnig.myexpenses.sync.partydebt.AccountDependency
import org.totschnig.myexpenses.sync.partydebt.PartyDebtSnapshot
import org.totschnig.myexpenses.sync.partydebt.PaymentLink
import org.totschnig.myexpenses.sync.partydebt.RecordKey
import org.totschnig.myexpenses.sync.partydebt.SharedDebt
import org.totschnig.myexpenses.sync.partydebt.SharedParty
import org.totschnig.myexpenses.sync.partydebt.Tombstone
import org.totschnig.myexpenses.sync.partydebt.key
import org.totschnig.myexpenses.sync.partydebt.validate

@Serializable
internal data class PartyDebtPlan(
    val base: PartyDebtSnapshot?,
    val local: PartyDebtSnapshot,
    val through: Long
)

internal class PartyDebtState(val db: SupportSQLiteDatabase, val backend: String) {
    val journal = PartyDebtJournal(db, backend)

    fun watermark(): Long = db.query(
        """SELECT coalesce((SELECT max(_id) FROM party_debt_changes WHERE backend = s.backend), 0)
            FROM party_debt_sync s WHERE backend = ? AND enabled = 1""",
        arrayOf(backend)
    ).use { if (it.moveToFirst()) it.getLong(0) else -1L }

    fun scope(kind: String): Set<String> = db.query(
        "SELECT uuid FROM party_debt_scope WHERE backend=? AND kind=?",
        arrayOf(backend, kind)
    ).useAndMapToSet { it.getString(0) }

    fun include(kind: String, uuid: String) = db.execSQL(
        "INSERT OR IGNORE INTO party_debt_scope (backend,kind,uuid) VALUES (?,?,?)",
        arrayOf(backend, kind, uuid)
    )

    fun replaceWaiting(ids: Set<String>) {
        db.delete("party_debt_scope", "backend=? AND kind='waiting'", arrayOf(backend))
        ids.forEach { include("waiting", it) }
    }

    fun base(): PartyDebtSnapshot? {
        val header = db.query(
            "SELECT document_uuid, revision FROM party_debt_sync WHERE backend=? AND enabled=1",
            arrayOf(backend)
        ).use {
            check(it.moveToFirst())
            if (it.isNull(0)) return null
            it.getString(0) to it.getLong(1)
        }
        val accounts = mutableListOf<AccountDependency>()
        val parties = mutableListOf<SharedParty>()
        val debts = mutableListOf<SharedDebt>()
        val links = mutableListOf<PaymentLink>()
        val markers = mutableListOf<Tombstone>()
        db.query(
            "SELECT kind, payload FROM party_debt_base WHERE backend=?",
            arrayOf(backend)
        ).use {
            while (it.moveToNext()) {
                val json = it.getString(1)
                when (it.getString(0)) {
                    "account" -> accounts.add(Json.decodeFromString(json))
                    "party" -> parties.add(Json.decodeFromString(json))
                    "debt" -> debts.add(Json.decodeFromString(json))
                    "link" -> links.add(Json.decodeFromString(json))
                    else -> markers.add(Json.decodeFromString(json))
                }
            }
        }
        return PartyDebtSnapshot(
            1,
            header.first,
            header.second,
            accounts,
            parties,
            debts,
            links,
            markers
        ).canonical().also { it.validate() }
    }
}

internal fun PartyDebtSnapshot.records(): Sequence<BaseRecord> = sequence {
    for (a in accounts) yield(BaseRecord("account", a.accountUuid, Json.encodeToString(a)))
    for (p in parties) yield(BaseRecord("party", p.uuid, Json.encodeToString(p)))
    for (d in debts) yield(BaseRecord("debt", d.uuid, Json.encodeToString(d)))
    for (link in links) {
        yield(BaseRecord("link", link.transactionUuid, Json.encodeToString(link), link.accountUuid))
    }
    for (t in tombstones) {
        val key = t.key
        yield(
            BaseRecord("deleted-${t.kind}", key.uuid, Json.encodeToString(t), key.account.orEmpty())
        )
    }
}

internal fun RecordKey.removal() = "$account/$uuid"

// The journal misses payments deleted by an older client or while sharing is off.
internal fun SupportSQLiteDatabase.rememberRemovedPayments(where: String?, args: Array<String>?) =
    execSQL(
        """INSERT OR IGNORE INTO party_debt_scope (backend, kind, uuid)
            SELECT b.backend, 'removed', b.account_uuid || '/' || b.uuid FROM party_debt_base b
            JOIN accounts a ON a.uuid=b.account_uuid AND a.sync_account_name=b.backend
            WHERE b.kind='link' AND b.uuid IN (
                SELECT uuid FROM transactions WHERE account_id=a._id AND (${where ?: "1"}))""",
        args.orEmpty()
    )

// Called only inside the provider's suppressed account import transaction. Remember parties
// created by the legacy name lookup so a stable payment link can replace its own placeholder.
internal fun SupportSQLiteDatabase.withManagedDebts(account: Long, apply: () -> Unit) {
    val backend = query(
        """SELECT backend FROM party_debt_sync JOIN accounts ON sync_account_name=backend
            WHERE enabled=1 AND accounts._id=?""",
        arrayOf(account)
    ).useAndMapToOne { it.getString(0) }
    if (backend == null) {
        apply()
        return
    }
    val last = query("SELECT coalesce(max(_id),0) FROM payee").useAndMapToOne { it.getLong(0) }
    val managed = """debt_uuid IN (SELECT uuid FROM party_debt_base
        WHERE backend=? AND kind='debt')"""
    execSQL("UPDATE debts SET sealed=-1 WHERE sealed=1 AND $managed", arrayOf(backend))
    apply()
    execSQL("UPDATE debts SET sealed=1 WHERE sealed=-1 AND $managed", arrayOf(backend))
    execSQL(
        """INSERT OR IGNORE INTO party_debt_scope (backend, kind, uuid)
            SELECT ?, 'legacy', party_uuid FROM payee WHERE _id>? AND party_uuid IS NOT NULL""",
        arrayOf<Any>(backend, checkNotNull(last))
    )
}
