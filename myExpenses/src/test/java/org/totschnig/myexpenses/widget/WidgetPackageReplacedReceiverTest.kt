package org.totschnig.myexpenses.widget

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.totschnig.myexpenses.R

@RunWith(RobolectricTestRunner::class)
class WidgetPackageReplacedReceiverTest {

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val receiver = WidgetPackageReplacedReceiver()

    @Test
    fun sendsNoBroadcastsWhenNoWidgetsArePlaced() {
        shadowOf(app).clearBroadcastIntents()

        receiver.onReceive(app, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))

        assertThat(shadowOf(app).broadcastIntents).isEmpty()
    }

    @Test
    fun updatesOnlyWidgetProvidersWithActiveInstances() {
        val appWidgetManager = AppWidgetManager.getInstance(app)
        val accountWidgetId = shadowOf(appWidgetManager).createWidget(
            AccountWidget::class.java,
            R.layout.widget_list
        )
        shadowOf(app).clearBroadcastIntents()

        receiver.onReceive(app, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))

        val broadcasts = shadowOf(app).broadcastIntents
        assertThat(broadcasts).hasSize(1)
        assertThat(broadcasts[0].component?.className).isEqualTo(AccountWidget::class.java.name)
        assertThat(broadcasts[0].action).isEqualTo(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
        assertThat(broadcasts[0].getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS))
            .asList()
            .containsExactly(accountWidgetId)
    }

    @Test
    fun ignoresUnrelatedActions() {
        val appWidgetManager = AppWidgetManager.getInstance(app)
        shadowOf(appWidgetManager).createWidget(AccountWidget::class.java, R.layout.widget_list)
        shadowOf(appWidgetManager).createWidget(TemplateWidget::class.java, R.layout.widget_list)
        shadowOf(app).clearBroadcastIntents()

        receiver.onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))

        assertThat(shadowOf(app).broadcastIntents).isEmpty()
    }
}
