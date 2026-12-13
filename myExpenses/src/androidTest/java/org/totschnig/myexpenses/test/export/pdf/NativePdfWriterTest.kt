package org.totschnig.myexpenses.test.export.pdf

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.documentfile.provider.DocumentFile
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Currency
import java.util.Locale
import org.junit.Test
import org.junit.runner.RunWith
import org.totschnig.myexpenses.db2.createAccount
import org.totschnig.myexpenses.db2.createSplitTransaction
import org.totschnig.myexpenses.db2.createTransaction
import org.totschnig.myexpenses.db2.deleteAccount
import org.totschnig.myexpenses.db2.deleteParty
import org.totschnig.myexpenses.db2.entities.Transaction
import org.totschnig.myexpenses.db2.findAccountType
import org.totschnig.myexpenses.db2.requireParty
import org.totschnig.myexpenses.export.pdf.BalanceSheetPdfGenerator
import org.totschnig.myexpenses.export.pdf.DebtOverviewPdfGenerator
import org.totschnig.myexpenses.export.pdf.PdfPrinter
import org.totschnig.myexpenses.injector
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model.CrStatus
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.Grouping
import org.totschnig.myexpenses.model.PREDEFINED_NAME_CASH
import org.totschnig.myexpenses.model.generateUuid
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.preference.ColorSource
import org.totschnig.myexpenses.provider.SPLIT_CATID
import org.totschnig.myexpenses.viewmodel.data.BalanceData
import org.totschnig.myexpenses.viewmodel.data.BalanceSection
import org.totschnig.myexpenses.viewmodel.data.DisplayDebt
import org.totschnig.myexpenses.viewmodel.data.FullAccount
import org.totschnig.myexpenses.viewmodel.data.PageAccount

/**
 * End-to-end instrumented tests for native PDF generation.
 *
 * By default, temporary PDFs are cleaned up after each test and no preview PNGs are saved.
 * To keep generated PDFs and save 2x PNG previews under `cacheDir` for visual inspection, pass:
 * `-Pandroid.testInstrumentationRunnerArguments.savePdfPreviews=true`
 */
@RunWith(AndroidJUnit4::class)
class NativePdfWriterTest {

    private val targetContext: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val savePreviews: Boolean
        get() = InstrumentationRegistry.getArguments().getString("savePdfPreviews").toBoolean()

    private fun tamilContext(): Context {
        val tamilConfig = Configuration(targetContext.resources.configuration).apply {
            setLocale(Locale.forLanguageTag("ta"))
        }
        return targetContext.createConfigurationContext(tamilConfig)
    }

