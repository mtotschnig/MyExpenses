package org.totschnig.myexpenses.provider

// Generated in SQLite so bulk inserts and imports use the same path as provider writes.
private const val NEW_UUID = """lower(hex(randomblob(4)) || '-' || hex(randomblob(2)) ||
    '-4' || substr(hex(randomblob(2)), 2) ||
    '-' || substr('89ab', 1 + (random() & 3), 1) || substr(hex(randomblob(2)), 2) ||
    '-' || hex(randomblob(6)))"""

// Status 0 suppresses only account triggers during a local compound operation. A nested
// incoming sync (status 1) must still suppress the shared journal.
private const val LOCAL_EDIT = "NOT EXISTS (SELECT 1 FROM $TABLE_SYNC_STATE WHERE status IS NOT 0)"
private const val TRACKING =
    "$LOCAL_EDIT AND EXISTS (SELECT 1 FROM $TABLE_PARTY_DEBT_SYNC WHERE enabled=1)"

/**
 * Both fresh and upgraded databases start with the same legacy tables. Keep local foreign keys
 * intact. The journal only records affected identities, never a payment amount or a bank detail.
 * A sync pass must apply the user's selection before exporting any of these local changes.
 */
internal fun partyDebtSyncSchema(): List<String> = buildList {
    add(
        """CREATE TABLE $TABLE_PARTY_DEBT_SYNC (
            backend TEXT PRIMARY KEY NOT NULL,
            enabled INTEGER NOT NULL DEFAULT 0,
            document_uuid TEXT,
            revision INTEGER NOT NULL DEFAULT 0
        )"""
    )
    // Keep the acknowledged base per record. A full snapshot can exceed Android's cursor window.
    add(
        """CREATE TABLE $TABLE_PARTY_DEBT_BASE (
            backend TEXT NOT NULL REFERENCES $TABLE_PARTY_DEBT_SYNC(backend) ON DELETE CASCADE,
            kind TEXT NOT NULL,
            $KEY_UUID TEXT NOT NULL,
            account_uuid TEXT NOT NULL DEFAULT '',
            payload TEXT NOT NULL,
            PRIMARY KEY (backend, kind, $KEY_UUID, account_uuid)
        )"""
    )
    // The local high-water mark is independent of every account's sync sequence.
    add(
        """CREATE TABLE $TABLE_PARTY_DEBT_CHANGES (
            $KEY_ROWID INTEGER PRIMARY KEY AUTOINCREMENT,
            backend TEXT NOT NULL REFERENCES $TABLE_PARTY_DEBT_SYNC(backend) ON DELETE CASCADE,
            kind TEXT NOT NULL,
            $KEY_UUID TEXT NOT NULL,
            account_uuid TEXT NOT NULL DEFAULT '',
            deleted INTEGER NOT NULL DEFAULT 0
        )"""
    )
    add("CREATE INDEX party_debt_pending ON $TABLE_PARTY_DEBT_CHANGES(backend, $KEY_ROWID)")
    addIdentity(
        TABLE_PAYEES,
        KEY_PARTY_UUID,
        "party",
        listOf(KEY_PAYEE_NAME, KEY_SHORT_NAME, KEY_PARENTID)
    )
    addIdentity(
        TABLE_DEBTS,
        KEY_DEBT_UUID,
        "debt",
        listOf(
            KEY_PAYEEID,
            KEY_LABEL,
            KEY_DATE,
            KEY_AMOUNT,
            KEY_CURRENCY,
            KEY_DESCRIPTION,
            KEY_EQUIVALENT_AMOUNT
        )
    )
    addPaymentTriggers()
    addAccountTriggers()
    addConversionTriggers()
}

