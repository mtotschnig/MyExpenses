package org.totschnig.myexpenses.test.espresso

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onChildAt
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.typeText
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import com.google.common.truth.Truth.assertThat
import java.time.LocalDateTime
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assume
import org.junit.BeforeClass
import org.junit.Test
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.compose.transactions.SelectionAction
import org.totschnig.myexpenses.db2.FLAG_INCOME
import org.totschnig.myexpenses.db2.createParty
import org.totschnig.myexpenses.db2.createSplitTransaction
import org.totschnig.myexpenses.db2.deleteAccount
import org.totschnig.myexpenses.db2.entities.Transaction
import org.totschnig.myexpenses.db2.insertTransaction
import org.totschnig.myexpenses.db2.insertTransfer
import org.totschnig.myexpenses.db2.loadTransaction
import org.totschnig.myexpenses.db2.loadTransactions
import org.totschnig.myexpenses.db2.saveTagsForTransaction
import org.totschnig.myexpenses.db2.writeTag
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model.ContribFeature
import org.totschnig.myexpenses.model.CrStatus
import org.totschnig.myexpenses.model.generateUuid
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.model2.Party
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.SPLIT_CATID
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.provider.getLong
import org.totschnig.myexpenses.testutils.BaseMyExpensesTest
import org.totschnig.myexpenses.testutils.CATEGORY_ICON
import org.totschnig.myexpenses.testutils.CATEGORY_LABEL
import org.totschnig.myexpenses.testutils.PARTY_NAME
import org.totschnig.myexpenses.testutils.TAG_LABEL
import org.totschnig.myexpenses.testutils.TEMPLATE_TITLE
import org.totschnig.myexpenses.testutils.TestShard3
import org.totschnig.myexpenses.testutils.addDebugAttachment
import org.totschnig.myexpenses.testutils.cleanup
import org.totschnig.myexpenses.testutils.debugAttachment
import org.totschnig.myexpenses.testutils.isOrchestrated
import org.totschnig.shared_test.TransactionData

@TestShard3
class MyExpensesCabTest : BaseMyExpensesTest() {
    private var origListSize = 0
    private lateinit var account: Account
    private var opId: Long = 0
    private var partyId: Long = 0
    private var tagId: Long = 0
    private var categoryId: Long = 0

    private fun baseFixture(excludeFromTotals: Boolean = false) {
        account = buildAccount("Test account 1", excludeFromTotals = excludeFromTotals)
        partyId = repository.createParty(Party.create(name = PARTY_NAME)!!)!!.id
        categoryId = writeCategory(CATEGORY_LABEL, icon = CATEGORY_ICON, type = FLAG_INCOME)
        tagId = repository.writeTag(TAG_LABEL)
    }

    private fun doLaunch(excludeFromTotals: Boolean = false, initialOpCount: Int = 1) {
        baseFixture(excludeFromTotals)

        opId = (1..initialOpCount).map { i ->
            val id = repository.insertTransaction(
                accountId = account.id,
                amount = -100L * i,
                date = LocalDateTime.now().minusMinutes(i.toLong()),
                payeeId = partyId,
                categoryId = categoryId
            ).id
            repository.saveTagsForTransaction(listOf(tagId), id)
            repository.addDebugAttachment(id)
            id
        }.first()
        origListSize = initialOpCount
        launch(account.id)
    }

    companion object {
        @BeforeClass
        @JvmStatic
        fun setup() {
            // For unidentified reason, tests in this class fail when run with the whole package
            // "am instrument -e package org.totschnig.myexpenses.test.espresso"
            // but work when run on class level
            // "am instrument -e class org.totschnig.myexpenses.test.espresso.MyExpensesCabTest"
            Assume.assumeTrue(isOrchestrated)
        }
    }

    @After
    fun clearDb() {
        cleanup {
            repository.deleteAccount(account.id)
        }
    }

    @Test
    fun cloneTransaction() = runTest {
        doLaunch()
        assertListSize(origListSize)
        clickContextItem(R.string.menu_clone_transaction)
        closeKeyboardAndSave()
        assertListSize(origListSize + 1)
        assertTransaction(
            repository.loadTransactions(account.id).maxOf { it.id },
            TransactionData(
                category = categoryId,
                accountId = account.id,
                amount = -100L,
                party = partyId,
                tags = listOf(tagId),
                attachments = listOf(debugAttachment)
            )
        )
    }