    private fun withOutputDir(dirName: String, block: (File) -> Unit) {
        val outDir = File(targetContext.cacheDir, dirName).apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            block(outDir)
        } finally {
            if (!savePreviews) {
                outDir.deleteRecursively()
            }
        }
    }

    @Test
    fun debtOverviewRendersTamilKhmerThaiAndRtlScripts() = withOutputDir("pdf_test") { outDir ->
        val currency = CurrencyUnit.DebugInstance
        val groups = listOf(
            listOf(
                DisplayDebt(
                    id = 1L,
                    label = "வீட்டு வாடகை (கெ / கோ / கை / கு / கி / கீ)",
                    description = "",
                    payeeId = 1L,
                    amount = -150000L,
                    currency = currency,
                    date = 0L,
                    payeeName = "கார்த்திக் சுப்பிரமணியன் — ஸ்ரீ முருகன் கடை"
                ),
                DisplayDebt(
                    id = 2L,
                    label = "மளிகை பொருட்கள் மற்றும் காய்கறிகள்",
                    description = "",
                    payeeId = 1L,
                    amount = 45000L,
                    currency = currency,
                    date = 0L,
                    payeeName = "கார்த்திக் சுப்பிரமணியன் — ஸ்ரீ முருகன் கடை"
                )
            ),
            listOf(
                DisplayDebt(
                    id = 3L,
                    label = "ថ្លៃជួលផ្ទះ និងអាហារប្រចាំខែ (Khmer)",
                    description = "",
                    payeeId = 2L,
                    amount = -80000L,
                    currency = currency,
                    date = 0L,
                    payeeName = "សុខា (Khmer)"
                )
            ),
            listOf(
                DisplayDebt(
                    id = 4L,
                    label = "ค่าอาหารและเครื่องดื่มประจำเดือน (Thai)",
                    description = "",
                    payeeId = 3L,
                    amount = 32500L,
                    currency = currency,
                    date = 0L,
                    payeeName = "สมชาย (Thai)"
                )
            ),
            listOf(
                DisplayDebt(
                    id = 5L,
                    label = "إيجار الشقة والمصاريف الشهرية (Arabic)",
                    description = "",
                    payeeId = 4L,
                    amount = -120000L,
                    currency = currency,
                    date = 0L,
                    payeeName = "أحمد محمد (Arabic)"
                ),
                DisplayDebt(
                    id = 6L,
                    label = "הוצאות חודשיות (Hebrew)",
                    description = "",
                    payeeId = 4L,
                    amount = 25000L,
                    currency = currency,
                    date = 0L,
                    payeeName = "أحمد محمد (Arabic)"
                )
            )
        )

        val injector = targetContext.injector
        val generator = DebtOverviewPdfGenerator(
            injector.currencyFormatter(),
            injector.currencyContext(),
            injector.prefHandler()
        )
        val (uri, displayName) = generator.generatePdf(
            tamilContext(),
            DocumentFile.fromFile(outDir),
            groups
        )
        assertThat(displayName).endsWith(".pdf")
        verifyPdf(
            pdfFile = File(uri.path!!),
            expectedPages = 1,
            previewName = "debt_overview_multilingual_page1.png"
        )
    }

    @Test
    fun debtOverviewPaginatesAcrossMultiplePages() =
        withOutputDir("pdf_pagination_test") { outDir ->
            val currency = CurrencyUnit.DebugInstance
            val groups = (1..30).map { idx ->
                listOf(
                    DisplayDebt(
                        id = idx.toLong(),
                        label = "கடன் விவரம் #$idx — மாதாந்திர செலவு",
                        description = "",
                        payeeId = idx.toLong(),
                        amount = if (idx % 2 == 0) 10000L * idx else -10000L * idx,
                        currency = currency,
                        date = 0L,
                        payeeName = "நபர் $idx"
                    )
                )
            }

            val injector = targetContext.injector
            val generator = DebtOverviewPdfGenerator(
                injector.currencyFormatter(),
                injector.currencyContext(),
                injector.prefHandler()
            )
            val (uri, _) = generator.generatePdf(
                targetContext,
                DocumentFile.fromFile(outDir),
                groups
            )
            verifyPdf(pdfFile = File(uri.path!!), minPages = 2)
        }

    @Test
    fun balanceSheetRendersTamilAndForeignCurrency() =
        withOutputDir("pdf_balance_sheet_test") { outDir ->
            val homeCurrency = CurrencyUnit(Currency.getInstance("EUR"))
            val inrCurrency = CurrencyUnit(Currency.getInstance("INR"))
            val cashType = AccountType.CASH
            val bankType = AccountType.BANK
            val cardType = AccountType.CCARD

            val data = BalanceData(
                assets = listOf(
                    BalanceSection(
                        type = cashType,
                        total = 250000L,
                        accounts = listOf(
                            FullAccount(
                                id = 1L,
                                label = "பணப்பை (ரொக்கம்)",
                                currencyUnit = homeCurrency,
                                type = cashType,
                                currentBalance = 250000L,
                                equivalentCurrentBalance = 250000L
                            )
                        )
                    ),
                    BalanceSection(
                        type = bankType,
                        total = 420000L,
                        accounts = listOf(
                            FullAccount(
                                id = 2L,
                                label = "இந்தியன் வங்கி — சென்னை",
                                currencyUnit = inrCurrency,
                                type = bankType,
                                currentBalance = 38500000L,
                                equivalentCurrentBalance = 420000L
                            )
                        )
                    )
                ),
                totalAssets = 670000L,
                liabilities = listOf(
                    BalanceSection(
                        type = cardType,
                        total = -95000L,
                        accounts = listOf(
                            FullAccount(
                                id = 3L,
                                label = "கடன் அட்டை (Credit Card)",
                                currencyUnit = homeCurrency,
                                type = cardType,
                                currentBalance = -95000L,
                                equivalentCurrentBalance = -95000L
                            )
                        )
                    )
                ),
                totalLiabilities = -95000L
            )

            val injector = targetContext.injector
            val generator = BalanceSheetPdfGenerator(
                injector.currencyFormatter(),
                injector.currencyContext(),
                injector.prefHandler()
            )
            val (uri, displayName) = generator.generatePdf(
                context = tamilContext(),
                destDir = DocumentFile.fromFile(outDir),
                data = data,
                debts = -30000L,
                date = LocalDate.of(2026, 12, 12)
            )
            assertThat(displayName).endsWith(".pdf")
            verifyPdf(
                pdfFile = File(uri.path!!),
                expectedPages = 1,
                previewName = "balance_sheet_tamil_page1.png"
            )
        }

    @Test
    fun pdfPrinterRendersTamilGroupedSplitAndVoidTransactions() =
        withOutputDir("pdf_printer_test") { outDir ->
            val injector = targetContext.injector
            val repository = injector.repository()
            val homeCurrency = injector.currencyContext().homeCurrencyUnit
            val cashType = repository.findAccountType(PREDEFINED_NAME_CASH)!!

            val account = repository.createAccount(
                Account(
                    label = "தமிழ் செலவு கணக்கு",
                    currency = homeCurrency.code,
                    openingBalance = 500000L,
                    type = cashType,
                    grouping = Grouping.MONTH
                )
            )
            val payee1 = repository.requireParty("ஸ்ரீ முருகன் கடை")!!
            val payee2 = repository.requireParty("கார்த்திக் சுப்பிரமணியன்")!!
            try {
                val decDate =
                    LocalDate.of(2026, 12, 10).atStartOfDay().toEpochSecond(ZoneOffset.UTC)
                val novDate =
                    LocalDate.of(2026, 11, 15).atStartOfDay().toEpochSecond(ZoneOffset.UTC)

                repository.createTransaction(
                    Transaction(
                        accountId = account.id,
                        amount = 250000L,
                        date = decDate,
                        payeeId = payee2,
                        comment = "மாதாந்திர சம்பளம் (கெ / கோ / கை)",
                        uuid = generateUuid()
                    )
                )
                repository.createTransaction(
                    Transaction(
                        accountId = account.id,
                        amount = -45000L,
                        date = decDate - 3600,
                        payeeId = payee1,
                        comment = "மளிகை — ថ្លៃអាហារ — ค่าอาหาร — إيجار",
                        uuid = generateUuid()
                    )
                )
                repository.createTransaction(
                    Transaction(
                        accountId = account.id,
                        amount = -12000L,
                        date = decDate - 7200,
                        payeeId = payee1,
                        comment = "ரத்து செய்யப்பட்ட பரிவர்த்தனை (VOID)",
                        crStatus = CrStatus.VOID,
                        uuid = generateUuid()
                    )
                )
                repository.createSplitTransaction(
                    parentTransaction = Transaction(
                        accountId = account.id,
                        amount = -30000L,
                        date = novDate,
                        payeeId = payee1,
                        categoryId = SPLIT_CATID,
                        comment = "பிரிவு செலவுகள் (Split)",
                        uuid = generateUuid()
                    ),
                    splitTransactions = listOf(
                        Transaction(
                            accountId = account.id,
                            amount = -18000L,
                            date = novDate,
                            comment = "காய்கறிகள் மற்றும் பழங்கள்",
                            uuid = generateUuid()
                        ),
                        Transaction(
                            accountId = account.id,
                            amount = -12000L,
                            date = novDate,
                            comment = "பால் மற்றும் ரொட்டி",
                            uuid = generateUuid()
                        )
                    )
                )

                val pageAccount = PageAccount(
                    id = account.id,
                    type = cashType,
                    grouping = Grouping.MONTH,
                    currencyUnit = homeCurrency,
                    openingBalance = 500000L,
                    currentBalance = 675000L,
                    label = account.label
                )

                val pdfPrinter = PdfPrinter(
                    injector.currencyFormatter(),
                    injector.currencyContext(),
                    injector.prefHandler()
                )
                val (uri, displayName) = pdfPrinter.print(
                    context = tamilContext(),
                    account = pageAccount,
                    destDir = DocumentFile.fromFile(outDir),
                    filter = null,
                    colorSource = ColorSource.TYPE
                )
                assertThat(displayName).endsWith(".pdf")
                verifyPdf(
                    pdfFile = File(uri.path!!),
                    minPages = 1,
                    previewName = "pdf_printer_tamil_page1.png"
                )
            } finally {
                repository.deleteAccount(account.id)
                repository.deleteParty(payee1)
                repository.deleteParty(payee2)
            }
        }

    private fun verifyPdf(
        pdfFile: File,
        expectedPages: Int? = null,
        minPages: Int = 1,
        previewName: String? = null
    ) {
        assertThat(pdfFile.exists()).isTrue()
        assertThat(pdfFile.length()).isGreaterThan(0L)

        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (expectedPages != null) {
                    assertThat(renderer.pageCount).isEqualTo(expectedPages)
                } else {
                    assertThat(renderer.pageCount).isAtLeast(minPages)
                }
                renderer.openPage(0).use { page ->
                    val scale = if (savePreviews) 2 else 1
                    val bitmap = Bitmap.createBitmap(
                        page.width * scale,
                        page.height * scale,
                        Bitmap.Config.ARGB_8888
                    )
                    try {
                        Canvas(bitmap).drawColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                        if (savePreviews && previewName != null) {
                            FileOutputStream(File(pdfFile.parentFile, previewName)).use { fos ->
                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                            }
                        }

                        assertThat(countNonWhitePixels(bitmap)).isGreaterThan(1000)
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
    }

    private fun countNonWhitePixels(bitmap: Bitmap): Int {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels.count { it != Color.WHITE }
    }
}
