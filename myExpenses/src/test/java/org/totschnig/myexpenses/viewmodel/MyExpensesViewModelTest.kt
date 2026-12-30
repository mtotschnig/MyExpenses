package org.totschnig.myexpenses.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.paging.PagingSource
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.time.LocalDateTime
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.totschnig.myexpenses.db2.createAccount
import org.totschnig.myexpenses.db2.createDualSplitTransaction
import org.totschnig.myexpenses.db2.createSplitTransaction
import org.totschnig.myexpenses.db2.entities.Transaction
import org.totschnig.myexpenses.db2.findAccountType
import org.totschnig.myexpenses.db2.getTransactionSum
import org.totschnig.myexpenses.db2.insertTransaction
import org.totschnig.myexpenses.db2.insertTransfer
import org.totschnig.myexpenses.db2.loadAccount
import org.totschnig.myexpenses.db2.loadTransaction
import org.totschnig.myexpenses.db2.transactionExists
import org.totschnig.myexpenses.model.AccountGrouping
import org.totschnig.myexpenses.model.CrStatus
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.model.PREDEFINED_NAME_BANK
import org.totschnig.myexpenses.model.PREDEFINED_NAME_CASH
import org.totschnig.myexpenses.model.generateUuid
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.provider.KEY_ACCOUNTID
import org.totschnig.myexpenses.provider.KEY_CATID
import org.totschnig.myexpenses.provider.KEY_CR_STATUS
import org.totschnig.myexpenses.provider.KEY_STATUS
import org.totschnig.myexpenses.provider.PORTFOLIO_CONTAINER
import org.totschnig.myexpenses.provider.SPLIT_CATID
import org.totschnig.myexpenses.provider.STATUS_HELPER
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.provider.filter.CategoryCriterion
import org.totschnig.myexpenses.provider.filter.CrStatusCriterion
import org.totschnig.myexpenses.viewmodel.ExportViewModel.Companion.EXPORT_HANDLE_DELETED_CREATE_HELPER
import org.totschnig.myexpenses.viewmodel.ExportViewModel.Companion.EXPORT_HANDLE_DELETED_UPDATE_BALANCE
import org.totschnig.myexpenses.viewmodel.data.PageAccount
import org.totschnig.myexpenses.viewmodel.data.Transaction2
import org.totschnig.myexpenses.viewmodel.data.mergeTransfers

@RunWith(AndroidJUnit4::class)
class MyExpensesViewModelTest : BaseViewModelTest() {

    private lateinit var viewModel: MyExpensesViewModel

    private lateinit var account1: Account
    private val openingBalance = 100L
    private val expense1 = 10L
    private val expense2 = 20L
    private val income1 = 30L
    private val income2 = 40L
    private val transferP = 50L
    private val transferN = 60L
    private var categoryId: Long = 0

    private fun insertData() {
        val accountTypeCash = repository.findAccountType(PREDEFINED_NAME_CASH)!!
        account1 = Account(
            label = "Account 1",
            openingBalance = openingBalance,
            currency = CurrencyUnit.DebugInstance.code,
            type = accountTypeCash
        )
            .createIn(repository)
        val account2 = Account(
            label = "Account 2",
            openingBalance = openingBalance,
            currency = CurrencyUnit.DebugInstance.code,
            type = accountTypeCash
        )
            .createIn(repository)
        categoryId = writeCategory(TEST_CAT, null)
        repository.insertTransaction(
            accountId = account1.id,
            amount = -expense1,
            crStatus = CrStatus.CLEARED
        )
        repository.insertTransaction(
            accountId = account1.id,
            amount = -expense2,
            crStatus = CrStatus.CLEARED
        )
        repository.insertTransaction(
            accountId = account1.id,
            amount = income1,
            crStatus = CrStatus.CLEARED
        )
        repository.insertTransaction(
            accountId = account1.id,
            amount = income2,
            crStatus = CrStatus.CLEARED,
            categoryId = categoryId
        )
        repository.insertTransfer(
            account1.id,
            account2.id,
            transferP
        )
        repository.insertTransfer(
            account1.id,
            account2.id,
            -transferN
        )
    }

    @Before
    fun setupViewModel() {
        viewModel =
            MyExpensesViewModel(ApplicationProvider.getApplicationContext(), SavedStateHandle())
        application.appComponent.inject(viewModel)
    }

