/*   This file is part of My Expenses.
 *   My Expenses is free software: you can redistribute it and/or modify
 *   it under the terms of the GNU General Public License as published by
 *   the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *   My Expenses is distributed in the hope that it will be useful,
 *   but WITHOUT ANY WARRANTY; without even the implied warranty of
 *   MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *   GNU General Public License for more details.
 *
 *   You should have received a copy of the GNU General Public License
 *   along with My Expenses.  If not, see <http://www.gnu.org/licenses/>.
*/
package org.totschnig.myexpenses.provider

import android.content.Context
import java.time.temporal.WeekFields
import java.util.Calendar
import java.util.Locale
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.MyApplication.Companion.instance
import org.totschnig.myexpenses.db2.localizedLabelForPaymentMethod
import org.totschnig.myexpenses.model.CrStatus
import org.totschnig.myexpenses.preference.PrefHandler

object DatabaseConstants {
    @Volatile
    private var localized: LocalizedConstants? = null

    @JvmField
    var weekStartsOn: Int = 0

    @JvmField
    var monthStartsOn: Int = 0

    @JvmField
    var yearStartsOnMonth: Int = 1

    @JvmField
    var yearStartsOnDay: Int = 1

    @JvmField
    var nextWeekEndSqlite: Int = 0

    // in sqlite julian days are calculated from noon, in order to make sure that the returned julian day matches the day we need, we set the time to noon.
    private const val JULIAN_DAY_OFFSET = "'start of day','+12 hours'"

