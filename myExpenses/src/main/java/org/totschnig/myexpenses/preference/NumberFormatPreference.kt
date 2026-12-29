package org.totschnig.myexpenses.preference

import android.content.Context
import android.util.AttributeSet
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.util.getLocale
import org.totschnig.myexpenses.util.safeMessage

class NumberFormatPreference(context: Context, attrs: AttributeSet) :
    LocalizedFormatEditTextPreference(context, attrs) {
    override fun getDefaultValue(): String? =
        (
            NumberFormat.getCurrencyInstance(
                context.getLocale()
            ) as DecimalFormat
            ).toLocalizedPattern()

    override fun validate(newValue: String) = try {
        DecimalFormat("", DecimalFormatSymbols.getInstance(context.getLocale()))
            .applyLocalizedPattern(newValue)
        null
    } catch (e: IllegalArgumentException) {
        context.getString(R.string.number_format_illegal) + " (${e.safeMessage})"
    }
}
