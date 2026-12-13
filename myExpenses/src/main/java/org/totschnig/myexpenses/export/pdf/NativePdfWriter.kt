package org.totschnig.myexpenses.export.pdf

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.AlignmentSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.view.View
import androidx.core.graphics.withTranslation
import androidx.core.text.layoutDirection
import java.io.OutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.EnumMap
import java.util.Locale
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.preference.PrefHandler
import org.totschnig.myexpenses.preference.PrefKey

private const val SMALL_FONT_FACTOR = 0.85f
private const val HEADER_FONT_FACTOR = 1.2f
private const val TITLE_FONT_FACTOR = 1.5f
private const val COLOR_INCOME = 0xFF006800.toInt()
private const val COLOR_EXPENSE = 0xFF800000.toInt()
private const val COLOR_TRANSFER = 0xFF000080.toInt()
private const val VIRTUAL_DPI_SCALE = 300f / 72f
private const val DEFAULT_FONT_SIZE = 12f
private const val DEFAULT_MARGIN_VERTICAL_RATIO = 0.04f
private const val DEFAULT_MARGIN_HORIZONTAL_RATIO = 0.06f
private const val HEADER_FOOTER_GAP_MAX = 10f
private const val MIN_EDGE_INSET_PT = 4f
private const val RULE_STROKE_PT = 0.5f
private const val VOID_STRIKE_STROKE_PT = 0.75f
private const val DEFAULT_LINE_SPACING_PT = 2f
private const val DEFAULT_BOX_PADDING_PT = 8f
private const val RULE_THICKNESS_PT = 1f
private const val MIN_SPLIT_LINES = 3
private const val MAX_CHROME_MARGIN_RATIO = 0.25f
private const val MAX_TABLE_HEADER_RATIO = 0.35f
private const val SAMPLE_PAGE_NUMBER = "999"

enum class PdfTextStyle(
    val factor: Float,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val color: Int? = null
) {
    NORMAL(1f),
    SMALL(SMALL_FONT_FACTOR),
    TITLE(TITLE_FONT_FACTOR, isBold = true),
    HEADER(HEADER_FONT_FACTOR, isUnderline = true),
    BOLD(1f, isBold = true),
    ITALIC(1f, isItalic = true),
    UNDERLINE(1f, isUnderline = true),
    INCOME(1f, color = COLOR_INCOME),
    EXPENSE(1f, color = COLOR_EXPENSE),
    TRANSFER(1f, color = COLOR_TRANSFER),
    INCOME_SMALL(SMALL_FONT_FACTOR, color = COLOR_INCOME),
    EXPENSE_SMALL(SMALL_FONT_FACTOR, color = COLOR_EXPENSE),
    TRANSFER_SMALL(SMALL_FONT_FACTOR, color = COLOR_TRANSFER),
    INCOME_BOLD(1f, isBold = true, color = COLOR_INCOME),
    EXPENSE_BOLD(1f, isBold = true, color = COLOR_EXPENSE),
    BALANCE_CHAPTER(HEADER_FONT_FACTOR, isBold = true),
    BALANCE_SECTION(1f, isBold = true)
}

class StyledTextBuilder {
    private val sb = SpannableStringBuilder()

