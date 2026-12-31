package org.totschnig.myexpenses.viewmodel

import android.app.Application
import android.net.Uri
import android.text.TextUtils
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.db2.AutoFillInfo
import org.totschnig.myexpenses.db2.CategoryHelper
import org.totschnig.myexpenses.db2.RepositoryTransaction
import org.totschnig.myexpenses.db2.countAccounts
import org.totschnig.myexpenses.db2.createAccount
import org.totschnig.myexpenses.db2.createParty
import org.totschnig.myexpenses.db2.createTransaction
import org.totschnig.myexpenses.db2.entities.Transaction
import org.totschnig.myexpenses.db2.findAccountType
import org.totschnig.myexpenses.db2.findAnyOpenByLabel
import org.totschnig.myexpenses.db2.findParty
import org.totschnig.myexpenses.db2.findPaymentMethod
import org.totschnig.myexpenses.db2.loadAccount
import org.totschnig.myexpenses.db2.saveTagsForTransaction
import org.totschnig.myexpenses.dialog.getDisplayName
import org.totschnig.myexpenses.export.CategoryInfo
import org.totschnig.myexpenses.export.qif.QifUtils.reduceTransfers
import org.totschnig.myexpenses.io.ImportAccount
import org.totschnig.myexpenses.io.ImportTransaction
import org.totschnig.myexpenses.model.ContribFeature
import org.totschnig.myexpenses.model.ContribFeatureNotAvailableException
import org.totschnig.myexpenses.model.CrStatus.Companion.fromQifName
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.model.PreDefinedPaymentMethod
import org.totschnig.myexpenses.model.generateUuid
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.provider.SPLIT_CATID
import org.totschnig.myexpenses.util.io.FileUtils

data class ImportResult(val label: String, val successCount: Int)

