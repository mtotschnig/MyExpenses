package org.totschnig.myexpenses.preference

import android.content.Context
import android.util.AttributeSet
import java.text.SimpleDateFormat
import org.totschnig.myexpenses.util.Utils
import org.totschnig.myexpenses.util.validateDateFormat

class DateFormatPreference(context: Context, attrs: AttributeSet) :
    LocalizedFormatEditTextPreference(context, attrs) {
    override fun getDefaultValue(): String? =
        (Utils.getFrameworkDateFormatSafe(context) as? SimpleDateFormat)?.toPattern()

    override fun validate(newValue: String) = validateDateFormat(context, newValue)
}
