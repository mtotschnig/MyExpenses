package org.totschnig.myexpenses.calendar

import android.app.Application
import android.text.format.DateUtils
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS")
class EventRecurrenceFormatterTest {

    private lateinit var originalLocale: Locale
    private lateinit var originalTimeZone: TimeZone

    private val context: Application
        get() = ApplicationProvider.getApplicationContext()

    // Wednesday, June 17, 2026 12:00:00 UTC (3rd Wednesday of June)
    private val defaultStart: ZonedDateTime = LocalDate.of(2026, 6, 17)
        .atTime(12, 0)
        .atZone(ZoneOffset.UTC)

    @Before
    fun setUp() {
        originalLocale = Locale.getDefault()
        originalTimeZone = TimeZone.getDefault()
        Locale.setDefault(Locale.US)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After
    fun tearDown() {
        Locale.setDefault(originalLocale)
        TimeZone.setDefault(originalTimeZone)
    }

    private fun format(
        rRule: String,
        startDate: ZonedDateTime? = defaultStart,
        includeEndString: Boolean = true
    ): String? {
        val recurrence = EventRecurrence().apply {
            parse(rRule)
            setStartDate(startDate)
        }
        return EventRecurrenceFormatter.getRepeatString(
            context,
            context.resources,
            recurrence,
            includeEndString
        )
    }

    @Test
    fun dailyRecurrence() {
        assertThat(format("FREQ=DAILY")).isEqualTo("Daily")
        assertThat(format("FREQ=DAILY;INTERVAL=1")).isEqualTo("Daily")
        assertThat(format("FREQ=DAILY;INTERVAL=4")).isEqualTo("Every 4 days")
        assertThat(format("FREQ=DAILY;COUNT=1")).isEqualTo("Daily; for one time")
        assertThat(format("FREQ=DAILY;INTERVAL=2;COUNT=5")).isEqualTo("Every 2 days; for 5 times")
    }

    @Test
    fun includeEndStringFalseOmitsCountAndUntil() {
        assertThat(format("FREQ=DAILY;COUNT=5", includeEndString = false)).isEqualTo("Daily")
        assertThat(format("FREQ=DAILY;UNTIL=20261231T120000Z", includeEndString = false))
            .isEqualTo("Daily")
        assertThat(format("FREQ=MONTHLY;BYDAY=3WE;COUNT=5", includeEndString = false))
            .isEqualTo("Monthly (on every third Wednesday)")
    }

    @Test
    fun weeklyEveryWeekday() {
        assertThat(format("FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"))
            .isEqualTo("Every weekday (Mon\u2013Fri)")
        assertThat(format("FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR;COUNT=10"))
            .isEqualTo("Every weekday (Mon\u2013Fri); for 10 times")
    }

    @Test
    fun weeklySingleAndMultipleByDay() {
        assertThat(format("FREQ=WEEKLY;BYDAY=TU")).isEqualTo("Weekly on Tuesday")
        assertThat(format("FREQ=WEEKLY;INTERVAL=2;BYDAY=SU")).isEqualTo("Every 2 weeks on Sunday")
        assertThat(format("FREQ=WEEKLY;BYDAY=SU,MO,TU,WE,TH,FR,SA"))
            .isEqualTo("Weekly on Sun, Mon, Tue, Wed, Thu, Fri, Sat")
        assertThat(format("FREQ=WEEKLY;INTERVAL=3;BYDAY=MO,TH;COUNT=4"))
            .isEqualTo("Every 3 weeks on Mon, Thu; for 4 times")
    }

    @Test
    fun weeklyWithoutByDayUsesStartDateOrReturnsNull() {
        assertThat(format("FREQ=WEEKLY", startDate = defaultStart))
            .isEqualTo("Weekly on Wednesday")
        assertThat(format("FREQ=WEEKLY", startDate = null)).isNull()
    }

    @Test
    fun monthlyByNthWeekdayDoesNotDuplicateEndString() {
        assertThat(format("FREQ=MONTHLY;BYDAY=3WE;COUNT=5"))
            .isEqualTo("Monthly (on every third Wednesday); for 5 times")
        assertThat(format("FREQ=MONTHLY;BYDAY=3WE;UNTIL=20261231T120000Z"))
            .isEqualTo("Monthly (on every third Wednesday); until 12/31/2026")
        assertThat(format("FREQ=MONTHLY;INTERVAL=2;BYDAY=3WE;COUNT=1"))
            .isEqualTo("Every 2 months (on every third Wednesday); for one time")
    }

    @Test
    fun monthlyByNthWeekdayCoversAllWeekdaysAndOrdinals() {
        val cases = listOf(
            // June 2026: 1=Mon, 2=Tue, 3=Wed, 4=Thu, 5=Fri, 6=Sat, 7=Sun
            LocalDate.of(2026, 6, 1) to "Monthly (on every first Monday)",
            LocalDate.of(2026, 6, 9) to "Monthly (on every second Tuesday)",
            LocalDate.of(2026, 6, 17) to "Monthly (on every third Wednesday)",
            LocalDate.of(2026, 6, 25) to "Monthly (on every fourth Thursday)",
            LocalDate.of(2026, 6, 29) to "Monthly (on every last Monday)",
            LocalDate.of(2026, 6, 5) to "Monthly (on every first Friday)",
            LocalDate.of(2026, 6, 13) to "Monthly (on every second Saturday)",
            LocalDate.of(2026, 6, 21) to "Monthly (on every third Sunday)"
        )
        for ((date, expected) in cases) {
            val start = date.atTime(12, 0).atZone(ZoneOffset.UTC)
            assertThat(format("FREQ=MONTHLY;BYDAY=1MO", startDate = start)).isEqualTo(expected)
        }
    }

    @Test
    fun monthlyLastDayOfMonth() {
        val lastDayRule =
            "FREQ=MONTHLY;INTERVAL=1;BYDAY=SU,MO,TU,WE,TH,FR,SA;BYSETPOS=-1"
        assertThat(format(lastDayRule)).isEqualTo("Monthly (Last day)")
        assertThat(format("$lastDayRule;COUNT=6"))
            .isEqualTo("Monthly (Last day); for 6 times")
        assertThat(
            format("FREQ=MONTHLY;INTERVAL=3;BYDAY=SU,MO,TU,WE,TH,FR,SA;BYSETPOS=-1;UNTIL=20261231")
        ).isEqualTo("Every 3 months (Last day); until 12/31/2026")
    }

    @Test
    fun monthlyOnDayOfMonth() {
        assertThat(format("FREQ=MONTHLY")).isEqualTo("Monthly (on day 17)")
        assertThat(format("FREQ=MONTHLY;INTERVAL=2;COUNT=3"))
            .isEqualTo("Every 2 months (on day 17); for 3 times")
    }

    @Test
    fun yearlyRecurrence() {
        val formattedDate =
            DateUtils.formatDateTime(context, defaultStart.toInstant().toEpochMilli(), 0)
        assertThat(format("FREQ=YEARLY")).isEqualTo("Yearly (on $formattedDate)")
        assertThat(format("FREQ=YEARLY;INTERVAL=2;COUNT=3"))
            .isEqualTo("Every 2 years (on $formattedDate); for 3 times")
        assertThat(format("FREQ=YEARLY;UNTIL=20300617T120000Z"))
            .isEqualTo("Yearly (on $formattedDate); until 6/17/2030")
    }

    @Test
    fun untilParsingVariants() {
        assertThat(format("FREQ=DAILY;UNTIL=20261231T120000Z")).isEqualTo("Daily; until 12/31/2026")
        assertThat(format("FREQ=DAILY;UNTIL=20261231T120000")).isEqualTo("Daily; until 12/31/2026")
        assertThat(format("FREQ=DAILY;UNTIL=20261231")).isEqualTo("Daily; until 12/31/2026")
        assertThat(format("FREQ=DAILY;UNTIL=NOT_A_DATE")).isEqualTo("Daily")
    }

    @Test
    fun unsupportedFrequenciesReturnNull() {
        assertThat(format("FREQ=SECONDLY")).isNull()
        assertThat(format("FREQ=MINUTELY")).isNull()
        assertThat(format("FREQ=HOURLY")).isNull()
    }
}
