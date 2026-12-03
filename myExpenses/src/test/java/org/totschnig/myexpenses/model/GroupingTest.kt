package org.totschnig.myexpenses.model

import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import java.time.MonthDay
import java.time.format.FormatStyle
import java.util.Locale
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.preference.PrefHandler

@RunWith(RobolectricTestRunner::class)
class GroupingTest {

    @Test
    fun getYearRangeDefault() {
        val range = Grouping.getYearRange(2024, MonthDay.of(1, 1))
        assertThat(range.first).isEqualTo(LocalDate.of(2024, 1, 1))
        assertThat(range.second).isEqualTo(LocalDate.of(2024, 12, 31))
    }

    @Test
    fun getYearRangeCustom() {
        val range = Grouping.getYearRange(2024, MonthDay.of(4, 1))
        assertThat(range.first).isEqualTo(LocalDate.of(2024, 4, 1))
        assertThat(range.second).isEqualTo(LocalDate.of(2025, 3, 31))
    }

    @Test
    fun getYearRangeFebruary29CoercedTo28() {
        val range = Grouping.getYearRange(2024, MonthDay.of(2, 29))
        assertThat(range.first).isEqualTo(LocalDate.of(2024, 2, 28))
        assertThat(range.second).isEqualTo(LocalDate.of(2025, 2, 27))
    }

    @Test
    fun getDisplayTitleForYearDefault() {
        val title = Grouping.getDisplayTitleForYear(
            2024,
            FormatStyle.LONG,
            Locale.US,
            MonthDay.of(1, 1)
        )
        assertThat(title).isEqualTo("2024")
    }

    @Test
    fun getDisplayTitleForYearFirstOfMonthShort() {
        val title = Grouping.getDisplayTitleForYear(
            2024,
            FormatStyle.SHORT,
            Locale.US,
            MonthDay.of(4, 1)
        )
        assertThat(title).isEqualTo("(Apr 2024 - Mar 2025)")
    }

    @Test
    fun getDisplayTitleForYearFirstOfMonthLong() {
        val title = Grouping.getDisplayTitleForYear(
            2024,
            FormatStyle.LONG,
            Locale.US,
            MonthDay.of(4, 1)
        )
        assertThat(title).isEqualTo("(April 2024 - March 2025)")
    }

    @Test
    fun getDisplayTitleForYearMidMonth() {
        val title = Grouping.getDisplayTitleForYear(
            2024,
            FormatStyle.SHORT,
            Locale.US,
            MonthDay.of(3, 15)
        )
        assertThat(title).contains("3/15/24")
        assertThat(title).contains("3/14/25")
    }

    @Test
    fun parseYearStart() {
        assertThat(PrefHandler.parseYearStart("04-01")).isEqualTo(MonthDay.of(4, 1))
        assertThat(PrefHandler.parseYearStart("02-31")).isEqualTo(MonthDay.of(2, 28))
        assertThat(PrefHandler.parseYearStart(null)).isEqualTo(MonthDay.of(1, 1))
        assertThat(PrefHandler.parseYearStart("invalid")).isEqualTo(MonthDay.of(1, 1))
    }
}