    private class LocalizedConstants(
        locale: Locale,
        context: Context,
        prefHandler: PrefHandler
    ) {
        val weekStartsOn: Int = prefHandler.weekStartWithFallback(locale)
        val monthStartsOn: Int = prefHandler.monthStart
        val yearStartsOnMonth: Int
        val yearStartsOnDay: Int
        val monthDelta: Int = monthStartsOn - 1
        val yearModifier: String
        val pivotDay: String
        val yearOffset: String
        val nextWeekEndSqlite: Int

        val yearOfWeekStart: String
        val yearOfMonthStart: String
        val yearOfYearStart: String
        val weekStart: String
        val thisYearOfWeekStart: String
        val week: String
        val month: String
        val thisWeek: String
        val thisMonth: String
        val thisYearOfMonthStart: String
        val thisYearOfYearStart: String
        val countFromWeekStartZero: String
        val weekStartJulian: String
        val weekMax: String

        val projectionBase: Array<String>
        val projectionExtended: Array<String>

        init {
            val yearStart = prefHandler.yearStart
            yearStartsOnMonth = yearStart.monthValue
            yearStartsOnDay = yearStart.dayOfMonth
            val yearMonthDelta = yearStartsOnMonth - 1
            val yearDayDelta = yearStartsOnDay - 1
            yearModifier = buildString {
                if (yearMonthDelta > 0) append(", '-$yearMonthDelta month'")
                if (yearDayDelta > 0) append(", '-$yearDayDelta day'")
            }
            val minimalDaysInFirstWeek = WeekFields.of(locale).minimalDaysInFirstWeek
            pivotDay = if (minimalDaysInFirstWeek >= 4) "-01-04" else "-01-01"
            yearOffset = if (minimalDaysInFirstWeek >= 4) "-3 day" else "0 day"
            val maxDate = if (minimalDaysInFirstWeek >= 4) "%1\$d-12-28" else "%1\$d-12-25"

            nextWeekEndSqlite = if (weekStartsOn == Calendar.SUNDAY) {
                /*weekStartsOn Sunday*/
                6
            } else {
                /* weekStartsOn Monday or Saturday*/
                weekStartsOn - 2
            }

            yearOfWeekStart =
                "CAST(strftime('%Y',date,'unixepoch','localtime','weekday $nextWeekEndSqlite', '$yearOffset') AS integer)"
            yearOfMonthStart =
                "CAST(strftime('%Y',date,'unixepoch','localtime','-$monthDelta day') AS integer)"
            yearOfYearStart =
                "CAST(strftime('%Y',date,'unixepoch','localtime'$yearModifier) AS integer)"
            weekStart =
                "date(date,'unixepoch','localtime','weekday $nextWeekEndSqlite', '-6 day')"
            thisYearOfWeekStart =
                "CAST(strftime('%Y','now','localtime','weekday $nextWeekEndSqlite', '$yearOffset') AS integer)"
            week =
                "CAST((julianday(date,'unixepoch','localtime','weekday $nextWeekEndSqlite', '-6 day') - julianday(date($yearOfWeekStart || '$pivotDay','weekday $nextWeekEndSqlite', '-6 day'))) / 7 + 1 AS integer)"
            // convert to 0 based
            month =
                "CAST(strftime('%m',date,'unixepoch','localtime','-$monthDelta day') AS integer) - 1"
            thisWeek =
                "CAST((julianday('now','localtime','weekday $nextWeekEndSqlite', '-6 day') - julianday(date($thisYearOfWeekStart || '$pivotDay','weekday $nextWeekEndSqlite', '-6 day'))) / 7 + 1 AS integer)"
            thisMonth =
                "CAST(strftime('%m','now','localtime','-$monthDelta day') AS integer) - 1"
            thisYearOfMonthStart =
                "CAST(strftime('%Y','now','localtime','-$monthDelta day') AS integer)"
            thisYearOfYearStart =
                "CAST(strftime('%Y','now','localtime'$yearModifier) AS integer)"
            countFromWeekStartZero =
                "date('%1\$d$pivotDay','weekday $nextWeekEndSqlite', '-6 day', '+%2\$d day')"
            weekStartJulian =
                "julianday(date,'unixepoch','localtime',$JULIAN_DAY_OFFSET,'weekday $nextWeekEndSqlite', '-6 day')"
            weekMax =
                "CAST((julianday('$maxDate','weekday $nextWeekEndSqlite', '-6 day') - julianday(date('%1\$d$pivotDay','weekday $nextWeekEndSqlite', '-6 day'))) / 7 + 1 AS integer)"

            projectionBase = arrayOf(
                KEY_ROWID,
                KEY_ACCOUNTID,
                KEY_DATE,
                KEY_VALUE_DATE,
                "$KEY_AMOUNT AS $KEY_DISPLAY_AMOUNT",
                KEY_COMMENT,
                KEY_CATID,
                KEY_PATH,
                KEY_PAYEEID,
                KEY_PAYEE_NAME,
                KEY_TRANSFER_PEER,
                KEY_TRANSFER_ACCOUNT,
                TRANSFER_ACCOUNT_LABEL,
                KEY_METHODID,
                localizedLabelForPaymentMethod(
                    context,
                    KEY_METHOD_LABEL
                ) + " AS " + KEY_METHOD_LABEL,
                KEY_CR_STATUS,
                KEY_REFERENCE_NUMBER,
                "$yearOfWeekStart AS $KEY_YEAR_OF_WEEK_START",
                "$yearOfMonthStart AS $KEY_YEAR_OF_MONTH_START",
                "$yearOfYearStart AS $KEY_YEAR_OF_YEAR_START",
                "$YEAR AS $KEY_YEAR",
                "$month AS $KEY_MONTH",
                "$week AS $KEY_WEEK",
                "$DAY AS $KEY_DAY",
                "$thisYearOfWeekStart AS $KEY_THIS_YEAR_OF_WEEK_START",
                "$thisYearOfMonthStart AS $KEY_THIS_YEAR_OF_MONTH_START",
                "$thisYearOfYearStart AS $KEY_THIS_YEAR_OF_YEAR_START",
                "$THIS_YEAR AS $KEY_THIS_YEAR",
                "$thisWeek AS $KEY_THIS_WEEK",
                "$THIS_DAY AS $KEY_THIS_DAY",
                "$weekStart AS $KEY_WEEK_START"
            )

            // extended
            projectionExtended = arrayOf(
                *projectionBase,
                KEY_COLOR,
                KEY_TRANSFER_PEER_PARENT,
                KEY_STATUS,
                KEY_ACCOUNT_LABEL,
                KEY_ACCOUNT_TYPE,
                KEY_TAGLIST,
                KEY_PARENTID
            )
        }
    }

    @JvmStatic
    fun buildLocalized(locale: Locale, myApplication: MyApplication) {
        val appComponent = myApplication.appComponent
        buildLocalized(
            locale,
            myApplication,
            appComponent.prefHandler()
        )
    }

    fun buildLocalized(locale: Locale, context: Context, prefHandler: PrefHandler) {
        buildLocalizedInternal(locale, context, prefHandler)
    }

