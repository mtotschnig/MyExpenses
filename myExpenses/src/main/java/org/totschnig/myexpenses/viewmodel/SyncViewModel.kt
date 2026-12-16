package org.totschnig.myexpenses.viewmodel

import android.accounts.AccountManager.KEY_ACCOUNT_NAME
import android.accounts.AccountManager.KEY_AUTHTOKEN
import android.accounts.AccountManager.KEY_PASSWORD
import android.accounts.AccountManager.KEY_USERDATA
import android.accounts.AccountManager.get
import android.accounts.AuthenticatorException
import android.accounts.OperationCanceledException
import android.app.Application
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.database.sqlite.SQLiteConstraintException
import android.os.Bundle
import android.os.Parcelable
import androidx.core.content.edit
import androidx.lifecycle.LiveData
import androidx.lifecycle.liveData
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import org.json.JSONArray
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.db2.addDeleteAccountOperations
import org.totschnig.myexpenses.db2.createAccount
import org.totschnig.myexpenses.db2.findAccountByUuid
import org.totschnig.myexpenses.db2.findAccountByUuidWithExtraColumn
import org.totschnig.myexpenses.db2.loadAccount
import org.totschnig.myexpenses.db2.requireAccountTypeForSync
import org.totschnig.myexpenses.db2.storeCustomFractionDigitsSync
import org.totschnig.myexpenses.db2.storeExchangeRate
import org.totschnig.myexpenses.db2.toContentValues
import org.totschnig.myexpenses.model.generateUuid
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.provider.DbUtils
import org.totschnig.myexpenses.provider.KEY_EXCHANGE_RATE
import org.totschnig.myexpenses.provider.KEY_KEY
import org.totschnig.myexpenses.provider.KEY_LABEL
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.KEY_SEALED
import org.totschnig.myexpenses.provider.KEY_SYNC_ACCOUNT_NAME
import org.totschnig.myexpenses.provider.KEY_UUID
import org.totschnig.myexpenses.provider.KEY_VALUE
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.provider.filter.Operation
import org.totschnig.myexpenses.provider.useAndMapToList
import org.totschnig.myexpenses.sync.GenericAccountService
import org.totschnig.myexpenses.sync.GenericAccountService.Companion.KEY_SYNC_PROVIDER_URL
import org.totschnig.myexpenses.sync.GenericAccountService.Companion.KEY_SYNC_PROVIDER_USERNAME
import org.totschnig.myexpenses.sync.GenericAccountService.Companion.getAccount
import org.totschnig.myexpenses.sync.GenericAccountService.Companion.getSyncBackendProvider
import org.totschnig.myexpenses.sync.SyncAdapter
import org.totschnig.myexpenses.sync.SyncBackendProvider
import org.totschnig.myexpenses.sync.SyncBackendProviderFactory
import org.totschnig.myexpenses.sync.json.AccountMetaData
import org.totschnig.myexpenses.util.ResultUnit
import org.totschnig.myexpenses.util.crashreporting.CrashHandler

open class SyncViewModel(application: Application) : ContentResolvingAndroidViewModel(application) {

    private val _syncSetupResult = MutableStateFlow<Result<Unit>?>(null)
    val syncSetupResult: StateFlow<Result<Unit>?> = _syncSetupResult.asStateFlow()

    fun syncSetupResultProcessed() {
        _syncSetupResult.value = null
    }

    fun syncLinkRemote(uuid: String, syncAccountName: String): LiveData<Result<Unit>> =
        liveData(context = coroutineContext()) {
            val accountId = repository.findAccountByUuid(uuid)
            if (accountId == null) {
                emit(Result.failure(IllegalStateException("Account with uuid $uuid not found")))
            } else {
                val account = repository.loadAccount(accountId)!!
                emit(
                    deleteAccountsInternal(longArrayOf(accountId)).also {
                        it.onSuccess {
                            doSave(
                                account.copy(
                                    syncAccountName = syncAccountName
                                )
                            )
                        }
                    }
                )
            }
        }

    fun syncLinkLocal(uuid: String, syncAccountName: String): LiveData<Result<Unit>> =
        liveData(context = coroutineContext()) {
            try {
                configureLocalAccountForSync(syncAccountName, uuid)
            } catch (_: SQLiteConstraintException) {
                emit(Result.failure(AccountSealedException()))
            }
            resetRemote(syncAccountName, uuid)
            emit(ResultUnit)
        }