private fun MutableList<String>.addIdentity(
    table: String,
    uuid: String,
    kind: String,
    fields: List<String>
) {
    // Row zero represents a cleared payee in legacy transaction changes.
    add("ALTER TABLE $table ADD COLUMN $uuid TEXT")
    add("UPDATE $table SET $uuid = $NEW_UUID WHERE $KEY_ROWID > 0")
    add("CREATE UNIQUE INDEX ${table}_sync_uuid ON $table($uuid)")
    add(
        """CREATE TRIGGER ${table}_protect_identity BEFORE UPDATE OF $uuid ON $table
            WHEN old.$uuid IS NOT NULL AND old.$uuid IS NOT new.$uuid
            BEGIN SELECT RAISE(ABORT, 'Cannot change sync identity'); END"""
    )
    val insert = "INSERT INTO $TABLE_PARTY_DEBT_CHANGES (backend, kind, $KEY_UUID, deleted)"
    add(
        """CREATE TRIGGER ${table}_sync_insert AFTER INSERT ON $table WHEN new.$KEY_ROWID > 0
            BEGIN
                UPDATE $table SET $uuid = $NEW_UUID WHERE $KEY_ROWID = new.$KEY_ROWID AND $uuid IS NULL;
                $insert SELECT backend, '$kind', $uuid, 0 FROM $TABLE_PARTY_DEBT_SYNC, $table
                WHERE enabled=1 AND $KEY_ROWID = new.$KEY_ROWID AND $LOCAL_EDIT;
            END"""
    )
    val changed = fields.joinToString(" OR ") { "old.$it IS NOT new.$it" }
    // A temporary -1 during a protected bulk edit is not a close or reopen.
    val sealChange = if (table == TABLE_DEBTS) {
        " OR (old.$KEY_SEALED IN (0,1) AND new.$KEY_SEALED IN (0,1) " +
            "AND old.$KEY_SEALED != new.$KEY_SEALED)"
    } else {
        ""
    }
    add(
        """CREATE TRIGGER ${table}_sync_update AFTER UPDATE ON $table
            WHEN new.$KEY_ROWID > 0 AND ($changed$sealChange) AND $LOCAL_EDIT
            BEGIN
                $insert SELECT backend, '$kind', new.$uuid, 0 FROM $TABLE_PARTY_DEBT_SYNC WHERE enabled=1;
            END"""
    )
    add(
        """CREATE TRIGGER ${table}_sync_delete AFTER DELETE ON $table
            WHEN old.$KEY_ROWID > 0 AND $LOCAL_EDIT
            BEGIN
                $insert SELECT backend, '$kind', old.$uuid, 1 FROM $TABLE_PARTY_DEBT_SYNC WHERE enabled=1;
            END"""
    )
}

private fun MutableList<String>.addPaymentTriggers() {
    val managed = """EXISTS (SELECT 1 FROM party_debt_base b JOIN accounts a
        ON a.uuid=b.account_uuid AND a.sync_account_name=b.backend
        WHERE a._id=old.account_id AND b.kind='link' AND b.uuid=old.uuid)"""
    val oldPayment =
        "(old.$KEY_DEBT_ID IS NOT NULL OR $managed) AND old.$KEY_STATUS != $STATUS_UNCOMMITTED"
    val newPayment = "new.$KEY_DEBT_ID IS NOT NULL AND new.$KEY_STATUS != $STATUS_UNCOMMITTED"
    val moved = "old.$KEY_ACCOUNTID IS NOT new.$KEY_ACCOUNTID OR old.$KEY_UUID IS NOT new.$KEY_UUID"
    val changed = listOf(KEY_DEBT_ID, KEY_PAYEEID, KEY_AMOUNT, KEY_STATUS, KEY_PARENTID)
        .joinToString(" OR ") { "old.$it IS NOT new.$it" }
    val retire = "$oldPayment AND ($moved OR new.$KEY_STATUS = $STATUS_UNCOMMITTED)"
    val active = "new.$KEY_STATUS != $STATUS_UNCOMMITTED " +
        "AND (new.$KEY_DEBT_ID IS NOT NULL OR NOT ($moved))"
    add(
        """CREATE TRIGGER debt_payment_insert AFTER INSERT ON $TABLE_TRANSACTIONS
            WHEN $newPayment AND $TRACKING
            BEGIN
                ${paymentChange("new", "1", false)}
                ${invalidateDebt("new.$KEY_DEBT_ID")}
            END"""
    )
    add(
        """CREATE TRIGGER debt_payment_update AFTER UPDATE ON $TABLE_TRANSACTIONS
            WHEN (($oldPayment) OR ($newPayment)) AND ($changed OR $moved) AND $TRACKING
            BEGIN
                ${paymentChange("old", retire, true)}
                ${paymentChange("new", active, false)}
                ${invalidateDebt("old.$KEY_DEBT_ID, new.$KEY_DEBT_ID")}
            END"""
    )
    add(
        """CREATE TRIGGER debt_payment_delete BEFORE DELETE ON $TABLE_TRANSACTIONS
            WHEN $oldPayment AND $TRACKING
            BEGIN
                ${paymentChange("old", "1", true)}
                ${invalidateDebt("old.$KEY_DEBT_ID")}
            END"""
    )
}

