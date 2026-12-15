package org.totschnig.myexpenses.widget

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.totschnig.myexpenses.activity.ExpenseEdit
import org.totschnig.myexpenses.activity.ManageTemplates
import org.totschnig.myexpenses.activity.MyExpensesV2
import org.totschnig.myexpenses.activity.OcrLauncher
import org.totschnig.myexpenses.activity.TemplateSaver
import org.totschnig.myexpenses.contract.TransactionsContract.Transactions.OPERATION_TYPE
import org.totschnig.myexpenses.contract.TransactionsContract.Transactions.TYPE_TRANSACTION
import org.totschnig.myexpenses.provider.KEY_ACCOUNTID
import org.totschnig.myexpenses.provider.KEY_COLOR
import org.totschnig.myexpenses.provider.KEY_CURRENCY
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.KEY_TEMPLATEID

@RunWith(RobolectricTestRunner::class)
class WidgetClickActivityTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun launchTrampoline(intent: Intent): Pair<WidgetClickActivity, Intent?> {
        val controller = Robolectric.buildActivity(WidgetClickActivity::class.java, intent).create()
        val activity = controller.get()
        return activity to shadowOf(activity).nextStartedActivity
    }

    @Test
    fun accountWidgetRowClickLaunchesMyExpensesV2() {
        val clickIntent = Intent(context, WidgetClickActivity::class.java).apply {
            action = AccountWidget::class.java.name
            putExtra(KEY_ROWID, 42L)
            putExtra(KEY_CURRENCY, "EUR")
        }

        val (activity, started) = launchTrampoline(clickIntent)

        assertThat(activity.isFinishing).isTrue()
        assertThat(started).isNotNull()
        assertThat(started!!.component?.className).isEqualTo(MyExpensesV2::class.java.name)
        assertThat(started.getLongExtra(KEY_ROWID, 0)).isEqualTo(42L)
        assertThat(started.getStringExtra(KEY_CURRENCY)).isEqualTo("EUR")
        assertThat(started.flags).isEqualTo(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        )
    }

    @Test
    fun accountWidgetTransactionButtonLaunchesExpenseEdit() {
        val clickIntent = Intent(context, WidgetClickActivity::class.java).apply {
            action = AccountWidget::class.java.name
            putExtra(KEY_ROWID, 7L)
            putExtra(KEY_COLOR, 0x123456)
            putExtra(KEY_CLICK_ACTION, "TRANSACTION")
        }

        val (activity, started) = launchTrampoline(clickIntent)

        assertThat(activity.isFinishing).isTrue()
        assertThat(started).isNotNull()
        assertThat(started!!.component?.className).isEqualTo(ExpenseEdit::class.java.name)
        assertThat(started.getIntExtra(OPERATION_TYPE, -1)).isEqualTo(TYPE_TRANSACTION)
        assertThat(started.getLongExtra(KEY_ACCOUNTID, 0)).isEqualTo(7L)
        assertThat(started.getIntExtra(KEY_COLOR, 0)).isEqualTo(0x123456)
        assertThat(started.getBooleanExtra(EXTRA_START_FROM_WIDGET, false)).isTrue()
        assertThat(started.getBooleanExtra(EXTRA_START_FROM_WIDGET_DATA_ENTRY, false)).isTrue()
    }

    @Test
    fun accountWidgetAggregateAccountSetsCurrencyInsteadOfAccountId() {
        val clickIntent = Intent(context, WidgetClickActivity::class.java).apply {
            action = AccountWidget::class.java.name
            putExtra(KEY_ROWID, -1L)
            putExtra(KEY_CURRENCY, "USD")
            putExtra(KEY_CLICK_ACTION, "TRANSACTION")
        }

        val (activity, started) = launchTrampoline(clickIntent)

        assertThat(activity.isFinishing).isTrue()
        assertThat(started).isNotNull()
        assertThat(started!!.component?.className).isEqualTo(ExpenseEdit::class.java.name)
        assertThat(started.hasExtra(KEY_ACCOUNTID)).isFalse()
        assertThat(started.getStringExtra(KEY_CURRENCY)).isEqualTo("USD")
    }

    @Test
    fun accountWidgetScanButtonLaunchesOcrLauncher() {
        val clickIntent = Intent(context, WidgetClickActivity::class.java).apply {
            action = AccountWidget::class.java.name
            putExtra(KEY_ROWID, 5L)
            putExtra(KEY_CLICK_ACTION, "SCAN")
        }

        val (activity, started) = launchTrampoline(clickIntent)

        assertThat(activity.isFinishing).isTrue()
        assertThat(started).isNotNull()
        assertThat(started!!.component?.className).isEqualTo(OcrLauncher::class.java.name)
        assertThat(started.getLongExtra(KEY_ACCOUNTID, 0)).isEqualTo(5L)
    }

    @Test
    fun templateWidgetRowClickLaunchesManageTemplates() {
        val clickIntent = Intent(context, WidgetClickActivity::class.java).apply {
            action = TemplateWidget::class.java.name
        }

        val (activity, started) = launchTrampoline(clickIntent)

        assertThat(activity.isFinishing).isTrue()
        assertThat(started).isNotNull()
        assertThat(started!!.component?.className).isEqualTo(ManageTemplates::class.java.name)
        assertThat(started.getBooleanExtra(EXTRA_START_FROM_WIDGET, false)).isTrue()
    }

    @Test
    fun templateWidgetEditClickLaunchesExpenseEdit() {
        val clickIntent = Intent(context, WidgetClickActivity::class.java).apply {
            action = TemplateWidget::class.java.name
            putExtra(KEY_ROWID, 99L)
            putExtra(KEY_CLICK_ACTION, CLICK_ACTION_EDIT)
        }

        val (activity, started) = launchTrampoline(clickIntent)

        assertThat(activity.isFinishing).isTrue()
        assertThat(started).isNotNull()
        assertThat(started!!.component?.className).isEqualTo(ExpenseEdit::class.java.name)
        assertThat(started.action).isEqualTo(ExpenseEdit.ACTION_CREATE_FROM_TEMPLATE)
        assertThat(started.getLongExtra(KEY_TEMPLATEID, 0)).isEqualTo(99L)
        assertThat(started.getBooleanExtra(EXTRA_START_FROM_WIDGET, false)).isTrue()
        assertThat(started.getBooleanExtra(EXTRA_START_FROM_WIDGET_DATA_ENTRY, false)).isTrue()
    }

    @Test
    fun templateWidgetSaveClickLaunchesTemplateSaver() {
        val clickIntent = Intent(context, WidgetClickActivity::class.java).apply {
            action = TemplateWidget::class.java.name
            putExtra(KEY_ROWID, 99L)
            putExtra(KEY_CLICK_ACTION, CLICK_ACTION_SAVE)
        }

        val (activity, started) = launchTrampoline(clickIntent)

        assertThat(activity.isFinishing).isTrue()
        assertThat(started).isNotNull()
        assertThat(started!!.component?.className).isEqualTo(TemplateSaver::class.java.name)
        assertThat(started.getLongExtra(KEY_TEMPLATEID, 0)).isEqualTo(99L)
    }

    @Test
    fun requestCodesAreUniquePerWidgetAndSlot() {
        val codes = (1..20).flatMap { widgetId ->
            (0..4).map { slot -> AbstractListWidget.requestCode(widgetId, slot) }
        }
        assertThat(codes).containsNoDuplicates()
    }
}