    fun resetRemote(accountName: String, uuid: String) {
        GenericAccountService.requestSync(
            accountName,
            uuid = uuid,
            extras = Bundle().apply {
                putBoolean(SyncAdapter.KEY_RESET_REMOTE_ACCOUNT, true)
            }
        )
    }

    protected fun doSave(
        accountIn: Account,
        resumeExisting: Boolean = false
    ) {
        val existingId = if (resumeExisting && accountIn.syncAccountName != null) {
            accountIn.uuid?.let { uuid ->
                repository.findAccountByUuidWithExtraColumn(uuid, KEY_SYNC_ACCOUNT_NAME)
                    ?.takeIf { it.second == accountIn.syncAccountName }
                    ?.first
            }
        } else {
            null
        }

        val account = if (existingId != null) {
            check(repository.loadAccount(existingId)?.currency == accountIn.currency) {
                "The selected sync account uses a different currency than the local account."
            }
            repository.storeCustomFractionDigitsSync(currencyContext[accountIn.currency])
            accountIn.copy(id = existingId)
        } else {
            val accountType = repository.requireAccountTypeForSync(accountIn.type!!.name)
            repository.createAccount(
                accountIn.copy(type = accountType)
            )
        }
        val homeCurrency = currencyContext.homeCurrencyUnit
        repository.storeExchangeRate(
            account.id,
            account.exchangeRate,
            account.currency,
            homeCurrency.code
        )
        licenceHandler.updateNewAccountEnabled()
        updateTransferShortcut()
    }

    fun getReconfigurationData(syncAccount: String) = Bundle().apply {
        val accountManager = get(getApplication())
        val account = getAccount(syncAccount)
        putString(KEY_ORIGINAL_ACCOUNT_NAME, syncAccount)
        putString(KEY_PASSWORD, accountManager.getPassword(account))
        putString(KEY_SYNC_PROVIDER_URL, accountManager.getUserData(account, KEY_SYNC_PROVIDER_URL))
        putString(
            KEY_SYNC_PROVIDER_USERNAME,
            accountManager.getUserData(account, KEY_SYNC_PROVIDER_USERNAME)
        )
    }

    fun reconfigure(data: Bundle): LiveData<Boolean> =
        liveData(context = coroutineContext()) {
            val accountManager = get(getApplication())
            val oldName = data.getString(KEY_ORIGINAL_ACCOUNT_NAME)!!
            var account = getAccount(oldName)
            val newName = data.getString(KEY_ACCOUNT_NAME)
            if (oldName != newName) {
                val accountManagerFuture =
                    accountManager.renameAccount(account, newName, null, null)
                account = accountManagerFuture.result
                if (account.name != newName) {
                    emit(false)
                    return@liveData
                }
                val contentValues = ContentValues(1).apply {
                    put(KEY_SYNC_ACCOUNT_NAME, newName)
                }
                contentResolver.update(
                    TransactionProvider.ACCOUNTS_URI,
                    contentValues,
                    "$KEY_SYNC_ACCOUNT_NAME = ?",
                    arrayOf(oldName)
                )
            }
            accountManager.setPassword(account, data.getString(KEY_PASSWORD))
            val userData = data.getBundle(KEY_USERDATA)!!
            accountManager.setUserData(
                account,
                KEY_SYNC_PROVIDER_URL,
                userData.getString(KEY_SYNC_PROVIDER_URL)
            )
            accountManager.setUserData(
                account,
                KEY_SYNC_PROVIDER_USERNAME,
                userData.getString(KEY_SYNC_PROVIDER_USERNAME)
            )
            userData.keySet().forEach { key ->
                if (key != KEY_SYNC_PROVIDER_URL && key != KEY_SYNC_PROVIDER_USERNAME) {
                    accountManager.setUserData(account, key, userData.getString(key))
                }
            }
            setOf(
                GenericAccountService.KEY_WEB_DAV_CERTIFICATE,
                GenericAccountService.KEY_WEB_DAV_FALLBACK_TO_CLASS1,
                GenericAccountService.KEY_ALLOW_UNVERIFIED,
                GenericAccountService.KEY_CLIENT_CERT_ALIAS
            ).filter { it !in userData.keySet() }.forEach {
                accountManager.setUserData(account, it, null)
            }
            getApplication<MyApplication>().getSharedPreferences("webdav_sync", 0).edit {
                remove("lockToken")
                    .remove("lockOwnedByUs")
                    .remove("lockTimestamp")
            }
            emit(true)
        }

