package org.totschnig.myexpenses.viewmodel

import android.content.ContentUris
import android.content.ContentValues
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Job
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.totschnig.myexpenses.db2.findAccountByUuid
import org.totschnig.myexpenses.db2.insertTransaction
import org.totschnig.myexpenses.db2.loadAccount
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.provider.KEY_DEBT_ID
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.KEY_SEALED
import org.totschnig.myexpenses.provider.PayeeInfo
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.sync.json.AccountMetaData
import org.totschnig.myexpenses.viewmodel.SetupSyncViewModel.SetupProgress
import org.totschnig.myexpenses.viewmodel.SetupSyncViewModel.SyncSource
import org.totschnig.myexpenses.viewmodel.SyncViewModel.LocalAccount
import org.totschnig.myexpenses.viewmodel.data.Debt

@RunWith(AndroidJUnit4::class)
class SetupSyncViewModelTest : BaseViewModelTest() {

    private lateinit var viewModel: SetupSyncViewModel

    @Before
    fun setUp() {
        viewModel = SetupSyncViewModel(application)
        application.appComponent.inject(viewModel)
    }

    private fun linkSealedDebt(accountId: Long) {
        val tx = repository.insertTransaction(accountId = accountId, amount = -100L)
        val payeeId = ContentUris.parseId(
            contentResolver.insert(
                TransactionProvider.PAYEES_URI,
                PayeeInfo("Debt Payee").contentValues
            )!!
        )
        val debtId = ContentUris.parseId(
            contentResolver.insert(
                TransactionProvider.DEBTS_URI,
                Debt(
                    0,
                    "Sealed Debt",
                    "",
                    payeeId,
                    100L,
                    CurrencyUnit.DebugInstance,
                    System.currentTimeMillis() / 1000
                ).toContentValues()
            )!!
        )
        contentResolver.update(
            TransactionProvider.TRANSACTIONS_URI,
            ContentValues(1).apply { put(KEY_DEBT_ID, debtId) },
            "$KEY_ROWID = ?",
            arrayOf(tx.id.toString())
        )
        contentResolver.update(
            ContentUris.withAppendedId(TransactionProvider.DEBTS_URI, debtId),
            ContentValues(1).apply { put(KEY_SEALED, 1) },
            null,
            null
        )
    }

    private fun remoteConflict(
        account: Account,
        remoteLabel: String = account.label
    ) = Triple(
        LocalAccount(
            id = account.id,
            label = account.label,
            uuid = account.uuid!!,
            isSynced = false,
            isSealed = false
        ),
        AccountMetaData.from(
            account.copy(label = remoteLabel),
            currencyContext.homeCurrencyString
        ),
        SyncSource.REMOTE
    )

    private fun awaitJob(job: Job) {
        val deadline = System.currentTimeMillis() + 10_000
        while (job.isActive && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun setupSynchronizationHandlesPerAccountRemoteConflictFailureWithoutBlockingOtherAccounts() {
        val failingAccountId = insertAccount(label = "Failing Account")
        val failingAccount = repository.loadAccount(failingAccountId)!!
        linkSealedDebt(failingAccountId)

        val succeedingAccountId = insertAccount(label = "Succeeding Account")
        val succeedingAccount = repository.loadAccount(succeedingAccountId)!!

        val syncAccountName = "test-sync-backend"
        val job = viewModel.setupSynchronization(
            accountName = syncAccountName,
            localAccounts = emptyList(),
            remoteAccounts = emptyList(),
            conflicts = listOf(
                remoteConflict(failingAccount),
                remoteConflict(succeedingAccount, remoteLabel = "Remote Label")
            )
        )!!
        awaitJob(job)

        assertThat(job.isCompleted).isTrue()
        assertThat(viewModel.progress).isEqualTo(SetupProgress.COMPLETED)
        assertThat(viewModel.generalError).isNull()

        val failingState = viewModel.dialogState[failingAccount.uuid]
        assertThat(failingState).isInstanceOf(SyncSource.FAILED::class.java)
        assertThat((failingState as SyncSource.FAILED).error)
            .isInstanceOf(AccountSealedException::class.java)
        assertThat(repository.findAccountByUuid(failingAccount.uuid!!))
            .isEqualTo(failingAccountId)

        assertThat(viewModel.dialogState[succeedingAccount.uuid])
            .isEqualTo(SyncSource.COMPLETED)
        val recreatedId = repository.findAccountByUuid(succeedingAccount.uuid!!)
        assertThat(recreatedId).isNotNull()
        assertThat(recreatedId).isNotEqualTo(succeedingAccountId)
        val recreatedAccount = repository.loadAccount(recreatedId!!)!!
        assertThat(recreatedAccount.label).isEqualTo("Remote Label")
        assertThat(recreatedAccount.syncAccountName).isEqualTo(syncAccountName)
    }

    @Test
    fun syncLinkRemoteReturnsFailureWhenLocalDeletionFails() {
        val accountId = insertAccount(label = "Account With Sealed Debt")
        val account = repository.loadAccount(accountId)!!
        linkSealedDebt(accountId)

        val result = viewModel.syncLinkRemote(account.uuid!!, "test-sync-backend").getOrAwaitValue()

        assertThat(result.isFailure).isTrue()
        assertThat(result.exceptionOrNull()).isInstanceOf(AccountSealedException::class.java)
        assertThat(repository.findAccountByUuid(account.uuid!!)).isEqualTo(accountId)
    }
}
