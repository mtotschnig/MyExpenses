package org.totschnig.myexpenses.viewmodel.data

import android.content.Context
import android.database.Cursor
import android.os.Parcelable
import androidx.compose.runtime.Immutable
import java.time.ZonedDateTime
import kotlin.math.max
import kotlinx.parcelize.Parcelize
import org.totschnig.myexpenses.db2.FLAG_EXPENSE
import org.totschnig.myexpenses.db2.FLAG_INCOME
import org.totschnig.myexpenses.db2.FLAG_NEUTRAL
import org.totschnig.myexpenses.model.CrStatus
import org.totschnig.myexpenses.model.CurrencyContext
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.Grouping
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.model.PreDefinedPaymentMethod.Companion.translateIfPredefined
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.provider.DataBaseAccount
import org.totschnig.myexpenses.provider.DatabaseConstants.DAY
import org.totschnig.myexpenses.provider.DatabaseConstants.IS_SAME_CURRENCY
import org.totschnig.myexpenses.provider.DatabaseConstants.YEAR
import org.totschnig.myexpenses.provider.DatabaseConstants.month
import org.totschnig.myexpenses.provider.DatabaseConstants.week
import org.totschnig.myexpenses.provider.DatabaseConstants.yearOfMonthStart
import org.totschnig.myexpenses.provider.DatabaseConstants.yearOfWeekStart
import org.totschnig.myexpenses.provider.DatabaseConstants.yearOfYearStart
import org.totschnig.myexpenses.provider.DbUtils.typeWithFallBack
import org.totschnig.myexpenses.provider.KEY_ACCOUNTID
import org.totschnig.myexpenses.provider.KEY_ACCOUNT_LABEL
import org.totschnig.myexpenses.provider.KEY_ACCOUNT_TYPE
import org.totschnig.myexpenses.provider.KEY_AMOUNT
import org.totschnig.myexpenses.provider.KEY_ATTACHMENT_COUNT
import org.totschnig.myexpenses.provider.KEY_CATID
import org.totschnig.myexpenses.provider.KEY_COLOR
import org.totschnig.myexpenses.provider.KEY_COMMENT
import org.totschnig.myexpenses.provider.KEY_CR_STATUS
import org.totschnig.myexpenses.provider.KEY_CURRENCY
import org.totschnig.myexpenses.provider.KEY_DATE
import org.totschnig.myexpenses.provider.KEY_DAY
import org.totschnig.myexpenses.provider.KEY_DISPLAY_AMOUNT
import org.totschnig.myexpenses.provider.KEY_ICON
import org.totschnig.myexpenses.provider.KEY_IS_PORTFOLIO
import org.totschnig.myexpenses.provider.KEY_IS_SAME_CURRENCY
import org.totschnig.myexpenses.provider.KEY_METHODID
import org.totschnig.myexpenses.provider.KEY_METHOD_ICON
import org.totschnig.myexpenses.provider.KEY_METHOD_LABEL
import org.totschnig.myexpenses.provider.KEY_MONTH
import org.totschnig.myexpenses.provider.KEY_ORIGINAL_AMOUNT
import org.totschnig.myexpenses.provider.KEY_ORIGINAL_CURRENCY
import org.totschnig.myexpenses.provider.KEY_PARENTID
import org.totschnig.myexpenses.provider.KEY_PATH
import org.totschnig.myexpenses.provider.KEY_PAYEEID
import org.totschnig.myexpenses.provider.KEY_PAYEE_NAME
import org.totschnig.myexpenses.provider.KEY_REFERENCE_NUMBER
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.KEY_SHORT_NAME
import org.totschnig.myexpenses.provider.KEY_STATUS
import org.totschnig.myexpenses.provider.KEY_TAGLIST
import org.totschnig.myexpenses.provider.KEY_TRANSFER_ACCOUNT
import org.totschnig.myexpenses.provider.KEY_TRANSFER_ACCOUNT_LABEL
import org.totschnig.myexpenses.provider.KEY_TRANSFER_PEER
import org.totschnig.myexpenses.provider.KEY_TRANSFER_PEER_IS_ARCHIVED
import org.totschnig.myexpenses.provider.KEY_TRANSFER_PEER_IS_PORTFOLIO
import org.totschnig.myexpenses.provider.KEY_TRANSFER_PEER_PARENT
import org.totschnig.myexpenses.provider.KEY_TYPE
import org.totschnig.myexpenses.provider.KEY_VALUE_DATE
import org.totschnig.myexpenses.provider.KEY_WEEK
import org.totschnig.myexpenses.provider.KEY_YEAR
import org.totschnig.myexpenses.provider.SPLIT_CATID
import org.totschnig.myexpenses.provider.STATUS_ARCHIVE
import org.totschnig.myexpenses.provider.STATUS_NONE
import org.totschnig.myexpenses.provider.TRANSFER_ACCOUNT_LABEL
import org.totschnig.myexpenses.provider.effectiveTypeExpression
import org.totschnig.myexpenses.provider.getBooleanIfExists
import org.totschnig.myexpenses.provider.getInt
import org.totschnig.myexpenses.provider.getIntIfExists
import org.totschnig.myexpenses.provider.getLong
import org.totschnig.myexpenses.provider.getLongIfExists
import org.totschnig.myexpenses.provider.getLongOrNull
import org.totschnig.myexpenses.provider.getString
import org.totschnig.myexpenses.provider.getStringIfExists
import org.totschnig.myexpenses.provider.getStringOrNull
import org.totschnig.myexpenses.provider.splitStringList
import org.totschnig.myexpenses.ui.DisplayParty
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.enumValueOrDefault
import org.totschnig.myexpenses.util.epoch2ZonedDateTime

