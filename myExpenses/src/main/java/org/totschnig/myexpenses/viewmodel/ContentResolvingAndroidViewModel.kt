package org.totschnig.myexpenses.viewmodel

import android.accounts.AccountManager
import android.app.Application
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.database.sqlite.SQLiteConstraintException
import android.os.Bundle
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.LiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.liveData
import androidx.lifecycle.viewModelScope
import app.cash.copper.flow.mapToList
import app.cash.copper.flow.observeQuery
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.compose.transactions.RenderType
import org.totschnig.myexpenses.db2.Repository
import org.totschnig.myexpenses.db2.asContentValues
import org.totschnig.myexpenses.db2.countAccounts
import org.totschnig.myexpenses.db2.createParty
import org.totschnig.myexpenses.db2.deleteAccount
import org.totschnig.myexpenses.db2.deleteTemplate
import org.totschnig.myexpenses.db2.entities.Transaction
import org.totschnig.myexpenses.db2.findSiblingParentId
import org.totschnig.myexpenses.db2.getAccountFlags
import org.totschnig.myexpenses.db2.getAccountTypes
import org.totschnig.myexpenses.db2.getCategoryPath
import org.totschnig.myexpenses.db2.getTransactionSum
import org.totschnig.myexpenses.db2.loadAccountFlow
import org.totschnig.myexpenses.db2.loadAggregateAccountFlow
import org.totschnig.myexpenses.db2.loadAggregateAccountFlowV2
import org.totschnig.myexpenses.db2.saveParty
import org.totschnig.myexpenses.db2.updateNewPlanEnabled
import org.totschnig.myexpenses.db2.updateTransferPeersForTransactionDelete
import org.totschnig.myexpenses.dialog.select.SelectFromMappedTableDialogFragment.Companion.accountSelection
import org.totschnig.myexpenses.dialog.select.SelectFromMappedTableDialogFragment.Companion.accountSelectionArgs
import org.totschnig.myexpenses.dialog.select.SelectFromMappedTableDialogFragment.Companion.accountSelectionArgsV2
import org.totschnig.myexpenses.dialog.select.SelectFromMappedTableDialogFragment.Companion.accountSelectionV2
import org.totschnig.myexpenses.model.AccountGrouping
import org.totschnig.myexpenses.model.CurrencyContext
import org.totschnig.myexpenses.model.KEY_ACCOUNT_GROUPING
import org.totschnig.myexpenses.model.KEY_ACCOUNT_GROUPING_GROUP
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.model.generateUuid
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.preference.ColorSource
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.TagStyle
import org.totschnig.myexpenses.preference.dynamicExchangeRatesPerAccount
import org.totschnig.myexpenses.provider.BaseTransactionProvider.Companion.ACCOUNTS_MINIMAL_URI_WITH_AGGREGATES
import org.totschnig.myexpenses.provider.CHECK_FOR_SEALED_DEBT
import org.totschnig.myexpenses.provider.KEY_ACCOUNTID
import org.totschnig.myexpenses.provider.KEY_AMOUNT
import org.totschnig.myexpenses.provider.KEY_DATE
import org.totschnig.myexpenses.provider.KEY_IS_PORTFOLIO
import org.totschnig.myexpenses.provider.KEY_OPENING_BALANCE
import org.totschnig.myexpenses.provider.KEY_PARENTID
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.KEY_SEALED
import org.totschnig.myexpenses.provider.KEY_SORT_KEY
import org.totschnig.myexpenses.provider.KEY_STATUS
import org.totschnig.myexpenses.provider.KEY_SUM
import org.totschnig.myexpenses.provider.KEY_TRANSACTIONID
import org.totschnig.myexpenses.provider.KEY_TRANSFER_PEER
import org.totschnig.myexpenses.provider.PORTFOLIO_NONE
import org.totschnig.myexpenses.provider.STATUS_HELPER
import org.totschnig.myexpenses.provider.TABLE_TRANSACTIONS
import org.totschnig.myexpenses.provider.TransactionProvider.ACCOUNTS_MINIMAL_URI
import org.totschnig.myexpenses.provider.TransactionProvider.ACCOUNTS_URI
import org.totschnig.myexpenses.provider.TransactionProvider.AUTHORITY
import org.totschnig.myexpenses.provider.TransactionProvider.DEBTS_URI
import org.totschnig.myexpenses.provider.TransactionProvider.DUAL_URI
import org.totschnig.myexpenses.provider.TransactionProvider.METHOD_SORT_ACCOUNTS
import org.totschnig.myexpenses.provider.TransactionProvider.TRANSACTIONS_URI
import org.totschnig.myexpenses.provider.buildTransactionRowSelect
import org.totschnig.myexpenses.provider.filter.Criterion
import org.totschnig.myexpenses.sync.GenericAccountService
import org.totschnig.myexpenses.sync.SyncAdapter
import org.totschnig.myexpenses.util.ResultUnit
import org.totschnig.myexpenses.util.ShortcutHelper
import org.totschnig.myexpenses.util.Utils
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.enumValueOrDefault
import org.totschnig.myexpenses.util.joinArrays
import org.totschnig.myexpenses.util.licence.LicenceHandler
import org.totschnig.myexpenses.viewmodel.ExportViewModel.Companion.EXPORT_HANDLE_DELETED_CREATE_HELPER
import org.totschnig.myexpenses.viewmodel.ExportViewModel.Companion.EXPORT_HANDLE_DELETED_UPDATE_BALANCE
import org.totschnig.myexpenses.viewmodel.data.AccountMinimal
import org.totschnig.myexpenses.viewmodel.data.DateInfo
import org.totschnig.myexpenses.viewmodel.data.DisplayDebt
import org.totschnig.myexpenses.viewmodel.data.TransactionEditData