    fun createSyncAccount(
        args: Bundle,
        shouldQueryLocalAccounts: Boolean,
        shouldReturnBackups: Boolean,
        shouldQueryRemoteAccounts: Boolean
    ): LiveData<Result<SyncAccountData>> =
        liveData(context = coroutineContext()) {
            val accountName = args.getString(KEY_ACCOUNT_NAME)!!
            val password = args.getString(KEY_PASSWORD)
            val userData = args.getBundle(KEY_USERDATA)
            val authToken = args.getString(KEY_AUTHTOKEN)
            val encryptionPassword = args.getString(GenericAccountService.KEY_PASSWORD_ENCRYPTION)
            val accountManager = get(getApplication())
            val account = getAccount(accountName)
            emit(
                if (accountManager.addAccountExplicitly(account, password, userData)) {
                    if (authToken != null) {
                        accountManager.setAuthToken(
                            account,
                            GenericAccountService.AUTH_TOKEN_TYPE,
                            authToken
                        )
                    }
                    if (encryptionPassword != null) {
                        accountManager.setUserData(
                            account,
                            GenericAccountService.KEY_ENCRYPTED,
                            java.lang.Boolean.toString(true)
                        )
                    }
                    GenericAccountService.storePassword(
                        getApplication(),
                        account,
                        encryptionPassword
                    )
                    buildResult(
                        accountName,
                        shouldReturnBackups,
                        shouldQueryLocalAccounts,
                        true,
                        shouldQueryRemoteAccounts
                    ).onFailure {
                        // we try to remove a failed account immediately, otherwise user would need to do it, before
                        // being able to try again
                        @Suppress("DEPRECATION")
                        val accountManagerFuture =
                            accountManager.removeAccount(account, null, null)
                        try {
                            accountManagerFuture.result
                        } catch (e: OperationCanceledException) {
                            CrashHandler.report(e)
                        } catch (e: AuthenticatorException) {
                            CrashHandler.report(e)
                        } catch (e: IOException) {
                            CrashHandler.report(e)
                        }
                    }
                } else {
                    Result.failure(Exception("Error while adding account"))
                }
            )
        }

    @Parcelize
    data class LocalAccount(
        val id: Long,
        val label: String,
        val uuid: String,
        val isSynced: Boolean,
        val isSealed: Boolean
    ) : Parcelable

    private suspend fun buildResult(
        accountName: String,
        shouldReturnBackups: Boolean,
        shouldQueryLocalAccounts: Boolean,
        create: Boolean,
        shouldQueryRemoteAccounts: Boolean = true
    ): Result<SyncAccountData> {
        //noinspection Recycle
        val localAccounts = if (shouldQueryLocalAccounts) {
            contentResolver.query(
                TransactionProvider.ACCOUNTS_URI,
                arrayOf(
                    KEY_ROWID,
                    KEY_LABEL,
                    KEY_UUID,
                    "$KEY_SYNC_ACCOUNT_NAME IS NULL",
                    KEY_SEALED
                ),
                null,
                null,
                null
            )?.useAndMapToList {
                val uuid = it.getString(2)
                if (uuid == null) {
                    CrashHandler.report(Exception("Account with null uuid"))
                    null
                } else {
                    LocalAccount(
                        id = it.getLong(0),
                        label = it.getString(1),
                        uuid = uuid,
                        isSynced = it.getInt(3) == 0,
                        isSealed = it.getInt(4) == 1
                    )
                }
            }?.filterNotNull() ?: emptyList()
        } else {
            emptyList()
        }

        val account = getAccount(accountName)
        return SyncBackendProviderFactory.get(getApplication(), account, create)
            .mapCatching { syncBackendProvider ->
                val syncAccounts = if (shouldQueryRemoteAccounts) {
                    syncBackendProvider.remoteAccountList
                        .mapNotNull { it.getOrNull() }
                        .filter { remoteAccount ->
                            !localAccounts.any {
                                it.isSynced &&
                                    it.uuid == remoteAccount.uuid
                            }
                        }
                } else {
                    emptyList()
                }
                val backups =
                    if (shouldReturnBackups) syncBackendProvider.storedBackups else emptyList()
                SyncAccountData(
                    accountName,
                    syncAccounts,
                    backups,
                    localAccounts.filter { !it.isSynced }
                )
            }.onFailure { throwable ->
                if (!(
                        throwable is IOException ||
                            throwable is SyncBackendProvider.EncryptionException
                        )
                ) {
                    SyncAdapter.log().e(throwable)
                }
            }
    }

