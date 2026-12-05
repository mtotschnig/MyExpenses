package org.totschnig.myexpenses.viewmodel

import android.app.Application
import android.os.Bundle
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.cash.copper.flow.mapToList
import app.cash.copper.flow.observeQuery
import java.util.NavigableMap
import java.util.TreeMap
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.totschnig.myexpenses.db2.AccountOpeningInfo
import org.totschnig.myexpenses.db2.loadOpeningBalancesPerAccountV1
import org.totschnig.myexpenses.db2.loadOpeningBalancesPerAccountV2
import org.totschnig.myexpenses.model.AccountGrouping
import org.totschnig.myexpenses.model.Grouping
import org.totschnig.myexpenses.model.KEY_ACCOUNT_GROUPING
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.provider.DataBaseAccount
import org.totschnig.myexpenses.provider.KEY_ACCOUNTID
import org.totschnig.myexpenses.provider.KEY_COMMODITY
import org.totschnig.myexpenses.provider.KEY_CURRENCY
import org.totschnig.myexpenses.provider.KEY_DATE
import org.totschnig.myexpenses.provider.KEY_GROUPING
import org.totschnig.myexpenses.provider.KEY_VALUE
import org.totschnig.myexpenses.provider.TransactionProvider
import org.totschnig.myexpenses.util.enumValueOrDefault

data class HistoryData(
    val account: Account,
    val grouping: Grouping,
    val openingBalances: Map<Long, AccountOpeningInfo>,
    val priceHistories: Map<String, NavigableMap<String, Double>>
)

class HistoryViewModel(application: Application, val savedStateHandle: SavedStateHandle) :
    ContentResolvingAndroidViewModel(application) {
    private val accountId by lazy { savedStateHandle.get<Long>(KEY_ACCOUNTID) }
    private val defaultGrouping: Grouping by lazy {
        savedStateHandle.get<Grouping>(KEY_GROUPING)
            .takeIf { it != Grouping.NONE }
            ?: Grouping.MONTH
    }
    private val groupingPrefKey = stringPreferencesKey("historyGrouping_$accountId")

    val grouping by lazy {
        dataStore.data.map {
            enumValueOrDefault(it[groupingPrefKey], defaultGrouping)
        }.stateIn(viewModelScope, SharingStarted.Lazily, defaultGrouping)
    }

    fun accountInfo(extras: Bundle) = combine(
        account(extras),
        grouping,
        openingBalances(extras),
        priceHistories(extras)
    ) { account, grouping, openingBalances, priceHistories ->
        HistoryData(account, grouping, openingBalances, priceHistories)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun priceHistories(extras: Bundle): Flow<Map<String, NavigableMap<String, Double>>> {
        val homeCurrency = currencyContext.homeCurrencyString
        return openingBalances(extras).flatMapLatest { balances ->
            val dynamicCurrencies = balances.values
                .filter { it.dynamic }
                .map { it.currency }
                .toSet()

            if (dynamicCurrencies.isEmpty()) {
                flowOf(emptyMap())
            } else {
                val flows = dynamicCurrencies.map { currency ->
                    val uri = TransactionProvider.PRICES_URI.buildUpon()
                        .appendQueryParameter(KEY_COMMODITY, currency)
                        .appendQueryParameter(KEY_CURRENCY, homeCurrency)
                        .build()
                    contentResolver.observeQuery(
                        uri,
                        projection = arrayOf(KEY_DATE, KEY_VALUE),
                        sortOrder = "$KEY_DATE ASC"
                    ).mapToList { cursor ->
                        cursor.getString(0) to cursor.getDouble(1)
                    }.map { list ->
                        val treeMap = TreeMap<String, Double>()
                        for ((date, value) in list) {
                            if (date != null) {
                                treeMap[date] = value
                            }
                        }
                        currency to (treeMap as NavigableMap<String, Double>)
                    }
                }
                combine(flows) { array -> array.toMap() }
            }
        }
    }

    fun openingBalances(extras: Bundle): Flow<Map<Long, AccountOpeningInfo>> {
        val accountId = extras.getLong(KEY_ACCOUNTID)
        return when {
            DataBaseAccount.isHomeAggregate(
                accountId
            ) -> repository.loadOpeningBalancesPerAccountV1(
                accountId
            )

            accountId == 0L && extras.containsKey(KEY_ACCOUNT_GROUPING) && extras.getString(
                KEY_ACCOUNT_GROUPING
            ) != AccountGrouping.CURRENCY.name ->
                repository.loadOpeningBalancesPerAccountV2(extras)

            else -> account(extras).map {
                mapOf(
                    it.id to
                        AccountOpeningInfo(
                            it.currency,
                            it.openingBalance,
                            // single account is shown in account currency, no conversion needed
                            false,
                            1.0
                        )
                )
            }
        }
    }

    fun persistGrouping(grouping: Grouping) {
        viewModelScope.launch {
            dataStore.edit { preference ->
                preference[groupingPrefKey] = grouping.name
            }
        }
    }
}