abstract class ImportDataViewModel(application: Application) :
    ContentResolvingAndroidViewModel(application) {
    val accountTitleToAccount: MutableMap<String, Account> = mutableMapOf()
    private val payeeToId: MutableMap<String, Long> = mutableMapOf()
    private val autoFillCache: MutableMap<Long, AutoFillInfo> = mutableMapOf()
    private val categoryToId: MutableMap<String, Long> = mutableMapOf()
    val tagToId: MutableMap<String, Long> = mutableMapOf()
    abstract val format: String
    private val publishProgressInternal: MutableSharedFlow<String?> = MutableSharedFlow()
    val publishProgress: SharedFlow<String?> = publishProgressInternal

    suspend fun publishProgress(string: String) {
        publishProgressInternal.emit(string)
    }

    private fun getDefaultAccountName(uri: Uri): String {
        var displayName = contentResolver.getDisplayName(uri)
        if (FileUtils.getExtension(displayName).equals("qif", ignoreCase = true)) {
            displayName = displayName.take(displayName.lastIndexOf('.'))
        }
        return displayName.replace('-', ' ').replace('_', ' ')
    }

    fun insertAccounts(accounts: List<ImportAccount>, currencyUnit: CurrencyUnit, uri: Uri): Int {
        val nrOfAccounts = repository.countAccounts()
        val hasUnlimitedAccounts = getApplication<MyApplication>().appComponent.licenceHandler()
            .hasAccessTo(ContribFeature.ACCOUNTS_UNLIMITED)
        var importCount = 0
        for (account: ImportAccount in accounts) {
            val dbAccountId =
                if (TextUtils.isEmpty(
                        account.memo
                    )
                ) {
                    null
                } else {
                    repository.findAnyOpenByLabel(account.memo)
                }
            val dbAccount = if (dbAccountId != null) {
                repository.loadAccount(dbAccountId) ?: throw Exception(
                    "Exception during QIF import. Did not get instance from DB for id " +
                        dbAccountId
                )
            } else {
                val accountType = repository.findAccountType(account.type)
                    ?: throw IllegalArgumentException("Account type ${account.type} not found")
                account.toAccount(currencyUnit, accountType).let {
                    importCount++
                    if (!hasUnlimitedAccounts &&
                        nrOfAccounts + importCount > ContribFeature.FREE_ACCOUNTS
                    ) {
                        throw ContribFeatureNotAvailableException(
                            localizedContext.getString(
                                R.string.qif_parse_failure_found_multiple_accounts,
                                format
                            ) + " " +
                                ContribFeature.ACCOUNTS_UNLIMITED.trialInfo(
                                    localizedContext
                                ) +
                                ContribFeature.ACCOUNTS_UNLIMITED.upgradeInfo(
                                    localizedContext,
                                    false
                                )
                        )
                    }
                    repository.createAccount(
                        if (it.label.isEmpty()) it.copy(label = getDefaultAccountName(uri)) else it
                    )
                }
            }
            accountTitleToAccount[account.memo] = dbAccount
        }
        return importCount
    }

    suspend fun insertTransactions(
        accounts: List<ImportAccount>,
        currencyUnit: CurrencyUnit,
        autofill: Boolean
    ) = reduceTransfers(accounts).map { (_, memo, _, _, transactions) ->
        accountTitleToAccount[memo]?.let {
            insertTransactions(it, currencyUnit, transactions, autofill)
            publishProgress(
                getQuantityString(
                    R.plurals.import_transactions_result,
                    transactions.size,
                    transactions.size,
                    it.label
                )
            )
            ImportResult(it.label, transactions.size)
        }
    }

    fun insertPayees(payees: Set<String>): Int {
        var count = 0
        for (payee in payees) {
            (
                repository.findParty(payee) ?: repository.createParty(payee)
                    ?.also { count++ }?.id
                )?.let {
                payeeToId[payee] = it
            }
        }
        return count
    }

    fun insertCategories(
        categories: Set<CategoryInfo>,
        stripQifCategoryClass: Boolean,
        categorySeparator: String = ":"
    ) =
        categories.sumOf {
            CategoryHelper.insert(
                repository,
                it.name,
                categoryToId,
                stripQifCategoryClass,
                it.type,
                categorySeparator
            )
        }

    fun ImportTransaction.toTransaction(
        a: Account,
        currencyUnit: CurrencyUnit,
        autofill: Boolean
    ): RepositoryTransaction {
        val transferAccount = if (isTransfer) findToAccount() else null
        val payeeId = payee?.let { payeeToId[it] }
        val date = date.time / 1000
        val uuid = generateUuid()
        return RepositoryTransaction(
            data = Transaction(
                date = date,
                comment = memo,
                crStatus = fromQifName(status),
                referenceNumber = number,
                amount = Money.buildWithMajor(currencyUnit, amount).getOrThrow().amountMinor,
                accountId = a.id,
                categoryId = if (isSplit) {
                    SPLIT_CATID
                } else {
                    findCategory(payeeId, autofill)
                },
                payeeId = payeeId,
                transferAccountId = transferAccount?.id,
                methodId = findMethod(),
                uuid = uuid

            ),
            transferPeer = if (transferAccount != null && toAmount != null) {
                Transaction(
                    date = date,
                    amount = Money.buildWithMajor(
                        currencyContext[transferAccount.currency],
                        toAmount
                    ).getOrThrow().amountMinor,
                    accountId = transferAccount.id,
                    transferAccountId = a.id,
                    uuid = uuid
                )
            } else {
                null
            },
            splitParts = splits?.map {
                it.copy(status = status).toTransaction(a, currencyUnit, autofill)
            }
        )
    }

    private fun insertTransactions(
        account: Account,
        currencyUnit: CurrencyUnit,
        transactions: List<ImportTransaction>,
        autofill: Boolean
    ) {
        for (transaction in transactions) {
            if (transaction.splits != null && transaction.splits.sumOf { it.amount }
                    .compareTo(transaction.amount) != 0
            ) {
                throw InvalidDataException("Sum of splits must equal parent amount.")
            }
            val t = repository.createTransaction(
                transaction.toTransaction(
                    account,
                    currencyUnit,
                    autofill
                )
            )

            transaction.tags?.let { list ->
                repository.saveTagsForTransaction(
                    list.mapNotNull { tag -> tagToId[tag] }.toLongArray(),
                    t.id
                )
            }
        }
    }

    private fun ImportTransaction.findToAccount() = accountTitleToAccount[toAccount]

    private fun ImportTransaction.findCategory(payeeId: Long?, autofill: Boolean) =
        categoryToId[category] ?: when {
            autofill -> payeeId?.let {
                (
                    autoFillCache[it] ?: repository.autoFill(it)
                        ?.apply { autoFillCache[it] = this }
                    )?.categoryId
            }

            isTransfer -> prefHandler.defaultTransferCategory

            else -> null
        }

    private fun ImportTransaction.findMethod() = method?.let { label ->
        PreDefinedPaymentMethod.entries.find { localizedContext.getString(it.resId) == label }?.name
            ?: label
    }?.let {
        repository.findPaymentMethod(it)
    }
}

class InvalidDataException(message: String) : Exception(message)
