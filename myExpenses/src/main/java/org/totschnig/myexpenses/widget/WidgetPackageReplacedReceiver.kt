package org.totschnig.myexpenses.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Single receiver for [Intent.ACTION_MY_PACKAGE_REPLACED] that refreshes any placed collection
 * widgets ([AccountWidget] and [TemplateWidget]) after an app update without registering
 * multiple package-replaced receivers.
 */
class WidgetPackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            updateWidgets(
                context,
                AccountWidget::class.java,
                AppWidgetManager.ACTION_APPWIDGET_UPDATE
            )
            updateWidgets(
                context,
                TemplateWidget::class.java,
                AppWidgetManager.ACTION_APPWIDGET_UPDATE
            )
        }
    }
}
