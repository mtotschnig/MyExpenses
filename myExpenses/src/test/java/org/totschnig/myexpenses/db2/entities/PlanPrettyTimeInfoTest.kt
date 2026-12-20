package org.totschnig.myexpenses.db2.entities

import android.app.Application
import android.text.format.DateUtils
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import java.time.ZoneOffset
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
class PlanPrettyTimeInfoTest {

    private lateinit var originalLocale: Locale
    private lateinit var originalTimeZone: TimeZone

    private val context: Application
        get() = ApplicationProvider.getApplicationContext()

    // Wednesday, June 17, 2026 12:00:00 UTC (3rd Wednesday of June)
    private val startMillis = LocalDate.of(2026, 6, 17)
        .atTime(12, 0)
        .toInstant(ZoneOffset.UTC)
        .toEpochMilli()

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

    @Test
    fun nullRRuleFallsBackToFullDate() {
        assertThat(prettyTimeInfo(context, null, startMillis))
            .isEqualTo("Wednesday, June 17, 2026")
    }

    @Test
    fun emptyRRuleFallsBackToFullDate() {
        assertThat(prettyTimeInfo(context, "", startMillis))
            .isEqualTo("Wednesday, June 17, 2026")
    }

    @Test
    fun unsupportedFrequencyFallsBackToFullDate() {
        assertThat(prettyTimeInfo(context, "FREQ=HOURLY", startMillis))
            .isEqualTo("Wednesday, June 17, 2026")
    }

    @Test
    fun invalidRRuleReturnsErrorMessage() {
        assertThat(prettyTimeInfo(context, "INVALID_RRULE", startMillis))
            .contains("INVALID_RRULE")
    }

    @Test
    fun dailyRecurrence() {
        assertThat(prettyTimeInfo(context, "FREQ=DAILY;INTERVAL=1", startMillis))
            .isEqualTo("Daily")
        assertThat(prettyTimeInfo(context, "FREQ=DAILY;INTERVAL=3", startMillis))
            .isEqualTo("Every 3 days")
    }

    @Test
    fun weeklyRecurrenceUsesStartDateWhenByDayOmitted() {
        assertThat(prettyTimeInfo(context, "FREQ=WEEKLY", startMillis))
            .isEqualTo("Weekly on Wednesday")
    }

    @Test
    fun weeklyRecurrenceWithByDayAndWeekdays() {
        assertThat(prettyTimeInfo(context, "FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,FR", startMillis))
            .isEqualTo("Every 2 weeks on Mon, Fri")
        assertThat(prettyTimeInfo(context, "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", startMillis))
            .isEqualTo("Every weekday (Mon\u2013Fri)")
    }

    @Test
    fun monthlyRecurrenceVariants() {
        assertThat(prettyTimeInfo(context, "FREQ=MONTHLY;INTERVAL=1", startMillis))
            .isEqualTo("Monthly (on day 17)")
        assertThat(
            prettyTimeInfo(
                context,
                Recurrence.LAST_DAY_OF_MONTH.toRule(LocalDate.of(2026, 6, 17)),
                startMillis
            )
        ).isEqualTo("Monthly (Last day)")
        assertThat(prettyTimeInfo(context, "FREQ=MONTHLY;INTERVAL=1;BYDAY=3WE", startMillis))
            .isEqualTo("Monthly (on every third Wednesday)")
        // Sunday, June 7, 2026 12:00:00 UTC (1st Sunday of June)
        val firstSundayMillis = LocalDate.of(2026, 6, 7)
            .atTime(12, 0)
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()
        assertThat(prettyTimeInfo(context, "FREQ=MONTHLY;INTERVAL=1;BYDAY=1SU", firstSundayMillis))
            .isEqualTo("Monthly (on every first Sunday)")
    }

    @Test
    fun yearlyRecurrence() {
        val formattedDate = DateUtils.formatDateTime(context, startMillis, 0)
        assertThat(prettyTimeInfo(context, "FREQ=YEARLY;INTERVAL=1", startMillis))
            .isEqualTo("Yearly (on $formattedDate)")
    }

    @Test
    fun recurrenceWithCountAndUntil() {
        assertThat(prettyTimeInfo(context, "FREQ=DAILY;COUNT=5", startMillis))
            .isEqualTo("Daily; for 5 times")
        assertThat(prettyTimeInfo(context, "FREQ=DAILY;UNTIL=20261231T120000Z", startMillis))
            .isEqualTo("Daily; until 12/31/2026")
        assertThat(prettyTimeInfo(context, "FREQ=DAILY;UNTIL=20261231T120000", startMillis))
            .isEqualTo("Daily; until 12/31/2026")
        assertThat(prettyTimeInfo(context, "FREQ=DAILY;UNTIL=20261231", startMillis))
            .isEqualTo("Daily; until 12/31/2026")
        assertThat(prettyTimeInfo(context, "FREQ=DAILY;UNTIL=INVALID", startMillis))
            .isEqualTo("Daily")
    }
}
