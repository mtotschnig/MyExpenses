package org.totschnig.myexpenses.test.espresso

import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import java.util.Currency
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.activity.ExpenseEdit
import org.totschnig.myexpenses.contract.TransactionsContract
import org.totschnig.myexpenses.db2.deleteAccount
import org.totschnig.myexpenses.db2.entities.Template.Action
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.testutils.ACCOUNT_LABEL_1
import org.totschnig.myexpenses.testutils.ACCOUNT_LABEL_2
import org.totschnig.myexpenses.testutils.BaseExpenseEditTest
import org.totschnig.myexpenses.testutils.TestShard5
import org.totschnig.myexpenses.testutils.cleanup

@TestShard5
class TransferTemplateTest : BaseExpenseEditTest() {
    lateinit var account2: Account

    @Before
    fun fixture() {
        val currency = CurrencyUnit(Currency.getInstance("USD"))
        account1 = buildAccount(
            ACCOUNT_LABEL_1,
            currency = currency.code
        )
        account2 = buildAccount(
            ACCOUNT_LABEL_2,
            currency = currency.code
        )
    }

    @After
    fun clearDb() {
        cleanup {
            repository.deleteAccount(account1.id)
            repository.deleteAccount(account2.id)
        }
    }

    private fun runTheTest(
        defaultAction: Action,
        amount: Int?,
        templateAssertion: () -> Unit
    ) {
        launch(
            intent.apply {
                putExtra(
                    TransactionsContract.Transactions.OPERATION_TYPE,
                    TransactionsContract.Transactions.TYPE_TRANSFER
                )
                putExtra(ExpenseEdit.KEY_NEW_TEMPLATE, true)
            }
        ).use {
            setTitle()
            if (amount != null) {
                setAmount(amount)
            }
            setDefaultAction(defaultAction)
            closeKeyboardAndSave()
            templateAssertion()
        }
    }

    @Test
    fun withAmountOnFirstAccountSave() {
        runTheTest(Action.SAVE, 3000) {
            assertTemplate(account1, -300000, expectedCategory = transferCategoryId)
        }
    }

    @Test
    fun withAmountOnFirstAccountEdit() {
        runTheTest(Action.EDIT, 3000) {
            assertTemplate(account1, -300000, expectedCategory = transferCategoryId)
        }
    }

    @Test
    fun withoutAmountEdit() {
        runTheTest(Action.EDIT, null) {
            assertTemplate(account1, 0, expectedCategory = transferCategoryId)
        }
    }

    @Test
    fun withoutAmountSave() {
        runTheTest(Action.SAVE, null) {
            onView(withId(com.google.android.material.R.id.snackbar_text))
                .check(matches(withText(R.string.template_default_action_without_amount_hint)))
        }
    }
}