    @Test
    fun cloneTransfer() = runTest {
        account = buildAccount("Test account 1")
        val transferAccount = buildAccount("Test account 2")
        val (_, transferPeer) = repository.insertTransfer(
            accountId = account.id,
            transferAccountId = transferAccount.id,
            amount = -100L
        )
        launch(account.id)
        assertListSize(1)
        clickContextItem(R.string.menu_clone_transaction)
        closeKeyboardAndSave()
        assertListSize(2)
        val newPeer = repository.loadTransactions(transferAccount.id).maxOf { it.id }
        assertThat(newPeer).isNotEqualTo(transferPeer)
        assertTransaction(
            repository.loadTransactions(account.id).maxOf { it.id },
            TransactionData(
                accountId = account.id,
                amount = -100L,
                category = transferCategoryId,
                transferAccount = transferAccount.id,
                transferPeer = newPeer
            )
        )
        cleanup {
            repository.deleteAccount(transferAccount.id)
        }
    }

    @Test
    fun cloneSplit() = runTest {
        baseFixture()
        repository.createSplitTransaction(
            parentTransaction = Transaction(
                categoryId = SPLIT_CATID,
                accountId = account.id,
                amount = -100L,
                uuid = generateUuid()
            ),
            splitTransactions = listOf(
                Transaction(
                    accountId = account.id,
                    amount = -50L,
                    uuid = generateUuid(),
                    categoryId = categoryId
                ),

                Transaction(
                    accountId = account.id,
                    amount = -50L,
                    uuid = generateUuid(),
                    tagList = listOf(tagId)
                )
            )
        )
        launch(account.id)
        assertListSize(1)
        clickContextItem(R.string.menu_clone_transaction)
        closeKeyboardAndSave()
        assertListSize(2)
        assertTransaction(
            repository.loadTransactions(account.id).maxOf { it.id },
            TransactionData(
                accountId = account.id,
                amount = -100L,
                splitParts = listOf(
                    TransactionData(
                        accountId = account.id,
                        amount = -50,
                        category = categoryId
                    ),
                    TransactionData(
                        accountId = account.id,
                        amount = -50,
                        tags = listOf(tagId)
                    )
                )
            )
        )
    }

    @Test
    fun editCommandKeepsListSize() {
        doLaunch()
        assertListSize(origListSize)
        clickContextItem(R.string.menu_edit)
        closeKeyboardAndSave()
        assertListSize(origListSize)
    }

    @Test
    fun createTemplateCommandCreatesTemplate() {
        doLaunch()
        assertListSize(origListSize)
        clickContextItem(R.string.menu_create_template_from_transaction)
        onView(withId(R.id.Title)).perform(
            closeSoftKeyboard(),
            typeText(TEMPLATE_TITLE),
            closeSoftKeyboard()
        )
        closeKeyboardAndSave()
        assertTemplate(
            expectedAccount = account,
            expectedAmount = -100L,
            expectedCategory = categoryId,
            expectedParty = partyId,
            expectedTags = listOf(TAG_LABEL)
        )
    }

    @Test
    fun deleteCommandDecreasesListSize() {
        doDelete(useCab = false, cancel = false)
    }

    @Test
    fun deleteCommandDecreasesListSizeCab() {
        doDelete(useCab = true, cancel = false)
    }

    @Test
    fun deleteCommandCancelKeepsListSize() {
        doDelete(useCab = false, cancel = true)
    }

    @Test
    fun deleteCommandCancelKeepsListSizeCab() {
        doDelete(useCab = true, cancel = true)
    }

    private fun doDelete(useCab: Boolean, cancel: Boolean) {
        doLaunch(initialOpCount = if (cancel) 1 else 2)
        assertListSize(origListSize)
        triggerDelete(useCab)
        onView(withText(if (cancel) android.R.string.cancel else R.string.menu_delete))
            .inRoot(isDialog())
            .perform(click())
        assertListSize(if (cancel) origListSize else origListSize - 1)
    }

    @Test
    fun deleteCommandWithVoidOptionCab() {
        doLaunch()
        doDeleteCommandWithVoidOption(true)
    }

    @Test
    fun deleteCommandWithVoidOption() {
        doLaunch()
        doDeleteCommandWithVoidOption(false)
    }

    private fun triggerDelete(useCab: Boolean) {
        if (useCab) {
            openCab(SelectionAction.Delete)
        } else {
            clickContextItem(R.string.menu_delete)
        }
    }

