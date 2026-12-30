package org.totschnig.myexpenses.export.pdf

import androidx.documentfile.provider.DocumentFile
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.totschnig.myexpenses.BaseTestWithRepository
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.db2.insertTransaction
import org.totschnig.myexpenses.exception.NothingToPrintException
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.preference.ColorSource
import org.totschnig.myexpenses.provider.filter.CommentCriterion
import org.totschnig.myexpenses.viewmodel.data.PageAccount

@RunWith(RobolectricTestRunner::class)
class PdfPrinterTest : BaseTestWithRepository() {

    private fun createPrinter() = PdfPrinter(
        application.appComponent.currencyFormatter(),
        currencyContext,
        prefHandler
    )

    private fun createEmptyDestDir(name: String): File =
        File(application.cacheDir, name).apply {
            deleteRecursively()
            mkdirs()
        }

    @Test
    fun printEmptyAccountThrowsNothingToPrintAndCreatesNoFile() {
        val accountId = insertAccount(label = "Empty")
        val destDir = createEmptyDestDir("pdf_empty_account")
        val pageAccount = PageAccount(
            id = accountId,
            currencyUnit = CurrencyUnit.DebugInstance,
            label = "Empty"
        )

        val exception = assertThrows(NothingToPrintException::class.java) {
            createPrinter().print(
                context = application,
                account = pageAccount,
                destDir = DocumentFile.fromFile(destDir),
                filter = null,
                colorSource = ColorSource.TYPE
            )
        }

        assertThat(exception).hasMessageThat()
            .isEqualTo(application.getString(R.string.no_expenses))
        assertThat(destDir.listFiles()).isEmpty()
    }

    @Test
    fun printNonMatchingFilterThrowsNothingToPrintAndCreatesNoFile() {
        val accountId = insertAccount(label = "Filtered")
        repository.insertTransaction(accountId = accountId, amount = -100L, comment = "Coffee")
        val destDir = createEmptyDestDir("pdf_empty_filter")
        val pageAccount = PageAccount(
            id = accountId,
            currencyUnit = CurrencyUnit.DebugInstance,
            label = "Filtered"
        )

        val exception = assertThrows(NothingToPrintException::class.java) {
            createPrinter().print(
                context = application,
                account = pageAccount,
                destDir = DocumentFile.fromFile(destDir),
                filter = CommentCriterion("NonExistentSearchTerm"),
                colorSource = ColorSource.TYPE
            )
        }

        assertThat(exception).hasMessageThat()
            .isEqualTo(application.getString(R.string.no_matches_found))
        assertThat(destDir.listFiles()).isEmpty()
    }
}
