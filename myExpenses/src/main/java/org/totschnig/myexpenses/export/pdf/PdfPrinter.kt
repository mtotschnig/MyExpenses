package org.totschnig.myexpenses.export.pdf

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import androidx.documentfile.provider.DocumentFile
import java.io.IOException
import java.text.DateFormat
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.db2.FLAG_EXPENSE
import org.totschnig.myexpenses.db2.FLAG_INCOME
import org.totschnig.myexpenses.db2.FLAG_NEUTRAL
import org.totschnig.myexpenses.db2.FLAG_TRANSFER
import org.totschnig.myexpenses.db2.tagMap
import org.totschnig.myexpenses.exception.NothingToPrintException
import org.totschnig.myexpenses.export.createFileFailure
import org.totschnig.myexpenses.model.CrStatus
import org.totschnig.myexpenses.model.CurrencyContext
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.Grouping
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.preference.ColorSource
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.preference.printLayout
import org.totschnig.myexpenses.preference.printLayoutColumnWidths
import org.totschnig.myexpenses.provider.KEY_AMOUNT
import org.totschnig.myexpenses.provider.KEY_PARENTID
import org.totschnig.myexpenses.provider.SPLIT_CATID
import org.totschnig.myexpenses.provider.asSequence
import org.totschnig.myexpenses.provider.filter.Criterion
import org.totschnig.myexpenses.util.AppDirHelper.timeStampedFile
import org.totschnig.myexpenses.util.ICurrencyFormatter
import org.totschnig.myexpenses.util.Utils
import org.totschnig.myexpenses.util.convAmount
import org.totschnig.myexpenses.util.formatMoney
import org.totschnig.myexpenses.util.io.displayName
import org.totschnig.myexpenses.util.ui.dateTimeFormatterLegacy
import org.totschnig.myexpenses.viewmodel.Account
import org.totschnig.myexpenses.viewmodel.Amount
import org.totschnig.myexpenses.viewmodel.Category
import org.totschnig.myexpenses.viewmodel.CombinedField
import org.totschnig.myexpenses.viewmodel.Date
import org.totschnig.myexpenses.viewmodel.Field
import org.totschnig.myexpenses.viewmodel.Notes
import org.totschnig.myexpenses.viewmodel.OriginalAmount
import org.totschnig.myexpenses.viewmodel.Payee
import org.totschnig.myexpenses.viewmodel.PrintLayoutConfigurationViewModel.Companion.asColumns
import org.totschnig.myexpenses.viewmodel.ReferenceNumber
import org.totschnig.myexpenses.viewmodel.Tags
import org.totschnig.myexpenses.viewmodel.data.DateInfo
import org.totschnig.myexpenses.viewmodel.data.HeaderData
import org.totschnig.myexpenses.viewmodel.data.HeaderRow
import org.totschnig.myexpenses.viewmodel.data.PageAccount
import org.totschnig.myexpenses.viewmodel.data.Transaction2
import org.totschnig.myexpenses.viewmodel.data.getIndicatorPrefixForLabel
import org.totschnig.myexpenses.viewmodel.data.mergeTransfers

private const val CELL_PADDING_PT = 5f
private const val HEADER_LINE_SPACING_PT = 4f
private const val HEADER_BOTTOM_SPACING_PT = 12f
private const val GROUP_HEADER_SPACING_PT = 4f
private const val GROUP_BOX_PADDING_PT = 8f
private const val TABLE_SPACING_PT = 8f
private const val SUMMARY_COLUMN_COUNT = 3

private fun resolveColumns(
    columnsPreference: List<List<Field>>,
    columnWidthsPreference: List<Int>,
    includeDate: Boolean
): Pair<List<List<Field>>, List<Int>> {
    if (includeDate) return columnsPreference to columnWidthsPreference
    val finalColumns = mutableListOf<List<Field>>()
    val finalWidths = mutableListOf<Int>()
    columnsPreference.map { column ->
        column.filter { it != Date }
    }.forEachIndexed { index, list ->
        if (list.isNotEmpty()) {
            finalColumns.add(list)
            finalWidths.add(columnWidthsPreference[index])
        }
    }
    return finalColumns to finalWidths
}

private fun columnAlignment(fields: List<Field>): PdfAlign =
    if (fields.all { it is Amount || it is OriginalAmount }) PdfAlign.END else PdfAlign.START

