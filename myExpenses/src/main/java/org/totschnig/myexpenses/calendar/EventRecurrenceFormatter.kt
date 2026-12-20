/*
 * Copyright (C) 2006 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.totschnig.myexpenses.calendar

import android.content.Context
import android.content.res.Resources
import android.text.format.DateUtils
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.format.DateTimeParseException
import java.util.Calendar
import kotlin.math.max
import org.totschnig.myexpenses.R

object EventRecurrenceFormatter {
    private val mMonthRepeatByDayOfWeekIds = IntArray(7).apply {
        this[DayOfWeek.SUNDAY.ordinal] = R.array.repeat_by_nth_sun
        this[DayOfWeek.MONDAY.ordinal] = R.array.repeat_by_nth_mon
        this[DayOfWeek.TUESDAY.ordinal] = R.array.repeat_by_nth_tues
        this[DayOfWeek.WEDNESDAY.ordinal] = R.array.repeat_by_nth_wed
        this[DayOfWeek.THURSDAY.ordinal] = R.array.repeat_by_nth_thurs
        this[DayOfWeek.FRIDAY.ordinal] = R.array.repeat_by_nth_fri
        this[DayOfWeek.SATURDAY.ordinal] = R.array.repeat_by_nth_sat
    }
    private val mMonthRepeatByDayOfWeekStrs = arrayOfNulls<Array<String>>(7)

    fun getRepeatString(
        context: Context?,
        r: Resources,
        recurrence: EventRecurrence,
        includeEndString: Boolean
    ): String? {
        var endString = ""
        if (includeEndString) {
            val sb = StringBuilder()
            recurrence.until?.let { until ->
                try {
                    val t = EventRecurrence.parseRfc2445(until)
                    val dateStr = DateUtils.formatDateTime(
                        context,
                        t.toInstant().toEpochMilli(),
                        DateUtils.FORMAT_NUMERIC_DATE
                    )
                    sb.append(r.getString(R.string.endByDate, dateStr))
                } catch (_: DateTimeParseException) {
                }
            }

            if (recurrence.count > 0) {
                sb.append(
                    r.getQuantityString(
                        R.plurals.endByCount,
                        recurrence.count,
                        recurrence.count
                    )
                )
            }
            endString = sb.toString()
        }

        // TODO Implement "Until" portion of string, as well as custom settings
        val interval = max(recurrence.interval, 1)
        when (recurrence.freq) {
            EventRecurrence.DAILY -> return r.getQuantityString(
                R.plurals.daily,
                interval,
                interval
            ) + endString

            EventRecurrence.WEEKLY -> {
                if (recurrence.repeatsOnEveryWeekDay()) {
                    return r.getString(R.string.every_weekday) + endString
                } else {
                    val string: String

                    var dayOfWeekLength = DateUtils.LENGTH_MEDIUM
                    if (recurrence.bydayCount == 1) {
                        dayOfWeekLength = DateUtils.LENGTH_LONG
                    }

                    val days = StringBuilder()

                    // Do one less iteration in the loop so the last element is added out of the
                    // loop. This is done so the comma is not placed after the last item.
                    if (recurrence.bydayCount > 0) {
                        val count = recurrence.bydayCount - 1
                        var i = 0
                        while (i < count) {
                            days.append(dayToString(recurrence.byday[i], dayOfWeekLength))
                            days.append(", ")
                            i++
                        }
                        days.append(dayToString(recurrence.byday[count], dayOfWeekLength))

                        string = days.toString()
                    } else {
                        // There is no "BYDAY" specifier, so use the day of the
                        // first event.  For this to work, the setStartDate()
                        // method must have been used by the caller to set the
                        // date of the first event in the recurrence.
                        val startDate = recurrence.startDate ?: return null

                        val day = EventRecurrence.dayOfWeek2Day(startDate.dayOfWeek)
                        string = dayToString(day, DateUtils.LENGTH_LONG)
                    }
                    return (
                        r.getQuantityString(R.plurals.weekly, interval, interval, string) +
                            endString
                        )
                }
            }

            EventRecurrence.MONTHLY -> {
                val sb = StringBuilder()
                sb.append(r.getQuantityString(R.plurals.monthly, interval, interval))
                if (recurrence.bydayCount == 1) {
                    val startDate = recurrence.startDate ?: return null
                    val weekday = startDate.dayOfWeek.ordinal
                    // Cache this stuff so we won't have to redo work again later.
                    val repeatStrings = cacheMonthRepeatStrings(r, weekday)
                    val dayNumber = (startDate.dayOfMonth - 1) / 7
                    sb.append(" (")
                    sb.append(repeatStrings[dayNumber])
                    sb.append(")")
                } else if (recurrence.bysetposCount == 1 && recurrence.bysetpos[0] == -1) {
                    sb.append(" (")
                    sb.append(r.getString(R.string.recurrence_last_day_of_month))
                    sb.append(")")
                } else {
                    val startDate = recurrence.startDate ?: return null
                    sb.append(
                        r.getString(
                            R.string.monthly_on_day,
                            startDate.dayOfMonth.toString()
                        )
                    )
                }
                sb.append(endString)
                return sb.toString()
            }

            EventRecurrence.YEARLY -> {
                val startDate = recurrence.startDate ?: return null
                return (
                    r.getQuantityString(
                        R.plurals.yearly,
                        interval,
                        interval
                    ) + r.getString(
                        R.string.yearly_on_day,
                        DateUtils.formatDateTime(
                            context,
                            startDate.toInstant().toEpochMilli(),
                            0
                        )
                    ) + endString
                    )
            }
        }

        return null
    }

    private fun cacheMonthRepeatStrings(r: Resources, weekday: Int): Array<String> =
        mMonthRepeatByDayOfWeekStrs[weekday]
            ?: r.getStringArray(mMonthRepeatByDayOfWeekIds[weekday]).also {
                mMonthRepeatByDayOfWeekStrs[weekday] = it
            }

    /**
     * Converts day of week to a String.
     * @param day a EventRecurrence constant
     * @return day of week as a string
     */
    private fun dayToString(day: Int, dayOfWeekLength: Int): String {
        val format: String?
        if (dayOfWeekLength == DateUtils.LENGTH_MEDIUM) {
            format = "EEE"
        } else {
            format = "EEEE"
        }
        val c = Calendar.getInstance()
        c.set(Calendar.DAY_OF_WEEK, dayToUtilDay(day))
        return SimpleDateFormat(format).format(c.getTime())
        // return DateUtils.getDayOfWeekString(dayToUtilDay(day), dayOfWeekLength);
    }

    /**
     * Converts EventRecurrence's day of week to DateUtil's day of week.
     * @param day of week as an EventRecurrence value
     * @return day of week as a DateUtil value.
     */
    private fun dayToUtilDay(day: Int): Int {
        when (day) {
            EventRecurrence.SU -> return Calendar.SUNDAY
            EventRecurrence.MO -> return Calendar.MONDAY
            EventRecurrence.TU -> return Calendar.TUESDAY
            EventRecurrence.WE -> return Calendar.WEDNESDAY
            EventRecurrence.TH -> return Calendar.THURSDAY
            EventRecurrence.FR -> return Calendar.FRIDAY
            EventRecurrence.SA -> return Calendar.SATURDAY
            else -> throw IllegalArgumentException("bad day argument: " + day)
        }
    }
}