    protected fun configureLocalAccountForSync(accountName: String, vararg uuids: String) {
        contentResolver.update(
            TransactionProvider.ACCOUNTS_URI,
            ContentValues().apply {
                put(KEY_SYNC_ACCOUNT_NAME, accountName)
            },
            KEY_UUID + " " + Operation.IN.getOp(uuids.size),
            uuids
        )
    }

    protected fun saveSyncAccountsForSetup(
        accounts: List<Account>,
        accountName: String
    ) {
        val selectedKeys = accounts.mapNotNull { account ->
            account.uuid?.let { PendingSyncAccount(accountName, it) }
        }.toSet()
        val previouslyTracked = loadPendingSyncAccounts(contentResolver)
        val newlyTracked = mutableSetOf<PendingSyncAccount>()
        val resumedCurrencies = mutableSetOf<String>()
        val ops = ArrayList<ContentProviderOperation>()
        val homeCurrency = currencyContext.homeCurrencyString

        accounts.forEach { accountIn ->
            val existingId = if (accountIn.syncAccountName != null) {
                accountIn.uuid?.let { uuid ->
                    repository.findAccountByUuidWithExtraColumn(uuid, KEY_SYNC_ACCOUNT_NAME)
                        ?.takeIf { it.second == accountIn.syncAccountName }
                        ?.first
                }
            } else {
                null
            }

            if (existingId != null) {
                check(repository.loadAccount(existingId)?.currency == accountIn.currency) {
                    "The selected sync account uses a different currency than the local account."
                }
                resumedCurrencies.add(accountIn.currency)
                ops.add(
                    ContentProviderOperation.newInsert(
                        ContentUris.appendId(
                            TransactionProvider.ACCOUNT_EXCHANGE_RATE_URI.buildUpon(),
                            existingId
                        )
                            .appendEncodedPath(accountIn.currency)
                            .appendEncodedPath(homeCurrency)
                            .build()
                    )
                        .withValue(KEY_EXCHANGE_RATE, accountIn.exchangeRate)
                        .build()
                )
            } else {
                val accountType = repository.requireAccountTypeForSync(accountIn.type!!.name)
                val uuid = accountIn.uuid ?: generateUuid()
                val values = accountIn.copy(type = accountType).toContentValues().apply {
                    put(KEY_UUID, uuid)
                    put(KEY_EXCHANGE_RATE, accountIn.exchangeRate)
                }
                ops.add(
                    ContentProviderOperation.newInsert(TransactionProvider.ACCOUNTS_URI)
                        .withValues(values)
                        .build()
                )
                newlyTracked.add(PendingSyncAccount(accountName, uuid))
            }
        }

        val abandoned = previouslyTracked - selectedKeys
        abandoned.forEach { (backend, uuid) ->
            val staleId = repository.findAccountByUuidWithExtraColumn(
                uuid,
                KEY_SYNC_ACCOUNT_NAME
            )
                ?.takeIf { it.second == backend }
                ?.first
            if (staleId != null) {
                addDeleteAccountOperations(ops, staleId)
            }
        }

        val abandonedManualUuid = OnboardingViewModel.loadPendingManualAccountUuid(contentResolver)
        if (abandonedManualUuid != null) {
            val staleManualId = repository.findAccountByUuidWithExtraColumn(
                abandonedManualUuid,
                KEY_SYNC_ACCOUNT_NAME
            )
                ?.takeIf { it.second == null }
                ?.first
            if (staleManualId != null) {
                addDeleteAccountOperations(ops, staleManualId)
            }
            ops.add(OnboardingViewModel.deletePendingManualAccountUuidOperation())
        }

        val activeTracked = (previouslyTracked - abandoned) + newlyTracked
        if (activeTracked != previouslyTracked) {
            ops.add(
                if (activeTracked.isEmpty()) {
                    deletePendingSyncAccountsOperation()
                } else {
                    savePendingSyncAccountsOperation(activeTracked)
                }
            )
        }

        resumedCurrencies.forEach { currency ->
            repository.storeCustomFractionDigitsSync(currencyContext[currency])
        }

        if (ops.isNotEmpty()) {
            contentResolver.applyBatch(TransactionProvider.AUTHORITY, ops)
        }
        licenceHandler.updateNewAccountEnabled()
        updateTransferShortcut()
    }