    private fun doDeleteCommandWithVoidOption(useCab: Boolean) {
        assertListSize(origListSize)
        triggerDelete(useCab)
        onView(withId(R.id.checkBox)).inRoot(isDialog()).perform(click())
        onView(withText(R.string.menu_delete)).perform(click())
        val voidStatus = getString(R.string.status_void)
        composeTestRule.onNodeWithTag(TestTags.LIST).onChildren().onFirst()
            .assertContentDescriptionEquals(voidStatus)
        assertListSize(origListSize)
        clickContextItem(R.string.menu_undelete_transaction)
        composeTestRule.onNodeWithTag(TestTags.LIST).onChildren().onFirst()
            .assert(hasContentDescription(voidStatus).not())
        assertListSize(origListSize)
    }

    @Test
    fun splitCommandCreatesSplitTransaction() = doSplitCommandTest(false)

    @Test
    fun withAccountExcludedFromTotalsSplitCommandCreatesSplitTransaction() =
        doSplitCommandTest(true)

    private fun doSplitCommandTest(excludeFromTotals: Boolean) = runTest {
        val partCount = 5
        doLaunch(excludeFromTotals, initialOpCount = partCount)
        assertListSize(partCount)
        openCab(SelectionAction.SelectAll)
        clickMenuItemOverflowCompose(SelectionAction.Split)
        handleContribDialog(ContribFeature.SPLIT_TRANSACTION)
        onView(withText(R.string.menu_split_transaction))
            .perform(click())
        assertListSize(1)
        assertTransaction(
            repository.loadTransactions(account.id).first().id,
            TransactionData(
                accountId = account.id,
                amount = -1500L,
                party = partyId,
                splitParts = buildList {
                    repeat(partCount) {
                        add(
                            TransactionData(
                                accountId = account.id,
                                amount = -100L * (it + 1),
                                category = categoryId,
                                tags = listOf(tagId)
                            )
                        )
                    }
                }
            )
        )
    }

    @Test
    fun cabIsRestoredAfterOrientationChange() {
        doLaunch()
        assertListSize(origListSize)
        openCab(null)
        doWithRotation {
            composeTestRule.waitUntil {
                composeTestRule.onAllNodesWithTag(TestTags.CAB).fetchSemanticsNodes().size == 1
            }
        }
    }

    @Test
    fun contextForSealedAccount() {
        doLaunch()
        assertListSize(origListSize)
        testScenario.onActivity {
            it.viewModel.setSealed(account.id, true)
        }
        composeTestRule.waitUntil {
            composeTestRule.onAllNodes(
                hasTestTag(TestTags.Transactions.FAB) and
                    hasContentDescription(getString(R.string.account_closed))
            ).fetchSemanticsNodes().isNotEmpty()
        }
        openCab(null)
        composeTestRule.onNodeWithTag(TestTags.CAB).assertDoesNotExist()
        composeTestRule.onNodeWithTag(TestTags.CONTEXT_MENU).onChildAt(0)
            .assert(hasText(getString(R.string.details)))
        composeTestRule.onNodeWithTag(TestTags.CONTEXT_MENU).onChildAt(1)
            .assert(hasText(getString(R.string.filter)))
    }

    @Test
    fun transformToTransfer() {
        doLaunch()
        val transferAccount = buildAccount("Test account 2")
        assertListSize(origListSize)
        clickContextItem(R.string.menu_transform_to_transfer)
        composeTestRule.onNode(
            hasAnyAncestor(hasTestTag(TestTags.Dialog.SELECT)) and hasText("Test account 2")
        )
            .performClick()
        onView(withId(android.R.id.button1)).perform(click())
        onView(withId(android.R.id.button1)).perform(click())
        val op = repository.loadTransaction(opId)
        assertThat(op.isTransfer).isTrue()
        assertThat(op.data.transferAccountId).isEqualTo(transferAccount.id)
        cleanup {
            repository.deleteAccount(transferAccount.id)
        }
    }

    @Test
    fun unlinkTransfer() {
        account = buildAccount("Test account 1")
        val transferAccount = buildAccount("Test account 2")
        val (data, transferPeer) = repository.insertTransfer(
            accountId = account.id,
            transferAccountId = transferAccount.id,
            amount = -100L
        )
        launch(account.id)
        assertListSize(1)
        clickContextItem(R.string.menu_unlink_transfer)
        onView(withId(android.R.id.button1)).perform(click())
        assertThat(
            repository.loadTransaction(data.id).isTransfer
        ).isFalse()
        assertThat(
            repository.loadTransaction(transferPeer!!.id).isTransfer
        ).isFalse()
        cleanup {
            repository.deleteAccount(transferAccount.id)
        }
    }

