package org.totschnig.myexpenses.viewmodel

import android.os.Looper
import androidx.lifecycle.Observer
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.totschnig.myexpenses.db2.findAccountType
import org.totschnig.myexpenses.db2.insertTransaction
import org.totschnig.myexpenses.db2.insertTransfer
import org.totschnig.myexpenses.db2.loadTransaction
import org.totschnig.myexpenses.db2.loadTransactions
import org.totschnig.myexpenses.db2.savePrice
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.PREDEFINED_NAME_CASH
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.provider.KEY_AMOUNT
import org.totschnig.myexpenses.retrofit.ExchangeRateSource

@RunWith(AndroidJUnit4::class)
class MyExpensesViewModelRemapTest : BaseViewModelTest() {

    private lateinit var viewModel: MyExpensesViewModel

    @Before
    fun setupViewModel() {
        viewModel =
            MyExpensesViewModel(ApplicationProvider.getApplicationContext(), SavedStateHandle())
        application.appComponent.inject(viewModel)
    }

    private fun createCashAccount(
        label: String,
        dynamicExchangeRates: Boolean = false
    ): Account = Account(
        label = label,
        openingBalance = 0L,
        currency = CurrencyUnit.DebugInstance.code,
        type = repository.findAccountType(PREDEFINED_NAME_CASH)!!,
        dynamicExchangeRates = dynamicExchangeRates
    ).createIn(repository)

    private fun saveUserPrice(date: LocalDate, value: Double) {
        repository.savePrice(
            base = "USD",
            commodity = CurrencyUnit.DebugInstance.code,
            date = date,
            source = ExchangeRateSource.User,
            value = value,
            updateEquivalentAmount = false
        )
    }

    @Test
    fun testRemapAmountUpdatesTransactionsAndTransferPeers() {
        val acc1 = createCashAccount("Acc 1")
        val acc2 = createCashAccount("Acc 2")

        val expense = repository.insertTransaction(accountId = acc1.id, amount = -100L)
        val zero = repository.insertTransaction(accountId = acc1.id, amount = 0L)
        val outgoingTransfer = repository.insertTransfer(acc1.id, acc2.id, -300L)

        // Remap expenses/zero + outgoing transfer to -5000
        val updated = viewModel.remap(
            listOf(expense.id, zero.id, outgoingTransfer.id),
            KEY_AMOUNT,
            -5000L
        ).getOrAwaitValue()

        // 2 standalone transactions + 1 transfer (2 rows) = 4 updated rows
        assertThat(updated).isEqualTo(4)
        assertThat(repository.loadTransaction(expense.id).data.amount).isEqualTo(-5000L)
        assertThat(repository.loadTransaction(zero.id).data.amount).isEqualTo(-5000L)
        val outRestored = repository.loadTransaction(outgoingTransfer.id)
        assertThat(outRestored.data.amount).isEqualTo(-5000L)
        assertThat(outRestored.transferPeer!!.amount).isEqualTo(5000L)

        // Remap incomes + incoming transfer to +2500
        val income = repository.insertTransaction(accountId = acc1.id, amount = 200L)
        val incomingTransfer = repository.insertTransfer(acc1.id, acc2.id, 400L)
        val updatedIncome = viewModel.remap(
            listOf(income.id, incomingTransfer.id),
            KEY_AMOUNT,
            2500L
        ).getOrAwaitValue()
        assertThat(updatedIncome).isEqualTo(3)
        assertThat(repository.loadTransaction(income.id).data.amount).isEqualTo(2500L)
        val inRestored = repository.loadTransaction(incomingTransfer.id)
        assertThat(inRestored.data.amount).isEqualTo(2500L)
        assertThat(inRestored.transferPeer!!.amount).isEqualTo(-2500L)

        // Ensure -1L (value equal to NULL_ITEM_ID) is persisted as -1, not null
        val minusOne = viewModel.remap(listOf(expense.id), KEY_AMOUNT, -1L).getOrAwaitValue()
        assertThat(minusOne).isEqualTo(1)
        assertThat(repository.loadTransaction(expense.id).data.amount).isEqualTo(-1L)

        // Remap to 0
        val zeroed = viewModel.remap(
            listOf(expense.id, income.id, outgoingTransfer.id),
            KEY_AMOUNT,
            0L
        ).getOrAwaitValue()
        assertThat(zeroed).isEqualTo(4)
        assertThat(repository.loadTransaction(expense.id).data.amount).isEqualTo(0L)
        assertThat(repository.loadTransaction(income.id).data.amount).isEqualTo(0L)
        assertThat(repository.loadTransaction(outgoingTransfer.id).data.amount).isEqualTo(0L)
        assertThat(repository.loadTransaction(outgoingTransfer.id).transferPeer!!.amount)
            .isEqualTo(0L)
    }