    fun append(text: CharSequence, style: PdfTextStyle = PdfTextStyle.NORMAL) {
        val start = sb.length
        sb.append(text)
        val end = sb.length
        if (start == end) return
        style.color?.let {
            sb.setSpan(ForegroundColorSpan(it), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val typefaceStyle = when {
            style.isBold && style.isItalic -> Typeface.BOLD_ITALIC
            style.isBold -> Typeface.BOLD
            style.isItalic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        if (typefaceStyle != Typeface.NORMAL) {
            sb.setSpan(StyleSpan(typefaceStyle), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (style.isUnderline) {
            sb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (style.factor != 1f) {
            sb.setSpan(RelativeSizeSpan(style.factor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    fun build(): CharSequence = sb
}

fun buildStyledText(block: StyledTextBuilder.() -> Unit): CharSequence =
    StyledTextBuilder().apply(block).build()

@Suppress("MagicNumber")
enum class PaperSize(val widthPt: Int, val heightPt: Int) {
    A0(2384, 3370),
    A1(1684, 2384),
    A2(1191, 1684),
    A3(842, 1191),
    A4(595, 842),
    A5(420, 595),
    A6(297, 420),
    A7(210, 297),
    B0(2834, 4008),
    B1(2004, 2834),
    B2(1417, 2004),
    B3(1000, 1417),
    B4(708, 1000),
    B5(498, 708),
    B6(354, 498),
    B7(249, 354),
    LETTER(612, 792),
    LEGAL(612, 1008),
    TABLOID(792, 1224),
    EXECUTIVE(522, 756),
    LEDGER(1224, 792);

    fun dimensions(landscape: Boolean): Pair<Int, Int> =
        if (landscape) heightPt to widthPt else widthPt to heightPt

    companion object {
        fun fromName(name: String): PaperSize =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: A4
    }
}

enum class PdfAlign {
    START,
    CENTER,
    END,
    LEFT,
    RIGHT
}

data class PdfPadding(
    val top: Float = 0f,
    val bottom: Float = 0f,
    val start: Float = 0f,
    val end: Float = 0f
) {
    companion object {
        fun all(value: Float) = PdfPadding(top = value, bottom = value, start = value, end = value)
    }
}

data class PdfBorders(
    val top: Boolean = false,
    val bottom: Boolean = false,
    val left: Boolean = false,
    val right: Boolean = false
) {
    companion object {
        val NONE = PdfBorders()
    }
}

data class PdfCell(
    val items: List<Pair<CharSequence, PdfTextStyle>> = emptyList(),
    val align: PdfAlign = PdfAlign.START,
    val colSpan: Int = 1,
    val padding: PdfPadding = PdfPadding(),
    val borders: PdfBorders = PdfBorders.NONE,
    val itemSpacing: Float = DEFAULT_LINE_SPACING_PT
) {
    companion object {
        fun text(
            text: CharSequence?,
            style: PdfTextStyle = PdfTextStyle.NORMAL,
            align: PdfAlign = PdfAlign.START,
            colSpan: Int = 1,
            padding: PdfPadding = PdfPadding(),
            borders: PdfBorders = PdfBorders.NONE
        ): PdfCell = PdfCell(
            items = if (text == null) emptyList() else listOf(text to style),
            align = align,
            colSpan = colSpan,
            padding = padding,
            borders = borders
        )
    }
}

data class PdfPageConfig(
    val pageWidthPt: Int,
    val pageHeightPt: Int,
    val marginLeftPt: Float,
    val marginRightPt: Float,
    val marginTopPt: Float,
    val marginBottomPt: Float,
    val baseFontSizePt: Float,
    val isRtl: Boolean
)

private data class MeasuredCell(
    val cell: PdfCell,
    val widthPt: Float,
    val totalHeightPt: Float,
    val layouts: List<StaticLayout>
) {
    fun withoutTopBorder(): MeasuredCell = copy(
        cell = cell.copy(borders = cell.borders.copy(top = false))
    )
}

private data class MeasuredItem(
    val item: Pair<CharSequence, PdfTextStyle>,
    val layout: StaticLayout
)

private data class SplitCellResult(
    val head: MeasuredCell,
    val tail: MeasuredCell?
)

private data class SplitRowResult(
    val head: List<MeasuredCell>,
    val tail: List<MeasuredCell>
)

private fun resolveLayoutAlignment(
    align: PdfAlign,
    isDocRtl: Boolean,
    isParagraphRtl: Boolean
): Layout.Alignment {
    val visualAlign = when (align) {
        PdfAlign.START -> if (isDocRtl) PdfAlign.RIGHT else PdfAlign.LEFT
        PdfAlign.END -> if (isDocRtl) PdfAlign.LEFT else PdfAlign.RIGHT
        else -> align
    }
    return when (visualAlign) {
        PdfAlign.CENTER -> Layout.Alignment.ALIGN_CENTER

        PdfAlign.LEFT -> if (isParagraphRtl) {
            Layout.Alignment.ALIGN_OPPOSITE
        } else {
            Layout.Alignment.ALIGN_NORMAL
        }

        PdfAlign.RIGHT -> if (isParagraphRtl) {
            Layout.Alignment.ALIGN_NORMAL
        } else {
            Layout.Alignment.ALIGN_OPPOSITE
        }

        else -> Layout.Alignment.ALIGN_NORMAL
    }
}

private fun drawCellBorders(
    canvas: Canvas,
    linePaint: Paint,
    borders: PdfBorders,
    leftPt: Float,
    topPt: Float,
    rightPt: Float,
    bottomPt: Float
) {
    val l = leftPt * VIRTUAL_DPI_SCALE
    val t = topPt * VIRTUAL_DPI_SCALE
    val r = rightPt * VIRTUAL_DPI_SCALE
    val b = bottomPt * VIRTUAL_DPI_SCALE
    if (borders.top) canvas.drawLine(l, t, r, t, linePaint)
    if (borders.bottom) canvas.drawLine(l, b, r, b, linePaint)
    if (borders.left) canvas.drawLine(l, t, l, b, linePaint)
    if (borders.right) canvas.drawLine(r, t, r, b, linePaint)
}

private fun createTextPaint(style: PdfTextStyle, baseFontSizePt: Float): TextPaint = TextPaint(
    Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG
).apply {
    hinting = Paint.HINTING_OFF
    textSize = baseFontSizePt * style.factor * VIRTUAL_DPI_SCALE
    color = style.color ?: Color.BLACK
    typeface = when {
        style.isBold && style.isItalic -> Typeface.create(
            Typeface.DEFAULT,
            Typeface.BOLD_ITALIC
        )

        style.isBold -> Typeface.DEFAULT_BOLD

        style.isItalic -> Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)

        else -> Typeface.DEFAULT
    }
    isUnderlineText = style.isUnderline
}

private fun buildStaticLayout(
    text: CharSequence,
    paint: TextPaint,
    widthPt: Float,
    align: PdfAlign,
    isRtl: Boolean,
    maxLines: Int? = null
): StaticLayout {
    val widthPx = (widthPt * VIRTUAL_DPI_SCALE).toInt().coerceAtLeast(1)
    val textDir = if (isRtl) {
        TextDirectionHeuristics.FIRSTSTRONG_RTL
    } else {
        TextDirectionHeuristics.FIRSTSTRONG_LTR
    }
    val isParagraphRtl = textDir.isRtl(text, 0, text.length)
    val layoutAlign = resolveLayoutAlignment(align, isRtl, isParagraphRtl)
    val layoutText: CharSequence = if (align != PdfAlign.CENTER && '\n' in text) {
        val alignedText = SpannableStringBuilder(text)
        var paragraphStart = 0
        while (paragraphStart < text.length) {
            val newline = text.indexOf('\n', paragraphStart)
            val paragraphEnd = if (newline == -1) text.length else newline + 1
            val paragraphRtl = textDir.isRtl(text, paragraphStart, paragraphEnd - paragraphStart)
            alignedText.setSpan(
                AlignmentSpan.Standard(resolveLayoutAlignment(align, isRtl, paragraphRtl)),
                paragraphStart,
                paragraphEnd,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            paragraphStart = paragraphEnd
        }
        alignedText
    } else {
        text
    }
    return StaticLayout.Builder.obtain(layoutText, 0, layoutText.length, paint, widthPx)
        .setAlignment(layoutAlign)
        .setTextDirection(textDir)
        .setIncludePad(false)
        .apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                setUseLineSpacingFromFallbacks(true)
            }
            if (maxLines != null) {
                setMaxLines(maxLines)
                setEllipsize(TextUtils.TruncateAt.END)
            }
        }
        .build()
}

private val HEADER_SLOTS = listOf(
    PrefKey.PRINT_HEADER_LEFT to PdfAlign.LEFT,
    PrefKey.PRINT_HEADER_CENTER to PdfAlign.CENTER,
    PrefKey.PRINT_HEADER_RIGHT to PdfAlign.RIGHT
)

private val FOOTER_SLOTS = listOf(
    PrefKey.PRINT_FOOTER_LEFT to PdfAlign.LEFT,
    PrefKey.PRINT_FOOTER_CENTER to PdfAlign.CENTER,
    PrefKey.PRINT_FOOTER_RIGHT to PdfAlign.RIGHT
)

private fun formatChromeText(
    prefHandler: PrefHandler,
    key: PrefKey,
    appName: String,
    formattedDate: String,
    pageText: String
): String? = prefHandler.getString(key)
    ?.takeIf { it.isNotEmpty() }
    ?.replace("{generator}", appName)
    ?.replace("{page}", pageText)
    ?.replace("{date}", formattedDate)

private fun buildPageConfig(
    context: Context,
    prefHandler: PrefHandler,
    locale: Locale
): PdfPageConfig {
    val paperName = prefHandler.requireString(
        PrefKey.PRINT_PAPER_FORMAT,
        PdfPrinter.defaultPaperSize(context)
    )
    val isLandscape = prefHandler.getString(
        PrefKey.PRINT_PAPER_ORIENTATION,
        context.getString(R.string.orientation_portrait)
    ) == context.getString(R.string.orientation_landscape)
    val (widthPt, heightPt) = PaperSize.fromName(paperName).dimensions(isLandscape)

    val baseFontSize = prefHandler.getFloat(PrefKey.PRINT_FONT_SIZE, DEFAULT_FONT_SIZE)
    val isRtl = locale.layoutDirection == View.LAYOUT_DIRECTION_RTL
    val marginLeftPt = widthPt * prefHandler.getFloat(
        PrefKey.PRINT_MARGIN_LEFT,
        DEFAULT_MARGIN_HORIZONTAL_RATIO
    )
    val marginRightPt = widthPt * prefHandler.getFloat(
        PrefKey.PRINT_MARGIN_RIGHT,
        DEFAULT_MARGIN_HORIZONTAL_RATIO
    )
    val contentWidthPt = (widthPt - marginLeftPt - marginRightPt).coerceAtLeast(1f)
    val rawTop = heightPt * prefHandler.getFloat(
        PrefKey.PRINT_MARGIN_TOP,
        DEFAULT_MARGIN_VERTICAL_RATIO
    )
    val rawBottom = heightPt * prefHandler.getFloat(
        PrefKey.PRINT_MARGIN_BOTTOM,
        DEFAULT_MARGIN_VERTICAL_RATIO
    )

    val dateFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale)
    val formattedDate = LocalDate.now().format(dateFormatter)
    val appName = context.getString(R.string.app_name)
    val chromePaint = createTextPaint(PdfTextStyle.NORMAL, baseFontSize)
    val gapPt = minOf(baseFontSize, HEADER_FOOTER_GAP_MAX)
    val maxChromeMarginPt = heightPt * MAX_CHROME_MARGIN_RATIO

    fun requiredMarginFor(slots: List<Pair<PrefKey, PdfAlign>>): Float {
        val maxChromeHeightPt = slots.mapNotNull { (key, align) ->
            formatChromeText(prefHandler, key, appName, formattedDate, SAMPLE_PAGE_NUMBER)?.let {
                buildStaticLayout(it, chromePaint, contentWidthPt, align, isRtl).height /
                    VIRTUAL_DPI_SCALE
            }
        }.maxOrNull() ?: 0f
        return if (maxChromeHeightPt > 0f) {
            (maxChromeHeightPt + gapPt + MIN_EDGE_INSET_PT).coerceAtMost(maxChromeMarginPt)
        } else {
            0f
        }
    }

    return PdfPageConfig(
        pageWidthPt = widthPt,
        pageHeightPt = heightPt,
        marginLeftPt = marginLeftPt,
        marginRightPt = marginRightPt,
        marginTopPt = rawTop.coerceAtLeast(requiredMarginFor(HEADER_SLOTS)),
        marginBottomPt = rawBottom.coerceAtLeast(requiredMarginFor(FOOTER_SLOTS)),
        baseFontSizePt = baseFontSize,
        isRtl = isRtl
    )
}

private fun buildChromeDrawer(
    context: Context,
    prefHandler: PrefHandler,
    locale: Locale
): (NativePdfWriter, Int) -> Unit {
    val dateFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale)
    val appName = context.getString(R.string.app_name)
    return { writer, pageNum ->
        val formattedDate = LocalDate.now().format(dateFormatter)
        val pageText = pageNum.toString()
        for ((key, align) in HEADER_SLOTS) {
            formatChromeText(prefHandler, key, appName, formattedDate, pageText)?.let {
                writer.drawChromeText(it, align, isHeader = true)
            }
        }
        for ((key, align) in FOOTER_SLOTS) {
            formatChromeText(prefHandler, key, appName, formattedDate, pageText)?.let {
                writer.drawChromeText(it, align, isHeader = false)
            }
        }
    }
}

/**
 * Vector PDF writer backed by Android's [PdfDocument] and [StaticLayout].
 * Uses Android's native HarfBuzz text shaping and system font fallback chain,
 * supporting variable fonts, complex scripts (Tamil, Indic, Khmer, Thai, etc.),
 * CJK, Emoji, and RTL/BiDi without bundling or scanning font files.
 */
@Suppress("TooManyFunctions")
class NativePdfWriter(
    private val config: PdfPageConfig,
    private val onDrawPageChrome: ((NativePdfWriter, Int) -> Unit)? = null
) : AutoCloseable {

    private val pdf = PdfDocument()
    private var currentPage: PdfDocument.Page? = null
    private val currentCanvas: Canvas
        get() = checkNotNull(currentPage) { "Cannot draw after writeTo() or close()" }.canvas
    private var pageNumber = 0
    private var cursorY = config.marginTopPt
    private var pageContentStartY = config.marginTopPt

    val isRtl: Boolean
        get() = config.isRtl

    val contentWidthPt: Float
        get() = config.pageWidthPt - config.marginLeftPt - config.marginRightPt

    private val contentBottomPt: Float
        get() = config.pageHeightPt - config.marginBottomPt

    private val paintCache = EnumMap<PdfTextStyle, TextPaint>(PdfTextStyle::class.java)

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = RULE_STROKE_PT * VIRTUAL_DPI_SCALE
    }

    private val voidStrikePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.RED
        strokeWidth = VOID_STRIKE_STROKE_PT * VIRTUAL_DPI_SCALE
    }

    private var activeTableHeader: List<MeasuredCell>? = null
    private var pendingTableHeader: List<MeasuredCell>? = null

    init {
        startNewPage()
    }

    private fun startNewPage() {
        currentPage?.let { pdf.finishPage(it) }
        currentPage = null
        pageNumber++
        val info = PdfDocument.PageInfo.Builder(
            config.pageWidthPt,
            config.pageHeightPt,
            pageNumber
        ).create()
        val page = pdf.startPage(info)
        page.canvas.scale(1f / VIRTUAL_DPI_SCALE, 1f / VIRTUAL_DPI_SCALE)
        currentPage = page
        cursorY = config.marginTopPt
        onDrawPageChrome?.invoke(this, pageNumber)

        val header = activeTableHeader
        if (header != null) {
            drawMeasuredRow(
                header,
                strikeThrough = false,
                allowPageBreak = false,
                allowSplit = false,
                insetPt = 0f
            )
        }
        pageContentStartY = cursorY
    }

    private fun ensureSpace(heightPt: Float) {
        if (cursorY + heightPt > contentBottomPt && cursorY > pageContentStartY) {
            startNewPage()
        }
    }

    private fun buildLayout(
        text: CharSequence,
        style: PdfTextStyle,
        widthPt: Float,
        align: PdfAlign,
        maxLines: Int? = null
    ): StaticLayout {
        val paint = paintCache.getOrPut(style) { createTextPaint(style, config.baseFontSizePt) }
        return buildStaticLayout(text, paint, widthPt, align, config.isRtl, maxLines)
    }

    fun addParagraph(
        text: CharSequence,
        style: PdfTextStyle = PdfTextStyle.NORMAL,
        align: PdfAlign = PdfAlign.START,
        spacingBefore: Float = 0f,
        spacingAfter: Float = 0f
    ) {
        val layout = buildLayout(text, style, contentWidthPt, align)
        val heightPt = layout.height / VIRTUAL_DPI_SCALE
        if (cursorY > pageContentStartY) {
            cursorY += spacingBefore
        }
        drawMeasuredRow(
            measured = listOf(
                MeasuredCell(
                    cell = PdfCell.text(text, style, align),
                    widthPt = contentWidthPt,
                    totalHeightPt = heightPt,
                    layouts = listOf(layout)
                )
            ),
            strikeThrough = false,
            allowPageBreak = true,
            allowSplit = true,
            insetPt = 0f
        )
        cursorY += spacingAfter
    }

    fun boxedTable(
        weights: FloatArray,
        rows: List<List<PdfCell>>,
        paddingPt: Float = DEFAULT_BOX_PADDING_PT,
        spacingBefore: Float = 0f,
        spacingAfter: Float = 0f
    ) {
        val innerWidthPt = (contentWidthPt - paddingPt * 2).coerceAtLeast(1f)
        val measuredRows = rows.map { measureRow(weights, it, innerWidthPt) }
        val innerHeightPt = measuredRows.sumOf { row ->
            (row.maxOfOrNull { it.totalHeightPt } ?: 0f).toDouble()
        }.toFloat()
        val totalHeightPt = paddingPt * 2 + innerHeightPt

        ensureSpace(spacingBefore + totalHeightPt)
        cursorY += spacingBefore
        val boxTop = cursorY
        val boxBottom = boxTop + totalHeightPt

        currentCanvas.drawRect(
            config.marginLeftPt * VIRTUAL_DPI_SCALE,
            boxTop * VIRTUAL_DPI_SCALE,
            (config.pageWidthPt - config.marginRightPt) * VIRTUAL_DPI_SCALE,
            boxBottom * VIRTUAL_DPI_SCALE,
            linePaint
        )

        cursorY = boxTop + paddingPt
        for (measured in measuredRows) {
            drawMeasuredRow(
                measured = measured,
                strikeThrough = false,
                allowPageBreak = false,
                insetPt = paddingPt
            )
        }
        cursorY = boxBottom + spacingAfter
    }

    fun table(
        weights: FloatArray,
        header: List<PdfCell>? = null,
        spacingBefore: Float = 0f,
        spacingAfter: Float = 0f,
        block: TableScope.() -> Unit
    ) {
        if (cursorY > pageContentStartY) {
            cursorY += spacingBefore
        }
        val measuredHeader = header?.let { cells ->
            val maxHeaderHeightPt = (contentBottomPt - config.marginTopPt) * MAX_TABLE_HEADER_RATIO
            measureRow(weights, cells, contentWidthPt).map { cell ->
                constrainCellHeight(cell, maxHeaderHeightPt)
            }
        }
        pendingTableHeader = measuredHeader
        try {
            TableScope(weights).block()
        } finally {
            pendingTableHeader = null
            activeTableHeader = null
            cursorY += spacingAfter
        }
    }

    private fun placeInitialHeader(
        header: List<MeasuredCell>,
        firstRow: List<MeasuredCell>
    ) {
        val wasAtFreshPageTop = cursorY <= pageContentStartY
        val headerHeightPt = header.maxOfOrNull { it.totalHeightPt } ?: 0f
        val firstRowHeightPt = firstRow.maxOfOrNull { it.totalHeightPt } ?: 0f
        val spaceAfterHeader = contentBottomPt - cursorY - headerHeightPt
        val fitsOnCurrentPage = wasAtFreshPageTop ||
            firstRowHeightPt <= spaceAfterHeader ||
            splitRow(
                measured = firstRow,
                maxHeightPt = spaceAfterHeader,
                isFirstSlice = true,
                forceAtLeastOneLine = false
            ) != null

        activeTableHeader = header
        if (fitsOnCurrentPage) {
            renderMeasuredRow(
                header,
                strikeThrough = false,
                insetPt = 0f,
                centerVertically = true
            )
            if (wasAtFreshPageTop) {
                pageContentStartY = cursorY
            }
        } else {
            startNewPage()
        }
    }

    inner class TableScope(private val weights: FloatArray) {
        fun row(vararg cells: PdfCell, strikeThrough: Boolean = false) {
            row(cells.asList(), strikeThrough)
        }

        fun row(cells: List<PdfCell>, strikeThrough: Boolean = false) {
            val measured = measureRow(weights, cells, contentWidthPt)
            pendingTableHeader?.let { header ->
                pendingTableHeader = null
                placeInitialHeader(header, measured)
            }
            drawMeasuredRow(
                measured,
                strikeThrough,
                allowPageBreak = true,
                allowSplit = true,
                insetPt = 0f
            )
        }

        fun divider() {
            ensureSpace(DEFAULT_LINE_SPACING_PT * 2 + RULE_THICKNESS_PT)
            cursorY += DEFAULT_LINE_SPACING_PT
            currentCanvas.drawLine(
                config.marginLeftPt * VIRTUAL_DPI_SCALE,
                cursorY * VIRTUAL_DPI_SCALE,
                (config.pageWidthPt - config.marginRightPt) * VIRTUAL_DPI_SCALE,
                cursorY * VIRTUAL_DPI_SCALE,
                linePaint
            )
            cursorY += RULE_THICKNESS_PT + DEFAULT_LINE_SPACING_PT
        }
    }

    private fun computeContentHeightPt(layouts: List<StaticLayout>, itemSpacing: Float): Float {
        if (layouts.isEmpty()) return 0f
        return layouts.sumOf { (it.height / VIRTUAL_DPI_SCALE).toDouble() }.toFloat() +
            (layouts.size - 1) * itemSpacing
    }

    private fun measureRow(
        weights: FloatArray,
        cells: List<PdfCell>,
        availableWidthPt: Float
    ): List<MeasuredCell> {
        val totalWeight = weights.sum()
        val colWidths = weights.map { availableWidthPt * (it / totalWeight) }
        var colIdx = 0
        return cells.map { cell ->
            val spanWidth = (0 until cell.colSpan)
                .sumOf { colWidths[colIdx + it].toDouble() }
                .toFloat()
            val innerWidth = (spanWidth - cell.padding.start - cell.padding.end).coerceAtLeast(1f)
            val layouts = cell.items.map { item ->
                buildLayout(item.first, item.second, innerWidth, cell.align)
            }
            val contentHeightPt = computeContentHeightPt(layouts, cell.itemSpacing)
            val totalHeightPt = cell.padding.top + contentHeightPt + cell.padding.bottom
            colIdx += cell.colSpan
            MeasuredCell(cell, spanWidth, totalHeightPt, layouts)
        }
    }

    private fun constrainCellHeight(
        measured: MeasuredCell,
        maxHeightPt: Float
    ): MeasuredCell {
        if (measured.totalHeightPt <= maxHeightPt) return measured
        val cell = measured.cell
        val innerWidthPt = (measured.widthPt - cell.padding.start - cell.padding.end)
            .coerceAtLeast(1f)
        val availableContentPt = (maxHeightPt - cell.padding.top - cell.padding.bottom)
            .coerceAtLeast(0f)
        val entries = mutableListOf<MeasuredItem>()
        var usedPt = 0f

        for ((item, layout) in cell.items.zip(measured.layouts)) {
            val spacingPt = if (entries.isEmpty()) 0f else cell.itemSpacing
            val itemHeightPt = layout.height / VIRTUAL_DPI_SCALE
            if (usedPt + spacingPt + itemHeightPt <= availableContentPt) {
                entries.add(MeasuredItem(item, layout))
                usedPt += spacingPt + itemHeightPt
            } else {
                val fittingLines =
                    countFittingLines(layout, availableContentPt - usedPt - spacingPt)
                val targetLines = fittingLines.takeIf { it > 0 } ?: if (entries.isEmpty()) 1 else 0
                if (targetLines > 0) {
                    val truncated = buildLayout(
                        item.first,
                        item.second,
                        innerWidthPt,
                        cell.align,
                        maxLines = targetLines
                    )
                    entries.add(MeasuredItem(item, truncated))
                }
                break
            }
        }
        return buildMeasuredCell(cell, measured.widthPt, entries)
    }

    private fun drawMeasuredRow(
        measured: List<MeasuredCell>,
        strikeThrough: Boolean,
        allowPageBreak: Boolean,
        allowSplit: Boolean = false,
        insetPt: Float
    ) {
        if (!allowPageBreak || !allowSplit) {
            if (allowPageBreak) {
                ensureSpace(measured.maxOfOrNull { it.totalHeightPt } ?: 0f)
            }
            renderMeasuredRow(measured, strikeThrough, insetPt, centerVertically = true)
            return
        }

        var remaining = measured
        var isFirstSlice = true

        while ((remaining.maxOfOrNull { it.totalHeightPt } ?: 0f) > contentBottomPt - cursorY) {
            val atFreshPageTop = cursorY <= pageContentStartY
            val splitResult = splitRow(
                measured = remaining,
                maxHeightPt = contentBottomPt - cursorY,
                isFirstSlice = isFirstSlice,
                forceAtLeastOneLine = atFreshPageTop
            )
            if (splitResult == null) {
                if (atFreshPageTop) break
                startNewPage()
            } else {
                renderMeasuredRow(
                    splitResult.head,
                    strikeThrough = strikeThrough,
                    insetPt = insetPt,
                    centerVertically = false
                )
                startNewPage()
                remaining = splitResult.tail
                isFirstSlice = false
            }
        }

        val finalRow = if (isFirstSlice) remaining else remaining.map { it.withoutTopBorder() }
        renderMeasuredRow(
            finalRow,
            strikeThrough = strikeThrough,
            insetPt = insetPt,
            centerVertically = isFirstSlice
        )
    }

    private fun splitRow(
        measured: List<MeasuredCell>,
        maxHeightPt: Float,
        isFirstSlice: Boolean,
        forceAtLeastOneLine: Boolean
    ): SplitRowResult? {
        val splits = measured.map { cell ->
            splitCell(cell, maxHeightPt, isFirstSlice, forceAtLeastOneLine) ?: return null
        }
        return if (splits.none { it.tail != null }) {
            null
        } else {
            SplitRowResult(
                head = splits.map { it.head },
                tail = measured.zip(splits) { original, split ->
                    split.tail ?: buildMeasuredCell(original.cell, original.widthPt, emptyList())
                }
            )
        }
    }

    private fun splitCell(
        measuredCell: MeasuredCell,
        maxHeightPt: Float,
        isFirstSlice: Boolean,
        forceAtLeastOneLine: Boolean
    ): SplitCellResult? {
        val cell = measuredCell.cell
        val headCellTemplate = cell.copy(
            padding = cell.padding.copy(bottom = 0f),
            borders = cell.borders.copy(top = isFirstSlice && cell.borders.top, bottom = false)
        )
        if (measuredCell.layouts.isEmpty()) {
            return SplitCellResult(
                head = buildMeasuredCell(headCellTemplate, measuredCell.widthPt, emptyList()),
                tail = null
            )
        }

        val (head, tail) = partitionCellItems(
            measuredCell = measuredCell,
            availableContentPt = maxHeightPt - cell.padding.top,
            forceAtLeastOneLine = forceAtLeastOneLine
        )
        val meetsMinLines = forceAtLeastOneLine ||
            tail.isEmpty() ||
            head.sumOf { it.layout.lineCount } >= MIN_SPLIT_LINES
        return if (head.isEmpty() || !meetsMinLines) {
            null
        } else {
            SplitCellResult(
                head = buildMeasuredCell(headCellTemplate, measuredCell.widthPt, head),
                tail = tail.takeIf { it.isNotEmpty() }?.let {
                    buildMeasuredCell(cell, measuredCell.widthPt, it)
                }
            )
        }
    }

    private fun partitionCellItems(
        measuredCell: MeasuredCell,
        availableContentPt: Float,
        forceAtLeastOneLine: Boolean
    ): Pair<List<MeasuredItem>, List<MeasuredItem>> {
        val cell = measuredCell.cell
        val head = mutableListOf<MeasuredItem>()
        val tail = mutableListOf<MeasuredItem>()

        var usedContentPt = 0f
        var idx = 0
        while (idx < measuredCell.layouts.size) {
            val spacingBefore = if (head.isEmpty()) 0f else cell.itemSpacing
            val itemHeightPt = measuredCell.layouts[idx].height / VIRTUAL_DPI_SCALE
            if (usedContentPt + spacingBefore + itemHeightPt > availableContentPt) break
            head.add(MeasuredItem(cell.items[idx], measuredCell.layouts[idx]))
            usedContentPt += spacingBefore + itemHeightPt
            idx++
        }

        if (idx < measuredCell.layouts.size) {
            val spacingBefore = if (head.isEmpty()) 0f else cell.itemSpacing
            val innerWidthPt =
                (measuredCell.widthPt - cell.padding.start - cell.padding.end).coerceAtLeast(1f)
            val (splitHead, splitTail) = splitLayoutItem(
                entry = MeasuredItem(cell.items[idx], measuredCell.layouts[idx]),
                maxHeightPt = availableContentPt - usedContentPt - spacingBefore,
                innerWidthPt = innerWidthPt,
                align = cell.align,
                forceAtLeastOneLine = head.isEmpty() && forceAtLeastOneLine
            )
            splitHead?.let(head::add)
            splitTail?.let(tail::add)
            for (rest in idx + 1 until measuredCell.layouts.size) {
                tail.add(MeasuredItem(cell.items[rest], measuredCell.layouts[rest]))
            }
        }
        return head to tail
    }

    private fun splitLayoutItem(
        entry: MeasuredItem,
        maxHeightPt: Float,
        innerWidthPt: Float,
        align: PdfAlign,
        forceAtLeastOneLine: Boolean
    ): Pair<MeasuredItem?, MeasuredItem?> {
        val layout = entry.layout
        val fittingLines = countFittingLines(layout, maxHeightPt)
        val linesToTake = fittingLines.takeIf { it > 0 } ?: if (forceAtLeastOneLine) 1 else 0
        val text = entry.item.first
        val style = entry.item.second

        return when {
            linesToTake == 0 -> null to entry

            linesToTake >= layout.lineCount -> entry to null

            else -> {
                val splitOffset = layout.getLineStart(linesToTake)
                if (splitOffset in 1 until text.length) {
                    val headEnd =
                        if (text[splitOffset - 1] == '\n') splitOffset - 1 else splitOffset
                    val headText = text.subSequence(0, headEnd)
                    val tailText = text.subSequence(splitOffset, text.length)
                    val headEntry = MeasuredItem(
                        headText to style,
                        buildLayout(headText, style, innerWidthPt, align)
                    )
                    val tailEntry = MeasuredItem(
                        tailText to style,
                        buildLayout(tailText, style, innerWidthPt, align)
                    )
                    headEntry to tailEntry
                } else {
                    entry to null
                }
            }
        }
    }

    private fun buildMeasuredCell(
        cell: PdfCell,
        widthPt: Float,
        entries: List<MeasuredItem>
    ): MeasuredCell {
        val layouts = entries.map { it.layout }
        val contentPt = computeContentHeightPt(layouts, cell.itemSpacing)
        return MeasuredCell(
            cell = cell.copy(items = entries.map { it.item }),
            widthPt = widthPt,
            totalHeightPt = cell.padding.top + contentPt + cell.padding.bottom,
            layouts = layouts
        )
    }

    private fun countFittingLines(layout: StaticLayout, maxHeightPt: Float): Int {
        if (maxHeightPt <= 0f) return 0
        val maxHeightPx = maxHeightPt * VIRTUAL_DPI_SCALE
        var fitting = 0
        for (line in 0 until layout.lineCount) {
            if (layout.getLineBottom(line) <= maxHeightPx) {
                fitting = line + 1
            } else {
                break
            }
        }
        return fitting
    }

    private fun renderMeasuredRow(
        measured: List<MeasuredCell>,
        strikeThrough: Boolean,
        insetPt: Float,
        centerVertically: Boolean
    ) {
        val rowHeightPt = measured.maxOfOrNull { it.totalHeightPt } ?: 0f
        val canvas = currentCanvas
        val rowTop = cursorY
        val rowBottom = rowTop + rowHeightPt
        val leftBoundPt = config.marginLeftPt + insetPt
        val rightBoundPt = config.pageWidthPt - config.marginRightPt - insetPt

        var x = if (config.isRtl) rightBoundPt else leftBoundPt
        for ((cell, widthPt, totalHeightPt, layouts) in measured) {
            val cellLeft = if (config.isRtl) x - widthPt else x
            val cellRight = cellLeft + widthPt
            val padding = cell.padding
            val innerContentH = totalHeightPt - padding.top - padding.bottom
            val availableInnerH = rowHeightPt - padding.top - padding.bottom
            var y = rowTop + padding.top + if (centerVertically) {
                ((availableInnerH - innerContentH) / 2f).coerceAtLeast(0f)
            } else {
                0f
            }
            val textLeftPt = cellLeft + if (config.isRtl) padding.end else padding.start

            for (layout in layouts) {
                canvas.withTranslation(
                    textLeftPt * VIRTUAL_DPI_SCALE,
                    y * VIRTUAL_DPI_SCALE
                ) {
                    layout.draw(this)
                }
                y += layout.height / VIRTUAL_DPI_SCALE + cell.itemSpacing
            }
            drawCellBorders(
                canvas,
                linePaint,
                cell.borders,
                cellLeft,
                rowTop,
                cellRight,
                rowBottom
            )
            x = if (config.isRtl) cellLeft else cellRight
        }

        if (strikeThrough) {
            val midY = (rowTop + rowBottom) / 2f * VIRTUAL_DPI_SCALE
            canvas.drawLine(
                leftBoundPt * VIRTUAL_DPI_SCALE,
                midY,
                rightBoundPt * VIRTUAL_DPI_SCALE,
                midY,
                voidStrikePaint
            )
        }
        cursorY = rowBottom
    }

    fun drawChromeText(text: String, align: PdfAlign, isHeader: Boolean) {
        val gapPt = minOf(config.baseFontSizePt, HEADER_FOOTER_GAP_MAX)
        val reservedMarginPt = if (isHeader) config.marginTopPt else config.marginBottomPt
        val availableChromePt = (reservedMarginPt - gapPt - MIN_EDGE_INSET_PT).coerceAtLeast(0f)

        var layout = buildLayout(text, PdfTextStyle.NORMAL, contentWidthPt, align)
        if (availableChromePt > 0f && layout.height / VIRTUAL_DPI_SCALE > availableChromePt) {
            val maxLines = countFittingLines(layout, availableChromePt).coerceAtLeast(1)
            layout = buildLayout(text, PdfTextStyle.NORMAL, contentWidthPt, align, maxLines)
        }

        val heightPt = layout.height / VIRTUAL_DPI_SCALE
        val yPt = if (isHeader) {
            (config.marginTopPt - heightPt - gapPt).coerceAtLeast(MIN_EDGE_INSET_PT)
        } else {
            val maxY = (config.pageHeightPt - heightPt - MIN_EDGE_INSET_PT).coerceAtLeast(0f)
            (config.pageHeightPt - config.marginBottomPt + gapPt).coerceAtMost(maxY)
        }
        currentCanvas.withTranslation(
            config.marginLeftPt * VIRTUAL_DPI_SCALE,
            yPt * VIRTUAL_DPI_SCALE
        ) {
            layout.draw(this)
        }
    }

    fun writeTo(outputStream: OutputStream) {
        currentPage?.let { pdf.finishPage(it) }
        currentPage = null
        pdf.writeTo(outputStream)
    }

    override fun close() {
        currentPage?.let { pdf.finishPage(it) }
        currentPage = null
        pdf.close()
    }

    companion object {
        fun fromPreferences(
            context: Context,
            prefHandler: PrefHandler,
            locale: Locale = context.resources.configuration.locales[0] ?: Locale.getDefault()
        ): NativePdfWriter = NativePdfWriter(
            config = buildPageConfig(context, prefHandler, locale),
            onDrawPageChrome = buildChromeDrawer(context, prefHandler, locale)
        )
    }
}
