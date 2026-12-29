package org.totschnig.myexpenses.activity

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import java.lang.Exception
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.safeMessage

interface ViewIntentProvider {
    fun getViewIntent(context: Context, uri: Uri, type: String?): Intent

    fun startViewAction(activity: Activity, uri: Uri, type: String?) {
        try {
            activity.startActivity(getViewIntent(activity, uri, type))
        } catch (e: Exception) {
            CrashHandler.report(e, "uri", uri.toString())
            Toast.makeText(activity, e.safeMessage, Toast.LENGTH_LONG).show()
        }
    }
}
