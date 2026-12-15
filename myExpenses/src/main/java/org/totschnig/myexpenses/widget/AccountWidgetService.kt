package org.totschnig.myexpenses.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.core.content.ContextCompat
import javax.inject.Inject
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.fragment.AccountWidgetConfigurationFragment
import org.totschnig.myexpenses.injector
import org.totschnig.myexpenses.model.CurrencyContext
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.provider.KEY_COLOR
import org.totschnig.myexpenses.provider.KEY_CURRENCY
import org.totschnig.myexpenses.provider.KEY_CURRENT_BALANCE
import org.totschnig.myexpenses.provider.KEY_IS_PORTFOLIO
import org.totschnig.myexpenses.provider.KEY_PARENTID
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.KEY_TOTAL
import org.totschnig.myexpenses.provider.KEY_VISIBLE
import org.totschnig.myexpenses.provider.PORTFOLIO_NONE
import org.totschnig.myexpenses.provider.TransactionProvider.ACCOUNTS_FULL_URI
import org.totschnig.myexpenses.provider.TransactionProvider.QUERY_PARAMETER_MERGE_CURRENCY_AGGREGATES
import org.totschnig.myexpenses.util.ICurrencyFormatter
import org.totschnig.myexpenses.util.formatMoney

class AccountWidgetService : RemoteViewsService() {

    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = AccountRemoteViewsFactory(
        this.applicationContext,
        intent
    )
}

class AccountRemoteViewsFactory(
    val context: Context,
    intent: Intent
) : AbstractRemoteViewsFactory(context, intent) {

    @Inject
    lateinit var currencyContext: CurrencyContext

    @Inject
    lateinit var currencyFormatter: ICurrencyFormatter

    init {
        context.injector.inject(this)
    }

    private val appWidgetId = intent.getIntExtra(
        AppWidgetManager.EXTRA_APPWIDGET_ID,
        AppWidgetManager.INVALID_APPWIDGET_ID
    )
    private val accountId = accountId(context, appWidgetId)
    private val sumColumn = sumColumn(context, appWidgetId)
    private val buttons = buttons(context, appWidgetId)

    override fun buildCursor() = buildCursor(context, accountId)

    override fun RemoteViews.populate(cursor: Cursor) {
        populate(
            context,
            currencyContext,
            currencyFormatter,
            this,
            cursor,
            sumColumn,
            width,
            null,
            buttons
        )
    }

    companion object {
        fun accountId(context: Context, appWidgetId: Int) =
            AccountWidgetConfigurationFragment.loadSelectionPref(context, appWidgetId)

        fun sumColumn(context: Context, appWidgetId: Int) =
            if (AccountWidgetConfigurationFragment.loadSumPref(
                    context,
                    appWidgetId
                ) == "current_balance"
            ) {
                KEY_CURRENT_BALANCE
            } else {
                KEY_TOTAL
            }

        fun buttons(context: Context, appWidgetId: Int) =
            AccountWidgetConfigurationFragment.loadButtons(context, appWidgetId)

        private fun RemoteViews.configureButton(
            context: Context,
            buttonId: Int,
            button: AccountWidgetConfigurationFragment.Button,
            account: Account,
            availableWidth: Int,
            position: Int,
            appWidgetId: Int?
        ) {
            if (account.isSealed || availableWidth < 48 * position) {
                setViewVisibility(buttonId, View.GONE)
            } else {
                setViewVisibility(buttonId, View.VISIBLE)
                setImageViewResource(buttonId, button.icon)
                setContentDescription(buttonId, context.getString(button.label))
                if (appWidgetId == null) {
                    setOnClickFillInIntent(
                        buttonId,
                        Intent().apply {
                            putExtra(KEY_ROWID, account.id)
                            putExtra(KEY_CURRENCY, account.currency)
                            putExtra(KEY_COLOR, account.color)
                            putExtra(KEY_CLICK_ACTION, button.name)
                        }
                    )
                } else {
                    setOnClickPendingIntent(
                        buttonId,
                        PendingIntent.getActivity(
                            context,
                            AbstractListWidget.requestCode(appWidgetId, position),
                            AccountWidget.buildClickIntent(
                                context = context,
                                accountId = account.id,
                                currency = account.currency,
                                color = account.color,
                                clickAction = button.name
                            ),
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                    )
                }
            }
        }

        /**
         * @param appWidgetId If null, we are called from collection, and just need to call
         * setOnClickFillInIntent; otherwise this is the widget ID used to build direct
         * [PendingIntent.getActivity] click intents for single-account mode.
         */
        fun populate(
            context: Context,
            currencyContext: CurrencyContext,
            currencyFormatter: ICurrencyFormatter,
            remoteViews: RemoteViews,
            cursor: Cursor,
            sumColumn: String,
            availableWidth: Int,
            appWidgetId: Int?,
            buttons: List<AccountWidgetConfigurationFragment.Button>
        ) {
            with(remoteViews) {
                val account = Account.fromCursor(cursor)
                setBackgroundColorSave(
                    R.id.divider3,
                    if (account.isAggregate) {
                        ContextCompat.getColor(context, R.color.colorAggregate)
                    } else {
                        account.color
                    }
                )
                val sum = cursor.getLong(cursor.getColumnIndexOrThrow(sumColumn))
                val currentBalance = Money(currencyContext[account.currency], sum)
                setTextViewText(R.id.line1, account.label(context, currencyContext))
                setTextViewText(
                    R.id.note,
                    currencyFormatter.formatMoney(currentBalance)
                )
                setAmountColor(context, R.id.note, sum)
                if (appWidgetId == null) {
                    setOnClickFillInIntent(
                        R.id.object_info,
                        Intent().apply {
                            putExtra(KEY_CURRENCY, account.currency)
                            putExtra(KEY_ROWID, account.id)
                        }
                    )
                } else {
                    setOnClickPendingIntent(
                        R.id.object_info,
                        PendingIntent.getActivity(
                            context,
                            AbstractListWidget.requestCode(appWidgetId, 0),
                            AccountWidget.buildClickIntent(
                                context = context,
                                accountId = account.id,
                                currency = account.currency,
                                color = account.color,
                                clickAction = null
                            ),
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                    )
                }
                buttons.zip(listOf(R.id.command1, R.id.command2, R.id.command3, R.id.command4))
                    .forEachIndexed { index, (button, command) ->
                        configureButton(
                            context,
                            command,
                            button,
                            account,
                            availableWidth,
                            index + 1,
                            appWidgetId
                        )
                    }
            }
        }

        fun buildCursor(context: Context, accountId: String): Cursor? {
            val uri: Uri
            val selection: String
            val selectionArgs: Array<String>?
            if (accountId.toLong().let { it > 0L && it != Long.MAX_VALUE }) {
                uri = ACCOUNTS_FULL_URI
                selection = "$KEY_ROWID = ?"
                selectionArgs = arrayOf(accountId)
            } else {
                uri = ACCOUNTS_FULL_URI.buildUpon().appendQueryParameter(
                    QUERY_PARAMETER_MERGE_CURRENCY_AGGREGATES,
                    accountId.takeIf { it != Long.MAX_VALUE.toString() } ?: "1"
                ).build()
                selection =
                    "$KEY_VISIBLE = 1 AND $KEY_PARENTID IS NULL AND $KEY_IS_PORTFOLIO = $PORTFOLIO_NONE"
                selectionArgs = null
            }
            return context.contentResolver.query(uri, null, selection, selectionArgs, null)
        }
    }
}