private fun sideBorders(index: Int, lastIndex: Int, isRtl: Boolean, top: Boolean): PdfBorders {
    val hasSide = index != lastIndex
    return PdfBorders(top = top, left = hasSide && isRtl, right = hasSide && !isRtl)
}

private fun Byte.asPdfTextStyle(isSplitPart: Boolean) = when (this) {
    FLAG_INCOME -> if (isSplitPart) PdfTextStyle.INCOME_SMALL else PdfTextStyle.INCOME
    FLAG_EXPENSE -> if (isSplitPart) PdfTextStyle.EXPENSE_SMALL else PdfTextStyle.EXPENSE
    FLAG_TRANSFER -> if (isSplitPart) PdfTextStyle.TRANSFER_SMALL else PdfTextStyle.TRANSFER
    else -> if (isSplitPart) PdfTextStyle.SMALL else PdfTextStyle.NORMAL
}

private class PrintContext(
    val context: Context,
    val account: PageAccount,
    val filter: Criterion?,
    val currencyUnit: CurrencyUnit,
    val currencyFormatter: ICurrencyFormatter,
    val currencyContext: CurrencyContext,
    val columns: List<List<Field>>,
    val columnWeights: FloatArray,
    val colorSource: ColorSource,
    val itemDateFormat: DateFormat?,
    val splitCursor: (Long) -> Cursor
) {
    fun buildBalanceSubtitle(): CharSequence = buildStyledText {
        append(context.getString(R.string.current_balance) + " : ", PdfTextStyle.BOLD)
        append(
            currencyFormatter.formatMoney(Money(currencyUnit, account.currentBalance)),
            when (account.currentBalance.sign) {
                1 -> PdfTextStyle.INCOME_BOLD
                -1 -> PdfTextStyle.EXPENSE_BOLD
                else -> PdfTextStyle.BOLD
            }
        )
    }

    fun queryHeaderRowMap(): Map<Int, HeaderRow> {
        val (builder, selection, selectionArgs) = account.groupingQuery(filter)
        return context.contentResolver.query(
            builder.build(),
            null,
            selection,
            selectionArgs,
            null
        )!!.use {
            HeaderData.fromSequence(
                account.openingBalance,
                account.grouping,
                currencyUnit,
                it.asSequence
            )
        }
    }

    fun buildHeaderCells(isRtl: Boolean): List<PdfCell> {
        val extra = Bundle(1).apply {
            putBoolean(Date.KEY_IS_TIME_FIELD, account.grouping == Grouping.DAY)
        }
        return columns.mapIndexed { index, fields ->
            PdfCell(
                items = fields.map { it.toString(context, extra) to PdfTextStyle.BOLD },
                align = columnAlignment(fields),
                padding = PdfPadding.all(CELL_PADDING_PT),
                borders = sideBorders(index, columns.lastIndex, isRtl, top = false)
            )
        }
    }

    fun buildTransactionCells(
        isRtl: Boolean,
        transaction: Transaction2,
        isSplitPart: Boolean,
        paddingTop: Float = CELL_PADDING_PT,
        paddingBottom: Float = CELL_PADDING_PT
    ): List<PdfCell> = columns.mapIndexed { index, fields ->
        val finalFields = if (isSplitPart) fields.filter { it != Payee } else fields
        val items = finalFields.flatMap { field ->
            val style = styleForField(transaction, field, isSplitPart)
            formatField(transaction, field).map { it to style }
        }
        PdfCell(
            items = items,
            align = columnAlignment(finalFields),
            padding = PdfPadding(
                top = paddingTop,
                bottom = paddingBottom,
                start = CELL_PADDING_PT,
                end = CELL_PADDING_PT
            ),
            borders = sideBorders(index, columns.lastIndex, isRtl, top = !isSplitPart)
        )
    }

    fun buildGroupSummaryRows(headerRow: HeaderRow): List<List<PdfCell>> {
        val cellPad = PdfPadding.all(CELL_PADDING_PT)
        val amountMinor = headerRow.delta.amountMinor
        val formattedDelta = String.format(
            Locale.getDefault(),
            "%s %s",
            if (amountMinor.sign > -1) "+" else "-",
            currencyFormatter.convAmount(abs(amountMinor), currencyUnit)
        )
        val topRow = if (filter == null) {
            listOf(
                PdfCell.text(
                    text = "${context.getString(R.string.at_start)}: " +
                        currencyFormatter.formatMoney(headerRow.previousBalance),
                    align = PdfAlign.START,
                    padding = cellPad
                ),
                PdfCell.text(
                    text = "Δ: $formattedDelta",
                    align = PdfAlign.CENTER,
                    padding = cellPad
                ),
                PdfCell.text(
                    text = "${context.getString(R.string.at_end)}: " +
                        currencyFormatter.formatMoney(headerRow.interimBalance),
                    align = PdfAlign.END,
                    padding = cellPad
                )
            )
        } else {
            listOf(
                PdfCell.text(
                    text = "Δ: $formattedDelta",
                    align = PdfAlign.CENTER,
                    colSpan = SUMMARY_COLUMN_COUNT,
                    padding = cellPad
                )
            )
        }
        val bottomRow = listOf(
            PdfCell.text(
                text = buildGroupTotalsLine(headerRow),
                align = PdfAlign.CENTER,
                colSpan = SUMMARY_COLUMN_COUNT,
                padding = cellPad
            )
        )
        return listOf(topRow, bottomRow)
    }

    private fun buildGroupTotalsLine(headerRow: HeaderRow): CharSequence = buildStyledText {
        append(
            "${context.getString(R.string.sum_income)}: + " +
                currencyFormatter.formatMoney(headerRow.incomeSum),
            PdfTextStyle.INCOME
        )
        append(" | ")
        append(
            "${context.getString(R.string.sum_expenses)}: - " +
                currencyFormatter.formatMoney(headerRow.expenseSum.absolute()),
            PdfTextStyle.EXPENSE
        )
        append(" | ")
        val transferSign = when (headerRow.transferSum.amountMinor.sign) {
            1 -> "+ "
            -1 -> "- "
            else -> ""
        }
        append(
            "${context.getString(R.string.sum_transfer)}: $transferSign" +
                currencyFormatter.formatMoney(headerRow.transferSum.absolute()),
            PdfTextStyle.TRANSFER
        )
    }

    private fun styleForField(
        transaction: Transaction2,
        field: Field,
        isSplitPart: Boolean
    ): PdfTextStyle = when (field) {
        is Amount, OriginalAmount -> {
            if (account.id >= 0 || !transaction.isSameCurrency) {
                (
                    colorSource.transformType(transaction.type)
                        ?: when (transaction.displayAmount.amountMinor.sign) {
                            1 -> FLAG_INCOME
                            -1 -> FLAG_EXPENSE
                            else -> FLAG_NEUTRAL
                        }
                    ).asPdfTextStyle(isSplitPart)
            } else {
                PdfTextStyle.NORMAL
            }
        }

        else -> if (isSplitPart) PdfTextStyle.SMALL else PdfTextStyle.NORMAL
    }

    private fun formatMoneyForType(money: Money, type: Byte): String =
        currencyFormatter.formatMoney(if (type == FLAG_NEUTRAL) money.absolute() else money)

    private fun formatAmountField(transaction: Transaction2): List<String> = listOfNotNull(
        transaction.amount.takeIf { account.isHomeAggregate }?.let {
            formatMoneyForType(it, transaction.type)
        },
        formatMoneyForType(transaction.displayAmount, transaction.type)
    )

    private fun formatAccountField(transaction: Transaction2): List<String> = listOf(
        buildString {
            if (account.id < 0 && !transaction.isSplitPart) {
                append(transaction.accountLabel)
            }
            if (transaction.transferPeer != null) {
                if (isNotEmpty()) append(" ")
                append(
                    getIndicatorPrefixForLabel(transaction.displayAmount.amountMinor) +
                        transaction.transferAccountLabel
                )
            }
        }
    )

    private fun formatField(transaction: Transaction2, field: Field): List<String> = when (field) {
        is CombinedField -> listOf(
            field.fields.flatMap { formatField(transaction, it) }.joinToString(" / ")
        )

        Amount -> formatAmountField(transaction)

        OriginalAmount -> listOfNotNull(
            transaction.originalAmount?.let { formatMoneyForType(it, transaction.type) }
        )

        Category -> listOfNotNull(transaction.categoryPath)

        Date -> listOfNotNull(
            itemDateFormat.takeUnless { transaction.isSplitPart }?.let {
                Utils.convDateTime(transaction._date, it)
            }
        )

        Notes -> listOfNotNull(transaction.comment)

        Payee -> listOfNotNull(transaction.party?.displayName)

        Tags -> listOf(transaction.tagList.joinToString { it.label })

        ReferenceNumber -> listOfNotNull(transaction.referenceNumber)

        Account -> formatAccountField(transaction)
    }.filter { it.isNotEmpty() }
}

