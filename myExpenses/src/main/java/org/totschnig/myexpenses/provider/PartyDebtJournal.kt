package org.totschnig.myexpenses.provider

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.transaction

/** A change identifies a record to re-read, never permission to share that record. */
internal data class PartyDebtChange(
    val id: Long,
    val kind: String,
    val uuid: String,
    val accountUuid: String,
    val deleted: Boolean
)

internal class PartyDebtJournal(
    private val db: SupportSQLiteDatabase,
    private val backend: String
) {
    // Re-enabling requires a full comparison with the saved base for edits made while disabled.
    fun setEnabled(enabled: Boolean) = db.transaction {
        if (enabled) {
            execSQL(
                "INSERT OR IGNORE INTO $TABLE_PARTY_DEBT_SYNC (backend) VALUES (?)",
                arrayOf(backend)
            )
        }
        execSQL(
            "UPDATE $TABLE_PARTY_DEBT_SYNC SET enabled=? WHERE backend=?",
            arrayOf<Any>(if (enabled) 1 else 0, backend)
        )
    }

    fun pending(): List<PartyDebtChange> = db.query(
        """SELECT $KEY_ROWID, kind, $KEY_UUID, account_uuid, deleted FROM $TABLE_PARTY_DEBT_CHANGES
            WHERE backend=? ORDER BY $KEY_ROWID""",
        arrayOf(backend)
    ).use { cursor ->
        val id = cursor.getColumnIndexOrThrow(KEY_ROWID)
        val kind = cursor.getColumnIndexOrThrow("kind")
        val uuid = cursor.getColumnIndexOrThrow(KEY_UUID)
        val account = cursor.getColumnIndexOrThrow("account_uuid")
        val deleted = cursor.getColumnIndexOrThrow("deleted")
        buildList {
            while (cursor.moveToNext()) {
                add(
                    PartyDebtChange(
                        cursor.getLong(id),
                        cursor.getString(kind),
                        cursor.getString(uuid),
                        cursor.getString(account),
                        cursor.getInt(deleted) != 0
                    )
                )
            }
        }
    }

    /** Commit the acknowledged snapshot and only the prefix captured before the network request. */
    fun acknowledge(
        documentUuid: String,
        revision: Long,
        throughId: Long,
        records: Sequence<BaseRecord>
    ) = db.transaction {
        val updated = compileStatement(
            """UPDATE $TABLE_PARTY_DEBT_SYNC SET document_uuid=?, revision=?
                WHERE backend=? AND enabled=1 AND (document_uuid IS NULL OR document_uuid=?)
                AND revision<=?"""
        ).use {
            var index = 1
            it.bindString(index++, documentUuid)
            it.bindLong(index++, revision)
            it.bindString(index++, backend)
            it.bindString(index++, documentUuid)
            it.bindLong(index, revision)
            it.executeUpdateDelete()
        }
        check(updated == 1) { "Disabled backend, replaced document or stale revision" }
        delete(TABLE_PARTY_DEBT_BASE, "backend=?", arrayOf(backend))
        compileStatement(
            """INSERT INTO $TABLE_PARTY_DEBT_BASE (backend, kind, $KEY_UUID, account_uuid, payload)
                VALUES (?,?,?,?,?)"""
        ).use { statement ->
            statement.bindString(1, backend)
            records.forEach {
                var index = 2
                statement.bindString(index++, it.kind)
                statement.bindString(index++, it.uuid)
                statement.bindString(index++, it.accountUuid)
                statement.bindString(index, it.payload)
                statement.executeInsert()
            }
        }
        delete(
            TABLE_PARTY_DEBT_CHANGES,
            "backend=? AND $KEY_ROWID<=?",
            arrayOf<Any>(backend, throughId)
        )
        Unit
    }

    class BaseRecord(
        val kind: String,
        val uuid: String,
        val payload: String,
        val accountUuid: String = ""
    )
}
