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
package org.totschnig.myexpenses.model

import android.content.ContentResolver
import android.database.Cursor
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.util.Currency
import java.util.Locale
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.provider.KEY_CODE
import org.totschnig.myexpenses.provider.KEY_COMMODITY_TYPE
import org.totschnig.myexpenses.provider.KEY_FRACTION_DIGITS
import org.totschnig.myexpenses.provider.KEY_LABEL
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.KEY_SYMBOL
import org.totschnig.myexpenses.provider.TransactionProvider

@RunWith(AndroidJUnit4::class)
class DatabaseCurrencyContextTest {

    private lateinit var currencyContext: DatabaseCurrencyContext
    private lateinit var prefHandler: PrefHandler
    private lateinit var application: MyApplication
    private lateinit var contentResolver: ContentResolver

    @Before
    fun setUp() {
        prefHandler = mock()
        application = mock()
        contentResolver = mock()
        whenever(application.contentResolver).thenReturn(contentResolver)
        whenever(application.userPreferredLocale).thenReturn(Locale.US)
        whenever(prefHandler.getInt(PrefKey.CURRENT_VERSION, -1)).thenReturn(-1)
        currencyContext = DatabaseCurrencyContext(prefHandler, application)
    }

    @Test
    fun testGetCurrencyForCountryBulgariaReturnsEuro() {
        val currencyUppercase = currencyContext.getCurrencyForCountry("BG")
        assertThat(currencyUppercase).isEqualTo(Currency.getInstance("EUR"))

        val currencyLowercase = currencyContext.getCurrencyForCountry("bg")
        assertThat(currencyLowercase).isEqualTo(Currency.getInstance("EUR"))
    }

    @Test
    fun testGetCurrencyForCountryOtherCountries() {
        val usCurrency = currencyContext.getCurrencyForCountry("US")
        assertThat(usCurrency).isEqualTo(Currency.getInstance("USD"))

        val deCurrency = currencyContext.getCurrencyForCountry("DE")
        assertThat(deCurrency).isEqualTo(Currency.getInstance("EUR"))
    }

    @Test
    fun preOnboardingFallbackIsNotCachedAndDatabaseLookupWorksOnceOpened() {
        // Onboarding is incomplete and DB is not yet opened: fallback without querying DB
        val fallback = currencyContext["XAU"]
        assertThat(fallback.code).isEqualTo("XAU")
        assertThat(fallback.databaseId).isEqualTo(-1L)
        verify(contentResolver, never()).query(
            any(),
            anyOrNull(),
            anyOrNull(),
            anyOrNull(),
            anyOrNull()
        )

        // Once DB is opened (still before onboarding completes), lookup queries DB and caches real row
        val cursor: Cursor = mock()
        whenever(cursor.moveToFirst()).thenReturn(true)
        whenever(cursor.getColumnIndexOrThrow(KEY_ROWID)).thenReturn(0)
        whenever(cursor.getLong(0)).thenReturn(42L)
        whenever(cursor.getColumnIndexOrThrow(KEY_CODE)).thenReturn(1)
        whenever(cursor.getString(1)).thenReturn("XAU")
        whenever(cursor.getColumnIndexOrThrow(KEY_SYMBOL)).thenReturn(2)
        whenever(cursor.isNull(2)).thenReturn(true)
        whenever(cursor.getColumnIndexOrThrow(KEY_FRACTION_DIGITS)).thenReturn(3)
        whenever(cursor.isNull(3)).thenReturn(true)
        whenever(cursor.getColumnIndexOrThrow(KEY_LABEL)).thenReturn(4)
        whenever(cursor.isNull(4)).thenReturn(true)
        whenever(cursor.getColumnIndexOrThrow(KEY_COMMODITY_TYPE)).thenReturn(5)
        whenever(cursor.getString(5)).thenReturn(CommodityType.COMMODITY.name)
        whenever(
            contentResolver.query(
                eq(TransactionProvider.CURRENCIES_URI),
                anyOrNull(),
                anyOrNull(),
                eq(arrayOf("XAU")),
                anyOrNull()
            )
        ).thenReturn(cursor)

        currencyContext.onDatabaseOpened()

        val fromDb = currencyContext["XAU"]
        assertThat(fromDb.databaseId).isEqualTo(42L)
        assertThat(fromDb.fractionDigits).isEqualTo(DEFAULT_FRACTION_DIGITS)
        assertThat(fromDb.commodityType).isEqualTo(CommodityType.COMMODITY)

        // Cached after DB lookup
        val cached = currencyContext["XAU"]
        assertThat(cached).isEqualTo(fromDb)
        verify(contentResolver, times(1)).query(
            eq(TransactionProvider.CURRENCIES_URI),
            anyOrNull(),
            anyOrNull(),
            eq(arrayOf("XAU")),
            anyOrNull()
        )

        // Closing DB clears cache and reverts to fallback while onboarding is still incomplete
        currencyContext.onDatabaseClosed()
        val afterClose = currencyContext["XAU"]
        assertThat(afterClose.databaseId).isEqualTo(-1L)
        verify(contentResolver, times(1)).query(
            eq(TransactionProvider.CURRENCIES_URI),
            anyOrNull(),
            anyOrNull(),
            eq(arrayOf("XAU")),
            anyOrNull()
        )
    }

    @Test
    fun skipsDatabaseQueriesWhenSqlCryptIsMissing() {
        whenever(prefHandler.getInt(PrefKey.CURRENT_VERSION, -1)).thenReturn(904)
        whenever(application.isMissingSqlCrypt).thenReturn(true)

        currencyContext.preload()
        val unit = currencyContext["USD"]

        assertThat(unit.code).isEqualTo("USD")
        assertThat(unit.databaseId).isEqualTo(-1L)
        verify(contentResolver, never()).query(
            any(),
            anyOrNull(),
            anyOrNull(),
            anyOrNull(),
            anyOrNull()
        )
    }
}
