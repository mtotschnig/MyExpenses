package org.totschnig.myexpenses.export.pdf

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import javax.inject.Inject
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
import org.totschnig.myexpenses.viewmodel.data.DisplayDebt

private const val LABEL_COLUMN_WEIGHT = 3f
private const val AMOUNT_COLUMN_WEIGHT = 1f
private const val SECTION_SPACING_PT = 10f
private const val ITEM_PADDING_TOP_PT = 1f
private const val ITEM_PADDING_BOTTOM_PT = 4f

class DebtOverviewPdfGenerator @Inject constructor(
    private val currencyFormatter: ICurrencyFormatter,
    private val currencyContext: CurrencyContext,
    private val prefHandler: PrefHandler
) {

    fun generatePdf(
        context: Context,
        destDir: DocumentFile,
        groups: Collection<List<DisplayDebt>>
    ): Pair<Uri, String> {
        val fileName = "DebtOverview"
        val outputFile = timeStampedFile(
            destDir,
            fileName,
            "application/pdf",
            "pdf"
        ) ?: throw createFileFailure(context, destDir, fileName)

        val homeCurrencyUnit = currencyContext.homeCurrencyUnit

        NativePdfWriter.fromPreferences(context, prefHandler).use { writer ->
            writer.addParagraph(
                text = context.getString(R.string.title_activity_debt_overview),
                style = PdfTextStyle.TITLE,
                align = PdfAlign.CENTER,
                spacingAfter = SECTION_SPACING_PT
            )

            writer.table(
                weights = floatArrayOf(LABEL_COLUMN_WEIGHT, AMOUNT_COLUMN_WEIGHT),
                spacingAfter = SECTION_SPACING_PT
            ) {
                groups.forEach { debts ->
                    addLine(
                        label = debts.first().payeeName,
                        amount = debts.sumOf { it.currentEquivalentBalance },
                        currency = homeCurrencyUnit,
                        labelStyle = PdfTextStyle.BALANCE_SECTION,
                        expenseStyle = PdfTextStyle.EXPENSE_BOLD,
                        incomeStyle = PdfTextStyle.INCOME_BOLD
                    )
                    debts.forEach { debt ->
                        addLine(
                            label = debt.label,
                            amount = debt.currentEquivalentBalance,
                            currency = homeCurrencyUnit,
                            padding = PdfPadding(
                                top = ITEM_PADDING_TOP_PT,
                                bottom = ITEM_PADDING_BOTTOM_PT
                            )
                        )
                    }
                    divider()
                }
                addLine(
                    label = context.getString(R.string.menu_aggregates),
                    amount = groups.flatten().sumOf { it.currentEquivalentBalance },
                    currency = homeCurrencyUnit,
                    labelStyle = PdfTextStyle.BALANCE_CHAPTER,
                    expenseStyle = PdfTextStyle.EXPENSE_BOLD,
                    incomeStyle = PdfTextStyle.INCOME_BOLD
                )
            }

            context.contentResolver.openOutputStream(outputFile.uri)!!.use { out ->
                writer.writeTo(out)
            }
        }
        return outputFile.uri to outputFile.displayName
    }

    private fun NativePdfWriter.TableScope.addLine(
        label: String?,
        amount: Long,
        currency: CurrencyUnit,
        labelStyle: PdfTextStyle = PdfTextStyle.NORMAL,
        expenseStyle: PdfTextStyle = PdfTextStyle.EXPENSE,
        incomeStyle: PdfTextStyle = PdfTextStyle.INCOME,
        padding: PdfPadding = PdfPadding(top = SECTION_SPACING_PT, bottom = SECTION_SPACING_PT)
    ) {
        row(
            PdfCell.text(
                text = label,
                style = labelStyle,
                align = PdfAlign.START,
                padding = padding
            ),
            PdfCell.text(
                text = formatCurrency(amount, currency),
                style = if (amount < 0) expenseStyle else incomeStyle,
                align = PdfAlign.END,
                padding = padding
            )
        )
    }

    private fun formatCurrency(
        amount: Long,
        currency: CurrencyUnit
    ): String = currencyFormatter.formatMoney(Money(currency, amount))
}
