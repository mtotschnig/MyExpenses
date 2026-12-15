package org.totschnig.myexpenses.widget

import android.content.Context
import android.content.Intent
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.activity.ExpenseEdit
import org.totschnig.myexpenses.activity.ManageTemplates
import org.totschnig.myexpenses.activity.TemplateSaver
import org.totschnig.myexpenses.activity.showTemplateInstantiationResult
import org.totschnig.myexpenses.db2.instantiateTemplate
import org.totschnig.myexpenses.myApplication
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.KEY_TEMPLATEID
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.util.doAsync
import org.totschnig.myexpenses.viewmodel.PlanInstanceInfo

const val CLICK_ACTION_SAVE = "save"
const val CLICK_ACTION_EDIT = "edit"

class TemplateWidget : AbstractListWidget(
    TemplateWidgetService::class.java,
    PrefKey.PROTECTION_ENABLE_TEMPLATE_WIDGET
) {
    override val emptyTextResourceId = R.string.no_templates

    override fun emptyClickIntent(context: Context) = manageTemplatesIntent(context)

    override fun handleWidgetClick(context: Context, intent: Intent) {
        val templateId = intent.getLongExtra(KEY_ROWID, 0)
        when (intent.getStringExtra(KEY_CLICK_ACTION)) {
            CLICK_ACTION_SAVE -> {
                if (context.myApplication.shouldLock(null)) {
                    Toast.makeText(
                        context,
                        context.getString(
                            R.string.warning_instantiate_template_from_widget_password_protected
                        ),
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    doAsync {
                        val result = repository.instantiateTemplate(
                            exchangeRateHandler,
                            PlanInstanceInfo(templateId),
                            currencyContext
                        )
                        withContext(Dispatchers.Main) {
                            context.showTemplateInstantiationResult(result)
                        }
                    }
                }
            }

            else -> buildClickIntent(context, intent)?.let { context.startActivity(it) }
        }
    }

    companion object {
        val OBSERVED_URIS = arrayOf(
            TransactionProvider.TEMPLATES_URI,
            TransactionProvider.ACCOUNTS_URI // if color changes
        )

        private fun manageTemplatesIntent(context: Context) =
            Intent(context, ManageTemplates::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_START_FROM_WIDGET, true)
            }

        fun buildClickIntent(context: Context, intent: Intent): Intent? {
            val templateId = intent.getLongExtra(KEY_ROWID, 0)
            return when (intent.getStringExtra(KEY_CLICK_ACTION)) {
                null -> manageTemplatesIntent(context)

                CLICK_ACTION_SAVE -> {
                    if (context.myApplication.shouldLock(null)) {
                        Toast.makeText(
                            context.applicationContext,
                            context.getString(
                                R.string.warning_instantiate_template_from_widget_password_protected
                            ),
                            Toast.LENGTH_LONG
                        ).show()
                        null
                    } else {
                        Intent(context, TemplateSaver::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            putExtra(KEY_TEMPLATEID, templateId)
                        }
                    }
                }

                CLICK_ACTION_EDIT -> Intent(context, ExpenseEdit::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    action = ExpenseEdit.ACTION_CREATE_FROM_TEMPLATE
                    putExtra(KEY_TEMPLATEID, templateId)
                    putExtra(EXTRA_START_FROM_WIDGET, true)
                    putExtra(EXTRA_START_FROM_WIDGET_DATA_ENTRY, true)
                }

                else -> null
            }
        }
    }
}