class PdfPrinter @Inject constructor(
    private val currencyFormatter: ICurrencyFormatter,
    private val currencyContext: CurrencyContext,
    private val prefHandler: PrefHandler
) {

    enum class HorizontalPosition {
        LEFT,
        CENTER,
        RIGHT
    }

    enum class VerticalPosition {
        TOP,
        BOTTOM
    }

    @Throws(IOException::class)
    fun print(
        context: Context,
        account: PageAccount,
        destDir: DocumentFile,
        filter: Criterion?,
        colorSource: ColorSource
    ): Pair<Uri, String> {
        val fileName = account.label.replace("\\W".toRegex(), "")

        val uri = account.uriForTransactionList(shortenComment = false, extended = true)
        val projection = Transaction2.projection(account.isAggregate, account.grouping, prefHandler)
        val printContext =
            createPrintContext(context, account, filter, colorSource, uri, projection)

        var selection = "$KEY_PARENTID is null"
        val selectionArgs = if (filter != null) {
            selection += " AND " + filter.getSelectionForParents()
            filter.getSelectionArgs(false)
        } else {
            emptyArray()
        }
        val sortBy = if (KEY_AMOUNT == account.sortBy) "abs($KEY_AMOUNT)" else account.sortBy

        context.contentResolver.query(
            uri,
            projection,
            selection,
            selectionArgs,
            "$sortBy ${account.sortDirection}"
        )!!.use { cursor ->
            if (cursor.count == 0) {
                throw NothingToPrintException(
                    context.getString(
                        if (filter != null) R.string.no_matches_found else R.string.no_expenses
                    )
                )
            }
            val outputFile = timeStampedFile(destDir, fileName, "application/pdf", "pdf")
                ?: throw createFileFailure(context, destDir, fileName)
            val locale = context.resources.configuration.locales[0] ?: Locale.getDefault()
            NativePdfWriter.fromPreferences(context, prefHandler, locale).use { writer ->
                addHeader(
                    writer = writer,
                    title = account.label,
                    subTitle = printContext.buildBalanceSubtitle(),
                    filterSummary = filter?.prettyPrint(context)
                )
                addTransactionList(writer, cursor, printContext)
                context.contentResolver.openOutputStream(outputFile.uri)!!.use { out ->
                    writer.writeTo(out)
                }
            }
            return outputFile.uri to outputFile.displayName
        }
    }

    private fun createPrintContext(
        context: Context,
        account: PageAccount,
        filter: Criterion?,
        colorSource: ColorSource,
        uri: Uri,
        projection: Array<String>
    ): PrintContext {
        val itemDateFormat = dateTimeFormatterLegacy(account, prefHandler, context)?.first
        val (columns, columnWidths) = resolveColumns(
            prefHandler.printLayout.asColumns(),
            prefHandler.printLayoutColumnWidths,
            itemDateFormat != null
        )
        if (columns.count { it.isNotEmpty() } == 0) {
            error(context.getString(R.string.print_configuration_empty))
        }
        return PrintContext(
            context = context,
            account = account,
            filter = filter,
            currencyUnit = currencyContext[account.currency],
            currencyFormatter = currencyFormatter,
            currencyContext = currencyContext,
            columns = columns,
            columnWeights = columnWidths.map { it.toFloat() }.toFloatArray(),
            colorSource = colorSource,
            itemDateFormat = itemDateFormat
        ) { parentId ->
            context.contentResolver.query(
                uri,
                projection,
                "$KEY_PARENTID = ?",
                arrayOf(parentId.toString()),
                null
            )!!
        }
    }

    private fun addHeader(
        writer: NativePdfWriter,
        title: String,
        subTitle: CharSequence,
        filterSummary: String?
    ) {
        writer.addParagraph(title, PdfTextStyle.TITLE, spacingAfter = HEADER_LINE_SPACING_PT)
        writer.addParagraph(
            text = subTitle,
            style = PdfTextStyle.NORMAL,
            spacingAfter = if (filterSummary == null) {
                HEADER_BOTTOM_SPACING_PT
            } else {
                HEADER_LINE_SPACING_PT
            }
        )
        filterSummary?.let {
            writer.addParagraph(it, PdfTextStyle.BOLD, spacingAfter = HEADER_BOTTOM_SPACING_PT)
        }
    }

    private fun addTransactionList(
        writer: NativePdfWriter,
        transactionCursor: Cursor,
        ctx: PrintContext
    ) {
        val headerRowMap = ctx.queryHeaderRowMap()
        val tagMap = ctx.context.contentResolver.tagMap
        val dateInfo = runBlocking { DateInfo.observe(ctx.context.contentResolver).first() }
        val headerCells = ctx.buildHeaderCells(writer.isRtl)
        val transactions = transactionCursor.asSequence.map {
            Transaction2.fromCursor(
                currencyContext = ctx.currencyContext,
                cursor = it,
                tags = tagMap,
                accountCurrency = ctx.account.currencyUnit,
                grouping = ctx.account.grouping
            )
        }.asIterable().let {
            if (ctx.account.isAggregate) {
                it.mergeTransfers(ctx.account, ctx.currencyContext.homeCurrencyString)
            } else {
                it
            }
        }

        val iterator = transactions.iterator()
        var nextTx: Transaction2? = if (iterator.hasNext()) iterator.next() else null
        while (nextTx != null) {
            val groupId = ctx.account.grouping.calculateGroupId(nextTx)
            addGroupHeaderAndSummary(writer, ctx, nextTx, headerRowMap[groupId]!!, dateInfo)

            writer.table(
                weights = ctx.columnWeights,
                header = headerCells,
                spacingBefore = TABLE_SPACING_PT,
                spacingAfter = TABLE_SPACING_PT
            ) {
                while (nextTx?.let { ctx.account.grouping.calculateGroupId(it) == groupId } ==
                    true
                ) {
                    val tx = nextTx!!
                    nextTx = if (iterator.hasNext()) iterator.next() else null
                    row(
                        cells = ctx.buildTransactionCells(writer.isRtl, tx, isSplitPart = false),
                        strikeThrough = tx.crStatus == CrStatus.VOID
                    )
                    if (SPLIT_CATID == tx.catId) {
                        appendSplitParts(this, writer, ctx, tx.id, tagMap)
                    }
                }
            }
        }
    }

    private fun appendSplitParts(
        scope: NativePdfWriter.TableScope,
        writer: NativePdfWriter,
        ctx: PrintContext,
        parentId: Long,
        tagMap: Map<String, Pair<String, Int?>>
    ) {
        ctx.splitCursor(parentId).use { cursor ->
            val splits = cursor.asSequence.map {
                Transaction2.fromCursor(
                    currencyContext = ctx.currencyContext,
                    cursor = it,
                    tags = tagMap,
                    accountCurrency = ctx.account.currencyUnit,
                    grouping = ctx.account.grouping
                )
            }.toList()
            splits.forEachIndexed { index, split ->
                scope.row(
                    cells = ctx.buildTransactionCells(
                        isRtl = writer.isRtl,
                        transaction = split,
                        isSplitPart = true,
                        paddingTop = 0f,
                        paddingBottom = if (index == splits.lastIndex) CELL_PADDING_PT else 0f
                    ),
                    strikeThrough = split.crStatus == CrStatus.VOID
                )
            }
        }
    }

    private fun addGroupHeaderAndSummary(
        writer: NativePdfWriter,
        ctx: PrintContext,
        firstTx: Transaction2,
        headerRow: HeaderRow,
        dateInfo: DateInfo
    ) {
        if (ctx.account.grouping != Grouping.NONE) {
            val title = ctx.account.grouping.getDisplayTitle(
                ctx = ctx.context,
                groupYear = firstTx.year,
                groupSecond = headerRow.second,
                dateInfo = dateInfo,
                weekStart = headerRow.weekStart,
                weekRangeOnly = true,
                relativeDay = false
            )
            writer.addParagraph(
                text = title,
                style = PdfTextStyle.HEADER,
                spacingBefore = GROUP_HEADER_SPACING_PT,
                spacingAfter = GROUP_HEADER_SPACING_PT
            )
        }
        writer.boxedTable(
            weights = FloatArray(SUMMARY_COLUMN_COUNT) { 1f },
            rows = ctx.buildGroupSummaryRows(headerRow),
            paddingPt = GROUP_BOX_PADDING_PT
        )
    }

    companion object {
        private val LETTER_COUNTRIES = setOf(
            "ph", "us", "bz", "ca", "pr", "cl", "co", "cr", "gt", "mx", "ni", "pa", "sv", "ve"
        )

        fun defaultPaperSize(context: Context) =
            if (Utils.getCountryFromTelephonyManager(context) in LETTER_COUNTRIES) {
                "LETTER"
            } else {
                "A4"
            }
    }
}