    fun setupFromSyncAccounts(
        accountUuids: List<String>,
        accountName: String
    ) {
        viewModelScope.launch(context = coroutineContext()) {
            val result = getSyncBackendProvider(
                getApplication<MyApplication>(),
                accountName
            ).mapCatching { syncBackendProvider ->
                val accounts = syncBackendProvider.remoteAccountList
                    .asSequence()
                    .mapNotNull { it.getOrNull() }
                    .filter { accountMetaData -> accountUuids.contains(accountMetaData.uuid) }
                    .map { accountMetaData ->
                        accountMetaData.toAccount(
                            currencyContext.homeCurrencyString,
                            accountName
                        )
                    }
                    .toList()
                val fetchedUuids = accounts.mapNotNull { it.uuid }.toSet()
                if (!fetchedUuids.containsAll(accountUuids)) {
                    throw IOException(
                        "Could not load all selected sync accounts. Please try again."
                    )
                }
                saveSyncAccountsForSetup(accounts, accountName)
                GenericAccountService.activateSync(accountName, prefHandler)
                if (!prefHandler.commitBoolean(PrefKey.ONBOARDING_COMPLETED, true)) {
                    throw IOException("Failed to persist onboarding completion")
                }
                clearPendingSyncSetup(contentResolver)
            }
            _syncSetupResult.value = result
        }
    }

    fun fetchAccountData(accountName: String): LiveData<Result<SyncAccountData>> =
        liveData(context = coroutineContext()) {
            emit(
                buildResult(
                    accountName,
                    shouldReturnBackups = true,
                    shouldQueryLocalAccounts = false,
                    create = false
                )
            )
        }

    fun removeBackend(accountName: String) =
        get(getApplication()).removeAccountExplicitly(getAccount(accountName))

    fun save(account: Account): LiveData<Result<Unit>> =
        liveData(context = coroutineContext()) {
            emit(kotlin.runCatching { doSave(account) })
        }

    data class PendingSyncAccount(val backend: String, val uuid: String)

    companion object {
        const val KEY_ORIGINAL_ACCOUNT_NAME = "originalAccountName"
        private const val KEY_PENDING_SYNC_SETUP_ACCOUNTS = "pending_sync_setup_accounts"

        fun loadPendingSyncAccounts(contentResolver: ContentResolver): Set<PendingSyncAccount> =
            DbUtils.loadSetting(contentResolver, KEY_PENDING_SYNC_SETUP_ACCOUNTS)
                ?.let { encoded ->
                    runCatching {
                        val array = JSONArray(encoded)
                        buildSet {
                            for (i in 0 until array.length()) {
                                val entry = array.getJSONArray(i)
                                if (entry.length() == 2) {
                                    add(PendingSyncAccount(entry.getString(0), entry.getString(1)))
                                }
                            }
                        }
                    }.getOrNull()
                }
                .orEmpty()

        private fun savePendingSyncAccountsOperation(
            accounts: Set<PendingSyncAccount>
        ): ContentProviderOperation {
            val encoded = JSONArray().apply {
                accounts.forEach { put(JSONArray(listOf(it.backend, it.uuid))) }
            }.toString()
            return ContentProviderOperation.newInsert(TransactionProvider.SETTINGS_URI)
                .withValue(KEY_KEY, KEY_PENDING_SYNC_SETUP_ACCOUNTS)
                .withValue(KEY_VALUE, encoded)
                .build()
        }

        fun deletePendingSyncAccountsOperation(): ContentProviderOperation =
            ContentProviderOperation.newDelete(TransactionProvider.SETTINGS_URI)
                .withSelection("$KEY_KEY = ?", arrayOf(KEY_PENDING_SYNC_SETUP_ACCOUNTS))
                .build()

        fun clearPendingSyncSetup(contentResolver: ContentResolver) {
            contentResolver.delete(
                TransactionProvider.SETTINGS_URI,
                "$KEY_KEY = ?",
                arrayOf(KEY_PENDING_SYNC_SETUP_ACCOUNTS)
            )
        }
    }

    @Parcelize
    data class SyncAccountData(
        val accountName: String,
        val remoteAccounts: List<AccountMetaData>,
        val backups: List<String>,
        val localAccountsNotSynced: List<LocalAccount>
    ) : Parcelable
}
