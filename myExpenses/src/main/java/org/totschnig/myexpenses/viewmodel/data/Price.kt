package org.totschnig.myexpenses.viewmodel.data

import java.math.BigDecimal
import java.time.LocalDate
import org.totschnig.myexpenses.retrofit.ExchangeRateSource

data class Price(val date: LocalDate, val source: ExchangeRateSource, val value: BigDecimal)

data class FullPrice(
    val date: LocalDate,
    val source: ExchangeRateSource,
    val value: Double,
    val currency: String,
    val commodity: String
)

data class CurrencyPair(
    val commodity: String,
    val currency: String
)

data class DatedPrice(
    val date: LocalDate,
    val value: Double
)