    @Test
    fun testRemapAmountRecalculatesEquivalentAmountsFromPrices() {
        prefHandler.putString(PrefKey.HOME_CURRENCY, "USD")
        val foreignAccount = createCashAccount("Foreign", dynamicExchangeRates = true)
        val foreignAccount2 = createCashAccount("Foreign 2", dynamicExchangeRates = true)

        val dateTx1 = LocalDate.of(2025, 2, 5)
        val dateTx2 = LocalDate.of(2025, 3, 5)
        saveUserPrice(LocalDate.of(2025, 2, 1), 1.2)
        saveUserPrice(LocalDate.of(2025, 3, 1), 1.5)

        // Price in TABLE_PRICES takes precedence over existing custom equivalent_amount
        val txWithPriceAndOldEq = repository.insertTransaction(
            accountId = foreignAccount.id,
            amount = -1000L,
            date = dateTx1.atTime(12, 0),
            equivalentAmount = -900L
        )
        // Later date uses later price from TABLE_PRICES even when no prior equivalent_amount existed
        val txWithLaterPrice = repository.insertTransaction(
            accountId = foreignAccount.id,
            amount = -1000L,
            date = dateTx2.atTime(12, 0)
        )
        // Same-currency transfer between two foreign dynamic accounts updates both sides' equivalent_amount
        val foreignTransfer = repository.insertTransfer(
            accountId = foreignAccount.id,
            transferAccountId = foreignAccount2.id,
            amount = -1000L,
            date = dateTx1.atTime(12, 0)
        )

        val updated = viewModel.remap(
            listOf(txWithPriceAndOldEq.id, txWithLaterPrice.id, foreignTransfer.id),
            KEY_AMOUNT,
            -2000L
        ).getOrAwaitValue()

        assertThat(updated).isEqualTo(4)

        val r1 = repository.loadTransaction(txWithPriceAndOldEq.id)
        assertThat(r1.data.amount).isEqualTo(-2000L)
        assertThat(r1.data.equivalentAmount).isEqualTo(-2400L)

        val r2 = repository.loadTransaction(txWithLaterPrice.id)
        assertThat(r2.data.amount).isEqualTo(-2000L)
        assertThat(r2.data.equivalentAmount).isEqualTo(-3000L)

        val rTransfer = repository.loadTransaction(foreignTransfer.id)
        assertThat(rTransfer.data.amount).isEqualTo(-2000L)
        assertThat(rTransfer.data.equivalentAmount).isEqualTo(-2400L)
        assertThat(rTransfer.transferPeer!!.amount).isEqualTo(2000L)
        assertThat(rTransfer.transferPeer.equivalentAmount).isEqualTo(2400L)
    }

    @Test
    fun testRemapAmountEquivalentAmountFallbackAndClear() {
        prefHandler.putString(PrefKey.HOME_CURRENCY, "USD")
        val foreignAccount = createCashAccount("Foreign", dynamicExchangeRates = true)
        val dateEarly = LocalDate.of(2025, 1, 1)
        saveUserPrice(LocalDate.of(2025, 2, 1), 1.2)

        // No price before dateEarly -> proportional fallback preserves existing custom rate (-900 / -1000 = 0.9)
        val txProportionalFallback = repository.insertTransaction(
            accountId = foreignAccount.id,
            amount = -1000L,
            date = dateEarly.atTime(12, 0),
            equivalentAmount = -900L
        )
        // No price before dateEarly and oldAmount == 0 -> clears stale equivalent_amount
        val txZeroOldAmount = repository.insertTransaction(
            accountId = foreignAccount.id,
            amount = 0L,
            date = dateEarly.atTime(12, 0),
            equivalentAmount = -900L
        )

        val updated = viewModel.remap(
            listOf(txProportionalFallback.id, txZeroOldAmount.id),
            KEY_AMOUNT,
            -2000L
        ).getOrAwaitValue()

        assertThat(updated).isEqualTo(2)

        val rFallback = repository.loadTransaction(txProportionalFallback.id)
        assertThat(rFallback.data.amount).isEqualTo(-2000L)
        assertThat(rFallback.data.equivalentAmount).isEqualTo(-1800L)

        val rCleared = repository.loadTransaction(txZeroOldAmount.id)
        assertThat(rCleared.data.amount).isEqualTo(-2000L)
        assertThat(rCleared.data.equivalentAmount).isNull()
    }

    @Test
    fun testCloneAndRemapAmount() = runTest {
        val acc1 = createCashAccount("Clone Acc 1")
        val acc2 = createCashAccount("Clone Acc 2")
        val expense = repository.insertTransaction(accountId = acc1.id, amount = -100L)
        val transfer = repository.insertTransfer(acc1.id, acc2.id, -300L)

        val progress = mutableListOf<Pair<Int, Int>>()
        val observer = Observer<Pair<Int, Int>> { progress.add(it) }
        viewModel.cloneAndRemapProgress.observeForever(observer)
        try {
            viewModel.cloneAndRemap(listOf(expense.id, transfer.id), KEY_AMOUNT, -7500L)
            val deadline = System.currentTimeMillis() + 5_000L
            while (progress.lastOrNull() != (2 to 0) && System.currentTimeMillis() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
        } finally {
            viewModel.cloneAndRemapProgress.removeObserver(observer)
        }
        assertThat(progress.lastOrNull()).isEqualTo(2 to 0)

        // Originals unchanged
        assertThat(repository.loadTransaction(expense.id).data.amount).isEqualTo(-100L)
        val origTransfer = repository.loadTransaction(transfer.id)
        assertThat(origTransfer.data.amount).isEqualTo(-300L)
        assertThat(origTransfer.transferPeer!!.amount).isEqualTo(300L)

        // Clones updated with signed amount and opposite transfer peer
        val allAcc1 = repository.loadTransactions(acc1.id)
        assertThat(allAcc1).hasSize(4)
        val clonedExpense = allAcc1.single { it.id != expense.id && it.transferAccountId == null }
        assertThat(clonedExpense.amount).isEqualTo(-7500L)
        val clonedTransfer = allAcc1.single { it.id != transfer.id && it.transferAccountId != null }
        val clonedTransferFull = repository.loadTransaction(clonedTransfer.id)
        assertThat(clonedTransferFull.data.amount).isEqualTo(-7500L)
        assertThat(clonedTransferFull.transferPeer!!.amount).isEqualTo(7500L)
    }
}
