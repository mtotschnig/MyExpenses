package org.totschnig.myexpenses.model

import java.util.Currency
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

interface CurrencyContext {
    operator fun get(currencyCode: String): CurrencyUnit

    fun getAll(): Flow<List<CurrencyUnit>>

    fun invalidateHomeCurrency()

    fun invalidate(currencyCode: String)

    fun preload()

    val isDatabaseOpened: StateFlow<Boolean>
        get() = DEFAULT_DATABASE_OPENED

    fun onDatabaseOpened() {}

    fun onDatabaseClosed() {}

    val homeCurrencyString: String
    val homeCurrencyUnit: CurrencyUnit
        get() = this[homeCurrencyString]
    val localCurrency: Currency

    companion object {
        private val DEFAULT_DATABASE_OPENED = MutableStateFlow(false)
    }
}
