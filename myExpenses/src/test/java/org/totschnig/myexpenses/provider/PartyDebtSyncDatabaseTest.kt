package org.totschnig.myexpenses.provider

import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PartyDebtSyncDatabaseTest {
    @get:Rule
    val files = TemporaryFolder()

    private lateinit var original: File
    private lateinit var db: SQLiteDatabase

    @Before
    fun populateLegacyDatabase() {
        original = File(files.root, "original.db")
        db = SQLiteDatabase.openOrCreateDatabase(original, null)
        db.setForeignKeyConstraintsEnabled(true)
        db.execSQL(PAYEE_CREATE)
        db.execSQL(PAYEE_UNIQUE_INDEX)
        db.execSQL("CREATE TABLE _sync_state (status INTEGER)")
        db.execSQL(
            "CREATE TABLE accounts (_id INTEGER PRIMARY KEY, uuid TEXT, sync_account_name TEXT)"
        )
        db.execSQL(
            """CREATE TABLE debts (_id INTEGER PRIMARY KEY, payee_id INTEGER REFERENCES payee(_id) ON DELETE CASCADE,
                label TEXT, description TEXT, date INTEGER, amount INTEGER, currency TEXT, equivalent_amount INTEGER,
                sealed INTEGER DEFAULT 0)"""
        )
        db.execSQL(
            """CREATE TABLE transactions (_id INTEGER PRIMARY KEY, account_id INTEGER REFERENCES accounts(_id)
                ON DELETE CASCADE, uuid TEXT, amount INTEGER, status INTEGER DEFAULT 0, parent_id INTEGER,
                cat_id INTEGER, payee_id INTEGER, debt_id INTEGER REFERENCES debts(_id) ON DELETE SET NULL)"""
        )
        db.execSQL(
            "CREATE TABLE equivalent_amounts " +
                "(transaction_id INTEGER, equivalent_amount INTEGER, currency TEXT)"
        )
        db.execSQL("INSERT INTO payee (_id,name) VALUES (0,'__NULL__'),(1,'Club')")
        db.execSQL("INSERT INTO payee (_id,name,iban) VALUES (2,'Club','synthetic')")
        db.execSQL(
            "INSERT INTO debts (_id,payee_id,amount,sealed) VALUES (1,1,10000,1),(2,2,-10000,0)"
        )
        db.execSQL("INSERT INTO accounts VALUES (1,'a','one'),(2,'b','one'),(3,'private',NULL)")
        db.execSQL(
            "INSERT INTO transactions (_id,account_id,uuid,amount,debt_id) VALUES (1,1,'t',2500,1)"
        )
        partyDebtSyncSchema().forEach { db.execSQL(it) }
    }

    @After
    fun closeDatabase() = db.close()

    private fun values(sql: String) = db.rawQuery(sql, null).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(cursor.getString(0))
        }
    }

    private fun changes(backend: String = "one") = values(
        "SELECT kind || ':' || deleted FROM party_debt_changes " +
            "WHERE backend = '$backend' ORDER BY _id"
    )

    private fun enable() {
        db.execSQL("INSERT INTO party_debt_sync (backend,enabled) VALUES ('one',1),('two',1)")
    }

    @Test
    fun backfillPreservesReferencesAndSkipsTheNullPayee() {
        val query = "SELECT party_uuid FROM payee WHERE _id > 0 " +
            "UNION ALL SELECT debt_uuid FROM debts"
        val ids = values(query)
        assertThat(ids).hasSize(4)
        assertThat(ids).containsNoDuplicates()
        ids.forEach { assertThat(UUID.fromString(it).version()).isEqualTo(4) }
        assertThat(values("SELECT _id FROM payee WHERE party_uuid IS NULL")).containsExactly("0")
        assertThat(
            values("SELECT d.amount - t.amount FROM debts d JOIN transactions t ON t.debt_id=d._id")
        ).containsExactly("7500")
        db.execSQL("UPDATE payee SET name='Renamed' WHERE _id=1")
        assertThat(values(query)).containsExactlyElementsIn(ids)
        assertThat(values("SELECT * FROM party_debt_changes")).isEmpty()
        assertThat(values("PRAGMA foreign_key_check")).isEmpty()
    }

    @Test
    fun insertsGenerateOrPreserveIdentitiesEvenDuringRemoteApply() {
        enable()
        db.execSQL("INSERT INTO payee (name) VALUES ('New')")
        db.execSQL("INSERT INTO debts (payee_id,amount) VALUES (3,500)")
        assertThat(values("SELECT party_uuid FROM payee WHERE _id=3").single()).isNotEmpty()
        assertThat(values("SELECT debt_uuid FROM debts WHERE _id=3").single()).isNotEmpty()
        db.execSQL("INSERT INTO _sync_state VALUES (1)")
        val uuid = UUID.randomUUID().toString()
        db.execSQL("INSERT INTO payee (name,party_uuid) VALUES ('Remote','$uuid')")
        db.execSQL("INSERT INTO debts (payee_id) VALUES (4)")
        db.execSQL("UPDATE transactions SET debt_id=2")
        db.execSQL("DELETE FROM _sync_state")
        assertThat(values("SELECT party_uuid FROM payee WHERE _id=4")).containsExactly(uuid)
        assertThat(values("SELECT debt_uuid FROM debts WHERE _id=4").single()).isNotEmpty()
        assertThat(changes()).containsExactly("party:0", "debt:0").inOrder()
    }

    @Test
    fun restoredDatabasePreservesKeysAndContinuesTracking() {
        enable()
        db.execSQL("UPDATE debts SET amount=-9000 WHERE _id=2")
        val query = "SELECT party_uuid || debt_uuid FROM payee " +
            "JOIN debts ON payee._id=payee_id WHERE debts._id=2"
        val identities = values(query).single()
        db.close()
        val copy = original.copyTo(File(files.root, "restored.db"))
        db = SQLiteDatabase.openOrCreateDatabase(copy, null)
        assertThat(values(query)).containsExactly(identities)
        assertThat(changes()).containsExactly("debt:0")
        db.execSQL("UPDATE payee SET name='Restored' WHERE _id=2")
        assertThat(changes()).containsExactly("debt:0", "party:0").inOrder()
        assertThat(values("PRAGMA foreign_key_check")).isEmpty()
    }

    @Test
    fun identitiesCannotBeReassignedOrDuplicated() {
        enable()
        assertThrows(SQLiteConstraintException::class.java) {
            db.execSQL("UPDATE debts SET debt_uuid=NULL WHERE _id=1")
        }
        assertThrows(SQLiteConstraintException::class.java) {
            db.execSQL(
                "INSERT INTO payee (name,party_uuid) " +
                    "SELECT 'Copy',party_uuid FROM payee WHERE _id=1"
            )
        }
        assertThat(changes()).isEmpty()
    }

    @Test
    fun editsAndCascadesAreTransactional() {
        enable()
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM payee WHERE _id=2")
            assertThat(changes()).containsExactly("party:1", "debt:1")
        } finally {
            db.endTransaction()
        }
        assertThat(changes()).isEmpty()
        db.execSQL("UPDATE debts SET sealed=-1 WHERE _id=1")
        db.execSQL("UPDATE debts SET sealed=1 WHERE _id=1")
        db.execSQL("UPDATE debts SET amount=amount")
        db.execSQL("UPDATE payee SET iban='changed' WHERE _id=2")
        assertThat(changes()).isEmpty()
        db.execSQL("UPDATE debts SET sealed=0 WHERE _id=1")
        db.execSQL("UPDATE payee SET parent_id=1 WHERE _id=2")
        db.execSQL("UPDATE debts SET payee_id=1 WHERE _id=2")
        db.execSQL("DELETE FROM payee WHERE _id=2")
        assertThat(changes()).containsExactly("debt:0", "party:0", "debt:0", "party:1").inOrder()
    }

    @Test
    fun movesUnlinksAndPrivatePaymentsRespectBackendBoundaries() {
        enable()
        db.execSQL("UPDATE transactions SET account_id=2 WHERE _id=1")
        db.execSQL("UPDATE transactions SET debt_id=NULL WHERE _id=1")
        db.execSQL(
            "INSERT INTO transactions (account_id,uuid,debt_id,status) VALUES (1,'draft',2,2)"
        )
        db.execSQL("INSERT INTO transactions (account_id,uuid,debt_id) VALUES (3,'hidden',2)")
        assertThat(
            values(
                "SELECT account_uuid || ':' || uuid || ':' || deleted " +
                    "FROM party_debt_changes WHERE kind='link'"
            )
        ).containsExactly("a:t:1", "b:t:0", "b:t:0")
        assertThat(changes("two")).doesNotContain("link:0")
        assertThat(changes("two")).contains("debt:0")
        assertThat(values("SELECT uuid FROM party_debt_changes WHERE uuid IN ('draft','hidden')"))
            .isEmpty()
    }

    @Test
    fun removingAnAccountRetiresItsLinksBeforeTheCascade() {
        enable()
        db.execSQL("UPDATE accounts SET sync_account_name='two' WHERE _id=1")
        db.execSQL("DELETE FROM accounts WHERE _id=1")
        assertThat(
            values(
                "SELECT backend || deleted FROM party_debt_changes WHERE kind='link' ORDER BY _id"
            )
        ).containsExactly("one1", "two0", "two1").inOrder()
        assertThat(values("SELECT _id FROM transactions")).isEmpty()
        assertThat(values("SELECT _id FROM debts")).hasSize(2)
    }

    @Test
    fun changesToSplitConversionInvalidateTheChildDebt() {
        db.execSQL(
            "INSERT INTO transactions (_id,account_id,uuid,amount,cat_id) VALUES (2,1,'p',5000,0)"
        )
        db.execSQL("UPDATE transactions SET parent_id=2 WHERE _id=1")
        enable()
        db.execSQL("INSERT INTO equivalent_amounts VALUES (2,20000,'PLN')")
        db.execSQL("UPDATE equivalent_amounts SET equivalent_amount=22000")
        db.execSQL("UPDATE transactions SET amount=5500 WHERE _id=2")
        db.execSQL("DELETE FROM equivalent_amounts")
        assertThat(changes()).containsExactly("debt:0", "debt:0", "debt:0", "debt:0")
    }

    @Test
    fun deletingDebtPreservesThePaymentAndRecordsItsUnlink() {
        enable()
        db.execSQL("DELETE FROM debts WHERE _id=1")
        assertThat(values("SELECT uuid FROM transactions WHERE debt_id IS NULL"))
            .containsExactly("t")
        assertThat(changes()).containsExactly("link:0", "debt:1")
    }
}