// During a cascading account delete the parent is already gone when the payment triggers run.
private fun MutableList<String>.addAccountTriggers() {
    val changed = "old.$KEY_UUID IS NOT new.$KEY_UUID " +
        "OR old.$KEY_SYNC_ACCOUNT_NAME IS NOT new.$KEY_SYNC_ACCOUNT_NAME"
    val payments = "SELECT $KEY_DEBT_ID FROM $TABLE_TRANSACTIONS " +
        "WHERE $KEY_ACCOUNTID=old.$KEY_ROWID AND $KEY_STATUS != $STATUS_UNCOMMITTED"
    val retire = accountLinks("old", 1)
    add(
        """CREATE TRIGGER debt_account_delete BEFORE DELETE ON $TABLE_ACCOUNTS
            WHEN $TRACKING
            BEGIN $retire END"""
    )
    add(
        """CREATE TRIGGER debt_account_update AFTER UPDATE OF $KEY_UUID, $KEY_SYNC_ACCOUNT_NAME ON $TABLE_ACCOUNTS
            WHEN ($changed) AND $TRACKING
            BEGIN
                $retire
                ${accountLinks("new", 0)}
                ${invalidateDebt(payments)}
            END"""
    )
}

private fun accountLinks(row: String, deleted: Int) = """
    INSERT INTO $TABLE_PARTY_DEBT_CHANGES (backend, kind, $KEY_UUID, account_uuid, deleted)
    SELECT backend, 'link', t.$KEY_UUID, $row.$KEY_UUID, $deleted
    FROM $TABLE_PARTY_DEBT_SYNC JOIN $TABLE_TRANSACTIONS t ON t.$KEY_ACCOUNTID = $row.$KEY_ROWID
    WHERE enabled=1 AND backend=$row.$KEY_SYNC_ACCOUNT_NAME AND $row.$KEY_UUID IS NOT NULL
    AND t.$KEY_DEBT_ID IS NOT NULL AND t.$KEY_UUID IS NOT NULL AND t.$KEY_STATUS != $STATUS_UNCOMMITTED;
"""

// A foreign split's deduction depends on the parent even when the child itself did not change.
private fun MutableList<String>.addConversionTriggers() {
    fun affected(rowId: String) = invalidateDebt(
        "SELECT $KEY_DEBT_ID FROM $TABLE_TRANSACTIONS WHERE $KEY_STATUS != $STATUS_UNCOMMITTED " +
            "AND ($KEY_ROWID = $rowId OR $KEY_PARENTID = $rowId)"
    )
    for (operation in listOf("INSERT", "UPDATE", "DELETE")) {
        val row = if (operation == "DELETE") "old" else "new"
        add(
            """CREATE TRIGGER debt_equivalent_$operation AFTER $operation ON $TABLE_EQUIVALENT_AMOUNTS
                WHEN $TRACKING
                BEGIN ${affected("$row.$KEY_TRANSACTIONID")} END"""
        )
    }
    add(
        """CREATE TRIGGER debt_split_amount AFTER UPDATE OF $KEY_AMOUNT ON $TABLE_TRANSACTIONS
            WHEN old.$KEY_AMOUNT IS NOT new.$KEY_AMOUNT AND new.$KEY_CATID = $SPLIT_CATID AND $TRACKING
            BEGIN ${affected("new.$KEY_ROWID")} END"""
    )
}

// Even a private payment affects coverage. Only the linked account's own backend may see its key.
private fun invalidateDebt(ids: String) = """
    INSERT INTO $TABLE_PARTY_DEBT_CHANGES (backend, kind, $KEY_UUID)
    SELECT backend, 'debt', $KEY_DEBT_UUID FROM $TABLE_PARTY_DEBT_SYNC, $TABLE_DEBTS
    WHERE enabled=1 AND $KEY_ROWID IN ($ids);
"""

private fun paymentChange(row: String, condition: String, deleted: Boolean) = """
    INSERT INTO $TABLE_PARTY_DEBT_CHANGES (backend, kind, $KEY_UUID, account_uuid, deleted)
    SELECT backend, 'link', $row.$KEY_UUID, a.$KEY_UUID, ${if (deleted) 1 else 0}
    FROM $TABLE_PARTY_DEBT_SYNC JOIN $TABLE_ACCOUNTS a ON a.$KEY_SYNC_ACCOUNT_NAME = backend
    WHERE enabled=1 AND a.$KEY_ROWID = $row.$KEY_ACCOUNTID AND a.$KEY_UUID IS NOT NULL
    AND $row.$KEY_UUID IS NOT NULL AND ($condition);
"""
