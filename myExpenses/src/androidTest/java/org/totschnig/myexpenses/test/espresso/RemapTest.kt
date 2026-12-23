package org.totschnig.myexpenses.test.espresso

import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.hamcrest.CoreMatchers.allOf
import org.hamcrest.CoreMatchers.not
import org.junit.Test
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.compose.transactions.SelectionAction
import org.totschnig.myexpenses.db2.deleteAccount
import org.totschnig.myexpenses.db2.deleteCategory
import org.totschnig.myexpenses.db2.insertTransaction
import org.totschnig.myexpenses.db2.insertTransfer
import org.totschnig.myexpenses.db2.loadTransaction
import org.totschnig.myexpenses.db2.loadTransactions
import org.totschnig.myexpenses.provider.KEY_ACCOUNTID
import org.totschnig.myexpenses.provider.KEY_CATID
import org.totschnig.myexpenses.provider.KEY_PARENTID
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.KEY_TRANSFER_PEER
import org.totschnig.myexpenses.provider.TABLE_TRANSACTIONS
import org.totschnig.myexpenses.provider.TransactionProvider.TRANSACTIONS_URI
import org.totschnig.myexpenses.provider.VIEW_EXTENDED
import org.totschnig.myexpenses.provider.asSequence
import org.totschnig.myexpenses.testutils.BaseMyExpensesTest
import org.totschnig.myexpenses.testutils.TestShard4
import org.totschnig.myexpenses.testutils.cleanup
import org.totschnig.myexpenses.testutils.withIdAndParent
import org.totschnig.myexpenses.util.epoch2LocalDate

@TestShard4
class RemapTest : BaseMyExpensesTest() {

    private val amount = 2000L

    @Test
    fun remapDate() {
        doRemapDate(clone = false, updateValueDate = false)
    }

    @Test
    fun remapDateAndValueDate() {
        doRemapDate(clone = false, updateValueDate = true)
    }

    @Test
    fun remapDateAndClone() {
        doRemapDate(clone = true, updateValueDate = false)
    }

    @Test
    fun remapDateAndCloneAndValueDate() {
        doRemapDate(clone = true, updateValueDate = true)
    }

    @Test
    fun remapDateCashAccount() {
        prefHandler.putBoolean(
            org.totschnig.myexpenses.preference.PrefKey.TRANSACTION_WITH_VALUE_DATE,
            true
        )
        val account1 = buildAccount("K1", type = org.totschnig.myexpenses.model.AccountType.CASH)
        val today = LocalDate.now()
        val remapDate = if (today.dayOfMonth > 15) today.minusDays(10) else today.plusDays(10)
        val transaction = repository.insertTransaction(
            accountId = account1.id,
            amount = amount,
            date = today.atTime(12, 0)
        )
        launch(account1.id)
        assertListSize(1)
        openCab(SelectionAction.REMAP_TEST_TAG)
        clickMenuItemCompose(SelectionAction.RemapDate)
        setDate(remapDate)

        confirmRemap(doClone = false, updateValueDate = false)

        val restored = repository.loadTransaction(transaction.id)
        assertThat(epoch2LocalDate(restored.data.date)).isEqualTo(remapDate)
        assertThat(epoch2LocalDate(restored.data.valueDate)).isEqualTo(remapDate)
    }

    @Test
    fun remapDateCashToBankTransfer() {
        prefHandler.putBoolean(
            org.totschnig.myexpenses.preference.PrefKey.TRANSACTION_WITH_VALUE_DATE,
            true
        )
        val cashAccount =
            buildAccount("CashAcc", type = org.totschnig.myexpenses.model.AccountType.CASH)
        val bankAccount =
            buildAccount("BankAcc", type = org.totschnig.myexpenses.model.AccountType.BANK)
        val today = LocalDate.now()
        val remapDate = if (today.dayOfMonth > 15) today.minusDays(10) else today.plusDays(10)
        val transfer = repository.insertTransfer(
            accountId = cashAccount.id,
            transferAccountId = bankAccount.id,
            amount = amount,
            date = today.atTime(12, 0)
        )
        launch(cashAccount.id)
        assertListSize(1)
        openCab(SelectionAction.REMAP_TEST_TAG)
        clickMenuItemCompose(SelectionAction.RemapDate)
        setDate(remapDate)

        confirmRemap(doClone = false, updateValueDate = false)

        val cashSide = repository.loadTransaction(transfer.data.id)
        val bankSide = repository.loadTransaction(transfer.transferPeer!!.id)

        assertThat(epoch2LocalDate(cashSide.data.date)).isEqualTo(remapDate)
        assertThat(epoch2LocalDate(cashSide.data.valueDate)).isEqualTo(remapDate)

        assertThat(epoch2LocalDate(bankSide.data.date)).isEqualTo(remapDate)
        assertThat(epoch2LocalDate(bankSide.data.valueDate)).isEqualTo(today)
    }

