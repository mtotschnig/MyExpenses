package org.totschnig.myexpenses.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.activity.ExpenseEdit
import org.totschnig.myexpenses.activity.MyExpensesV2
import org.totschnig.myexpenses.activity.OcrLauncher
import org.totschnig.myexpenses.contract.TransactionsContract.Transactions.OPERATION_TYPE
import org.totschnig.myexpenses.fragment.AccountWidgetConfigurationFragment
import org.totschnig.myexpenses.fragment.AccountWidgetConfigurationFragment.Button
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.provider.KEY_ACCOUNTID
import org.totschnig.myexpenses.provider.KEY_COLOR
import org.totschnig.myexpenses.provider.KEY_CURRENCY
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.util.doAsync
import org.totschnig.myexpenses.widget.AccountRemoteViewsFactory.Companion.buttons
import org.totschnig.myexpenses.widget.AccountRemoteViewsFactory.Companion.sumColumn

class AccountWidget :
    AbstractListWidget(AccountWidgetService::class.java, PrefKey.PROTECTION_ENABLE_ACCOUNT_WIDGET) {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == WIDGET_LIST_DATA_CHANGED) {
            val widgets = intent.extras?.getIntArray(AppWidgetManager.EXTRA_APPWIDGET_IDS)
                ?.map { it to AccountRemoteViewsFactory.accountId(context, it) }
                ?.filter { it.second != Long.MAX_VALUE.toString() }
            if (widgets?.isNotEmpty() == true) {
                doAsync {
                    widgets.forEach {
                        updateSingleAccountWidget(
                            context,
                            AppWidgetManager.getInstance(context),
                            it.first,
                            it.second
                        )
                    }
                }
            }
        }
    }

    override val emptyTextResourceId = R.string.no_accounts

    override fun emptyClickIntent(context: Context) = buildClickIntent(
        context = context,
        accountId = 0,
        currency = null,
        color = 0,
        clickAction = null
    )

    private fun updateSingleAccountWidget(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        accountId: String
    ) {
        val widget = kotlin.runCatching {
            AccountRemoteViewsFactory.buildCursor(context, accountId)
        }.mapCatching {
            it?.use { cursor ->
                if (cursor.moveToFirst()) {
                    RemoteViews(
                        context.packageName,
                        AbstractRemoteViewsFactory.rowLayout
                    ).also { widget ->
                        AccountRemoteViewsFactory.populate(
                            context = context,
                            currencyContext = currencyContext,
                            currencyFormatter = currencyFormatter,
                            remoteViews = widget,
                            cursor = cursor,
                            sumColumn = sumColumn(context, appWidgetId),
                            availableWidth = availableWidthForButtons(
                                context,
                                appWidgetManager,
                                appWidgetId
                            ),
                            appWidgetId = appWidgetId,
                            buttons = buttons(context, appWidgetId)
                        )
                    }
                } else {
                    throw NoDataException(context.getString(R.string.account_deleted))
                }
            } ?: throw Exception("Cursor returned null")
        }.getOrElse { errorView(context, it) }
        appWidgetManager.updateAppWidget(appWidgetId, widget)
    }

    override suspend fun updateWidgetDo(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int
    ) {
        val accountId = AccountRemoteViewsFactory.accountId(context, appWidgetId)
        if (accountId != Long.MAX_VALUE.toString() && !isProtected()) {
            updateSingleAccountWidget(context, appWidgetManager, appWidgetId, accountId)
        } else {
            super.updateWidgetDo(context, appWidgetManager, appWidgetId)
        }
    }

    override fun handleWidgetClick(context: Context, intent: Intent) {
        context.startActivity(buildClickIntent(context, intent))
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { appWidgetId ->
            AccountWidgetConfigurationFragment.clearPreferences(context, appWidgetId)
        }
    }

    companion object {
        val OBSERVED_URIS = arrayOf(
            TransactionProvider.ACCOUNTS_URI, // if color changes
            TransactionProvider.TRANSACTIONS_URI
        )

        private const val REQUEST_CODE_SLOT_BITS = 3

        fun requestCode(appWidgetId: Int, slot: Int) =
            (appWidgetId shl REQUEST_CODE_SLOT_BITS) or slot

        fun buildClickIntent(
            context: Context,
            accountId: Long,
            currency: String?,
            color: Int,
            clickAction: String?
        ): Intent = when (clickAction) {
            null -> {
                Intent(context, MyExpensesV2::class.java).apply {
                    putExtra(KEY_ROWID, accountId)
                    putExtra(KEY_CURRENCY, currency)
                }
            }

            else -> {
                (
                    if (clickAction == "SCAN") {
                        Intent(context, OcrLauncher::class.java)
                    } else {
                        Intent(context, ExpenseEdit::class.java).apply {
                            putExtra(EXTRA_START_FROM_WIDGET, true)
                            putExtra(EXTRA_START_FROM_WIDGET_DATA_ENTRY, true)
                            putExtra(OPERATION_TYPE, Button.valueOf(clickAction).type)
                        }
                    }
                    ).apply {
                    if (accountId < 0) {
                        putExtra(KEY_CURRENCY, currency)
                    } else {
                        putExtra(KEY_ACCOUNTID, accountId)
                    }
                    putExtra(KEY_COLOR, color)
                }
            }
        }.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        fun buildClickIntent(context: Context, intent: Intent): Intent = buildClickIntent(
            context = context,
            accountId = intent.getLongExtra(KEY_ROWID, 0),
            currency = intent.getStringExtra(KEY_CURRENCY),
            color = intent.getIntExtra(KEY_COLOR, 0),
            clickAction = intent.getStringExtra(KEY_CLICK_ACTION)
        )
    }
}
