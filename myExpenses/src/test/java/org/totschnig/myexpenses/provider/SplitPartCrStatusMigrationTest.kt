package org.totschnig.myexpenses.provider

import android.content.ContentValues
import androidx.sqlite.db.SupportSQLiteDatabase
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.BaseTestWithRepository
import org.totschnig.myexpenses.db2.archive
import org.totschnig.myexpenses.db2.createSplitTransaction
import org.totschnig.myexpenses.db2.entities.Transaction
import org.totschnig.myexpenses.db2.insertTransaction
import org.totschnig.myexpenses.db2.loadTransaction
import org.totschnig.myexpenses.model.CrStatus
import org.totschnig.myexpenses.model.PREDEFINED_NAME_BANK
import org.totschnig.myexpenses.model.PREDEFINED_NAME_CASH
import org.totschnig.myexpenses.model.generateUuid

@RunWith(RobolectricTestRunner::class)
class SplitPartCrStatusMigrationTest : BaseTestWithRepository() {

    private val db: SupportSQLiteDatabase
        get() = (
            contentResolver.acquireContentProviderClient(
                TransactionProvider.AUTHORITY
            )!!.localContentProvider as TransactionProvider
            ).openHelperForTest.writableDatabase

    @Test
    fun upgradeTo196RepairsCorruptedSplitPartsAndTotals() {
        val accountId = insertAccount("Checking", accountType = PREDEFINED_NAME_BANK)

        val reconciledSplit = createCorruptedSplit(accountId, CrStatus.RECONCILED, -100L, -200L)
        val clearedSplit = createCorruptedSplit(accountId, CrStatus.CLEARED, -250L, -250L)

        // Before migration, corrupted split parts make totals wrong (0 instead of -800 / -300)
        assertThat(getAccountTotals(accountId)).isEqualTo(0L to 0L)

        with(TransactionDatabase(application, prefHandler)) {
            db.upgradeTo196()
        }

        val repairedReconciled = repository.loadTransaction(reconciledSplit.id)
        repairedReconciled.splitParts!!.forEach { part ->
            assertThat(part.data.crStatus).isEqualTo(CrStatus.RECONCILED)
        }

        val repairedCleared = repository.loadTransaction(clearedSplit.id)
        repairedCleared.splitParts!!.forEach { part ->
            assertThat(part.data.crStatus).isEqualTo(CrStatus.CLEARED)
        }

        assertThat(getAccountTotals(accountId)).isEqualTo(-800L to -300L)
    }

    @Test
    fun upgradeTo196RepairsCorruptedSplitPartsInSealedAccount() {
        val accountId = insertAccount("Sealed Checking", accountType = PREDEFINED_NAME_BANK)

        val split = createCorruptedSplit(accountId, CrStatus.RECONCILED, -100L, -200L)

        db.update(
            TABLE_ACCOUNTS,
            ContentValues(1).apply { put(KEY_SEALED, 1) },
            "$KEY_ROWID = ?",
            arrayOf(accountId)
        )

        with(TransactionDatabase(application, prefHandler)) {
            db.upgradeTo196()
        }

        val repaired = repository.loadTransaction(split.id)
        repaired.splitParts!!.forEach { part ->
            assertThat(part.data.crStatus).isEqualTo(CrStatus.RECONCILED)
        }

        // Verify account remains sealed
        val sealed = db.query(
            "SELECT $KEY_SEALED FROM $TABLE_ACCOUNTS WHERE $KEY_ROWID = ?",
            arrayOf(accountId.toString())
        ).use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }
        assertThat(sealed).isEqualTo(1)
    }

    @Test
    fun upgradeTo196DoesNotAlterArchivedVoidTransactions() {
        val accountId = insertAccount("Cash", accountType = PREDEFINED_NAME_CASH)
        val reconciled = repository.insertTransaction(
            accountId,
            100L,
            crStatus = CrStatus.RECONCILED
        )
        val voidTx = repository.insertTransaction(
            accountId,
            -200L,
            crStatus = CrStatus.VOID
        )
        repository.archive(accountId, LocalDate.now() to LocalDate.now())

        with(TransactionDatabase(application, prefHandler)) {
            db.upgradeTo196()
        }

        assertThat(repository.loadTransaction(reconciled.id).data.crStatus)
            .isEqualTo(CrStatus.RECONCILED)
        assertThat(repository.loadTransaction(voidTx.id).data.crStatus)
            .isEqualTo(CrStatus.VOID)
    }

    private fun createCorruptedSplit(
        accountId: Long,
        parentStatus: CrStatus,
        vararg partAmounts: Long
    ) = repository.createSplitTransaction(
        Transaction(
            accountId = accountId,
            amount = partAmounts.sum(),
            categoryId = SPLIT_CATID,
            crStatus = parentStatus,
            uuid = generateUuid()
        ),
        partAmounts.map {
            Transaction(
                accountId = accountId,
                amount = it,
                crStatus = CrStatus.UNRECONCILED,
                uuid = generateUuid()
            )
        }
    )

    private fun getAccountTotals(accountId: Long): Pair<Long, Long> =
        contentResolver.query(
            TransactionProvider.ACCOUNTS_FULL_URI,
            null,
            "$KEY_ROWID = ?",
            arrayOf(accountId.toString()),
            null
        )!!.useAndMapToOne {
            it.getLong(KEY_CLEARED_TOTAL) to it.getLong(KEY_RECONCILED_TOTAL)
        }!!
}