    private fun getTotalAccountBalance(account: Account) =
        repository.loadAccount(account.id)!!.openingBalance +
            repository.getTransactionSum(account)

    private fun getReconciledAccountBalance(account: Account) =
        repository.loadAccount(account.id)!!.openingBalance +
            repository.getTransactionSum(
                account,
                CrStatusCriterion(listOf(CrStatus.RECONCILED))
            )

    private fun getClearedAccountBalance(account: Account) =
        repository.loadAccount(account.id)!!.openingBalance +
            repository.getTransactionSum(
                account,
                CrStatusCriterion(listOf(CrStatus.CLEARED))
            )

    @Test
    fun testReset() {
        insertData()
        val initialTotalBalance = getTotalAccountBalance(account1)
        assertThat(count()).isEqualTo(6)
        viewModel.reset(account1, null, EXPORT_HANDLE_DELETED_UPDATE_BALANCE, null)
        assertThat(count()).isEqualTo(0)
        assertThat(getTotalAccountBalance(account1)).isEqualTo(initialTotalBalance)
    }

    @Test
    fun testResetWithFilterUpdateBalance() {
        insertData()
        val initialTotalBalance = getTotalAccountBalance(account1)
        assertThat(count()).isEqualTo(6)
        val filter = CategoryCriterion(TEST_CAT, categoryId)
        viewModel.reset(account1, filter, EXPORT_HANDLE_DELETED_UPDATE_BALANCE, null)
        assertThat(count()).isEqualTo(5) // 1 Transaction deleted
        assertThat(getTotalAccountBalance(account1)).isEqualTo(initialTotalBalance)
    }

    @Test
    fun testResetWithFilterCreateHelper() {
        insertData()
        val initialTotalBalance = getTotalAccountBalance(account1)
        assertThat(count()).isEqualTo(6)
        assertThat(count(condition = "$KEY_CATID=$categoryId")).isEqualTo(1)
        assertThat(count(condition = "$KEY_STATUS=$STATUS_HELPER")).isEqualTo(0)

        val filter = CategoryCriterion(TEST_CAT, categoryId)
        viewModel.reset(account1, filter, EXPORT_HANDLE_DELETED_CREATE_HELPER, null)

        assertThat(count()).isEqualTo(6) // -1 Transaction deleted;+1 helper
        assertThat(count(condition = "$KEY_CATID=$categoryId")).isEqualTo(0)
        assertThat(count(condition = "$KEY_STATUS=$STATUS_HELPER")).isEqualTo(1)
        assertThat(getTotalAccountBalance(account1)).isEqualTo(initialTotalBalance)
    }

    @Test
    fun testBalanceWithoutReset() {
        insertData()
        val initialCleared = getClearedAccountBalance(account1)
        assertThat(initialCleared).isNotEqualTo(getReconciledAccountBalance(account1))
        assertThat(count(condition = "$KEY_CR_STATUS = '${CrStatus.CLEARED.name}'")).isEqualTo(4)
        assertThat(count(condition = "$KEY_CR_STATUS = '${CrStatus.RECONCILED.name}'")).isEqualTo(0)
        assertThat(
            viewModel.balanceAccount(account1.id, false).getOrAwaitValue().isSuccess
        ).isTrue()
        assertThat(count(condition = "$KEY_CR_STATUS = '${CrStatus.CLEARED.name}'")).isEqualTo(0)
        assertThat(count(condition = "$KEY_CR_STATUS = '${CrStatus.RECONCILED.name}'")).isEqualTo(4)
        assertThat(getReconciledAccountBalance(account1)).isEqualTo(initialCleared)
    }

    @Test
    fun testBalanceWithReset() {
        insertData()
        val initialCleared = getClearedAccountBalance(account1)
        assertThat(count(condition = "$KEY_CR_STATUS = '${CrStatus.CLEARED.name}'")).isEqualTo(4)
        assertThat(count(condition = "$KEY_CR_STATUS = '${CrStatus.RECONCILED.name}'")).isEqualTo(0)
        assertThat(viewModel.balanceAccount(account1.id, true).getOrAwaitValue().isSuccess).isTrue()
        assertThat(
            count(condition = "$KEY_CR_STATUS != '${CrStatus.UNRECONCILED.name}'")
        ).isEqualTo(
            0
        )
        assertThat(count(condition = "$KEY_CR_STATUS = '${CrStatus.UNRECONCILED.name}'")).isEqualTo(
            2
        )
        assertThat(getReconciledAccountBalance(account1)).isEqualTo(initialCleared)
    }

