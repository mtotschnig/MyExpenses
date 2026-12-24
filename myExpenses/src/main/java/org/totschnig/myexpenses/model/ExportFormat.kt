package org.totschnig.myexpenses.model

import java.util.*
import org.totschnig.myexpenses.R

enum class ExportFormat(val mimeType: String, val resId: Int) {
    QIF("application/qif", R.id.qif),
    CSV("text/csv", R.id.csv),
    JSON("application/json", R.id.json);

    val extension: String
        get() = name.lowercase(Locale.US)
}
