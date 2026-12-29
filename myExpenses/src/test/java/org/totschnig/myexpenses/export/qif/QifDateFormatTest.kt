package org.totschnig.myexpenses.export.qif

import com.google.common.truth.Truth
import java.util.*
import org.junit.Test

class QifDateFormatTest {

    @Test
    fun testDefaultFormats() {
        Truth.assertThat(QifDateFormat.defaultForLocale(Locale.US)).isEqualTo(QifDateFormat.US)
        Truth.assertThat(QifDateFormat.defaultForLocale(Locale.GERMANY)).isEqualTo(QifDateFormat.EU)
        Truth.assertThat(QifDateFormat.defaultForLocale(Locale.CHINA)).isEqualTo(QifDateFormat.YMD)
    }
}
