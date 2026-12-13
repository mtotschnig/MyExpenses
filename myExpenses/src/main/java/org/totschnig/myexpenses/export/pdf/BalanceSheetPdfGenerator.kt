package org.totschnig.myexpenses.export.pdf

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.export.createFileFailure
import org.totschnig.myexpenses.model.CurrencyContext
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.util.AppDirHelper.timeStampedFile
import org.totschnig.myexpenses.util.ICurrencyFormatter
import org.totschnig.myexpenses.util.formatMoney
import org.totschnig.myexpenses.util.io.displayName
import org.totschnig.myexpenses.viewmodel.data.BalanceData
import org.totschnig.myexpenses.viewmodel.data.BalanceSection

private const val LABEL_COLUMN_WEIGHT = 3f
private const val AMOUNT_COLUMN_WEIGHT = 1f
private const val CHAPTER_PADDING_PT = 10f
private const val ACCOUNT_PADDING_PT = 4f
private const val COMPACT_PADDING_PT = 1f

class BalanceSheetPdfGenerator @Inject constructor(
    private val currencyFormatter: ICurrencyFormatter,
    private val currencyContext: CurrencyContext,
    private val prefHandler: PrefHandler
) {

    private data class LineStyle(
        val labelStyle: PdfTextStyle = PdfTextStyle.BALANCE_CHAPTER,
        val expenseStyle: PdfTextStyle = PdfTextStyle.EXPENSE_BOLD,
        val incomeStyle: PdfTextStyle = PdfTextStyle.INCOME_BOLD,
        val padding: PdfPadding = PdfPadding(top = CHAPTER_PADDING_PT, bottom = CHAPTER_PADDING_PT)
    )

    fun generatePdf(
        context: Context,
        destDir: DocumentFile,
        data: BalanceData,
        debts: Long,
        date: LocalDate
    ): Pair<Uri, String> {
        val fileName = "BalanceSheet"
        val outputFile = timeStampedFile(
            destDir,
            fileName,
            "application/pdf",
            "pdf"
        ) ?: throw createFileFailure(context, destDir, fileName)

        val (assets, totalAssets, liabilities, totalLiabilities) = data
        val homeCurrencyUnit = currencyContext.homeCurrencyUnit
        val locale = context.resources.configuration.locales[0] ?: Locale.getDefault()

        NativePdfWriter.fromPreferences(context, prefHandler, locale).use { writer ->
            addTitleAndDate(context, writer, date, locale)
            writer.table(weights = floatArrayOf(LABEL_COLUMN_WEIGHT, AMOUNT_COLUMN_WEIGHT)) {
                addLine(
                    label = context.getString(R.string.balance_sheet_section_assets),
                    amount = totalAssets,
                    currency = homeCurrencyUnit
                )
                assets.forEach { addAccountTypeSectionToPdf(context, it, homeCurrencyUnit) }
                divider()

                addLine(
                    label = context.getString(R.string.balance_sheet_section_liabilities),
                    amount = totalLiabilities,
                    currency = homeCurrencyUnit
                )
                liabilities.forEach { addAccountTypeSectionToPdf(context, it, homeCurrencyUnit) }
                divider()

                val bottomZeroStyle = LineStyle(
                    padding = PdfPadding(top = CHAPTER_PADDING_PT, bottom = 0f)
                )
                if (debts != 0L) {
                    addLine(
                        label = context.getString(R.string.debts),
                        amount = debts,
                        currency = homeCurrencyUnit,
                        isAbsolute = false,
                        style = bottomZeroStyle
                    )
                    divider()
                }
                addLine(
                    label = context.getString(R.string.balance_sheet_net_worth),
                    amount = totalAssets + totalLiabilities + debts,
                    currency = homeCurrencyUnit,
                    isAbsolute = false,
                    style = bottomZeroStyle
                )
            }

            context.contentResolver.openOutputStream(outputFile.uri)!!.use { out ->
                writer.writeTo(out)
            }
        }
        return outputFile.uri to outputFile.displayName
    }

    private fun addTitleAndDate(
        context: Context,
        writer: NativePdfWriter,
        date: LocalDate,
        locale: Locale
    ) {
        writer.addParagraph(
            text = context.getString(R.string.balance_sheet),
            style = PdfTextStyle.TITLE,
            align = PdfAlign.CENTER
        )
        val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)
        writer.addParagraph(
            text = date.format(formatter),
            style = PdfTextStyle.NORMAL,
            align = PdfAlign.CENTER,
            spacingAfter = CHAPTER_PADDING_PT
        )
    }

    private fun NativePdfWriter.TableScope.addAccountTypeSectionToPdf(
        context: Context,
        section: BalanceSection,
        homeCurrencyUnit: CurrencyUnit
    ) {
        addLine(
            label = section.type.title(context),
            amount = section.total,
            currency = homeCurrencyUnit,
            isAbsolute = true,
            style = LineStyle(labelStyle = PdfTextStyle.BALANCE_SECTION)
        )

        for (account in section.accounts) {
            val printReal =
                account.currencyUnit.code != homeCurrencyUnit.code && account.currentBalance != 0L
            addLine(
                label = account.label,
                amount = account.equivalentCurrentBalance,
                currency = homeCurrencyUnit,
                isAbsolute = true,
                style = LineStyle(
                    labelStyle = PdfTextStyle.NORMAL,
                    expenseStyle = PdfTextStyle.EXPENSE,
                    incomeStyle = PdfTextStyle.INCOME,
                    padding = PdfPadding(
                        top = ACCOUNT_PADDING_PT,
                        bottom = if (printReal) COMPACT_PADDING_PT else ACCOUNT_PADDING_PT
                    )
                )
            )

            if (printReal) {
                addLine(
                    label = null,
                    amount = account.currentBalance,
                    currency = account.currencyUnit,
                    isAbsolute = true,
                    style = LineStyle(
                        labelStyle = PdfTextStyle.NORMAL,
                        expenseStyle = PdfTextStyle.EXPENSE_SMALL,
                        incomeStyle = PdfTextStyle.INCOME_SMALL,
                        padding = PdfPadding(
                            top = COMPACT_PADDING_PT,
                            bottom = ACCOUNT_PADDING_PT
                        )
                    )
                )
            }
        }
    }

    private fun NativePdfWriter.TableScope.addLine(
        label: String?,
        amount: Long,
        currency: CurrencyUnit,
        isAbsolute: Boolean = true,
        style: LineStyle = LineStyle()
    ) {
        row(
            PdfCell.text(
                text = label,
                style = style.labelStyle,
                align = PdfAlign.START,
                padding = style.padding
            ),
            PdfCell.text(
                text = formatCurrency(amount, isAbsolute, currency),
                style = if (amount < 0) style.expenseStyle else style.incomeStyle,
                align = PdfAlign.END,
                padding = style.padding
            )
        )
    }

    private fun formatCurrency(
        amount: Long,
        absolute: Boolean,
        currency: CurrencyUnit
    ): String {
        val value = if (absolute) abs(amount) else amount
        return currencyFormatter.formatMoney(Money(currency, value))
    }
}