    @Test
    fun linkTransfer() {
        account = buildAccount("Test account 1")
        val transferAccount = buildAccount("Test account 2")
        val op0Id = repository.insertTransaction(
            accountId = account.id,
            amount = -100L
        ).id
        val peerId = repository.insertTransaction(
            accountId = transferAccount.id,
            amount = 100L
        ).id
        val currencyId = contentResolver.query(
            TransactionProvider.CURRENCIES_URI.buildUpon().appendPath(homeCurrency.code).build(),
            null,
            null,
            null,
            null
        )!!.use {
            it.moveToFirst()
            it.getLong(KEY_ROWID)
        }
        launch(-currencyId)
        assertListSize(2)
        openCab(null)
        listNode.onChildren()[1].performClick()
        clickMenuItemOverflowCompose(SelectionAction.LinkTransfer)
        composeTestRule.waitForIdle()
        onView(withId(android.R.id.button1))
            .inRoot(isDialog())
            .perform(click())
        val op = repository.loadTransaction(op0Id)
        assertThat(op.isTransfer).isTrue()
        assertThat(op.data.transferAccountId).isEqualTo(transferAccount.id)
        assertThat(op.data.transferPeerId).isEqualTo(peerId)
        cleanup {
            repository.deleteAccount(transferAccount.id)
        }
    }

    @Test
    fun toggleCrStatusForMultipleTransactions() {
        account = buildAccount("Bank account", type = AccountType.BANK)
        val tx1 = repository.insertTransaction(
            accountId = account.id,
            amount = -100L,
            crStatus = CrStatus.UNRECONCILED
        ).id
        val tx2 = repository.insertTransaction(
            accountId = account.id,
            amount = -200L,
            crStatus = CrStatus.UNRECONCILED
        ).id
        val tx3 = repository.insertTransaction(
            accountId = account.id,
            amount = -300L,
            crStatus = CrStatus.CLEARED
        ).id

        launch(account.id)
        assertListSize(3)

        // Mixed selection (UNRECONCILED + CLEARED): both options visible
        openCab(SelectionAction.SelectAll)
        composeTestRule.onNodeWithTag(TestTags.OVERFLOW_MENU).performClick()
        composeTestRule.onNodeWithTag(SelectionAction.MarkUnreconciled.testTag).assertExists()
        composeTestRule.onNodeWithTag(SelectionAction.MarkCleared.testTag).performClick()

        composeTestRule.waitUntil {
            composeTestRule.onAllNodesWithTag(TestTags.CAB).fetchSemanticsNodes().isEmpty()
        }
        assertThat(repository.loadTransaction(tx1).data.crStatus).isEqualTo(CrStatus.CLEARED)
        assertThat(repository.loadTransaction(tx2).data.crStatus).isEqualTo(CrStatus.CLEARED)
        assertThat(repository.loadTransaction(tx3).data.crStatus).isEqualTo(CrStatus.CLEARED)

        // All CLEARED: only Mark as unreconciled visible
        openCab(SelectionAction.SelectAll)
        composeTestRule.onNodeWithTag(TestTags.OVERFLOW_MENU).performClick()
        composeTestRule.onNodeWithTag(SelectionAction.MarkCleared.testTag).assertDoesNotExist()
        composeTestRule.onNodeWithTag(SelectionAction.MarkUnreconciled.testTag).performClick()

        composeTestRule.waitUntil {
            composeTestRule.onAllNodesWithTag(TestTags.CAB).fetchSemanticsNodes().isEmpty()
        }
        assertThat(repository.loadTransaction(tx1).data.crStatus).isEqualTo(CrStatus.UNRECONCILED)
        assertThat(repository.loadTransaction(tx2).data.crStatus).isEqualTo(CrStatus.UNRECONCILED)
        assertThat(repository.loadTransaction(tx3).data.crStatus).isEqualTo(CrStatus.UNRECONCILED)
    }

    @Test
    fun toggleCrStatusHiddenWhenReconciledSelected() {
        account = buildAccount("Bank account", type = AccountType.BANK)
        repository.insertTransaction(
            accountId = account.id,
            amount = -100L,
            crStatus = CrStatus.UNRECONCILED
        )
        repository.insertTransaction(
            accountId = account.id,
            amount = -200L,
            crStatus = CrStatus.RECONCILED
        )

        launch(account.id)
        assertListSize(2)
        openCab(SelectionAction.SelectAll)
        composeTestRule.onNodeWithTag(TestTags.OVERFLOW_MENU).performClick()
        composeTestRule.onNodeWithTag(SelectionAction.MarkCleared.testTag).assertDoesNotExist()
        composeTestRule.onNodeWithTag(SelectionAction.MarkUnreconciled.testTag).assertDoesNotExist()
    }
}
