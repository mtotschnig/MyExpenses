package org.totschnig.myexpenses.test.espresso

import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.hamcrest.CoreMatchers.allOf
import org.hamcrest.CoreMatchers.containsString
import org.junit.After
import org.junit.Test
import org.totschnig.myexpenses.R as AppR
import org.totschnig.myexpenses.activity.BudgetActivity
import org.totschnig.myexpenses.compose.TestTags
import org.totschnig.myexpenses.db2.deleteAccount
import org.totschnig.myexpenses.db2.deleteCategory
import org.totschnig.myexpenses.db2.insertTransaction
import org.totschnig.myexpenses.model.Grouping
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.provider.BaseTransactionProvider
import org.totschnig.myexpenses.provider.KEY_BUDGET
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.KEY_SECOND_GROUP
import org.totschnig.myexpenses.provider.KEY_YEAR
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.provider.filter.CategoryCriterion
import org.totschnig.myexpenses.provider.filter.FilterPersistence
import org.totschnig.myexpenses.test.R
import org.totschnig.myexpenses.testutils.BaseComposeTest
import org.totschnig.myexpenses.testutils.TestShard1
import org.totschnig.myexpenses.testutils.cleanup
import org.totschnig.myexpenses.testutils.withIdAndParent
import org.totschnig.myexpenses.viewmodel.BudgetViewModel
import timber.log.Timber

@TestShard1
class BudgetActivityTest : BaseComposeTest<BudgetActivity>() {

    lateinit var account: Account
    var catIgnore: Long = 0
    var mainCat1: Long = 0
    var mainCat2: Long = 0

    fun setup(withFilter: Boolean) {
        account = buildAccount("Account")
        // we write first a category to force category's id to be different from account id
        // in order to verify fix for https://github.com/mtotschnig/MyExpenses/issues/1189
        catIgnore = writeCategory("ignore")
        mainCat1 = writeCategory("A", null)
        mainCat2 = writeCategory("B", null)
        repository.insertTransaction(account.id, -12300L, categoryId = mainCat1)

        val budgetId = createBudget(account)

        testContext.getString(R.string.testData_transaction1MainCat)
        setCategoryBudget(budgetId, mainCat1, 23000)
        if (withFilter) {
            saveBudgetFilter(budgetId, mainCat1)
        } else {
            setCategoryBudget(budgetId, mainCat2, 12000)
        }

        testScenario = ActivityScenario.launch(
            Intent(
                targetContext,
                BudgetActivity::class.java
            ).apply {
                putExtra(KEY_ROWID, budgetId)
            }
        )
    }

    @After
    fun clearDb() {
        cleanup {
            repository.deleteAccount(account.id)
            repository.deleteCategory(catIgnore)
            repository.deleteCategory(mainCat1)
            repository.deleteCategory(mainCat2)
        }
    }

    private fun createBudget(account: Account) = ContentUris.parseId(
        repository.contentResolver.insert(
            TransactionProvider.BUDGETS_URI,
            org.totschnig.myexpenses.viewmodel.data.Budget(
                0L,
                account.id,
                "TestBudget",
                "DESCRIPTION",
                homeCurrency.code,
                Grouping.MONTH,
                -1,
                null as LocalDate?,
                null as LocalDate?,
                account.label,
                true
            ).toContentValues(200000L)
        )!!
    )

    private fun saveBudgetFilter(budgetId: Long, categoryId: Long) {
        val filterPersistence =
            FilterPersistence(dataStore, BudgetViewModel.prefNameForCriteria(budgetId))
        runBlocking {
            filterPersistence.addCriterion(CategoryCriterion("A", categoryId))
        }
    }

    private fun setCategoryBudget(budgetId: Long, categoryId: Long, amount: Long) {
        val contentValues = ContentValues(1)
        contentValues.put(KEY_BUDGET, amount)
        val now = LocalDate.now()
        contentValues.put(KEY_YEAR, now.year)
        contentValues.put(KEY_SECOND_GROUP, now.monthValue - 1)
        val budgetUri = BaseTransactionProvider.budgetUri(budgetId)
        val result = repository.contentResolver.update(
            ContentUris.withAppendedId(budgetUri, categoryId),
            contentValues,
            null,
            null
        )
        Timber.d("Insert category budget: %d", result)
    }

    @Test
    fun testBudgetLoadWithFilter() {
        setup(true)
        doTheTest(23000, withFilter = true)
    }

    @Test
    fun testBudgetLoadWithoutFilter() {
        setup(false)
        doTheTest(35000, withFilter = false)
    }

