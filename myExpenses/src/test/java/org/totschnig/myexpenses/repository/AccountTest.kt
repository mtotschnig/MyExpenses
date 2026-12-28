package org.totschnig.myexpenses.repository

import android.content.ContentUris
import android.content.ContentValues
import android.database.sqlite.SQLiteConstraintException
import androidx.core.database.getLongOrNull
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.BaseTestWithRepository
import org.totschnig.myexpenses.db2.deleteAccount
import org.totschnig.myexpenses.db2.insertTransaction
import org.totschnig.myexpenses.db2.insertTransfer
import org.totschnig.myexpenses.db2.setAccountProperty
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.generateUuid
import org.totschnig.myexpenses.provider.KEY_ACCOUNTID
import org.totschnig.myexpenses.provider.KEY_AMOUNT
import org.totschnig.myexpenses.provider.KEY_DATE
import org.totschnig.myexpenses.provider.KEY_SEALED
import org.totschnig.myexpenses.provider.KEY_SYNC_SEQUENCE_LOCAL
import org.totschnig.myexpenses.provider.KEY_TRANSFER_ACCOUNT
import org.totschnig.myexpenses.provider.KEY_TRANSFER_PEER
import org.totschnig.myexpenses.provider.KEY_UUID
import org.totschnig.myexpenses.provider.KEY_VALUE_DATE
import org.totschnig.myexpenses.provider.TransactionProvider

@RunWith(RobolectricTestRunner::class)
class AccountTest : BaseTestWithRepository() {

    @Test(expected = SQLiteConstraintException::class)
    fun deleteTransactionInSealedAccount() {
        val currencyUnit = CurrencyUnit.DebugInstance
        val account =
            insertAccount(label = "Account 1", currency = currencyUnit.code, openingBalance = 100L)
        val transaction = repository.insertTransaction(accountId = account, amount = 100L)
        closeAccount(account)
        repository.deleteTransaction(transaction.id)
    }

    @Test
    fun deleteAccountWithTransferLinkedToSealedAccount() {
        val currencyUnit = CurrencyUnit.DebugInstance
        val account1 =
            insertAccount(label = "Account 1", currency = currencyUnit.code, openingBalance = 100L)
        val account2 =
            insertAccount(label = "Account 2", currency = currencyUnit.code, openingBalance = 100L)
        repository.insertTransfer(account1, account2, 100L)
        closeAccount(account2)
        repository.deleteAccount(account1)
    }

    @Test
    fun deleteAccountReferencedByOrphanedTransferInSyncedAccount() {
        val currencyUnit = CurrencyUnit.DebugInstance
        val syncedAccount = insertAccount(
            label = "Synced Account",
            currency = currencyUnit.code,
            syncAccountName = "sync-backend"
        )
        repository.setAccountProperty(syncedAccount, KEY_SYNC_SEQUENCE_LOCAL, 1)
        val accountToDelete = insertAccount(
            label = "Account To Delete",
            currency = currencyUnit.code
        )
        val now = System.currentTimeMillis() / 1000
        val orphanedTxId = ContentUris.parseId(
            contentResolver.insert(
                TransactionProvider.TRANSACTIONS_URI,
                ContentValues().apply {
                    put(KEY_ACCOUNTID, syncedAccount)
                    put(KEY_TRANSFER_ACCOUNT, accountToDelete)
                    putNull(KEY_TRANSFER_PEER)
                    put(KEY_AMOUNT, -500L)
                    put(KEY_DATE, now)
                    put(KEY_VALUE_DATE, now)
                    put(KEY_UUID, generateUuid())
                }
            )!!
        )

        repository.deleteAccount(accountToDelete)

        contentResolver.query(
            ContentUris.withAppendedId(TransactionProvider.TRANSACTIONS_URI, orphanedTxId),
            arrayOf(KEY_TRANSFER_ACCOUNT, KEY_TRANSFER_PEER),
            null,
            null,
            null
        )!!.use {
            assertThat(it.moveToFirst()).isTrue()
            assertThat(it.getLongOrNull(0)).isNull()
            assertThat(it.getLongOrNull(1)).isNull()
        }
    }

    @Test
    fun updateTransferAccountOnSyncedTransactionRecordsNewTransferAccountInChanges() {
        val currencyUnit = CurrencyUnit.DebugInstance
        val syncedAccount = insertAccount(
            label = "Synced Account",
            currency = currencyUnit.code,
            syncAccountName = "sync-backend"
        )
        repository.setAccountProperty(syncedAccount, KEY_SYNC_SEQUENCE_LOCAL, 1)
        val targetAccount1 = insertAccount(label = "Target 1", currency = currencyUnit.code)
        val targetAccount2 = insertAccount(label = "Target 2", currency = currencyUnit.code)
        val transfer = repository.insertTransfer(syncedAccount, targetAccount1, 100L)

        contentResolver.update(
            ContentUris.withAppendedId(TransactionProvider.TRANSACTIONS_URI, transfer.id),
            ContentValues().apply {
                put(KEY_TRANSFER_ACCOUNT, targetAccount2)
            },
            null,
            null
        )

        contentResolver.query(
            TransactionProvider.CHANGES_URI.buildUpon()
                .appendQueryParameter(KEY_ACCOUNTID, syncedAccount.toString())
                .appendQueryParameter(KEY_SYNC_SEQUENCE_LOCAL, "1")
                .build(),
            arrayOf(KEY_TRANSFER_ACCOUNT),
            null,
            null,
            null
        )!!.use { cursor ->
            val transferAccounts = buildList {
                while (cursor.moveToNext()) {
                    add(cursor.getLongOrNull(0))
                }
            }
            assertThat(transferAccounts).contains(targetAccount2)
        }
    }

    private fun closeAccount(accountId: Long) {
        repository.setAccountProperty(accountId, KEY_SEALED, true)
    }
}