    private fun count(id: Long = account1.id, condition: String? = null): Int {
        val selection = "$KEY_ACCOUNTID = ? ${condition?.let { " AND $it" } ?: ""}"
        return viewModel.contentResolver.query(
            TransactionProvider.TRANSACTIONS_URI,
            arrayOf("count(*)"),
            selection,
            arrayOf(id.toString()),
            null
        )!!.use {
            it.moveToFirst()
            it.getInt(0)
        }
    }

    @Test
    fun ungroupSplit() {
        prefHandler.putString(PrefKey.HOME_CURRENCY, "USD")
        val account = Account(
            label = "Account 2",
            openingBalance = openingBalance,
            currency = CurrencyUnit.DebugInstance.code,
            type = repository.findAccountType(PREDEFINED_NAME_CASH)!!,
            dynamicExchangeRates = true
        )
            .createIn(repository)
        val split = repository.createSplitTransaction(
            Transaction(
                accountId = account.id,
                amount = 10000,
                categoryId = SPLIT_CATID,
                equivalentAmount = 5000,
                uuid = generateUuid()
            ),
            listOf(
                Transaction(
                    accountId = account.id,
                    amount = 6000,
                    uuid = generateUuid()
                ),
                Transaction(
                    accountId = account.id,
                    amount = 4000,
                    uuid = generateUuid()
                )
            )
        )

        val splitRestored = repository.loadTransaction(split.data.id)
        assertThat(splitRestored.data.equivalentAmount).isEqualTo(5000)
        assertThat(viewModel.revokeSplit(split.data.id).getOrAwaitValue().isSuccess).isTrue()
        val part1Restored = repository.loadTransaction(split.splitParts!![0].data.id)
        assertThat(part1Restored.data.equivalentAmount).isEqualTo(3000)
        val part2Restored = repository.loadTransaction(split.splitParts[1].data.id)
        assertThat(part2Restored.data.equivalentAmount).isEqualTo(2000)
    }

    @Test
    fun deleteDualSplit() {
        val account1Id = insertAccount("Account 1")
        val account2Id = insertAccount("Account 2")

        val parentAUuid = generateUuid()
        val parentBUuid = generateUuid()
        val partUuid = generateUuid()

        val parentA = Transaction(
            accountId = account1Id,
            amount = 0L,
            categoryId = SPLIT_CATID,
            uuid = parentAUuid,
            date = 1000L
        )
        val parentB = Transaction(
            accountId = account2Id,
            amount = 0L,
            categoryId = SPLIT_CATID,
            uuid = parentBUuid,
            date = 1000L
        )

        val partA = Transaction(
            accountId = account1Id,
            amount = 100L,
            transferAccountId = account2Id,
            uuid = partUuid,
            date = 1000L,
            portfolioRole = PORTFOLIO_CONTAINER
        )
        val partB = Transaction(
            accountId = account2Id,
            amount = -100L,
            transferAccountId = account1Id,
            uuid = partUuid,
            date = 1000L,
            portfolioRole = PORTFOLIO_CONTAINER
        )

        val result = repository.createDualSplitTransaction(
            parentA,
            listOf(partA to partB),
            parentB,
            listOf(partB to partA)
        )
        val idA = result.first.data.id
        val idB = result.second.data.id

        assertThat(repository.transactionExists(idA)).isTrue()
        assertThat(repository.transactionExists(idB)).isTrue()

        viewModel.deleteTransactions(longArrayOf(idA))

        assertThat(repository.transactionExists(idA)).isFalse()
        assertThat(repository.transactionExists(idB)).isFalse()
    }

    private fun testTransaction(
        id: Long,
        accountId: Long,
        amount: Long,
        currencyUnit: CurrencyUnit = CurrencyUnit.DebugInstance,
        transferPeer: Long? = null,
        transferAccount: Long? = null
    ) = Transaction2(
        id = id,
        _date = 1000L,
        currency = currencyUnit.code,
        displayAmount = Money(currencyUnit, amount),
        accountId = accountId,
        transferPeer = transferPeer,
        transferAccount = transferAccount,
        accountType = null,
        year = 2026,
        month = 1,
        week = 1,
        day = 1
    )