    @Test
    fun testEmptySpentExplainsAndCreatesTransaction() {
        setup(false)
        composeTestRule.waitUntilAtLeastOneExists(
            hasTestTag(TestTags.Budget.ROOT),
            timeoutMillis = 5_000
        )
        composeTestRule.waitUntilAtLeastOneExists(
            hasAnyAncestor(hasTestTag(TestTags.HEADER)) and
                hasTestTag(TestTags.Budget.SPENT) and
                hasAmount(0L).not(),
            timeoutMillis = 5_000
        )
        composeTestRule
            .onNodeWithTag(TestTags.Budget.ROOT)
            .performTouchInput {
                swipeLeft()
            }
        val rowBMatcher = hasTestTag(TestTags.ROW) and hasAnyDescendant(hasText("B"))
        val spentBMatcher = hasAnyAncestor(rowBMatcher) and hasTestTag(TestTags.Budget.SPENT)
        val emptyMessage =
            "No transactions match this selection. Spent is calculated from recorded transactions."
        listNode.onChildren()
            .filterToOne(rowBMatcher)
            .onChildren()
            .filterToOne(hasTestTag(TestTags.Budget.SPENT))
            .also {
                it.assert(hasAmount(0L))
                it.performClick()
            }
        onView(
            allOf(
                withText(containsString("B")),
                withText(containsString("0"))
            )
        )
            .inRoot(isDialog())
            .check(matches(isDisplayed()))
        composeTestRule.waitUntilAtLeastOneExists(
            hasText(emptyMessage),
            timeoutMillis = 5_000
        )
        composeTestRule.onNodeWithText(emptyMessage).assertIsDisplayed()
        onView(withText(AppR.string.menu_create_transaction))
            .inRoot(isDialog())
            .perform(click())
        checkAccount("Account")
        onView(withId(AppR.id.Category)).check(matches(withText("B")))
        onView(
            withIdAndParent(
                AppR.id.AmountEditText,
                AppR.id.Amount
            )
        ).perform(
            scrollTo(),
            click(),
            replaceText("45")
        )
        closeSoftKeyboard()
        typeToAndCloseKeyBoard(AppR.id.Comment, "Budget expense")
        clickFab()
        composeTestRule.waitUntilAtLeastOneExists(
            spentBMatcher and hasAmount(-4500L),
            timeoutMillis = 5_000
        )
        composeTestRule
            .onNodeWithTag(TestTags.Budget.ROOT)
            .performTouchInput {
                swipeLeft()
            }
        listNode.onChildren()
            .filterToOne(rowBMatcher)
            .onChildren()
            .filterToOne(hasTestTag(TestTags.Budget.SPENT))
            .also {
                it.assert(hasAmount(-4500L))
                it.performClick()
            }
        onView(
            allOf(
                withText(containsString("B")),
                withText(containsString("45"))
            )
        )
            .inRoot(isDialog())
            .check(matches(isDisplayed()))
        composeTestRule.waitUntilAtLeastOneExists(
            hasText("Budget expense", substring = true),
            timeoutMillis = 5_000
        )
        composeTestRule.onNodeWithText("Budget expense", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText(emptyMessage).assertDoesNotExist()
        pressBack()
    }

    private fun doTheTest(allocation: Long, withFilter: Boolean) {
        composeTestRule.waitUntilAtLeastOneExists(
            hasTestTag(TestTags.Budget.ROOT),
            timeoutMillis = 5_000
        )
        composeTestRule.waitUntilAtLeastOneExists(
            hasAnyAncestor(hasTestTag(TestTags.HEADER)) and
                hasTestTag(TestTags.Budget.SPENT) and
                hasAmount(0L).not(),
            timeoutMillis = 5_000
        )
        val onChildren = listNode.onChildren()
        testBudgetNumbers(
            onChildren.filterToOne(hasTestTag(TestTags.HEADER)),
            200000,
            allocation,
            -12300,
            "Account" to "123",
            withNewButton = false
        )
        testBudgetNumbers(
            onChildren.filter(hasTestTag(TestTags.ROW)).onFirst(),
            23000,
            null,
            -12300,
            "A" to "123",
            withNewButton = !withFilter
        )
    }

    private fun testBudgetNumbers(
        node: SemanticsNodeInteraction,
        budget: Long,
        allocation: Long?,
        spent: Long,
        dialogTitle: Pair<String, String>,
        withNewButton: Boolean
    ) {
        // Hack: we scroll by large amount to make sure all numbers are visible
        composeTestRule
            .onNodeWithTag(TestTags.Budget.ROOT)
            .performTouchInput {
                swipeLeft()
            }
        node.onChildren().filterToOne(hasTestTag(TestTags.Budget.BUDGET))
            .assert(hasAmount(budget))
        allocation?.let {
            node.onChildren().filterToOne(hasTestTag(TestTags.Budget.ALLOCATION))
                .assert(hasAmount(it))
        }
        node.onChildren().filterToOne(hasTestTag(TestTags.Budget.SPENT)).also {
            it.assert(hasAmount(spent))
            it.performClick()
        }
        onView(
            allOf(
                withText(containsString(dialogTitle.first)),
                withText(containsString(dialogTitle.second))
            )
        )
            .inRoot(isDialog())
            .check(matches(isDisplayed()))
        if (withNewButton) {
            onView(withText(AppR.string.menu_create_transaction))
                .inRoot(isDialog())
                .check(matches(isDisplayed()))
            pressBack()
        } else {
            onView(withText(android.R.string.ok))
                .inRoot(isDialog())
                .perform(click())
        }
    }
}