    private fun doRemapDate(clone: Boolean, updateValueDate: Boolean = false) {
        prefHandler.putBoolean(
            org.totschnig.myexpenses.preference.PrefKey.TRANSACTION_WITH_VALUE_DATE,
            true
        )
        val account1 = buildAccount("K1", type = org.totschnig.myexpenses.model.AccountType.BANK)
        val today = LocalDate.now()
        val remapDate = if (today.dayOfMonth > 15) {
            today.minusDays(10)
        } else {
            today.plusDays(10)
        }
        val transaction = repository.insertTransaction(
            accountId = account1.id,
            amount = amount,
            date = today.atTime(12, 0)
        )
        launch(account1.id)
        assertListSize(1)
        openCab(SelectionAction.REMAP_TEST_TAG)
        clickMenuItemCompose(SelectionAction.RemapDate)
        setDate(remapDate)

        confirmRemap(clone, updateValueDate)
        // 5. Assertions
        if (clone) {
            assertListSize(2)
            runBlocking {
                val transactions = repository.loadTransactions(account1.id)
                assertThat(transactions.size).isEqualTo(2)
                val source = transactions.first { it.id == transaction.id }
                assertThat(epoch2LocalDate(source.date)).isEqualTo(today)
                assertThat(epoch2LocalDate(source.valueDate)).isEqualTo(today)
                val cloneTrans = transactions.first { it.id != transaction.id }
                assertThat(epoch2LocalDate(cloneTrans.date)).isEqualTo(remapDate)
                if (updateValueDate) {
                    assertThat(epoch2LocalDate(cloneTrans.valueDate)).isEqualTo(remapDate)
                } else {
                    assertThat(epoch2LocalDate(cloneTrans.valueDate)).isEqualTo(today)
                }
            }
        } else {
            val restored = repository.loadTransaction(transaction.id)

            assertThat(epoch2LocalDate(restored.data.date)).isEqualTo(remapDate)
            if (updateValueDate) {
                assertThat(epoch2LocalDate(restored.data.valueDate)).isEqualTo(remapDate)
            } else {
                assertThat(epoch2LocalDate(restored.data.valueDate)).isEqualTo(today)
            }
        }
    }

    @Test
    fun remapAccountShouldUpdateTransferPeer() {
        val account1 = buildAccount("K1")
        val account2 = buildAccount("K2")
        val account3 = buildAccount("K3")
        repository.insertTransaction(
            accountId = account1.id,
            amount = amount,
            date = LocalDateTime.now().minusDays(4)
        )
        val transfer = repository.insertTransfer(account1.id, account2.id, amount)

        doRemapAccount(account1.id, "K3", expectedListSize = 2)
        val self = getTransactionFromDb(transfer.data.id)
        assertThat(self.accountId).isEqualTo(account3.id)
        assertThat(self.transferAccountId).isEqualTo(account2.id)
        val peer = getTransactionFromDb(transfer.transferPeer!!.id)
        assertThat(peer.accountId).isEqualTo(account2.id)
        assertThat(peer.transferAccountId).isEqualTo(account3.id)
        cleanup {
            repository.deleteAccount(account1.id)
            repository.deleteAccount(account2.id)
            repository.deleteAccount(account3.id)
        }
    }