    private fun buildLocalizedInternal(
        locale: Locale,
        context: Context,
        prefHandler: PrefHandler
    ): LocalizedConstants = LocalizedConstants(locale, context, prefHandler).also {
        weekStartsOn = it.weekStartsOn
        monthStartsOn = it.monthStartsOn
        yearStartsOnMonth = it.yearStartsOnMonth
        yearStartsOnDay = it.yearStartsOnDay
        nextWeekEndSqlite = it.nextWeekEndSqlite
        localized = it
    }

    private fun ensureLocalized(): LocalizedConstants =
        localized ?: buildLocalizedInternal(
            Locale.getDefault(),
            instance,
            instance.appComponent.prefHandler()
        )

    // if we do not cast the result to integer, we would need to do the conversion in Java
    const val YEAR: String = "CAST(strftime('%Y',date,'unixepoch','localtime') AS integer)"
    const val MONTH_PLAIN: String =
        "CAST(strftime('%m',date,'unixepoch','localtime') AS integer) - 1" // convert to 0 based
    const val THIS_DAY: String = "CAST(strftime('%j','now','localtime') AS integer)"
    const val DAY: String = "CAST(strftime('%j',date,'unixepoch','localtime') AS integer)"
    const val THIS_YEAR: String = "CAST(strftime('%Y','now','localtime') AS integer)"
    const val DAY_START_JULIAN: String =
        "julianday(date,'unixepoch','localtime',$JULIAN_DAY_OFFSET)"

    const val TREE_CATEGORIES: String = "Tree"

    val CAT_AS_LABEL: String = fullCatCase(null) + " AS " + KEY_LABEL

    const val TRANSFER_ACCOUNT_UUID: String =
        "(SELECT $KEY_UUID FROM $TABLE_ACCOUNTS WHERE $KEY_ROWID = $KEY_TRANSFER_ACCOUNT) AS $KEY_TRANSFER_ACCOUNT"

    const val TRANSFER_CURRENCY: String =
        "(SELECT $KEY_CURRENCY FROM $TABLE_ACCOUNTS WHERE $KEY_ROWID = $KEY_TRANSFER_ACCOUNT) AS $KEY_TRANSFER_CURRENCY"

    const val CATEGORY_ICON: String =
        "CASE WHEN $KEY_CATID THEN (SELECT $KEY_ICON FROM $TABLE_CATEGORIES WHERE $KEY_ROWID = $KEY_CATID) ELSE null END AS $KEY_ICON"

    const val WHERE_NOT_SPLIT: String = "$KEY_CATID IS NOT $SPLIT_CATID"
    const val WHERE_NOT_SPLIT_PART: String = "$KEY_PARENTID IS null"
    val WHERE_NOT_VOID: String = "$KEY_CR_STATUS != '${CrStatus.VOID.name}'"
    const val WHERE_NOT_ARCHIVED: String = "$KEY_STATUS != $STATUS_ARCHIVED"
    const val WHERE_NOT_ARCHIVE: String = "$KEY_STATUS != $STATUS_ARCHIVE"

    const val WHERE_DEPENDENT: String =
        """$KEY_PARENTID = ? OR $KEY_ROWID IN (SELECT $KEY_TRANSFER_PEER FROM $TABLE_TRANSACTIONS WHERE $KEY_PARENTID= ?)"""

    const val WHERE_SELF_OR_PEER: String = "$KEY_TRANSFER_PEER = ? OR $KEY_ROWID = ?"

    const val WHERE_SELF_OR_RELATED: String = "$WHERE_SELF_OR_PEER OR $WHERE_DEPENDENT"

    const val IS_SAME_CURRENCY: String =
        "$KEY_CURRENCY = (SELECT $KEY_CURRENCY from $TABLE_ACCOUNTS WHERE $KEY_ROWID = $KEY_TRANSFER_ACCOUNT)"

    @JvmStatic
    val yearOfWeekStart: String
        get() = yearOfWeekStartForColumn()

    @JvmStatic
    fun yearOfWeekStartForColumn(dateColumn: String = KEY_DATE): String {
        val state = ensureLocalized()
        return if (dateColumn == KEY_DATE) {
            state.yearOfWeekStart
        } else {
            "CAST(strftime('%Y',$dateColumn,'unixepoch','localtime','weekday ${state.nextWeekEndSqlite}', '${state.yearOffset}') AS integer)"
        }
    }

    val yearOfMonthStart: String
        get() = yearOfMonthStartForColumn()

    fun yearOfMonthStartForColumn(dateColumn: String = KEY_DATE): String {
        val state = ensureLocalized()
        return if (dateColumn == KEY_DATE) {
            state.yearOfMonthStart
        } else {
            "CAST(strftime('%Y',$dateColumn,'unixepoch','localtime','-${state.monthDelta} day') AS integer)"
        }
    }

