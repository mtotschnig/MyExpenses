package org.totschnig.myexpenses.provider

import android.content.ContentValues
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.db2.RepositoryTransaction
import org.totschnig.myexpenses.db2.createDualSplitTransaction
import org.totschnig.myexpenses.db2.createSplitTransaction
import org.totschnig.myexpenses.db2.createTransaction
import org.totschnig.myexpenses.db2.entities.Transaction
import org.totschnig.myexpenses.db2.findSiblingParentId
import org.totschnig.myexpenses.db2.loadSplitParts
import org.totschnig.myexpenses.db2.loadTransactions
import org.totschnig.myexpenses.db2.transactionExists
import org.totschnig.myexpenses.model.generateUuid
import org.totschnig.myexpenses.provider.TransactionProvider.UNSPLIT_URI

@RunWith(RobolectricTestRunner::class)
class UnsplitTest : TransactionProviderBaseTest() {
    val uuidPart1 = generateUuid()
    val uuidPart2 = generateUuid()
    lateinit var transaction: RepositoryTransaction

    @Before
    fun setupSplitTransaction() {
        transaction = repository.createSplitTransaction(
            parentTransaction = Transaction(
                categoryId = SPLIT_CATID,
                amount = 100L,
                accountId = accountId,
                uuid = generateUuid()
            ),
            splitTransactions = listOf(
                Transaction(
                    amount = 50L,
                    accountId = accountId,
                    uuid = uuidPart1
                ),
                Transaction(
                    amount = 50L,
                    accountId = accountId,
                    uuid = uuidPart2
                )
            )
        )
    }

    @Test
    fun unsplitByRowId() = runTest {
        testUnsplit {
            it.put(KEY_ROWID, transaction.id)
        }
    }

    // used from SyncAdapter
    @Test
    fun unsplitByUuId() = runTest {
        testUnsplit {
            it.put(KEY_UUID, transaction.data.uuid)
        }
    }

    @Suppress("LongMethod")
    @Test
    fun unsplitDualSplitByRowId() = runTest {
        val accountB = insertAccount("Account B")
        val transferPartUuid1 = generateUuid()
        val transferPartUuid2 = generateUuid()
        val splitA = repository.createTransaction(
            RepositoryTransaction(
                data = Transaction(
                    accountId = accountId,
                    amount = 300L,
                    categoryId = SPLIT_CATID,
                    uuid = generateUuid()
                ),
                splitParts = listOf(
                    RepositoryTransaction(
                        data = Transaction(
                            accountId = accountId,
                            amount = 100L,
                            transferAccountId = accountB,
                            uuid = transferPartUuid1
                        ),
                        transferPeer = Transaction(
                            accountId = accountB,
                            amount = -100L,
                            transferAccountId = accountId,
                            uuid = transferPartUuid1
                        )
                    ),
                    RepositoryTransaction(
                        data = Transaction(
                            accountId = accountId,
                            amount = 200L,
                            transferAccountId = accountB,
                            uuid = transferPartUuid2
                        ),
                        transferPeer = Transaction(
                            accountId = accountB,
                            amount = -200L,
                            transferAccountId = accountId,
                            uuid = transferPartUuid2
                        )
                    )
                )
            )
        )
        val parentBId = repository.findSiblingParentId(splitA.id)!!

        assertThat(
            provider.update(
                UNSPLIT_URI,
                ContentValues(1).apply { put(KEY_ROWID, splitA.id) },
                null
            )
        ).isEqualTo(3)

        assertThat(repository.transactionExists(splitA.id)).isFalse()
        assertThat(repository.transactionExists(parentBId)).isTrue()
        val partsB = repository.loadSplitParts(parentBId)
        assertThat(partsB).hasSize(2)
        val promotedA = repository.loadTransactions(accountId).filter {
            it.uuid == transferPartUuid1 || it.uuid == transferPartUuid2
        }
        assertThat(promotedA).hasSize(2)
        assertThat(promotedA.all { it.parentId == null }).isTrue()
        assertThat(
            promotedA.map {
                it.transferPeerId
            }
        ).containsExactlyElementsIn(partsB.map { it.id })
    }

