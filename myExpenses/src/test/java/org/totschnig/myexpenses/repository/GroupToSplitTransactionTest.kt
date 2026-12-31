package org.totschnig.myexpenses.repository

import android.content.ContentValues
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.BaseTestWithRepository
import org.totschnig.myexpenses.db2.groupToSplitTransaction
import org.totschnig.myexpenses.db2.insertTransaction
import org.totschnig.myexpenses.db2.loadTransaction
import org.totschnig.myexpenses.model.CrStatus
import org.totschnig.myexpenses.provider.KEY_ACCOUNTID
import org.totschnig.myexpenses.provider.KEY_CLEARED_TOTAL
import org.totschnig.myexpenses.provider.KEY_RECONCILED_TOTAL
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.provider.appendBooleanQueryParameter
import org.totschnig.myexpenses.provider.getLong
import org.totschnig.myexpenses.provider.useAndMapToOne

@RunWith(RobolectricTestRunner::class)
class GroupToSplitTransactionTest : BaseGroupToSplitTransactionTest(withChangeTriggers = false)

@RunWith(RobolectricTestRunner::class)
class GroupToSplitTransactionTestWithChangeTriggers :
    BaseGroupToSplitTransactionTest(withChangeTriggers = true)

abstract class BaseGroupToSplitTransactionTest(val withChangeTriggers: Boolean) :
    BaseTestWithRepository() {
    private var accountId: Long = 0

    @Before
    fun setUp() {
        accountId = insertAccount(
            "TestAccount 1",
            100,
            syncAccountName = if (withChangeTriggers) "DEBUG" else null
        )
        if (withChangeTriggers) {
            repository.contentResolver.update(
                TransactionProvider.CHANGES_URI.buildUpon()
                    .appendQueryParameter(KEY_ACCOUNTID, accountId.toString())
                    .appendBooleanQueryParameter(TransactionProvider.QUERY_PARAMETER_INIT)
                    .build(),
                ContentValues(0),
                null,
                null
            )
        }
    }

    @Test
    fun testGroupReconciledTransactionsToSplitPreservesCrStatusAndTotals() {
        assertGroupToSplitPreservesCrStatusAndTotals(
            crStatus = CrStatus.RECONCILED,
            expectedClearedTotal = 400L,
            expectedReconciledTotal = 400L
        )
    }

    @Test
    fun testGroupClearedTransactionsToSplitPreservesCrStatusAndTotals() {
        assertGroupToSplitPreservesCrStatusAndTotals(
            crStatus = CrStatus.CLEARED,
            expectedClearedTotal = 400L,
            expectedReconciledTotal = 100L
        )
    }

    private fun assertGroupToSplitPreservesCrStatusAndTotals(
        crStatus: CrStatus,
        expectedClearedTotal: Long,
        expectedReconciledTotal: Long
    ) {
        val tx1 = repository.insertTransaction(
            accountId = accountId,
            amount = 100L,
            crStatus = crStatus
        )
        val tx2 = repository.insertTransaction(
            accountId = accountId,
            amount = 200L,
            crStatus = crStatus
        )
        val expectedTotals = expectedClearedTotal to expectedReconciledTotal
        assertThat(getAccountTotals(accountId)).isEqualTo(expectedTotals)

        val result = repository.groupToSplitTransaction(longArrayOf(tx1.id, tx2.id))
        assertThat(result).isEqualTo(Result.success(true))

        val parentId = repository.contentResolver.query(
            TransactionProvider.TRANSACTIONS_URI,
            arrayOf(KEY_ROWID),
            "$KEY_ACCOUNTID = ? AND parent_id IS NULL",
            arrayOf(accountId.toString()),
            null
        )!!.useAndMapToOne { it.getLong(0) }!!

        val split = repository.loadTransaction(parentId)
        assertThat(split.isSplit).isTrue()
        assertThat(split.data.crStatus).isEqualTo(crStatus)
        assertThat(split.splitParts).hasSize(2)
        split.splitParts!!.forEach { part ->
            assertThat(part.data.crStatus).isEqualTo(crStatus)
        }
        assertThat(getAccountTotals(accountId)).isEqualTo(expectedTotals)
    }

    private fun getAccountTotals(accountId: Long): Pair<Long, Long> =
        repository.contentResolver.query(
            TransactionProvider.ACCOUNTS_FULL_URI,
            null,
            "$KEY_ROWID = ?",
            arrayOf(accountId.toString()),
            null
        )!!.useAndMapToOne {
            it.getLong(KEY_CLEARED_TOTAL) to it.getLong(KEY_RECONCILED_TOTAL)
        }!!
}