    val yearOfYearStart: String
        get() = yearOfYearStartForColumn()

    fun yearOfYearStartForColumn(dateColumn: String = KEY_DATE): String {
        val state = ensureLocalized()
        return if (dateColumn == KEY_DATE) {
            state.yearOfYearStart
        } else {
            "CAST(strftime('%Y',$dateColumn,'unixepoch','localtime'${state.yearModifier}) AS integer)"
        }
    }

    @JvmStatic
    val week: String
        get() = weekForColumn()

    @JvmStatic
    fun weekForColumn(dateColumn: String = KEY_DATE): String {
        val state = ensureLocalized()
        return if (dateColumn == KEY_DATE) {
            state.week
        } else {
            val yearOfWeekStartForColumn = yearOfWeekStartForColumn(dateColumn)
            "CAST((julianday($dateColumn,'unixepoch','localtime','weekday ${state.nextWeekEndSqlite}', '-6 day') - julianday(date($yearOfWeekStartForColumn || '${state.pivotDay}','weekday ${state.nextWeekEndSqlite}', '-6 day'))) / 7 + 1 AS integer)"
        }
    }

    val month: String
        get() = monthForColumn()

    fun monthForColumn(dateColumn: String = KEY_DATE): String {
        val state = ensureLocalized()
        return if (dateColumn == KEY_DATE) {
            state.month
        } else {
            "CAST(strftime('%m',$dateColumn,'unixepoch','localtime','-${state.monthDelta} day') AS integer) - 1"
        }
    }

    fun yearForColumn(dateColumn: String = KEY_DATE): String =
        if (dateColumn == KEY_DATE) {
            YEAR
        } else {
            "CAST(strftime('%Y',$dateColumn,'unixepoch','localtime') AS integer)"
        }

    fun dayForColumn(dateColumn: String = KEY_DATE): String =
        if (dateColumn == KEY_DATE) {
            DAY
        } else {
            "CAST(strftime('%j',$dateColumn,'unixepoch','localtime') AS integer)"
        }

    val thisYearOfWeekStart: String
        get() = ensureLocalized().thisYearOfWeekStart

    val thisYearOfMonthStart: String
        get() = ensureLocalized().thisYearOfMonthStart

    val thisYearOfYearStart: String
        get() = ensureLocalized().thisYearOfYearStart

    val weekStartJulian: String
        get() = ensureLocalized().weekStartJulian

    val thisWeek: String
        get() = ensureLocalized().thisWeek

    val thisMonth: String
        get() = ensureLocalized().thisMonth

    @JvmStatic
    val weekStart: String
        get() = weekStartForColumn()

    @JvmStatic
    fun weekStartForColumn(dateColumn: String = KEY_DATE): String {
        val state = ensureLocalized()
        return if (dateColumn == KEY_DATE) {
            state.weekStart
        } else {
            "date($dateColumn,'unixepoch','localtime','weekday ${state.nextWeekEndSqlite}', '-6 day')"
        }
    }

    fun weekStartJulianForColumn(dateColumn: String = KEY_DATE): String {
        val state = ensureLocalized()
        return if (dateColumn == KEY_DATE) {
            state.weekStartJulian
        } else {
            "julianday($dateColumn,'unixepoch','localtime',$JULIAN_DAY_OFFSET,'weekday ${state.nextWeekEndSqlite}', '-6 day')"
        }
    }

    fun dayStartJulianForColumn(dateColumn: String = KEY_DATE): String {
        ensureLocalized()
        return if (dateColumn == KEY_DATE) {
            DAY_START_JULIAN
        } else {
            "julianday($dateColumn,'unixepoch','localtime',$JULIAN_DAY_OFFSET)"
        }
    }

    /**
     * we want to find out the week range when we are given a week number
     * we find out the first day in the year, that is the firstdayofweek of the locale and is
     * one week behind the first day with week number 1
     * add (weekNumber)*7 days to get at the beginning of the week
     */
    val countFromWeekStartZero: String
        get() = ensureLocalized().countFromWeekStartZero

    val weekMax: String
        get() = ensureLocalized().weekMax

    @JvmStatic
    val projectionBase: Array<String>
        get() = ensureLocalized().projectionBase

    @JvmStatic
    val projectionExtended: Array<String>
        get() = ensureLocalized().projectionExtended
}