@Parcelize
@Immutable
data class Transaction2(
    val id: Long,
    val _date: Long,
    val _valueDate: Long = _date,
    val currency: String? = null,
    val amount: Money? = null,
    val displayAmount: Money,
    val originalAmount: Money? = null,
    val parentId: Long? = null,
    val comment: String? = null,
    val catId: Long? = null,
    val categoryPath: String? = null,
    val party: DisplayParty? = null,
    val transferPeer: Long? = null,
    val transferAccount: Long? = null,
    val transferAccountLabel: String? = null,
    val accountId: Long,
    val methodId: Long? = null,
    val methodLabel: String? = null,
    val methodIcon: String? = null,
    val crStatus: CrStatus = CrStatus.UNRECONCILED,
    val referenceNumber: String? = null,
    val color: Int? = null,
    val transferPeerParent: Long? = null,
    val transferPeerIsArchived: Boolean? = null,
    val transferPeerIsPortfolio: Boolean? = null,
    val status: Int = STATUS_NONE,
    val accountLabel: String? = null,
    val accountType: Long?,
    val tagList: List<Tag> = emptyList(),
    val year: Int,
    val month: Int,
    val week: Int,
    val day: Int,
    val icon: String? = null,
    val attachmentCount: Int = 0,
    val type: Byte = FLAG_NEUTRAL,
    val isSameCurrency: Boolean = true,
    val isPortfolio: Boolean = false,
    val headerId: Int = 0,
    val aggregateAmount: Long? = null
) : Parcelable {

    val sumAmount: Long
        get() = aggregateAmount ?: displayAmount.amountMinor

    val isSplit: Boolean
        get() = catId == SPLIT_CATID

    val isTrade: Boolean
        get() = isSplit && isPortfolio

    val isTransfer: Boolean
        get() = transferPeer != null

    val date: ZonedDateTime
        get() = epoch2ZonedDateTime(_date)

    val valueDate: ZonedDateTime
        get() = epoch2ZonedDateTime(_valueDate)

    val isArchive: Boolean
        get() = status == STATUS_ARCHIVE

    val isSplitPart: Boolean
        get() = parentId != null

    /**
     * pair of localized label and icon
     */
    fun getMethodInfo(context: Context): Pair<String, String?>? = methodLabel?.let {
        it.translateIfPredefined(context) to methodIcon
    }

    companion object {

        fun projection(
            isAggregate: Boolean,
            grouping: Grouping,
            prefHandler: PrefHandler,
            extended: Boolean = true
        ) = buildList {
            addAll(
                projection(
                    grouping,
                    extended,
                    prefHandler
                )
            )
            add(KEY_ORIGINAL_CURRENCY)
            add(KEY_ORIGINAL_AMOUNT)
            if (isAggregate && extended) {
                addAll(additionalAggregateColumns)
            }
        }.toTypedArray()

        private fun projection(
            grouping: Grouping,
            extended: Boolean,
            prefHandler: PrefHandler
        ): Array<String> =
            listOf(
                KEY_ROWID,
                KEY_DATE,
                KEY_VALUE_DATE,
                KEY_CURRENCY,
                KEY_AMOUNT,
                KEY_DISPLAY_AMOUNT,
                KEY_COMMENT,
                KEY_CATID,
                KEY_PATH,
                TRANSFER_ACCOUNT_LABEL,
                KEY_PAYEEID,
                KEY_PAYEE_NAME,
                KEY_SHORT_NAME,
                KEY_TRANSFER_PEER,
                KEY_TRANSFER_ACCOUNT,
                KEY_ACCOUNTID,
                KEY_METHODID,
                KEY_METHOD_LABEL,
                KEY_METHOD_ICON,
                KEY_CR_STATUS,
                KEY_REFERENCE_NUMBER,
                KEY_STATUS,
                KEY_TAGLIST,
                KEY_PARENTID,
                when (grouping) {
                    Grouping.MONTH -> yearOfMonthStart
                    Grouping.WEEK -> yearOfWeekStart
                    Grouping.YEAR -> yearOfYearStart
                    else -> YEAR
                } + " AS $KEY_YEAR",
                "$month AS $KEY_MONTH",
                "$week AS $KEY_WEEK",
                "$DAY AS $KEY_DAY",
                KEY_ICON,
                "${effectiveTypeExpression(typeWithFallBack(prefHandler))} AS $KEY_TYPE"
            ).let {
                if (extended) {
                    it + listOf(
                        KEY_TRANSFER_PEER_PARENT,
                        KEY_TRANSFER_PEER_IS_ARCHIVED,
                        KEY_TRANSFER_PEER_IS_PORTFOLIO,
                        KEY_ATTACHMENT_COUNT,
                        "$IS_SAME_CURRENCY AS $KEY_IS_SAME_CURRENCY"
                    )
                } else {
                    it
                }
            }.toTypedArray()

        private val additionalAggregateColumns = listOf(
            KEY_COLOR,
            KEY_ACCOUNT_LABEL,
            KEY_ACCOUNT_TYPE,
            KEY_IS_PORTFOLIO
        )

        fun fromCursor(
            currencyContext: CurrencyContext,
            cursor: Cursor,
            grouping: Grouping,
            tags: Map<String, Pair<String, Int?>>,
            accountLabel: String? = null,
            accountCurrency: CurrencyUnit? = null
        ): Transaction2 {
            val currency = cursor.getString(KEY_CURRENCY)
            val amountRaw = cursor.getLong(KEY_DISPLAY_AMOUNT)
            val typeRaw = amountRaw > 0
            val currencyUnit = currencyContext[currency]
            val displayAmount = Money(accountCurrency ?: currencyUnit, amountRaw)
            val transferPeer = cursor.getLongOrNull(KEY_TRANSFER_PEER)

            return Transaction2(
                id = cursor.getLongOrNull(KEY_ROWID) ?: 0,
                currency = currency,
                amount = if (accountCurrency != null && currencyUnit.code != accountCurrency.code) {
                    Money(
                        currencyUnit,
                        cursor.getLong(KEY_AMOUNT)
                    )
                } else {
                    null
                },
                displayAmount = displayAmount,
                parentId = cursor.getLongOrNull(KEY_PARENTID),
                _date = cursor.getLong(KEY_DATE),
                _valueDate = cursor.getLong(KEY_VALUE_DATE),
                comment = cursor.getStringOrNull(KEY_COMMENT),
                catId = cursor.getLongOrNull(KEY_CATID),
                party = DisplayParty.fromCursor(cursor),
                methodLabel = cursor.getStringOrNull(KEY_METHOD_LABEL),
                methodIcon = cursor.getStringIfExists(KEY_METHOD_ICON),
                categoryPath = cursor.getStringOrNull(KEY_PATH, allowEmpty = true),
                transferPeer = transferPeer,
                transferAccount = cursor.getLongOrNull(KEY_TRANSFER_ACCOUNT),
                transferAccountLabel = cursor.getStringOrNull(KEY_TRANSFER_ACCOUNT_LABEL),
                accountId = cursor.getLong(KEY_ACCOUNTID),
                methodId = cursor.getLongOrNull(KEY_METHODID),
                crStatus = enumValueOrDefault(
                    cursor.getString(KEY_CR_STATUS),
                    CrStatus.UNRECONCILED
                ),
                referenceNumber = cursor.getStringOrNull(KEY_REFERENCE_NUMBER),
                accountLabel = cursor.getStringIfExists(KEY_ACCOUNT_LABEL) ?: accountLabel,
                accountType = cursor.getLongIfExists(KEY_ACCOUNT_TYPE),
                transferPeerParent = cursor.getLongIfExists(KEY_TRANSFER_PEER_PARENT),
                transferPeerIsArchived = cursor.getBooleanIfExists(KEY_TRANSFER_PEER_IS_ARCHIVED),
                transferPeerIsPortfolio = cursor.getBooleanIfExists(KEY_TRANSFER_PEER_IS_PORTFOLIO),
                tagList = cursor.splitStringList(KEY_TAGLIST).mapNotNull { id ->
                    tags[id]?.let { Tag(id.toLong(), it.first, it.second) }
                },
                color = cursor.getIntIfExists(KEY_COLOR),
                status = cursor.getInt(KEY_STATUS),
                year = cursor.getInt(KEY_YEAR),
                month = cursor.getInt(KEY_MONTH),
                week = cursor.getInt(KEY_WEEK),
                day = cursor.getInt(KEY_DAY),
                icon = cursor.getStringIfExists(KEY_ICON),
                attachmentCount = cursor.getIntIfExists(KEY_ATTACHMENT_COUNT) ?: 0,
                type = cursor.getIntIfExists(KEY_TYPE)?.toByte()
                    ?: if (typeRaw) FLAG_INCOME else FLAG_EXPENSE,
                isSameCurrency = cursor.getBooleanIfExists(KEY_IS_SAME_CURRENCY) != false,
                originalAmount = cursor.getStringIfExists(KEY_ORIGINAL_CURRENCY)?.let { currency ->
                    // for historical reasons, original amount is stored unsigned in DB, we convert it
                    // with the sign stored for amount
                    val originalAmountRaw = cursor.getLong(KEY_ORIGINAL_AMOUNT).let {
                        if (typeRaw) it else -it
                    }
                    Money(currencyContext[currency], originalAmountRaw)
                },
                isPortfolio = cursor.getBooleanIfExists(KEY_IS_PORTFOLIO) ?: false
            ).let {
                it.copy(headerId = grouping.calculateGroupId(it))
            }
        }
    }
}

fun Iterable<Transaction2>.mergeTransfers(
    account: DataBaseAccount,
    homeCurrency: String
): List<Transaction2> {
    require(account.isAggregate)
    return groupBy { max(it.id, it.transferPeer ?: 0) }
        .map { (_, list) ->
            if (list.size == 1) {
                list.first()
            } else {
                list.pickForMerge(account, homeCurrency)
            }
        }
}

fun List<Transaction2>.pickForMerge(
    account: DataBaseAccount,
    homeCurrency: String
): Transaction2 {
    require(account.isAggregate)
    return if (size != 2) {
        CrashHandler.report(IllegalArgumentException("expected 2 sides of transfer"))
        first()
    } else {
        val candidate = if (!account.isHomeAggregate) {
            first()
        } else {
            firstOrNull { it.currency == homeCurrency } ?: first()
        }
        candidate.copy(
            type = FLAG_NEUTRAL,
            aggregateAmount = sumOf { it.displayAmount.amountMinor }
        )
    }
}
