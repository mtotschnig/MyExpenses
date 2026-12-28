package org.totschnig.myexpenses.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.totschnig.myexpenses.sync.GenericAccountService
import org.totschnig.myexpenses.sync.json.AccountMetaData
import org.totschnig.myexpenses.util.crashreporting.CrashHandler

class SetupSyncViewModel(application: Application) : SyncViewModel(application) {
    val dialogState: SnapshotStateMap<String, SyncSource?> = mutableStateMapOf()
    var progress: SetupProgress by mutableStateOf(SetupProgress.NOT_STARTED)
        private set
    var generalError: Throwable? by mutableStateOf(null)
        private set

    fun setupSynchronization(
        accountName: String,
        localAccounts: List<LocalAccount>,
        remoteAccounts: List<AccountMetaData>,
        conflicts: List<Triple<LocalAccount, AccountMetaData, SyncSource>>
    ): Job? {
        if (progress != SetupProgress.NOT_STARTED) return null
        progress = SetupProgress.RUNNING
        generalError = null
        return viewModelScope.launch {
            try {
                withContext(coroutineContext()) {
                    var anySucceeded = false
                    val syncLocalList = conflicts.filter { it.third == SyncSource.LOCAL }
                    val syncRemoteList = conflicts.filter { it.third == SyncSource.REMOTE }

                    syncRemoteList.forEach { [local, remote, _] ->
                        anySucceeded = executeStep(local.uuid) {
                            deleteAccountsInternal(longArrayOf(local.id)).mapCatching {
                                saveRemoteAccount(remote, accountName)
                            }
                        } || anySucceeded
                    }

                    remoteAccounts.forEach { remote ->
                        anySucceeded = executeStep(remote.uuid) {
                            runCatching { saveRemoteAccount(remote, accountName) }
                        } || anySucceeded
                    }

                    localAccounts.forEach { local ->
                        anySucceeded = executeStep(local.uuid) {
                            runCatching { configureLocalAccountForSync(accountName, local.uuid) }
                        } || anySucceeded
                    }

                    syncLocalList.forEach { [local, _, _] ->
                        anySucceeded = executeStep(local.uuid) {
                            runCatching {
                                configureLocalAccountForSync(accountName, local.uuid)
                                resetRemote(accountName, local.uuid)
                            }
                        } || anySucceeded
                    }

                    if (anySucceeded) {
                        runCatching {
                            GenericAccountService.requestSync(accountName, expedited = false)
                        }.onSuccess { requested ->
                            if (!requested) {
                                CrashHandler.report(
                                    IllegalStateException("setupSynchronization returned false ")
                                )
                            }
                        }.onFailure { error ->
                            CrashHandler.report(error)
                            withContext(Dispatchers.Main) {
                                generalError = error
                            }
                        }
                    }
                }
            } finally {
                progress = SetupProgress.COMPLETED
            }
        }
    }

    private suspend fun executeStep(uuid: String, block: () -> Result<Unit>): Boolean =
        block().fold(
            onSuccess = {
                setAccountState(uuid, SyncSource.COMPLETED)
                true
            },
            onFailure = { error ->
                setAccountState(uuid, SyncSource.FAILED(error))
                false
            }
        )

    private fun saveRemoteAccount(remote: AccountMetaData, accountName: String) {
        doSave(remote.toAccount(currencyContext.homeCurrencyString, accountName))
    }

    private suspend fun setAccountState(uuid: String, state: SyncSource) {
        withContext(Dispatchers.Main) {
            dialogState[uuid] = state
        }
    }

    enum class SetupProgress {
        NOT_STARTED,
        RUNNING,
        COMPLETED
    }

    sealed interface SyncSource {
        /**
         * DEFAULT is used for accounts that only exist locally or remotely, so there is no conflict,
         * and there is only one possible source
         */
        data object DEFAULT : SyncSource

        data object LOCAL : SyncSource

        data object REMOTE : SyncSource

        /**
         * Set after setup is completed
         */
        data object COMPLETED : SyncSource

        /**
         * Set if setup failed for this account
         */
        data class FAILED(val error: Throwable) : SyncSource
    }
}