const val KEY_ROW_IDS = "rowIds"

class AccountSealedException : IllegalStateException()

fun Bundle.hasAccountExtras(): Boolean =
    containsKey(KEY_ACCOUNTID) ||
        (
            !getString(KEY_ACCOUNT_GROUPING).isNullOrEmpty() &&
                !getString(KEY_ACCOUNT_GROUPING_GROUP).isNullOrEmpty()
            )

open class ContentResolvingAndroidViewModel(application: Application) :
    BaseViewModel(application) {

    @Inject
    lateinit var repository: Repository

    @Inject
    lateinit var prefHandler: PrefHandler

    @Inject
    lateinit var currencyContext: CurrencyContext

    @Inject
    lateinit var dataStore: DataStore<Preferences>

    @Inject
    lateinit var licenceHandler: LicenceHandler

    val collate: String
        get() = prefHandler.collate

    private val bulkDeleteStateInternal: MutableStateFlow<DeleteState?> = MutableStateFlow(null)
    val bulkDeleteState: StateFlow<DeleteState?> = bulkDeleteStateInternal

    fun bulkDeleteCompleteShown() {
        bulkDeleteStateInternal.update {
            null
        }
    }

    val contentResolver: ContentResolver
        get() = getApplication<MyApplication>().contentResolver

    val renderer: Flow<RenderType> by lazy {
        dataStore.data.map {
            if (it[prefHandler.getBooleanPreferencesKey(PrefKey.UI_ITEM_RENDERER_LEGACY)] == true) {
                RenderType.Legacy
            } else {
                RenderType.New
            }
        }
    }

    val withCategoryIcon: Flow<Boolean> by lazy {
        dataStore.data.map {
            it[prefHandler.getBooleanPreferencesKey(PrefKey.UI_ITEM_RENDERER_CATEGORY_ICON)] !=
                false
        }
    }

    val dynamicExchangeRatesPerAccount: Flow<Boolean> by lazy {
        dataStore.dynamicExchangeRatesPerAccount
    }

    val colorSource: Flow<ColorSource> by lazy {
        dataStore.data.map {
            enumValueOrDefault(
                it[prefHandler.getStringPreferencesKey(PrefKey.TRANSACTION_AMOUNT_COLOR_SOURCE)],
                ColorSource.TYPE
            )
        }
    }

    val tagStyle: Flow<TagStyle> by lazy {
        dataStore.data.map {
            enumValueOrDefault(
                it[prefHandler.getStringPreferencesKey(PrefKey.TAG_STYLE)],
                TagStyle.OUTLINE
            )
        }
    }

    val dateInfo: Flow<DateInfo> = DateInfo.observe(contentResolver).flowOn(Dispatchers.IO)

    fun account(extras: Bundle): Flow<Account> = if (extras.containsKey(KEY_ACCOUNTID)) {
        val accountId = extras.getLong(KEY_ACCOUNTID)
        if (accountId > 0) {
            repository.loadAccountFlow(accountId)
        } else {
            repository.loadAggregateAccountFlow(accountId)
        }
    } else {
        repository.loadAggregateAccountFlowV2(extras)
    }

    fun accountsMinimal(
        query: String? = null,
        queryArgs: Array<String>? = null,
        withAggregates: Boolean = true,
        sortOrder: String? = null,
        withPortfolios: Boolean = false
    ): Flow<List<AccountMinimal>> = contentResolver.observeQuery(
        if (withAggregates) ACCOUNTS_MINIMAL_URI_WITH_AGGREGATES else ACCOUNTS_MINIMAL_URI,
        null,
        listOfNotNull(
            query,
            "$KEY_PARENTID IS NULL",
            if (withPortfolios) null else "$KEY_IS_PORTFOLIO = $PORTFOLIO_NONE"
        ).joinToString(" AND "),
        queryArgs,
        sortOrder,
        false
    )
        .mapToList { AccountMinimal.fromCursor(localizedContext, it) }

    val accountTypesRaw by lazy {
        repository.getAccountTypes()
    }

    val accountTypes by lazy {
        accountTypesRaw.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribedWithTimeout,
            emptyList()
        )
    }

    val accountFlagsRaw by lazy {
        repository.getAccountFlags()
    }

    val accountFlags by lazy {
        repository.getAccountFlags()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribedWithTimeout, emptyList())
    }

    sealed class DeleteState {
        data class DeleteProgress(val count: Int, val total: Int) : DeleteState()
        data class DeleteComplete(val success: Int, val failure: Int) : DeleteState()
    }

    fun deleteTemplates(ids: LongArray, deletePlan: Boolean): LiveData<DeleteState.DeleteComplete> =
        liveData(context = coroutineContext()) {
            var success = 0
            var failure = 0
            ids.forEach {
                try {
                    repository.deleteTemplate(it, deletePlan)
                    success++
                } catch (e: SQLiteConstraintException) {
                    CrashHandler.reportWithDbSchema(contentResolver, e)
                    failure++
                }
            }
            repository.updateNewPlanEnabled(licenceHandler)
            emit(DeleteState.DeleteComplete(success, failure))
        }

    open fun deleteTransactions(ids: LongArray, markAsVoid: Boolean = false) {
        viewModelScope.launch(context = coroutineContext()) {
            val allIds = ids.toMutableSet()
            ids.forEach { id ->
                repository.findSiblingParentId(id)?.let { allIds.add(it) }
            }
            var success = 0
            var failure = 0
            val idsToDelete = allIds.toList()
            idsToDelete.forEach {
                try {
                    if (repository.deleteTransaction(it, markAsVoid, true)) {
                        success++
                    } else {
                        failure++
                    }
                } catch (e: SQLiteConstraintException) {
                    CrashHandler.reportWithDbSchema(contentResolver, e)
                    failure++
                }
                bulkDeleteStateInternal.update {
                    DeleteState.DeleteProgress(success + failure, idsToDelete.size)
                }
            }
            contentResolver.notifyChange(TRANSACTIONS_URI, null, true)
            contentResolver.notifyChange(ACCOUNTS_URI, null, false)
            contentResolver.notifyChange(DEBTS_URI, null, false)
            bulkDeleteStateInternal.update {
                DeleteState.DeleteComplete(success, failure)
            }
        }
    }

    internal fun deleteAccountsInternal(accountIds: LongArray) =
        if (contentResolver.query(
                TRANSACTIONS_URI,
                arrayOf("MAX($CHECK_FOR_SEALED_DEBT)"),
                "$KEY_ACCOUNTID IN (${accountIds.joinToString()})",
                null,
                null
            )?.use {
                it.moveToFirst()
                it.getInt(0)
            } == 1
        ) {
            Result.failure(AccountSealedException())
        } else {
            val failures = mutableListOf<Exception>()
            for (accountId in accountIds) {
                try {
                    repository.deleteAccount(accountId)?.let {
                        val accountManager = AccountManager.get(getApplication())
                        val syncAccount = GenericAccountService.getAccount(it)
                        accountManager.setUserData(
                            syncAccount,
                            SyncAdapter.KEY_LAST_SYNCED_LOCAL(accountId),
                            null
                        )
                        accountManager.setUserData(
                            syncAccount,
                            SyncAdapter.KEY_LAST_SYNCED_REMOTE(accountId),
                            null
                        )
                    }
                } catch (e: Exception) {
                    CrashHandler.report(e)
                    failures.add(e)
                }
            }
            licenceHandler.updateNewAccountEnabled()
            updateTransferShortcut()
            if (failures.isEmpty()) {
                ResultUnit
            } else {
                Result.failure(Exception("${failures.size} exceptions occurred. "))
            }
        }

    open fun updateTransferShortcut() {
        ShortcutHelper.configureTransferShortcut(
            getApplication(),
            isTransferEnabled
        )
    }

    val isTransferEnabled
        get() = repository.countAccounts() > 1

    /**
     * @param rowId For split transactions, we check if any of their children is linked to a debt,
     * in which case the parent should not be linkable to a debt, and we return an empty list
     */
    fun loadDebts(
        rowId: Long? = null,
        date: LocalDate? = null,
        showSealed: Boolean = false,
        showZero: Boolean = true,
        sortOrder: String? = null
    ) =
        contentResolver.observeQuery(
            uri = with(DEBTS_URI.buildUpon()) {
                rowId?.takeIf { it != 0L }?.let {
                    appendQueryParameter(KEY_TRANSACTIONID, rowId.toString())
                }
                date?.let {
                    appendQueryParameter(KEY_DATE, date.toString())
                }
                build()
            },
            selection = buildList {
                if (!showSealed) add("$KEY_SEALED = 0")
                if (!showZero) add("$KEY_AMOUNT-$KEY_SUM != 0")
            }.joinToString(separator = " AND "),
            sortOrder = sortOrder,
            notifyForDescendants = true
        )
            .mapToList { DisplayDebt.fromCursor(it, currencyContext) }

    /**
     * deletes all expenses and updates account according to value of handleDelete
     *
     * @param filter        if not null only expenses matched by filter will be deleted
     * @param handleDelete  if equals [EXPORT_HANDLE_DELETED_UPDATE_BALANCE] opening balance will
     * be adjusted to account for the deleted expenses,
     * if equals [EXPORT_HANDLE_DELETED_CREATE_HELPER] a helper transaction
     * @param helperComment comment used for the helper transaction
     */
    fun reset(
        account: Account,
        filter: Criterion?,
        handleDelete: Int,
        helperComment: String?
    ) {
        val ops = ArrayList<ContentProviderOperation>()
        var handleDeleteOperation: ContentProviderOperation? = null
        val sum = repository.getTransactionSum(account, filter)
        if (handleDelete == EXPORT_HANDLE_DELETED_UPDATE_BALANCE) {
            val currentBalance: Long = account.openingBalance + sum
            handleDeleteOperation = ContentProviderOperation.newUpdate(
                ACCOUNTS_URI.buildUpon().appendPath(account.id.toString()).build()
            )
                .withValue(KEY_OPENING_BALANCE, currentBalance)
                .build()
        } else if (handleDelete == EXPORT_HANDLE_DELETED_CREATE_HELPER) {
            val helper = Transaction(
                accountId = account.id,
                amount = Money(currencyContext[account.currency], sum).amountMinor,
                comment = helperComment,
                uuid = generateUuid()
            )
            handleDeleteOperation = ContentProviderOperation.newInsert(TRANSACTIONS_URI)
                .withValues(
                    helper.asContentValues().apply {
                        put(KEY_STATUS, STATUS_HELPER)
                    }
                ).build()
        }
        val rowSelect = buildTransactionRowSelect(filter)
        var selectionArgs: Array<String>? = arrayOf(account.id.toString())
        if (filter != null) {
            selectionArgs = joinArrays(selectionArgs, filter.getSelectionArgs(false))
        }
        updateTransferPeersForTransactionDelete(
            ops,
            "$KEY_TRANSFER_PEER IN ($rowSelect)",
            selectionArgs
        )
        ops.add(
            ContentProviderOperation.newDelete(
                TRANSACTIONS_URI
            )
                .withSelection(
                    "$KEY_ROWID IN ($rowSelect)",
                    selectionArgs
                )
                .build()
        )
        // needs to be last, otherwise helper transaction would be deleted
        if (handleDeleteOperation != null) ops.add(handleDeleteOperation)
        contentResolver.applyBatch(AUTHORITY, ops)
    }

    fun childCount(transactionId: Long) = repository.count(
        TRANSACTIONS_URI,
        "$KEY_PARENTID = ?",
        arrayOf(transactionId.toString())
    )

    fun joinQueryAndAccountFilter(
        filter: Pair<String?, String>?,
        savedStateHandle: SavedStateHandle,
        linkColumn: String,
        tableName: String
    ): Pair<String?, Array<String>?> {
        val (filterText, filterColumn) = filter ?: (null to null)
        val filterSelection =
            if (filterText.isNullOrEmpty()) null else "$filterColumn LIKE ?"
        val filterSelectionArgs: Array<String>? = if (filterText.isNullOrEmpty()) {
            null
        } else {
            arrayOf("%${Utils.escapeSqlLikeExpression(Utils.normalize(filterText))}%")
        }
        val accountId: Long? = savedStateHandle[KEY_ACCOUNTID]
        val isV2 = savedStateHandle.contains(KEY_ACCOUNT_GROUPING)
        val (accountSelection, accountSelectionArgs) = if (accountId == null) {
            if (isV2) {
                val accountGrouping =
                    AccountGrouping.valueOf(savedStateHandle[KEY_ACCOUNT_GROUPING]!!)
                val group = savedStateHandle.get<String>(KEY_ACCOUNT_GROUPING_GROUP)!!
                accountSelectionV2(accountGrouping) to
                    accountSelectionArgsV2(accountGrouping, group)
            } else {
                null to null
            }
        } else {
            accountSelection(accountId) to accountSelectionArgs(accountId)
        }

        return buildString {
            filterSelection?.let { this.append(it) }
            accountSelection?.let {
                if (isNotEmpty()) this.append(" AND ")
                this.append(
                    "exists (SELECT 1 from $TABLE_TRANSACTIONS WHERE $linkColumn = $tableName.$KEY_ROWID"
                )
                if (it.isNotEmpty()) {
                    this.append(" AND ")
                    this.append(it)
                }
                this.append(")")
            }
        }.takeIf { it.isNotEmpty() } to joinArrays(filterSelectionArgs, accountSelectionArgs)
    }

    fun saveParty(id: Long, name: String, shortName: String?): LiveData<Boolean> =
        liveData(context = coroutineContext()) {
            val party = org.totschnig.myexpenses.model2.Party.create(
                id = id,
                name = name,
                shortName = shortName
            )
            emit(
                if (party == null) {
                    false
                } else {
                    try {
                        if (id == 0L) repository.createParty(party) else repository.saveParty(party)
                        true
                    } catch (_: SQLiteConstraintException) {
                        false
                    }
                }
            )
        }

    fun sortAccounts(sortedIds: LongArray) {
        viewModelScope.launch(context = coroutineContext()) {
            contentResolver.call(
                DUAL_URI,
                METHOD_SORT_ACCOUNTS,
                null,
                Bundle(1).apply {
                    putLongArray(KEY_SORT_KEY, sortedIds)
                }
            )
        }
    }

    fun TransactionEditData.applyDefaultTransferCategory(): TransactionEditData = if (isTransfer) {
        prefHandler.defaultTransferCategory?.let { id ->
            repository.getCategoryPath(id)?.let { path ->
                copy(
                    categoryId = id,
                    categoryPath = path
                )
            }
        } ?: this
    } else {
        this
    }

    /*    fun loadDebugDebts(count: Int = 10) {
            debts.postValue(List(
                count
            ) {
                Debt(
                    it.toLong(),
                    "Debt $it",
                    "Description",
                    1,
                    5000,
                    "EUR",
                    System.currentTimeMillis() / 1000,
                    "John doe",
                    false,
                    4123
                )
            })
        }*/

    companion object {
        fun <K, V> lazyMap(initializer: (K) -> V): Map<K, V> {
            val map = mutableMapOf<K, V>()
            return map.withDefault { key ->
                val newValue = initializer(key)
                map[key] = newValue
                return@withDefault newValue
            }
        }
    }
}
