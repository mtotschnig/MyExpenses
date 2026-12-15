package org.totschnig.myexpenses.widget

import android.app.Activity
import android.os.Bundle

/**
 * Invisible trampoline activity used as the [android.app.PendingIntent.getActivity] template target
 * for collection widgets ([AccountWidget] and [TemplateWidget]). Routing widget item clicks through
 * an activity PendingIntent instead of a broadcast receiver avoids Background Activity Launch (BAL)
 * blocks on Android 14+ / 17 QPR2 (including third-party launchers).
 */
class WidgetClickActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.let { clickIntent ->
            val targetIntent = when (clickIntent.action) {
                AccountWidget::class.java.name -> AccountWidget.buildClickIntent(
                    this,
                    clickIntent
                )

                TemplateWidget::class.java.name -> TemplateWidget.buildClickIntent(
                    this,
                    clickIntent
                )

                else -> null
            }
            targetIntent?.let { startActivity(it) }
        }
        finish()
    }
}
