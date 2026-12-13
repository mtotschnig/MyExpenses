package org.totschnig.myexpenses.test.export.pdf

import android.app.Application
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
import com.google.common.truth.Truth.assertWithMessage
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
import org.totschnig.myexpenses.export.pdf.NativePdfWriter
import org.totschnig.myexpenses.export.pdf.PdfAlign
import org.totschnig.myexpenses.export.pdf.PdfBorders
import org.totschnig.myexpenses.export.pdf.PdfCell
import org.totschnig.myexpenses.export.pdf.PdfPadding
import org.totschnig.myexpenses.export.pdf.PdfPageConfig
import org.totschnig.myexpenses.export.pdf.PdfPrinter
import org.totschnig.myexpenses.export.pdf.PdfTextStyle
import org.totschnig.myexpenses.export.pdf.buildStyledText
import org.totschnig.myexpenses.injector
import org.totschnig.myexpenses.model.AccountType
import org.totschnig.myexpenses.model.CrStatus
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.Grouping
import org.totschnig.myexpenses.model.PREDEFINED_NAME_CASH
import org.totschnig.myexpenses.model.generateUuid
import org.totschnig.myexpenses.model2.Account
import org.totschnig.myexpenses.preference.ColorSource
import org.totschnig.myexpenses.preference.PrefHandlerImpl
import org.totschnig.myexpenses.preference.PrefKey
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

    @Test
    fun tableEagerlySplitsOverflowingAndMultiPageRows() =
        withOutputDir("pdf_row_split_test") { outDir ->
            val pdfFile = File(outDir, "eager_split.pdf")
            val config = PdfPageConfig(
                pageWidthPt = 400,
                pageHeightPt = 260,
                marginLeftPt = 30f,
                marginRightPt = 30f,
                marginTopPt = 30f,
                marginBottomPt = 30f,
                baseFontSizePt = 10f,
                isRtl = false
            )
            val headerBorders = PdfBorders(left = false, right = true)
            val rowBorders = PdfBorders(top = true, right = true)
            val lastRowBorders = PdfBorders(top = true)
            val padding = PdfPadding.all(5f)

            val header = listOf(
                PdfCell.text("Date", PdfTextStyle.BOLD, padding = padding, borders = headerBorders),
                PdfCell.text(
                    "Notes",
                    PdfTextStyle.BOLD,
                    padding = padding,
                    borders = headerBorders
                ),
                PdfCell.text("Amount", PdfTextStyle.BOLD, PdfAlign.END, padding = padding)
            )

            val mediumNotes = buildStyledText {
                append("Header line\n", PdfTextStyle.BOLD)
                append((1..12).joinToString("\n") { "வரி $it — Overflowing comment line $it" })
            }
            val giantNotes = (1..40).joinToString("\n") { "Long note line $it — தமிழ் குறிப்பு" }

            NativePdfWriter(config).use { writer ->
                writer.table(weights = floatArrayOf(1f, 3f, 1f), header = header) {
                    row(
                        PdfCell.text("2026-12-01", padding = padding, borders = rowBorders),
                        PdfCell.text("Short row", padding = padding, borders = rowBorders),
                        PdfCell.text(
                            "-10.00",
                            PdfTextStyle.EXPENSE,
                            PdfAlign.END,
                            padding = padding,
                            borders = lastRowBorders
                        )
                    )
                    row(
                        PdfCell.text("2026-12-02", padding = padding, borders = rowBorders),
                        PdfCell.text(mediumNotes, padding = padding, borders = rowBorders),
                        PdfCell.text(
                            "-45.00",
                            PdfTextStyle.EXPENSE,
                            PdfAlign.END,
                            padding = padding,
                            borders = lastRowBorders
                        )
                    )
                    row(
                        PdfCell.text("2026-12-03", padding = padding, borders = rowBorders),
                        PdfCell.text(giantNotes, padding = padding, borders = rowBorders),
                        PdfCell.text(
                            "-99.00",
                            PdfTextStyle.EXPENSE,
                            PdfAlign.END,
                            padding = padding,
                            borders = lastRowBorders
                        )
                    )
                }
                FileOutputStream(pdfFile).use { out -> writer.writeTo(out) }
            }

            assertThat(pdfFile.exists()).isTrue()
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    assertThat(renderer.pageCount).isAtLeast(4)
                    val scale = if (savePreviews) 2 else 1
                    for (pageIndex in 0 until renderer.pageCount) {
                        renderer.openPage(pageIndex).use { page ->
                            val bitmap = Bitmap.createBitmap(
                                page.width * scale,
                                page.height * scale,
                                Bitmap.Config.ARGB_8888
                            )
                            try {
                                Canvas(bitmap).drawColor(Color.WHITE)
                                page.render(
                                    bitmap,
                                    null,
                                    null,
                                    PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                                )
                                if (savePreviews) {
                                    val png = File(outDir, "eager_split_page${pageIndex + 1}.png")
                                    FileOutputStream(png).use { fos ->
                                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                                    }
                                }
                                assertThat(countNonWhitePixels(bitmap)).isGreaterThan(500)
                                if (pageIndex == 0) {
                                    // Verify eager split filled the lower portion of page 1
                                    val lowerBandPixels = countNonWhitePixelsInBand(
                                        bitmap,
                                        startY = (bitmap.height * 0.55f).toInt(),
                                        endY = (bitmap.height * 0.88f).toInt()
                                    )
                                    assertThat(lowerBandPixels).isGreaterThan(300)
                                }
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }
        }

    @Test
    fun tablePushesRowToNextPageWhenFewerThanThreeLinesFit() =
        withOutputDir("pdf_min_split_lines_test") { outDir ->
            val pdfFile = File(outDir, "min_split_lines.pdf")
            val config = PdfPageConfig(
                pageWidthPt = 400,
                pageHeightPt = 160,
                marginLeftPt = 30f,
                marginRightPt = 30f,
                marginTopPt = 20f,
                marginBottomPt = 20f,
                baseFontSizePt = 10f,
                isRtl = false
            )
            val padding = PdfPadding.all(5f)
            // Page content height is 120pt; 3 short rows take ~66pt, leaving ~54pt (~3 lines),
            // 4 short rows take ~88pt, leaving ~32pt (only ~2 lines < MIN_SPLIT_LINES = 3).
            val overflowingNotes = (1..5).joinToString("\n") { "Note line $it" }

            NativePdfWriter(config).use { writer ->
                writer.table(weights = floatArrayOf(1f, 3f)) {
                    repeat(4) { idx ->
                        row(
                            PdfCell.text("Row $idx", padding = padding),
                            PdfCell.text("Short content $idx", padding = padding)
                        )
                    }
                    row(
                        PdfCell.text("Moved", padding = padding),
                        PdfCell.text(overflowingNotes, padding = padding)
                    )
                }
                FileOutputStream(pdfFile).use { out -> writer.writeTo(out) }
            }

            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    assertThat(renderer.pageCount).isEqualTo(2)
                    renderer.openPage(0).use { page ->
                        val bitmap = Bitmap.createBitmap(
                            page.width,
                            page.height,
                            Bitmap.Config.ARGB_8888
                        )
                        try {
                            Canvas(bitmap).drawColor(Color.WHITE)
                            page.render(
                                bitmap,
                                null,
                                null,
                                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                            )
                            // Bottom strip (~110..140pt) stays blank because the 5-line row moved whole to page 2
                            val bottomPixels = countNonWhitePixelsInBand(
                                bitmap,
                                startY = 112,
                                endY = 140
                            )
                            assertThat(bottomPixels).isEqualTo(0)
                        } finally {
                            bitmap.recycle()
                        }
                    }
                    renderer.openPage(1).use { page ->
                        val bitmap = Bitmap.createBitmap(
                            page.width,
                            page.height,
                            Bitmap.Config.ARGB_8888
                        )
                        try {
                            Canvas(bitmap).drawColor(Color.WHITE)
                            page.render(
                                bitmap,
                                null,
                                null,
                                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                            )
                            assertThat(countNonWhitePixels(bitmap)).isGreaterThan(500)
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
            }
        }

    @Test
    fun wrappedHeaderAndFooterDoNotOverlapReportContent() =
        withOutputDir("pdf_wrapped_chrome_test") { outDir ->
            val prefs = targetContext.getSharedPreferences("pdf_chrome_test", Context.MODE_PRIVATE)
            prefs.edit().clear().commit()
            try {
                val prefHandler = PrefHandlerImpl(
                    targetContext.applicationContext as Application,
                    prefs
                )
                prefHandler.putString(PrefKey.PRINT_PAPER_FORMAT, "A5")
                prefs.edit()
                    .putFloat(prefHandler.getKey(PrefKey.PRINT_MARGIN_TOP), 0f)
                    .putFloat(prefHandler.getKey(PrefKey.PRINT_MARGIN_BOTTOM), 0f)
                    .putFloat(prefHandler.getKey(PrefKey.PRINT_FONT_SIZE), 12f)
                    .commit()
                prefHandler.putString(
                    PrefKey.PRINT_HEADER_LEFT,
                    "Line 1: Company Name\nLine 2: 123 Example Street\nLine 3: Tax ID 123456\n{date}"
                )
                prefHandler.putString(
                    PrefKey.PRINT_FOOTER_CENTER,
                    "This is a deliberately long custom footer that wraps across multiple lines " +
                        "on A5 paper to verify reserved bottom margin spacing — Page {page}"
                )

                val pdfFile = File(outDir, "wrapped_chrome.pdf")
                NativePdfWriter.fromPreferences(targetContext, prefHandler).use { writer ->
                    writer.addParagraph("Report body title", PdfTextStyle.TITLE)
                    writer.table(weights = floatArrayOf(1f, 1f)) {
                        repeat(35) { idx ->
                            row(
                                PdfCell.text("Item $idx"),
                                PdfCell.text("Value $idx", align = PdfAlign.END)
                            )
                        }
                    }
                    FileOutputStream(pdfFile).use { out -> writer.writeTo(out) }
                }

                ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        assertThat(renderer.pageCount).isAtLeast(2)
                        renderer.openPage(0).use { page ->
                            val bitmap = Bitmap.createBitmap(
                                page.width,
                                page.height,
                                Bitmap.Config.ARGB_8888
                            )
                            try {
                                Canvas(bitmap).drawColor(Color.WHITE)
                                page.render(
                                    bitmap,
                                    null,
                                    null,
                                    PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                                )
                                if (savePreviews) {
                                    val png = File(outDir, "wrapped_chrome_page1.png")
                                    FileOutputStream(png).use { fos ->
                                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                                    }
                                }
                                // 4-line 12pt header (~56pt + 4pt inset = ~60pt) followed by ~10pt gap
                                // before body starts (~70pt); verify there is a clear white gap
                                // strictly below y = 45pt and above y = 100pt (proving margin > 24pt
                                // and zero overlap with the body).
                                assertThat(hasBlankHorizontalGap(bitmap, 45, 100)).isTrue()
                                // Same check above the wrapped footer near the bottom of the 595pt A5 page
                                assertThat(
                                    hasBlankHorizontalGap(
                                        bitmap,
                                        bitmap.height - 100,
                                        bitmap.height - 30
                                    )
                                ).isTrue()
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            } finally {
                prefs.edit().clear().commit()
            }
        }

    @Test
    fun nonLatinScriptsRenderDistinctNonEmptyGlyphs() =
        withOutputDir("pdf_scripts_test") { outDir ->
            // Each pair contains only characters of the target script (no borders, chrome,
            // Latin text, or digits) with identical length and cluster structure so that:
            // 1. Non-white pixels come strictly from rendering that script's glyphs.
            // 2. Different pixel output between sampleA and sampleB rules out missing-glyph
            //    tofu boxes (which would render identically for equal-length strings).
            val scriptPairs = listOf(
                Triple("Tamil", "கெகோகைகுகிகீ", "மெமோமைமுமிமீ"),
                Triple("Khmer", "កាគិគីគុគូ", "ចាជិជីជុជូ"),
                Triple("Thai", "กากิกีกุกู", "จาจิจีจุจู"),
                Triple("Arabic", "مصاريف", "الحساب"),
                Triple("Hebrew", "הוצאות", "משכורת")
            )

            scriptPairs.forEach { (script, sampleA, sampleB) ->
                assertWithMessage("$script sample lengths").that(sampleA.length)
                    .isEqualTo(sampleB.length)
                val isRtl = script == "Arabic" || script == "Hebrew"
                val pixelsA = renderSingleParagraphPixels(
                    File(outDir, "${script.lowercase(Locale.ROOT)}_a.pdf"),
                    sampleA,
                    isRtl
                )
                val pixelsB = renderSingleParagraphPixels(
                    File(outDir, "${script.lowercase(Locale.ROOT)}_b.pdf"),
                    sampleB,
                    isRtl
                )
                val nonWhiteA = pixelsA.count { it != Color.WHITE }
                val nonWhiteB = pixelsB.count { it != Color.WHITE }
                assertWithMessage("$script sample A rendered pixels")
                    .that(nonWhiteA).isGreaterThan(100)
                assertWithMessage("$script sample B rendered pixels")
                    .that(nonWhiteB).isGreaterThan(100)
                assertWithMessage("$script samples should render distinct glyphs")
                    .that(pixelsA.contentEquals(pixelsB)).isFalse()
            }
        }

    @Test
    fun multilineMixedDirectionRespectsRequestedAlignment() =
        withOutputDir("pdf_mixed_align_test") { outDir ->
            val widthPt = 300
            val heightPt = 80
            val samples = listOf("English\nالعربية", "العربية\nEnglish")

            samples.forEachIndexed { idx, text ->
                listOf(PdfAlign.LEFT, PdfAlign.RIGHT).forEach { align ->
                    val pdfFile =
                        File(outDir, "mixed_${idx}_${align.name.lowercase(Locale.ROOT)}.pdf")
                    val pixels = renderSingleParagraphPixels(
                        pdfFile = pdfFile,
                        text = text,
                        isRtl = false,
                        align = align,
                        pageWidthPt = widthPt,
                        pageHeightPt = heightPt
                    )
                    var leftHalfInk = 0
                    var rightHalfInk = 0
                    for (y in 0 until heightPt) {
                        val rowOffset = y * widthPt
                        for (x in 0 until widthPt) {
                            if (pixels[rowOffset + x] != Color.WHITE) {
                                if (x < widthPt / 2) leftHalfInk++ else rightHalfInk++
                            }
                        }
                    }
                    if (align == PdfAlign.LEFT) {
                        assertWithMessage("LEFT sample $idx left half").that(leftHalfInk)
                            .isGreaterThan(100)
                        assertWithMessage("LEFT sample $idx right half").that(rightHalfInk)
                            .isEqualTo(0)
                    } else {
                        assertWithMessage("RIGHT sample $idx right half").that(rightHalfInk)
                            .isGreaterThan(100)
                        assertWithMessage("RIGHT sample $idx left half").that(leftHalfInk)
                            .isEqualTo(0)
                    }
                }
            }
        }

    @Test
    fun oversizedParagraphSplitsAcrossPages() =
        withOutputDir("pdf_oversized_paragraph_test") { outDir ->
            val pdfFile = File(outDir, "oversized_paragraph.pdf")
            val config = PdfPageConfig(
                pageWidthPt = 260,
                pageHeightPt = 140,
                marginLeftPt = 20f,
                marginRightPt = 20f,
                marginTopPt = 20f,
                marginBottomPt = 20f,
                baseFontSizePt = 10f,
                isRtl = false
            )
            // Content height is 100pt (~8 lines per page); 25 lines after a title must start on
            // page 1 and spill cleanly across at least 3 pages without clipping into bottom margin.
            val longFilterSummary = (1..25).joinToString("\n") {
                "Filter criterion #$it: Category / Payee / Tag summary"
            }

            NativePdfWriter(config).use { writer ->
                writer.addParagraph("Report Title", PdfTextStyle.TITLE, spacingAfter = 4f)
                writer.addParagraph(longFilterSummary, PdfTextStyle.BOLD, spacingAfter = 6f)
                FileOutputStream(pdfFile).use { out -> writer.writeTo(out) }
            }

            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    assertThat(renderer.pageCount).isAtLeast(3)
                    for (pageIdx in 0 until renderer.pageCount) {
                        renderer.openPage(pageIdx).use { page ->
                            val bitmap = Bitmap.createBitmap(
                                page.width,
                                page.height,
                                Bitmap.Config.ARGB_8888
                            )
                            try {
                                Canvas(bitmap).drawColor(Color.WHITE)
                                page.render(
                                    bitmap,
                                    null,
                                    null,
                                    PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                                )
                                assertWithMessage("Page ${pageIdx + 1} content")
                                    .that(countNonWhitePixels(bitmap)).isGreaterThan(300)
                                // Bottom 15pt inside the 20pt bottom margin must remain clean white
                                assertWithMessage("Page ${pageIdx + 1} bottom margin")
                                    .that(
                                        countNonWhitePixelsInBand(
                                            bitmap,
                                            bitmap.height - 15,
                                            bitmap.height
                                        )
                                    ).isEqualTo(0)
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }
        }

    @Test
    fun oversizedColumnHeaderIsConstrainedToLeaveRoomForRows() =
        withOutputDir("pdf_oversized_header_test") { outDir ->
            val pdfFile = File(outDir, "oversized_header.pdf")
            val config = PdfPageConfig(
                pageWidthPt = 240,
                pageHeightPt = 160,
                marginLeftPt = 20f,
                marginRightPt = 20f,
                marginTopPt = 20f,
                marginBottomPt = 20f,
                baseFontSizePt = 10f,
                isRtl = false
            )
            val padding = PdfPadding.all(2f)
            // Narrow 10% column (20pt wide) with long stacked labels would wrap past the entire
            // 120pt content area unless constrained.
            val header = listOf(
                PdfCell(
                    items = listOf(
                        "Zahlungsempfänger" to PdfTextStyle.BOLD,
                        "Referenznummer" to PdfTextStyle.BOLD,
                        "Kategorie" to PdfTextStyle.BOLD
                    ),
                    padding = padding,
                    borders = PdfBorders(right = true, bottom = true)
                ),
                PdfCell.text(
                    "Description",
                    PdfTextStyle.BOLD,
                    padding = padding,
                    borders = PdfBorders(bottom = true)
                )
            )

            NativePdfWriter(config).use { writer ->
                writer.table(weights = floatArrayOf(1f, 9f), header = header) {
                    repeat(12) { idx ->
                        row(
                            PdfCell.text("${idx + 1}", padding = padding),
                            PdfCell.text("Transaction row #${idx + 1} visible", padding = padding)
                        )
                    }
                }
                FileOutputStream(pdfFile).use { out -> writer.writeTo(out) }
            }

            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    assertThat(renderer.pageCount).isAtLeast(2)
                    for (pageIdx in 0 until renderer.pageCount) {
                        renderer.openPage(pageIdx).use { page ->
                            val bitmap = Bitmap.createBitmap(
                                page.width,
                                page.height,
                                Bitmap.Config.ARGB_8888
                            )
                            try {
                                Canvas(bitmap).drawColor(Color.WHITE)
                                page.render(
                                    bitmap,
                                    null,
                                    null,
                                    PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                                )
                                // Header is capped at <= 35% of 120pt (~42pt -> y <= 62pt);
                                // verify data rows render in the body region below y = 65pt.
                                val dataBandPixels = countNonWhitePixelsInBand(
                                    bitmap,
                                    startY = 65,
                                    endY = bitmap.height - 20
                                )
                                assertWithMessage("Page ${pageIdx + 1} data rows")
                                    .that(dataBandPixels).isGreaterThan(50)
                                // Bottom 15pt inside the 20pt bottom margin must stay clean white.
                                assertWithMessage("Page ${pageIdx + 1} bottom margin")
                                    .that(
                                        countNonWhitePixelsInBand(
                                            bitmap,
                                            bitmap.height - 15,
                                            bitmap.height
                                        )
                                    ).isEqualTo(0)
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }
        }

    @Test
    fun tableHeaderDoesNotStrandAtPageBottomWithoutFirstRow() =
        withOutputDir("pdf_stranded_header_test") { outDir ->
            val pdfFile = File(outDir, "no_stranded_header.pdf")
            val config = PdfPageConfig(
                pageWidthPt = 300,
                pageHeightPt = 160,
                marginLeftPt = 20f,
                marginRightPt = 20f,
                marginTopPt = 20f,
                marginBottomPt = 20f,
                baseFontSizePt = 10f,
                isRtl = false
            )
            val padding = PdfPadding.all(4f)
            // 7 lines of 10pt text (~84pt) leave ~36pt on page 1: enough for the ~20pt header
            // alone, but not for the header + 2-line (~32pt) first row.
            val intro = (1..7).joinToString("\n") { "Intro line $it" }
            val header = listOf(
                PdfCell.text(
                    "Date",
                    PdfTextStyle.BOLD,
                    padding = padding,
                    borders = PdfBorders(bottom = true)
                ),
                PdfCell.text(
                    "Notes",
                    PdfTextStyle.BOLD,
                    padding = padding,
                    borders = PdfBorders(bottom = true)
                )
            )

            NativePdfWriter(config).use { writer ->
                writer.addParagraph(intro, spacingAfter = 4f)
                writer.table(weights = floatArrayOf(1f, 3f), header = header) {
                    row(
                        PdfCell.text("2026-12-13", padding = padding),
                        PdfCell.text("First row line 1\nFirst row line 2", padding = padding)
                    )
                }
                FileOutputStream(pdfFile).use { out -> writer.writeTo(out) }
            }

            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    assertThat(renderer.pageCount).isEqualTo(2)

                    renderer.openPage(0).use { page ->
                        val bitmap = Bitmap.createBitmap(
                            page.width,
                            page.height,
                            Bitmap.Config.ARGB_8888
                        )
                        try {
                            Canvas(bitmap).drawColor(Color.WHITE)
                            page.render(
                                bitmap,
                                null,
                                null,
                                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                            )
                            // Bottom 30pt of content area (y = 110..140) must remain blank:
                            // the header moved to page 2 with its first row.
                            assertWithMessage("Page 1 bottom strip should have no stranded header")
                                .that(countNonWhitePixelsInBand(bitmap, 110, 140))
                                .isEqualTo(0)
                        } finally {
                            bitmap.recycle()
                        }
                    }

                    renderer.openPage(1).use { page ->
                        val bitmap = Bitmap.createBitmap(
                            page.width,
                            page.height,
                            Bitmap.Config.ARGB_8888
                        )
                        try {
                            Canvas(bitmap).drawColor(Color.WHITE)
                            page.render(
                                bitmap,
                                null,
                                null,
                                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                            )
                            assertWithMessage("Page 2 should contain header + first row")
                                .that(countNonWhitePixels(bitmap))
                                .isGreaterThan(200)
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
            }
        }

    @Test
    fun rtlTablesAndRepeatedHeadersRenderColumnsRightToLeft() =
        withOutputDir("pdf_rtl_table_test") { outDir ->
            val widthPt = 300
            val heightPt = 160
            val midX = widthPt / 2
            val config = PdfPageConfig(
                pageWidthPt = widthPt,
                pageHeightPt = heightPt,
                marginLeftPt = 20f,
                marginRightPt = 20f,
                marginTopPt = 20f,
                marginBottomPt = 20f,
                baseFontSizePt = 10f,
                isRtl = true
            )
            val headerPadding = PdfPadding(top = 4f, bottom = 8f, start = 4f, end = 4f)
            val rowPadding = PdfPadding.all(4f)

            // 1. Multi-page RTL table: column 0 has text only in the header (must appear on the
            // right on every page, including repeated headers); column 1 has text only in data rows
            // (must appear on the left on every page).
            val tablePdf = File(outDir, "rtl_repeated_headers.pdf")
            val header = listOf(
                PdfCell.text("التاريخ", PdfTextStyle.BOLD, padding = headerPadding),
                PdfCell.text("", PdfTextStyle.BOLD, padding = headerPadding)
            )
            NativePdfWriter(config).use { writer ->
                writer.table(weights = floatArrayOf(1f, 1f), header = header) {
                    repeat(8) { idx ->
                        row(
                            PdfCell.text("", padding = rowPadding),
                            PdfCell.text("معاملة ${idx + 1}", padding = rowPadding)
                        )
                    }
                }
                FileOutputStream(tablePdf).use { out -> writer.writeTo(out) }
            }

            ParcelFileDescriptor.open(tablePdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    assertThat(renderer.pageCount).isAtLeast(2)
                    for (pageIdx in 0 until renderer.pageCount) {
                        renderer.openPage(pageIdx).use { page ->
                            val bitmap = Bitmap.createBitmap(
                                page.width,
                                page.height,
                                Bitmap.Config.ARGB_8888
                            )
                            try {
                                Canvas(bitmap).drawColor(Color.WHITE)
                                page.render(
                                    bitmap,
                                    null,
                                    null,
                                    PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                                )
                                assertWithMessage("Page ${pageIdx + 1} RTL header col 0 (right)")
                                    .that(countNonWhitePixelsInRect(bitmap, midX, 20, 280, 44))
                                    .isGreaterThan(30)
                                assertWithMessage("Page ${pageIdx + 1} RTL header col 1 (left)")
                                    .that(countNonWhitePixelsInRect(bitmap, 20, 20, midX, 44))
                                    .isEqualTo(0)
                                assertWithMessage("Page ${pageIdx + 1} RTL body col 1 (left)")
                                    .that(countNonWhitePixelsInRect(bitmap, 20, 52, midX, 140))
                                    .isGreaterThan(30)
                                assertWithMessage("Page ${pageIdx + 1} RTL body col 0 (right)")
                                    .that(countNonWhitePixelsInRect(bitmap, midX, 52, 280, 140))
                                    .isEqualTo(0)
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }

            // 2. RTL boxedTable (group summary) followed by a table: column 0 in the summary box
            // must also render on the right half inside the frame.
            val groupPdf = File(outDir, "rtl_group_summary.pdf")
            NativePdfWriter(config).use { writer ->
                writer.boxedTable(
                    weights = floatArrayOf(1f, 1f),
                    rows = listOf(
                        listOf(
                            PdfCell.text("البداية", padding = rowPadding),
                            PdfCell.text("", padding = rowPadding)
                        )
                    ),
                    paddingPt = 4f,
                    spacingAfter = 8f
                )
                writer.table(weights = floatArrayOf(1f, 1f), header = header) {
                    row(
                        PdfCell.text("", padding = rowPadding),
                        PdfCell.text("معاملة", padding = rowPadding)
                    )
                }
                FileOutputStream(groupPdf).use { out -> writer.writeTo(out) }
            }

            ParcelFileDescriptor.open(groupPdf, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    assertThat(renderer.pageCount).isEqualTo(1)
                    renderer.openPage(0).use { page ->
                        val bitmap = Bitmap.createBitmap(
                            page.width,
                            page.height,
                            Bitmap.Config.ARGB_8888
                        )
                        try {
                            Canvas(bitmap).drawColor(Color.WHITE)
                            page.render(
                                bitmap,
                                null,
                                null,
                                PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                            )
                            // Inside the boxedTable frame (skipping outer border lines at x=20,280 y=20)
                            assertWithMessage("RTL group box col 0 (right)")
                                .that(countNonWhitePixelsInRect(bitmap, midX, 24, 276, 48))
                                .isGreaterThan(30)
                            assertWithMessage("RTL group box col 1 (left)")
                                .that(countNonWhitePixelsInRect(bitmap, 24, 24, midX, 48))
                                .isEqualTo(0)
                            // Data row below the box and table header renders col 1 on the left
                            assertWithMessage("RTL group table data col 1 (left)")
                                .that(countNonWhitePixelsInRect(bitmap, 20, 88, midX, 140))
                                .isGreaterThan(30)
                            assertWithMessage("RTL group table data col 0 (right)")
                                .that(countNonWhitePixelsInRect(bitmap, midX, 88, 280, 140))
                                .isEqualTo(0)
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
            }
        }

    private fun renderSingleParagraphPixels(
        pdfFile: File,
        text: String,
        isRtl: Boolean,
        align: PdfAlign = PdfAlign.START,
        pageWidthPt: Int = 240,
        pageHeightPt: Int = 80
    ): IntArray {
        val config = PdfPageConfig(
            pageWidthPt = pageWidthPt,
            pageHeightPt = pageHeightPt,
            marginLeftPt = 10f,
            marginRightPt = 10f,
            marginTopPt = 10f,
            marginBottomPt = 10f,
            baseFontSizePt = 16f,
            isRtl = isRtl
        )
        NativePdfWriter(config).use { writer ->
            writer.addParagraph(text, align = align)
            FileOutputStream(pdfFile).use { out -> writer.writeTo(out) }
        }
        return ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                assertThat(renderer.pageCount).isEqualTo(1)
                renderer.openPage(0).use { page ->
                    val bitmap = Bitmap.createBitmap(
                        page.width,
                        page.height,
                        Bitmap.Config.ARGB_8888
                    )
                    try {
                        Canvas(bitmap).drawColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        IntArray(bitmap.width * bitmap.height).also { pixels ->
                            bitmap.getPixels(
                                pixels,
                                0,
                                bitmap.width,
                                0,
                                0,
                                bitmap.width,
                                bitmap.height
                            )
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
    }

    private fun hasBlankHorizontalGap(
        bitmap: Bitmap,
        startY: Int,
        endY: Int
    ): Boolean {
        val rowPixels = IntArray(bitmap.width)
        var consecutiveBlank = 0
        for (y in startY.coerceAtLeast(0) until endY.coerceAtMost(bitmap.height)) {
            bitmap.getPixels(rowPixels, 0, bitmap.width, 0, y, bitmap.width, 1)
            if (rowPixels.all { it == Color.WHITE }) {
                consecutiveBlank++
                if (consecutiveBlank >= 6) return true
            } else {
                consecutiveBlank = 0
            }
        }
        return false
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

    private fun countNonWhitePixels(bitmap: Bitmap): Int =
        countNonWhitePixelsInBand(bitmap, 0, bitmap.height)

    private fun countNonWhitePixelsInBand(bitmap: Bitmap, startY: Int, endY: Int): Int =
        countNonWhitePixelsInRect(bitmap, 0, startY, bitmap.width, endY)

    private fun countNonWhitePixelsInRect(
        bitmap: Bitmap,
        startX: Int,
        startY: Int,
        endX: Int,
        endY: Int
    ): Int {
        val width = (endX - startX).coerceAtLeast(0)
        val height = (endY - startY).coerceAtLeast(0)
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, startX, startY, width, height)
        return pixels.count { it != Color.WHITE }
    }
}
