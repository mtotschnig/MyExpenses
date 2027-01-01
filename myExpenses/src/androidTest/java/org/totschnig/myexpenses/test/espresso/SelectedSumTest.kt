package org.totschnig.myexpenses.test.espresso

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso.pressBack
import java.time.LocalDateTime
import org.junit.After
import org.junit.Test
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.db2.deleteAccount
import org.totschnig.myexpenses.db2.insertTransaction
import org.totschnig.myexpenses.db2.insertTransfer
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.provider.DataBaseAccount.Companion.HOME_AGGREGATE_ID
import org.totschnig.myexpenses.provider.KEY_CODE
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.testutils.BaseMyExpensesTest
import org.totschnig.myexpenses.testutils.TestShard5
import org.totschnig.myexpenses.testutils.cleanup
import org.totschnig.myexpenses.util.formatMoney

@TestShard5
class SelectedSumTest : BaseMyExpensesTest() {
    private val createdAccounts = mutableListOf<Account>()

    private fun createAccount(
        label: String,
        currency: String = homeCurrency.code,
        excludeFromTotals: Boolean = false
    ) = buildAccount(
        label = label,
        currency = currency,
        excludeFromTotals = excludeFromTotals
    ).also { createdAccounts.add(it) }

    @After
    fun clearDb() {
        cleanup {
            createdAccounts.forEach { repository.deleteAccount(it.id) }
            createdAccounts.clear()
        }
    }

    @Test
    fun testSelectedSum() {
        val account = createAccount("Test account 1")
        repeat(6) {
            repository.insertTransaction(
                accountId = account.id,
                amount = -1200L
            )
        }
        launch(account.id)
        assertListSize(6)
        runTheTest()
        pressBack()
        runTheTest()
    }

    @Test
    fun testSelectedSumCurrencyAggregate() {
        val currency = "EUR"
        val account1 = createAccount("EUR 1", currency = currency)
        val account2 = createAccount("EUR 2", currency = currency)
        val otherCurrencyAccount = createAccount("USD 1", currency = "USD")

        val now = LocalDateTime.now()
        // Row 3 (oldest): transfer to another currency -> outside EUR aggregate (-20.00)
        repository.insertTransfer(
            accountId = account1.id,
            transferAccountId = otherCurrencyAccount.id,
            amount = -2000L,
            transferAmount = 2200L,
            date = now.minusHours(3)
        )
        // Row 2: regular expense (-12.00)
        repository.insertTransaction(
            accountId = account1.id,
            amount = -1200L,
            date = now.minusHours(2)
        )
        // Row 1: internal transfer outgoing from account1 (-50.00 / +50.00 -> neutral 0)
        repository.insertTransfer(
            accountId = account1.id,
            transferAccountId = account2.id,
            amount = -5000L,
            date = now.minusHours(1)
        )
        // Row 0 (newest): internal transfer incoming to account1 (+30.00 / -30.00 -> neutral 0)
        repository.insertTransfer(
            accountId = account1.id,
            transferAccountId = account2.id,
            amount = 3000L,
            date = now
        )

        val eurAggregateId = repository.contentResolver.query(
            TransactionProvider.CURRENCIES_URI,
            arrayOf(KEY_ROWID),
            "$KEY_CODE = ?",
            arrayOf(currency),
            null
        )!!.use {
            it.moveToFirst()
            -it.getLong(0)
        }
        launch(eurAggregateId, currency)
        assertAggregateSelectionSum(currencyContext[currency])
    }

    @Test
    fun testSelectedSumGrandTotal() {
        val account1 = createAccount("Account 1")
        val account2 = createAccount("Account 2")
        val excludedAccount = createAccount("Excluded", excludeFromTotals = true)

        val now = LocalDateTime.now()
        // Row 3 (oldest): transfer to excluded account -> outside Grand Total (-20.00)
        repository.insertTransfer(
            accountId = account1.id,
            transferAccountId = excludedAccount.id,
            amount = -2000L,
            date = now.minusHours(3)
        )
        // Row 2: regular expense (-12.00)
        repository.insertTransaction(
            accountId = account1.id,
            amount = -1200L,
            date = now.minusHours(2)
        )
        // Row 1: internal transfer outgoing from account1 (-50.00 / +50.00 -> neutral 0)
        repository.insertTransfer(
            accountId = account1.id,
            transferAccountId = account2.id,
            amount = -5000L,
            date = now.minusHours(1)
        )
        // Row 0 (newest): internal transfer incoming to account1 (+30.00 / -30.00 -> neutral 0)
        repository.insertTransfer(
            accountId = account1.id,
            transferAccountId = account2.id,
            amount = 3000L,
            date = now
        )

        launch(HOME_AGGREGATE_ID)
        assertAggregateSelectionSum(homeCurrency)
    }

    private fun assertAggregateSelectionSum(currency: CurrencyUnit) {
        assertListSize(4)
        // Row 0: internal transfer (+30 / -30) -> 0
        openCab(null)
        assertCabSum(0L, currency)
        // Row 1: internal transfer (-50 / +50) -> still 0
        select(1)
        assertCabSum(0L, currency)
        // Row 2: expense (-12.00) -> -12.00
        select(2)
        assertCabSum(-1200L, currency)
        // Row 3: external transfer (-20.00) -> -32.00
        select(3)
        assertCabSum(-3200L, currency)
    }

    private fun runTheTest() {
        openCab(null)
        var sum = 12
        for (i in 1..5) {
            select(i)
            sum += 12
            testTitle(sum)
        }
    }

    private fun testTitle(sum: Int) {
        composeTestRule.onNodeWithTag(TestTags.CAB)
            .assertTextContains(String.format("%.2f", sum.toFloat()), substring = true)
    }

    private fun assertCabSum(amountMinor: Long, currency: CurrencyUnit) {
        composeTestRule.onNodeWithTag(TestTags.CAB)
            .assertTextContains(
                currencyFormatter.formatMoney(Money(currency, amountMinor)),
                substring = true
            )
    }

    private fun select(position: Int) {
        listNode.onChildren()[position].performClick()
    }
}
