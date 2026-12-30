package org.totschnig.myexpenses.model

import android.content.ContentResolver
import android.database.Cursor
import app.cash.copper.flow.mapToList
import app.cash.copper.flow.observeQuery
import java.util.Currency
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.totschnig.myexpenses.MyApplication
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.preference.isOnboardingCompleted
import org.totschnig.myexpenses.provider.DataBaseAccount
import org.totschnig.myexpenses.provider.KEY_CODE
import org.totschnig.myexpenses.provider.KEY_COMMODITY_TYPE
import org.totschnig.myexpenses.provider.KEY_CURRENCY
import org.totschnig.myexpenses.provider.KEY_FRACTION_DIGITS
import org.totschnig.myexpenses.provider.KEY_LABEL
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.KEY_SYMBOL
import org.totschnig.myexpenses.provider.KEY_USAGES
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.provider.getEnum
import org.totschnig.myexpenses.provider.getIntOrNull
import org.totschnig.myexpenses.provider.getLong
import org.totschnig.myexpenses.provider.getString
import org.totschnig.myexpenses.provider.getStringOrNull
import org.totschnig.myexpenses.util.Utils

const val DEFAULT_FRACTION_DIGITS = 8

open class DatabaseCurrencyContext(
    private val prefHandler: PrefHandler,
    private val application: MyApplication,
    dispatcher: CoroutineDispatcher = Dispatchers.IO
) : CurrencyContext {
    private val contentResolver: ContentResolver = application.contentResolver

    @Volatile
    private var instances = ConcurrentHashMap<String, CurrencyUnit>()
    private val scope = CoroutineScope(dispatcher + SupervisorJob())

    private val _isDatabaseOpened = MutableStateFlow(false)
    override val isDatabaseOpened: StateFlow<Boolean> = _isDatabaseOpened.asStateFlow()

    private val canQueryDatabase: Boolean
        get() = (prefHandler.isOnboardingCompleted && !application.isMissingSqlCrypt) ||
            _isDatabaseOpened.value

    override fun onDatabaseOpened() {
        _isDatabaseOpened.value = true
    }

    override fun onDatabaseClosed() {
        _isDatabaseOpened.value = false
        instances = ConcurrentHashMap()
    }

    private fun Cursor.toCurrencyUnit(): CurrencyUnit {
        val databaseId = getLong(KEY_ROWID)
        val code = getString(KEY_CODE)
        val dbSymbol = getStringOrNull(KEY_SYMBOL)
        val dbFractionDigits = getIntOrNull(KEY_FRACTION_DIGITS)
        val dbLabel = getStringOrNull(KEY_LABEL)
        val commodityType = getEnum(KEY_COMMODITY_TYPE, CommodityType.FIAT)

        val (symbol, fractionDigits, label) = if (dbSymbol == null || dbFractionDigits == null ||
            dbLabel == null
        ) {
            val javaCurrency = try {
                Currency.getInstance(code)
            } catch (_: Exception) {
                null
            }
            Triple(
                dbSymbol ?: javaCurrency?.getSymbol(application.userPreferredLocale) ?: "¤",
                dbFractionDigits ?: javaCurrency?.defaultFractionDigits?.takeIf { it != -1 }
                    ?: DEFAULT_FRACTION_DIGITS,
                dbLabel ?: javaCurrency?.getDisplayName(application.userPreferredLocale)
                    ?: runCatching { CurrencyEnum.valueOf(code).description }.getOrDefault(code)
            )
        } else {
            Triple(dbSymbol, dbFractionDigits, dbLabel)
        }

        return CurrencyUnit(
            code = code,
            symbol = symbol,
            fractionDigits = fractionDigits,
            description = label,
            commodityType = commodityType,
            databaseId = databaseId
        )
    }

    private fun preloadCurrencies() {
        val cache = instances
        val usedCurrencies = mutableSetOf<String>()
        // Ensure home currency is preloaded even if no accounts exist yet
        usedCurrencies.add(homeCurrencyString)

        contentResolver.query(
            TransactionProvider.ACCOUNTS_URI,
            arrayOf(KEY_CURRENCY),
            null,
            null,
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                cursor.getStringOrNull(KEY_CURRENCY)?.let { usedCurrencies.add(it) }
            }
        }

        if (usedCurrencies.isEmpty()) return

        val placeholders = usedCurrencies.joinToString(",") { "?" }
        val selection = "$KEY_CODE IN ($placeholders)"
        val selectionArgs = usedCurrencies.toTypedArray()

        contentResolver.query(
            TransactionProvider.CURRENCIES_URI,
            null,
            selection,
            selectionArgs,
            null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                cursor.toCurrencyUnit().let { unit ->
                    cache[unit.code] = unit
                }
            }
        }
    }

    override val homeCurrencyUnit: CurrencyUnit
        get() = get(homeCurrencyString)

    override fun get(currencyCode: String): CurrencyUnit {
        if (currencyCode == DataBaseAccount.AGGREGATE_HOME_CURRENCY_CODE) return homeCurrencyUnit

        if (!canQueryDatabase) {
            return fallbackCurrencyUnit(currencyCode)
        }

        val cache = instances
        return cache.getOrPut(currencyCode) {
            fetchCurrency(currencyCode)
        }
    }

    override fun getAll(): Flow<List<CurrencyUnit>> = contentResolver.observeQuery(
        TransactionProvider.CURRENCIES_URI,
        null,
        null,
        null,
        "$KEY_USAGES DESC, $KEY_CODE",
        true
    ).mapToList(mapper = { cursor ->
        cursor.toCurrencyUnit()
    })

    private fun fallbackCurrencyUnit(currencyCode: String): CurrencyUnit =
        runCatching { CurrencyUnit(Currency.getInstance(currencyCode)) }
            .getOrElse { CurrencyUnit(currencyCode, currencyCode, 2) }

    private fun fetchCurrency(currencyCode: String): CurrencyUnit =
        contentResolver.query(
            TransactionProvider.CURRENCIES_URI,
            arrayOf(
                KEY_ROWID,
                KEY_CODE,
                KEY_SYMBOL,
                KEY_FRACTION_DIGITS,
                KEY_LABEL,
                KEY_COMMODITY_TYPE
            ),
            "$KEY_CODE = ?",
            arrayOf(currencyCode),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.toCurrencyUnit() else null
        } ?: fallbackCurrencyUnit(currencyCode)

    override fun invalidate(currencyCode: String) {
        instances.remove(currencyCode)
    }

    override fun invalidateHomeCurrency() {
        instances.remove(homeCurrencyString)
        // TODO remove when V1 is sunset
        instances.remove(DataBaseAccount.AGGREGATE_HOME_CURRENCY_CODE)
    }

    override val homeCurrencyString: String
        get() = prefHandler.getString(PrefKey.HOME_CURRENCY, null)
            ?: localCurrency.currencyCode

    override val localCurrency: Currency by lazy {
        Utils.getCountryFromTelephonyManager(application)?.let {
            try {
                getCurrencyForCountry(it)
            } catch (_: Exception) {
                null
            }
        } ?: Utils.getSaveDefault()
    }

    fun getCurrencyForCountry(country: String): Currency =
        if (country.equals("BG", ignoreCase = true)) {
            Currency.getInstance("EUR")
        } else {
            Currency.getInstance(Locale("", country))
        }

    override fun preload() {
        if (prefHandler.isOnboardingCompleted && !application.isMissingSqlCrypt) {
            scope.launch {
                preloadCurrencies()
            }
        }
    }
}
