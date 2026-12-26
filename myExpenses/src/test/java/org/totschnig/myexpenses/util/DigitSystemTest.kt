package org.totschnig.myexpenses.util

import com.google.common.truth.Truth.assertThat
import java.text.NumberFormat
import java.util.Locale
import org.junit.Test
import org.totschnig.myexpenses.MyApplication

class DigitSystemTest {

    private val arabic = Locale.forLanguageTag("ar-EG")

    @Test
    fun localeHasNoDigitSystemByDefault() {
        assertThat(arabic.digitSystem).isEqualTo(MyApplication.DEFAULT_LANGUAGE)
    }

    @Test
    fun digitSystemIsPartOfLanguageTag() {
        val locale = arabic.withDigitSystem("latn")
        assertThat(locale.toLanguageTag()).isEqualTo("ar-EG-u-nu-latn")
        assertThat(locale.digitSystem).isEqualTo("latn")
    }

    @Test
    fun defaultRemovesDigitSystemAndKeepsOtherExtensions() {
        assertThat(arabic.withDigitSystem("latn").withDigitSystem(MyApplication.DEFAULT_LANGUAGE))
            .isEqualTo(arabic)
        assertThat(
            Locale.forLanguageTag("ar-EG-u-fw-mon-nu-latn")
                .withDigitSystem(MyApplication.DEFAULT_LANGUAGE)
                .toLanguageTag()
        ).isEqualTo("ar-EG-u-fw-mon")
    }

    @Test
    fun numbersAreFormattedWithSelectedDigits() {
        assertThat(arabic.format(1234)).isEqualTo("١٬٢٣٤")
        assertThat(arabic.withDigitSystem("latn").format(1234)).isEqualTo("1,234")
        assertThat(Locale.GERMANY.withDigitSystem("arab").format(1234)).contains("٢٣٤")
    }

    private fun Locale.format(number: Int) = NumberFormat.getIntegerInstance(this).format(number)
}