    @Test
    fun unsplitLegacyDualSplitWithSharedParentUuidByRowId() = runTest {
        val accountB = insertAccount("Account B")
        val sharedParentUuid = generateUuid()
        val transferPartUuid1 = generateUuid()
        val transferPartUuid2 = generateUuid()
        val (parentA, parentB) = createLegacySharedUuidDualSplit(
            accountB,
            sharedParentUuid,
            transferPartUuid1,
            transferPartUuid2
        )

        assertThat(
            provider.update(
                UNSPLIT_URI,
                ContentValues(1).apply { put(KEY_ROWID, parentA.id) },
                null
            )
        ).isEqualTo(3)

        assertThat(repository.transactionExists(parentA.id)).isFalse()
        assertThat(repository.transactionExists(parentB.id)).isTrue()
        assertThat(repository.loadSplitParts(parentB.id)).hasSize(2)
    }

    @Test
    fun unsplitLegacyDualSplitWithSharedParentUuidByUuidAndAccountId() = runTest {
        val accountB = insertAccount("Account B")
        val sharedParentUuid = generateUuid()
        val transferPartUuid1 = generateUuid()
        val transferPartUuid2 = generateUuid()
        val (parentA, parentB) = createLegacySharedUuidDualSplit(
            accountB,
            sharedParentUuid,
            transferPartUuid1,
            transferPartUuid2
        )

        // Unsplit the second parent via sync (UUID + accountId)
        assertThat(
            provider.update(
                UNSPLIT_URI.fromSyncAdapter(),
                ContentValues(2).apply {
                    put(KEY_UUID, sharedParentUuid)
                    put(KEY_ACCOUNTID, accountB)
                },
                null
            )
        ).isEqualTo(3)

        assertThat(repository.transactionExists(parentA.id)).isTrue()
        assertThat(repository.loadSplitParts(parentA.id)).hasSize(2)
        assertThat(repository.transactionExists(parentB.id)).isFalse()
        val promotedB = repository.loadTransactions(accountB)
        assertThat(promotedB).hasSize(2)
        assertThat(promotedB.all { it.parentId == null }).isTrue()
        assertThat(promotedB.map { it.uuid }).containsExactly(transferPartUuid1, transferPartUuid2)
    }

    private fun createLegacySharedUuidDualSplit(
        accountB: Long,
        sharedParentUuid: String,
        partUuid1: String,
        partUuid2: String
    ): Pair<RepositoryTransaction, RepositoryTransaction> {
        val partA1 = Transaction(
            accountId = accountId,
            amount = 100L,
            transferAccountId = accountB,
            uuid = partUuid1
        )
        val partB1 = Transaction(
            accountId = accountB,
            amount = -100L,
            transferAccountId = accountId,
            uuid = partUuid1
        )
        val partA2 = Transaction(
            accountId = accountId,
            amount = 200L,
            transferAccountId = accountB,
            uuid = partUuid2
        )
        val partB2 = Transaction(
            accountId = accountB,
            amount = -200L,
            transferAccountId = accountId,
            uuid = partUuid2
        )
        return repository.createDualSplitTransaction(
            parent1 = Transaction(
                accountId = accountId,
                amount = 300L,
                categoryId = SPLIT_CATID,
                uuid = sharedParentUuid
            ),
            parts1 = listOf(partA1 to partB1, partA2 to partB2),
            parent2 = Transaction(
                accountId = accountB,
                amount = -300L,
                categoryId = SPLIT_CATID,
                uuid = sharedParentUuid
            ),
            parts2 = listOf(partB1 to partA1, partB2 to partA2)
        )
    }

    private suspend fun testUnsplit(configureValues: (ContentValues) -> Unit) {
        assertThat(
            provider.update(
                UNSPLIT_URI,
                ContentValues(1).apply { configureValues(this) },
                null
            )
        ).isEqualTo(3)
        val transactions = repository.loadTransactions(accountId)
        assertThat(transactions.all { it.parentId == null }).isTrue()
        assertThat(transactions.map { it.uuid }).containsExactly(uuidPart1, uuidPart2)
    }
}