    @Test
    fun remapAndCloneAccountForSplit() {
        val account1 = buildAccount("K1")
        val account2 = buildAccount("K2")
        prepareSplit(account1.id)
        doRemapAccount(account1.id, "K2", doClone = true, expectedListSize = 1)
        contentResolver.query(
            TRANSACTIONS_URI,
            arrayOf(
                KEY_ACCOUNTID,
                "(SELECT $KEY_ACCOUNTID FROM $TABLE_TRANSACTIONS parent WHERE $KEY_ROWID = $VIEW_EXTENDED.$KEY_PARENTID)"
            ),
            "$KEY_PARENTID IS NOT NULL",
            null,
            null
        )!!.use { cursor ->
            cursor.asSequence.forEach {
                assertThat(it.getLong(1)).isEqualTo(it.getLong(0))
            }
        }
        cleanup {
            repository.deleteAccount(account1.id)
            repository.deleteAccount(account2.id)
        }
    }

    @Test
    fun remapCategoryShouldUpdateTransferPeer() {
        doRemapCategory(false)
    }

    @Test
    fun remapAndCloneCategoryShouldUpdateTransferPeer() {
        doRemapCategory(true)
    }

    private fun doRemapCategory(doClone: Boolean) {
        val account1 = buildAccount("K1")
        val account2 = buildAccount("K2")
        repository.insertTransfer(
            account1.id,
            account2.id,
            amount
        )
        val catLabel = "Food"
        val catId = writeCategory(catLabel)
        launch(account1.id)
        assertListSize(1)
        openCab(SelectionAction.REMAP_TEST_TAG)
        clickMenuItemCompose(SelectionAction.RemapCategory)
        composeTestRule.waitUntilAtLeastOneExists(hasText(catLabel), timeoutMillis = 5_000)
        composeTestRule.onNodeWithText(catLabel).performClick()
        confirmRemap(doClone)
        if (doClone) {
            assertListSize(2)
        }
        verifyCatIdsForTransfers()
        cleanup {
            repository.deleteAccount(account1.id)
            repository.deleteAccount(account2.id)
            repository.deleteCategory(catId)
        }
    }

    private fun verifyCatIdsForTransfers() {
        contentResolver.query(
            TRANSACTIONS_URI,
            arrayOf(
                KEY_CATID,
                "(SELECT $KEY_CATID FROM $TABLE_TRANSACTIONS peer WHERE $KEY_ROWID = $VIEW_EXTENDED.$KEY_TRANSFER_PEER)"
            ),
            null,
            null,
            null
        )!!.use { cursor ->
            cursor.asSequence.forEach {
                assertThat(it.getLong(1)).isEqualTo(it.getLong(0))
            }
        }
    }

