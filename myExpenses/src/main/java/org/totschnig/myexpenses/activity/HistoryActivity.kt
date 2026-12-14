package org.totschnig.myexpenses.activity

import android.os.Bundle
import org.totschnig.myexpenses.fragment.HistoryChart
import org.totschnig.myexpenses.viewmodel.hasAccountExtras

class HistoryActivity : ProtectedFragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.extras?.hasAccountExtras() != true) {
            finish()
            return
        }
        setupWithFragment(savedInstanceState == null, false) {
            HistoryChart()
        }
        setupToolbar()
    }

    override val drawToBottomEdge = false
}