    @Test
    fun selectedSumInCurrencyAggregateNeutralizesInternalTransfersOnly() {
        val eur = currencyContext["EUR"]
        val currencyAggregate = PageAccount(
            id = 0L,
            currencyUnit = eur,
            label = "EUR (Σ)",
            accountGrouping = AccountGrouping.CURRENCY
        )
        val raw = listOf(
            // Expense in account 1
            testTransaction(id = 1, accountId = 1, amount = -1200, currencyUnit = eur),
            // Internal transfer: negative leg first
            testTransaction(
                id = 2,
                accountId = 1,
                amount = -5000,
                currencyUnit = eur,
                transferPeer = 3,
                transferAccount = 2
            ),
            testTransaction(
                id = 3,
                accountId = 2,
                amount = 5000,
                currencyUnit = eur,
                transferPeer = 2,
                transferAccount = 1
            ),
            // Internal transfer: positive leg first
            testTransaction(
                id = 4,
                accountId = 1,
                amount = 3000,
                currencyUnit = eur,
                transferPeer = 5,
                transferAccount = 2
            ),
            testTransaction(
                id = 5,
                accountId = 2,
                amount = -3000,
                currencyUnit = eur,
                transferPeer = 4,
                transferAccount = 1
            ),
            // One-sided transfer (peer account is in a different currency, not in this aggregate)
            testTransaction(
                id = 6,
                accountId = 1,
                amount = -2000,
                currencyUnit = eur,
                transferPeer = 7,
                transferAccount = 3
            )
        )

        val merged = raw.mergeTransfers(currencyAggregate, eur.code)
        assertThat(merged).hasSize(4)

        merged.forEach { viewModel.selectionHandler.select(it) }
        // -1200 (expense) + 0 (internal transfer 1) + 0 (internal transfer 2) - 2000 (external transfer)
        assertThat(viewModel.selectedTransactionSum).isEqualTo(-3200L)
    }

    @Test
    fun selectedSumInGrandTotalUsesCombinedTransferDelta() {
        val eur = currencyContext["EUR"]
        val usd = currencyContext["USD"]
        val grandTotal = PageAccount(
            id = 0L,
            currencyUnit = eur,
            label = "Grand Total",
            accountGrouping = AccountGrouping.NONE
        )
        val raw = listOf(
            // Cross-currency internal transfer with equal home-currency equivalents
            testTransaction(
                id = 1,
                accountId = 1,
                amount = -10000,
                currencyUnit = eur,
                transferPeer = 2,
                transferAccount = 2
            ),
            testTransaction(
                id = 2,
                accountId = 2,
                amount = 10000,
                currencyUnit = eur,
                transferPeer = 1,
                transferAccount = 1
            ).copy(currency = usd.code),
            // Cross-currency internal transfer with unequal home-currency equivalents (-10000 + 9900 = -100)
            testTransaction(
                id = 3,
                accountId = 1,
                amount = -10000,
                currencyUnit = eur,
                transferPeer = 4,
                transferAccount = 2
            ),
            testTransaction(
                id = 4,
                accountId = 2,
                amount = 9900,
                currencyUnit = eur,
                transferPeer = 3,
                transferAccount = 1
            ).copy(currency = usd.code),
            // One-sided transfer (peer account excluded from totals)
            testTransaction(
                id = 5,
                accountId = 1,
                amount = -4000,
                currencyUnit = eur,
                transferPeer = 6,
                transferAccount = 3
            )
        )

        val merged = raw.mergeTransfers(grandTotal, eur.code)
        assertThat(merged).hasSize(3)

        viewModel.selectionHandler.select(merged[0])
        assertThat(viewModel.selectedTransactionSum).isEqualTo(0L)

        viewModel.selectionHandler.select(merged[1])
        assertThat(viewModel.selectedTransactionSum).isEqualTo(-100L)

        viewModel.selectionHandler.select(merged[2])
        assertThat(viewModel.selectedTransactionSum).isEqualTo(-4100L)
    }