    private fun doRemapAccount(
        accountId: Long,
        target: String,
        doClone: Boolean = false,
        expectedListSize: Int = 1
    ) {
        launch(accountId)
        assertListSize(expectedListSize)
        openCab(SelectionAction.REMAP_TEST_TAG)
        clickMenuItemCompose(SelectionAction.RemapAccount)
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodes(
                hasAnyAncestor(hasTestTag(TestTags.Dialog.SELECT)) and hasText(target)
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onAllNodesWithText(target)
            .filterToOne(hasAnyAncestor(hasTestTag(TestTags.Dialog.SELECT)))
            .performClick()
        // Espresso recorder

        onView(
            allOf(
                withId(android.R.id.button1),
                withText(android.R.string.ok)
            )
        ).perform(ViewActions.scrollTo(), click())
        confirmRemap(doClone)
        if (!doClone && expectedListSize > 1) {
            assertListSize(expectedListSize - 1)
        }
    }

    @Test
    fun remapAmount() {
        doRemapAmount(doClone = false)
    }

    @Test
    fun remapAmountAndClone() {
        doRemapAmount(doClone = true)
    }

    @Test
    fun remapAmountTransferShouldUpdatePeer() {
        val account1 = buildAccount("K1")
        val account2 = buildAccount("K2")
        val transfer = repository.insertTransfer(account1.id, account2.id, -amount)
        launch(account1.id)
        assertListSize(1)
        openCab(SelectionAction.REMAP_TEST_TAG)
        clickMenuItemCompose(SelectionAction.RemapAmount)
        enterRemapAmount("75")
        confirmRemap(doClone = false)

        val self = repository.loadTransaction(transfer.data.id)
        val peer = repository.loadTransaction(transfer.transferPeer!!.id)
        assertThat(self.data.amount).isEqualTo(-7500L)
        assertThat(peer.data.amount).isEqualTo(7500L)
        cleanup {
            repository.deleteAccount(account1.id)
            repository.deleteAccount(account2.id)
        }
    }

    @Test
    fun remapAmountZeroShowsTypeSwitch() {
        val account1 = buildAccount("K1")
        val zeroTx = repository.insertTransaction(
            accountId = account1.id,
            amount = 0L
        )
        launch(account1.id)
        assertListSize(1)
        openCab(SelectionAction.REMAP_TEST_TAG)
        clickMenuItemCompose(SelectionAction.RemapAmount)
        enterRemapAmount("60", toggleTypeSwitch = true)
        confirmRemap(doClone = false)

        assertThat(repository.loadTransaction(zeroTx.id).data.amount).isEqualTo(6000L)
        cleanup {
            repository.deleteAccount(account1.id)
        }
    }

    private fun doRemapAmount(doClone: Boolean) {
        val account1 = buildAccount("K1")
        val expense = repository.insertTransaction(
            accountId = account1.id,
            amount = -amount
        )
        launch(account1.id)
        assertListSize(1)
        openCab(SelectionAction.REMAP_TEST_TAG)
        clickMenuItemCompose(SelectionAction.RemapAmount)
        enterRemapAmount("50", expectTypeSwitchVisible = false)
        confirmRemap(doClone)

        if (doClone) {
            assertListSize(2)
            runBlocking {
                val transactions = repository.loadTransactions(account1.id)
                assertThat(transactions).hasSize(2)
                assertThat(transactions.first { it.id == expense.id }.amount).isEqualTo(-amount)
                assertThat(transactions.first { it.id != expense.id }.amount).isEqualTo(-5000L)
            }
        } else {
            assertThat(repository.loadTransaction(expense.id).data.amount).isEqualTo(-5000L)
        }
        cleanup {
            repository.deleteAccount(account1.id)
        }
    }

    private fun enterRemapAmount(
        amountText: String,
        expectTypeSwitchVisible: Boolean = false,
        toggleTypeSwitch: Boolean = false
    ) {
        val typeSwitch = onView(withIdAndParent(R.id.TaType, R.id.amount)).inRoot(isDialog())
        if (expectTypeSwitchVisible || toggleTypeSwitch) {
            typeSwitch.check(matches(isDisplayed()))
            if (toggleTypeSwitch) {
                typeSwitch.perform(click())
            }
        } else {
            typeSwitch.check(matches(not(isDisplayed())))
        }
        onView(
            withIdAndParent(
                R.id.AmountEditText,
                R.id.amount
            )
        ).inRoot(isDialog())
            .perform(click(), replaceText(amountText))
        Espresso.closeSoftKeyboard()
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())
    }

    private fun confirmRemap(doClone: Boolean, updateValueDate: Boolean = false) {
        val cloneText = getString(R.string.menu_clone_transaction)
        val updateValueDateText = getString(R.string.remap_update_value_date)
        if (doClone) {
            try {
                onView(withId(R.id.checkBox)).inRoot(isDialog()).perform(click())
            } catch (_: Throwable) {
                composeTestRule.onNodeWithText(cloneText).performClick()
            }
        }
        if (updateValueDate) {
            composeTestRule.onNodeWithText(updateValueDateText).performClick()
        }
        val targetText = getString(
            if (doClone) R.string.button_label_clone_and_remap else R.string.menu_remap
        )
        try {
            onView(
                allOf(
                    withId(android.R.id.button1),
                    withText(targetText)
                )
            ).inRoot(isDialog()).perform(ViewActions.scrollTo(), click())
        } catch (_: Throwable) {
            composeTestRule.onNodeWithText(targetText).performClick()
        }
    }
}