    @Test
    fun selectedSumFromPagingSourceInAggregates() = runTest {
        val cashType = repository.findAccountType(PREDEFINED_NAME_CASH)!!
        val homeCode = currencyContext.homeCurrencyString
        val foreignCode = if (homeCode == "USD") "EUR" else "USD"
        val account1Id = insertAccount(label = "Home 1", currency = homeCode)
        val account2Id = insertAccount(label = "Home 2", currency = homeCode)
        val excludedAccountId = repository.createAccount(
            Account(
                label = "Excluded",
                type = cashType,
                currency = homeCode,
                excludeFromTotals = true
            )
        ).id
        val foreignAccountId = insertAccount(label = "Foreign", currency = foreignCode)

        val now = LocalDateTime.now()
        repository.insertTransaction(
            accountId = account1Id,
            amount = -1200L,
            date = now.minusHours(4)
        )
        repository.insertTransfer(account1Id, account2Id, -5000L, date = now.minusHours(3))
        repository.insertTransfer(account1Id, account2Id, 3000L, date = now.minusHours(2))
        repository.insertTransfer(account1Id, excludedAccountId, -2000L, date = now.minusHours(1))
        repository.insertTransfer(
            accountId = account1Id,
            transferAccountId = foreignAccountId,
            amount = -1500L,
            transferAmount = 1500L,
            date = now
        )

        // Currency aggregate (homeCode): includes account1 & account2; excludes excludedAccount & foreignAccount
        val currencyAggregate = PageAccount(
            id = 0L,
            currencyUnit = currencyContext[homeCode],
            label = "$homeCode (Σ)",
            accountGrouping = AccountGrouping.CURRENCY
        )
        val currencyPage = viewModel.buildTransactionPagingSource(currencyAggregate).load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 50, placeholdersEnabled = false)
        ) as PagingSource.LoadResult.Page
        // 5 items: 1 expense + 2 merged internal transfers + 1 transfer to excluded + 1 transfer to foreign
        assertThat(currencyPage.data).hasSize(5)
        currencyPage.data.forEach { viewModel.selectionHandler.select(it) }
        // -1200 (expense) + 0 + 0 (internal) - 2000 (to excluded) - 1500 (to foreign) = -4700
        assertThat(viewModel.selectedTransactionSum).isEqualTo(-4700L)

        // Grand Total: includes account1, account2 & foreignAccount; excludes excludedAccount
        viewModel.clearSelection()
        val grandTotal = PageAccount(
            id = 0L,
            currencyUnit = currencyContext[homeCode],
            label = "Grand Total",
            accountGrouping = AccountGrouping.NONE
        )
        val grandTotalPage = viewModel.buildTransactionPagingSource(grandTotal).load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 50, placeholdersEnabled = false)
        ) as PagingSource.LoadResult.Page
        // 5 items: 1 expense + 2 merged same-currency transfers + 1 transfer to excluded
        // + 1 merged cross-currency transfer
        assertThat(grandTotalPage.data).hasSize(5)
        grandTotalPage.data.forEach { viewModel.selectionHandler.select(it) }
        // -1200 (expense) + 0 + 0 (same-currency internal) - 2000 (to excluded)
        // + 0 (foreign internal, rate=1) = -3200
        assertThat(viewModel.selectedTransactionSum).isEqualTo(-3200L)
    }

    @Test
    fun testSetCrStatus() = runTest {
        val bankAccount = Account(
            label = "Bank",
            openingBalance = 0L,
            currency = CurrencyUnit.DebugInstance.code,
            type = repository.findAccountType(PREDEFINED_NAME_BANK)!!
        ).createIn(repository)

        fun insert(amount: Long, status: CrStatus) = repository.insertTransaction(
            accountId = bankAccount.id,
            amount = amount,
            crStatus = status
        ).id

        val unreconciled1 = insert(-100L, CrStatus.UNRECONCILED)
        val unreconciled2 = insert(-200L, CrStatus.UNRECONCILED)
        val cleared1 = insert(-300L, CrStatus.CLEARED)
        val reconciled1 = insert(-400L, CrStatus.RECONCILED)
        val void1 = insert(-500L, CrStatus.VOID)
        val split = insertUnreconciledSplit(bankAccount.id)

        assertThat(viewModel.setCrStatus(emptyList(), CrStatus.CLEARED)).isEqualTo(0)

        val clearedCount = viewModel.setCrStatus(
            listOf(unreconciled1, unreconciled2, cleared1, reconciled1, void1, split),
            CrStatus.CLEARED
        )
        assertThat(clearedCount).isEqualTo(3)
        assertCrStatuses(
            split,
            unreconciled1 to CrStatus.CLEARED,
            unreconciled2 to CrStatus.CLEARED,
            cleared1 to CrStatus.CLEARED,
            reconciled1 to CrStatus.RECONCILED,
            void1 to CrStatus.VOID,
            split to CrStatus.CLEARED
        )

        val unreconciledCount = viewModel.setCrStatus(
            listOf(unreconciled1, cleared1, reconciled1, void1, split),
            CrStatus.UNRECONCILED
        )
        assertThat(unreconciledCount).isEqualTo(3)
        assertCrStatuses(
            split,
            unreconciled1 to CrStatus.UNRECONCILED,
            unreconciled2 to CrStatus.CLEARED,
            cleared1 to CrStatus.UNRECONCILED,
            reconciled1 to CrStatus.RECONCILED,
            void1 to CrStatus.VOID,
            split to CrStatus.UNRECONCILED
        )
    }

    private fun insertUnreconciledSplit(accountId: Long): Long {
        fun tx(amount: Long, catId: Long? = null) = Transaction(
            accountId = accountId,
            amount = amount,
            categoryId = catId,
            crStatus = CrStatus.UNRECONCILED,
            uuid = generateUuid()
        )
        return repository.createSplitTransaction(
            tx(-600L, SPLIT_CATID),
            listOf(tx(-400L), tx(-200L))
        ).id
    }

    private fun assertCrStatuses(splitId: Long, vararg expected: Pair<Long, CrStatus>) {
        expected.forEach { (id, status) ->
            val loaded = repository.loadTransaction(id)
            assertThat(loaded.data.crStatus).isEqualTo(status)
            if (id == splitId) {
                assertThat(loaded.splitParts!!.map { it.data.crStatus })
                    .containsExactly(status, status)
            }
        }
    }

    @Test
    fun testCanLinkSelection() {
        fun info(
            id: Long,
            accountId: Long,
            amountMinor: Long,
            isSplit: Boolean = false,
            transferAccount: Long? = null,
            crStatus: CrStatus = CrStatus.UNRECONCILED
        ) = MyExpensesViewModel.SelectionInfo(
            id = id,
            accountId = accountId,
            amount = Money(CurrencyUnit.DebugInstance, amountMinor),
            transferAccount = transferAccount,
            isSplit = isSplit,
            crStatus = crStatus,
            accountType = 1L,
            isPortfolio = false
        )

        viewModel.selectionState.value = listOf(info(1L, 1L, -100L))
        assertThat(viewModel.canLinkSelection()).isFalse()

        viewModel.selectionState.value = listOf(info(1L, 1L, -100L), info(2L, 2L, 100L))
        assertThat(viewModel.canLinkSelection()).isTrue()

        viewModel.selectionState.value =
            listOf(info(1L, 1L, -100L, isSplit = true), info(2L, 2L, 100L))
        assertThat(viewModel.canLinkSelection()).isFalse()

        viewModel.selectionState.value =
            listOf(info(1L, 1L, -100L, transferAccount = 3L), info(2L, 2L, 100L))
        assertThat(viewModel.canLinkSelection()).isFalse()

        viewModel.selectionState.value =
            listOf(info(1L, 1L, -100L, crStatus = CrStatus.VOID), info(2L, 2L, 100L))
        assertThat(viewModel.canLinkSelection()).isFalse()
    }

    @Test
    fun headerDataIsCachedPerQueryKeyAndOpeningBalance() {
        insertData()
        val pageAccount = PageAccount(
            id = account1.id,
            currencyUnit = CurrencyUnit.DebugInstance,
            openingBalance = openingBalance,
            label = account1.label
        )
        val sameKeyDifferentBalance = pageAccount.copy(currentBalance = 999L)
        val differentOpeningBalance = pageAccount.copy(openingBalance = openingBalance + 1)
        val differentCurrency = pageAccount.copy(
            currencyUnit = CurrencyUnit("USD", "$", 2)
        )

        val first = viewModel.headerData(pageAccount)
        val second = viewModel.headerData(sameKeyDifferentBalance)
        val third = viewModel.headerData(differentOpeningBalance)
        val fourth = viewModel.headerData(differentCurrency)

        assertThat(first).isSameInstanceAs(second)
        assertThat(first).isNotSameInstanceAs(third)
        assertThat(first).isNotSameInstanceAs(fourth)
    }

    companion object {
        const val TEST_CAT = "TestCat"
    }
}
