package org.totschnig.myexpenses.compose.transactions

import android.content.Context
import android.content.res.Resources
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.text.Typography.ellipsis
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.CharIcon
import org.totschnig.myexpenses.compose.HierarchicalMenu
import org.totschnig.myexpenses.compose.Icon
import org.totschnig.myexpenses.compose.LocalColors
import org.totschnig.myexpenses.compose.Menu
import org.totschnig.myexpenses.compose.calculateOnColor
import org.totschnig.myexpenses.compose.conditional
import org.totschnig.myexpenses.compose.emToDp
import org.totschnig.myexpenses.compose.optional
import org.totschnig.myexpenses.compose.size
import org.totschnig.myexpenses.db2.FLAG_EXPENSE
import org.totschnig.myexpenses.db2.FLAG_INCOME
import org.totschnig.myexpenses.db2.FLAG_NEUTRAL
import org.totschnig.myexpenses.db2.FLAG_TRANSFER
import org.totschnig.myexpenses.model.CrStatus
import org.totschnig.myexpenses.model.CurrencyUnit
import org.totschnig.myexpenses.model.Money
import org.totschnig.myexpenses.preference.ColorSource
import org.totschnig.myexpenses.preference.TagStyle
import org.totschnig.myexpenses.provider.SPLIT_CATID
import org.totschnig.myexpenses.provider.STATUS_ARCHIVE
import org.totschnig.myexpenses.ui.DisplayParty
import org.totschnig.myexpenses.viewmodel.ResolvedExtraInfo
import org.totschnig.myexpenses.viewmodel.data.ExtraIcons
import org.totschnig.myexpenses.viewmodel.data.IIconInfo
import org.totschnig.myexpenses.viewmodel.data.Tag
import org.totschnig.myexpenses.viewmodel.data.Trade
import org.totschnig.myexpenses.viewmodel.data.TradeType
import org.totschnig.myexpenses.viewmodel.data.Transaction2
import org.totschnig.myexpenses.viewmodel.data.getIndicatorCharForLabel
import org.totschnig.myexpenses.viewmodel.data.getIndicatorPrefixForLabel

val inlineIconSize = 13.sp
const val ANNOTATION_TAG = "TAG_BG"

abstract class ItemRenderer(
    private val withCategoryIcon: Boolean,
    private val colorSource: ColorSource,
    private val onToggleCrStatus: ((Long) -> Unit)?,
    protected val withAccountLabel: Boolean,
    protected val tagStyle: TagStyle,
    private val iconResolver: (Resources, String) -> IIconInfo?
) {

    fun Transaction2.buildPrimaryInfo(
        context: Context,
        resolvedExtraInfo: ResolvedExtraInfo?,
        forLegacy: Boolean
    ) = buildAnnotatedString {
        val trade = (resolvedExtraInfo as? ResolvedExtraInfo.Trade)?.trade
        val labels = when (resolvedExtraInfo) {
            is ResolvedExtraInfo.Split -> resolvedExtraInfo.items.joinToString { it.first }

            is ResolvedExtraInfo.Trade -> context.getString(resolvedExtraInfo.trade.type.label) +
                " " +
                resolvedExtraInfo.trade.assetSymbol

            null -> null
        }
        if (isSplit && labels == null) {
            append(context.getString(R.string.split_transaction))
        } else {
            (labels ?: categoryPath)?.let {
                if (forLegacy) {
                    append(it)
                } else {
                    withStyle(style = SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(it)
                    }
                }
            }
            if (isTransfer && trade == null) {
                if (categoryPath != null) append(" (")
                val labelToShow = accountLabel.takeIf { withAccountLabel }
                labelToShow?.let { append("$it ") }
                if (forLegacy || labelToShow != null) {
                    append(getIndicatorPrefixForLabel(displayAmount.amountMinor))
                }
                transferAccountLabel?.let { append(it) }
                if (categoryPath != null) append(")")
            }
        }
    }

    @Composable
    fun Transaction2.buildSecondaryInfo(
        context: Context,
        withTags: Boolean,
        resolvedExtraInfo: ResolvedExtraInfo? = null,
        tagStyle: TagStyle = TagStyle.OUTLINE
    ): Pair<AnnotatedString, List<String>> {
        val attachmentIcon = if (attachmentCount > 0) "paperclip" else null
        val trade = (resolvedExtraInfo as? ResolvedExtraInfo.Trade)?.trade
        val methodInfo = getMethodInfo(context)
        val methodIcon = methodInfo?.second
        return buildAnnotatedString {
            methodIcon?.let {
                appendInlineContent(it, methodInfo.first)
                append(" ")
            }
            referenceNumber?.takeIf { it.isNotEmpty() }?.let {
                append("$it ")
            }
            comment?.takeIf { it.isNotEmpty() }?.let {
                withStyle(style = SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(
                        if (comment.length > 100) {
                            comment.take(100) + ellipsis
                        } else {
                            comment
                        }
                    )
                }
            }
            (trade?.peerAccount?.second ?: party?.displayName)?.let {
                if (length > 0) {
                    append(COMMENT_SEPARATOR)
                }
                withStyle(style = SpanStyle(textDecoration = TextDecoration.Underline)) {
                    append(it)
                }
            }
            tagList.takeIf { withTags && it.isNotEmpty() }?.let { list ->
                if (length > 0) {
                    append(COMMENT_SEPARATOR)
                }
                list.forEachIndexed { index, pair ->
                    pushStringAnnotation(
                        tag = ANNOTATION_TAG,
                        annotation = pair.color?.toString() ?: "null"
                    )
                    val textColor = if (tagStyle == TagStyle.FILLED) {
                        val bgColor = pair.color?.let { Color(it) }
                            ?: MaterialTheme.colorScheme.surfaceVariant
                        bgColor.calculateOnColor()
                    } else {
                        null
                    }
                    if (textColor != null) {
                        withStyle(style = SpanStyle(color = textColor)) {
                            append("\u00A0")
                            append(pair.label)
                            append("\u00A0")
                        }
                    } else {
                        append("\u00A0")
                        append(pair.label)
                        append("\u00A0")
                    }
                    pop()
                    if (index < list.size - 1) {
                        append(" ")
                    }
                }
            }
            attachmentIcon?.let {
                append(" ")
                appendInlineContent(
                    it,
                    context.getString(R.string.content_description_attachment)
                )
                if (attachmentCount > 1) {
                    append("($attachmentCount)")
                }
            }
        } to listOfNotNull(methodIcon, attachmentIcon)
    }

    @Composable
    abstract fun RowScope.RenderInner(
        transaction: Transaction2,
        resolvedExtraInfo: ResolvedExtraInfo? = null
    )

    abstract fun Modifier.height(): Modifier

    @Composable
    fun Render(
        transaction: Transaction2,
        modifier: Modifier = Modifier,
        selectionHandler: SelectionHandler? = null,
        menuGenerator: (Transaction2) -> Menu? = { null },
        resolvedExtraInfo: ResolvedExtraInfo? = null,
        padding: PaddingValues = PaddingValues(horizontal = mainScreenPadding, vertical = 3.dp)
    ) {
        val showMenu = rememberSaveable { mutableStateOf(false) }
        val activatedBackgroundColor = colorResource(id = R.color.activatedBackground)
        Row(
            modifier = modifier
                .height()
                .conditional(
                    selectionHandler?.isSelectable(transaction) == true,
                    ifTrue = {
                        combinedClickable(
                            onLongClick = { selectionHandler!!.toggle(transaction) },
                            onClick = {
                                if (selectionHandler!!.selectionCount == 0) {
                                    showMenu.value = true
                                } else {
                                    selectionHandler.toggle(transaction)
                                }
                            }
                        )
                    },
                    ifFalse = {
                        clickable { showMenu.value = true }
                    }
                )
                .conditional(selectionHandler?.isSelected(transaction) == true) {
                    background(activatedBackgroundColor)
                }
                .voidMarker(transaction.crStatus)
                .padding(padding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RenderInner(
                transaction = transaction,
                resolvedExtraInfo = resolvedExtraInfo
            )

            HierarchicalMenu(showMenu, menuGenerator(transaction) ?: emptyList())
        }
    }

    @Composable
    protected fun Transaction2.StatusToggle() {
        onToggleCrStatus?.let { toggle ->
            val color = colorResource(id = crStatus.color)
            val contentDescription = stringResource(crStatus.toStringRes())
            val onClickLabel = when (crStatus) {
                CrStatus.UNRECONCILED -> stringResource(R.string.mark_as_cleared)
                CrStatus.CLEARED -> stringResource(R.string.mark_as_unreconciled)
                else -> null
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .optional(onClickLabel) {
                        clickable(onClickLabel = it) { toggle(id) }
                    }
                    .padding(8.dp)
                    .conditional(crStatus != CrStatus.VOID) {
                        background(color = color)
                            .semantics {
                                this.contentDescription = contentDescription
                            }
                    }
            )
        }
    }

    @Composable
    protected fun Transaction2.CategoryIcon(resolvedExtraInfo: ResolvedExtraInfo?) {
        if (withCategoryIcon) {
            val resolvedIcons =
                (resolvedExtraInfo as? ResolvedExtraInfo.Split)?.items?.mapNotNull { it.second }
            val trade = (resolvedExtraInfo as? ResolvedExtraInfo.Trade)?.trade
            Box(modifier = Modifier.size(30.sp), contentAlignment = Alignment.Center) {
                when {
                    trade != null -> {
                        Icon(
                            imageVector = trade.type.icon(),
                            contentDescription = null,
                            tint = when (trade.type) {
                                TradeType.AssetTrade.BUY, TradeType.CashMovement.WITHDRAW ->
                                    LocalColors.current.expense

                                TradeType.AssetTrade.SELL, TradeType.CashMovement.DEPOSIT ->
                                    LocalColors.current.income

                                is TradeType.Transfer -> LocalColors.current.transfer
                            }
                        )
                    }

                    isSplit ->
                        resolvedIcons
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { icons ->
                                Icon(
                                    icons[0],
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .fillMaxSize(0.5f),
                                    size = null,
                                    iconResolver = iconResolver
                                )
                                icons.getOrNull(1)?.let {
                                    Icon(
                                        it,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .fillMaxSize(0.5f),
                                        size = null,
                                        iconResolver = iconResolver
                                    )
                                }
                                icons.getOrNull(2)?.let {
                                    Icon(
                                        it,
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxSize(0.5f),
                                        size = null,
                                        iconResolver = iconResolver
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.CallSplit,
                                    contentDescription = stringResource(
                                        id = R.string.split_transaction
                                    ),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .fillMaxSize(0.5f)
                                )
                            } ?: Icon(
                            imageVector = Icons.AutoMirrored.Filled.CallSplit,
                            contentDescription = stringResource(id = R.string.split_transaction),
                            modifier = Modifier.fillMaxSize()
                        )

                    icon != null -> Icon(icon, iconResolver = iconResolver)

                    isTransfer -> CharIcon(
                        char = if (accountLabel != null) {
                            '⬧'
                        } else {
                            getIndicatorCharForLabel(
                                displayAmount.amountMinor > 0
                            )
                        }
                    )

                    status == STATUS_ARCHIVE -> Icon(
                        imageVector = Icons.Filled.Archive,
                        contentDescription = stringResource(id = R.string.action_archive),
                        modifier = Modifier.fillMaxSize()
                    )

                    else -> Icon(
                        imageVector = Icons.Filled.Remove,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }

    @Composable
    protected fun Transaction2.AccountColor() {
        color?.let {
            VerticalDivider(
                thickness = 2.dp,
                color = Color(it)
            )
            Spacer(modifier = Modifier.width(5.dp))
        }
    }

    @Composable
    fun TextWithInlineContent(
        modifier: Modifier = Modifier,
        text: AnnotatedString,
        icons: List<String>,
        tagStyle: TagStyle = TagStyle.OUTLINE
    ) {
        var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
        val onSurface = MaterialTheme.colorScheme.onSurface
        val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
        Text(
            modifier = modifier.drawBehind {
                layoutResult?.let { result ->
                    text.getStringAnnotations(ANNOTATION_TAG, 0, text.length)
                        .forEach { annotation ->
                            val color = if (annotation.item == "null") {
                                if (tagStyle == TagStyle.FILLED) surfaceVariant else onSurface
                            } else {
                                Color(annotation.item.toInt())
                            }
                            val firstLine = result.getLineForOffset(annotation.start)
                            val lastLine = result.getLineForOffset(annotation.end - 1)
                            val verticalPadding = 1.dp.toPx()
                            val horizontalPadding = 1.dp.toPx()
                            val strokeWidth = 1.5.dp.toPx()
                            for (line in firstLine..lastLine) {
                                val left = (
                                    if (line == firstLine) {
                                        result.getHorizontalPosition(
                                            annotation.start,
                                            false
                                        )
                                    } else {
                                        result.getLineLeft(line)
                                    }
                                    ) - horizontalPadding
                                val right = (
                                    if (line == lastLine) {
                                        result.getHorizontalPosition(
                                            annotation.end,
                                            true
                                        )
                                    } else {
                                        result.getLineRight(line)
                                    }
                                    ) + horizontalPadding
                                val top = result.getLineTop(line)
                                val bottom = result.getLineBottom(line)
                                if (tagStyle == TagStyle.FILLED) {
                                    drawRoundRect(
                                        color = color,
                                        topLeft = Offset(left, top + verticalPadding),
                                        size = Size(
                                            right - left,
                                            bottom - top - 2 * verticalPadding
                                        ),
                                        cornerRadius = CornerRadius(8.dp.toPx())
                                    )
                                } else {
                                    drawRoundRect(
                                        color = color,
                                        topLeft = Offset(left, top + verticalPadding),
                                        size = Size(
                                            right - left,
                                            bottom - top - 2 * verticalPadding
                                        ),
                                        cornerRadius = CornerRadius(8.dp.toPx()),
                                        style = Stroke(width = strokeWidth)
                                    )
                                }
                            }
                        }
                }
            },
            text = text,
            onTextLayout = { layoutResult = it },
            inlineContent = buildMap {
                icons.forEach {
                    put(it, inlineIcon(it))
                }
            }
        )
    }

    private fun inlineIcon(icon: String) = InlineTextContent(
        Placeholder(
            width = inlineIconSize,
            height = inlineIconSize,
            placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
        )
    ) {
        Icon(icon, size = inlineIconSize, iconResolver = iconResolver)
    }

    @Composable
    fun Transaction2.ColoredAmountText(
        style: TextStyle = LocalTextStyle.current,
        displayAmount: Money = this.displayAmount,
        resolvedExtraInfo: ResolvedExtraInfo? = null
    ) {
        val trade = (resolvedExtraInfo as? ResolvedExtraInfo.Trade)?.trade
        val finalAmount = trade?.principal
            ?: if (type == FLAG_NEUTRAL) displayAmount.absolute() else displayAmount
        val finalType = if (trade != null) {
            when (trade.type) {
                TradeType.AssetTrade.BUY, TradeType.CashMovement.WITHDRAW -> FLAG_EXPENSE
                TradeType.AssetTrade.SELL, TradeType.CashMovement.DEPOSIT -> FLAG_INCOME
                is TradeType.Transfer -> FLAG_TRANSFER
            }
        } else {
            type
        }

        org.totschnig.myexpenses.compose.ColoredAmountText(
            money = finalAmount,
            style = if (trade != null ||
                isTrade
            ) {
                style.copy(fontStyle = FontStyle.Italic)
            } else {
                style
            },
            type = colorSource.transformType(finalType)
        )
    }
}

data class DateTimeFormatInfo(
    val dateTimeFormatter: DateTimeFormatter,
    val emSize: Float
)

class CompactTransactionRenderer(
    private val dateTimeFormatInfo: DateTimeFormatInfo?,
    withCategoryIcon: Boolean = true,
    private val withOriginalAmount: Boolean = false,
    colorSource: ColorSource = ColorSource.TYPE,
    withAccountLabel: Boolean = false,
    onToggleCrStatus: ((Long) -> Unit)? = null,
    tagStyle: TagStyle = TagStyle.OUTLINE,
    iconResolver: (Resources, String) -> IIconInfo? = IIconInfo::resolveIcon
) : ItemRenderer(
    withCategoryIcon,
    colorSource,
    onToggleCrStatus,
    withAccountLabel,
    tagStyle,
    iconResolver
) {

    @Composable
    override fun RowScope.RenderInner(
        transaction: Transaction2,
        resolvedExtraInfo: ResolvedExtraInfo?
    ) {
        val context = LocalContext.current
        val secondaryInfo =
            transaction.buildSecondaryInfo(context, true, resolvedExtraInfo, tagStyle)
        val description = buildAnnotatedString {
            val primaryInfo = transaction.buildPrimaryInfo(context, resolvedExtraInfo, true)
            if (primaryInfo.isNotEmpty()) {
                append(primaryInfo)
                if (secondaryInfo.first.isNotEmpty()) {
                    append(COMMENT_SEPARATOR)
                }
            }
            secondaryInfo.first.takeIf { it.isNotEmpty() }?.let {
                append(it)
            }
        }
        transaction.AccountColor()
        dateTimeFormatInfo?.let {
            Text(
                modifier = Modifier.width(emToDp(it.emSize)),
                text = it.dateTimeFormatter.format(transaction.date),
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        }
        transaction.StatusToggle()
        transaction.CategoryIcon(resolvedExtraInfo)
        TextWithInlineContent(
            modifier = Modifier
                .padding(horizontal = 5.dp)
                .weight(1f),
            text = description,
            icons = secondaryInfo.second,
            tagStyle = tagStyle
        )
        Column(horizontalAlignment = Alignment.End) {
            if (withOriginalAmount) {
                transaction.originalAmount?.let {
                    transaction.ColoredAmountText(displayAmount = it)
                }
            }
            transaction.amount?.let { transaction.ColoredAmountText(displayAmount = it) }
            transaction.ColoredAmountText(resolvedExtraInfo = resolvedExtraInfo)
        }
    }

    override fun Modifier.height() = this.height(IntrinsicSize.Min)
}

class NewTransactionRenderer(
    private val dateTimeFormatter: DateTimeFormatter?,
    withCategoryIcon: Boolean = true,
    colorSource: ColorSource = ColorSource.TYPE,
    onToggleCrStatus: ((Long) -> Unit)? = null,
    withAccountLabel: Boolean = false,
    tagStyle: TagStyle = TagStyle.OUTLINE,
    iconResolver: (Resources, String) -> IIconInfo? = IIconInfo::resolveIcon
) : ItemRenderer(
    withCategoryIcon,
    colorSource,
    onToggleCrStatus,
    withAccountLabel,
    tagStyle,
    iconResolver
) {
    @Composable
    override fun RowScope.RenderInner(
        transaction: Transaction2,
        resolvedExtraInfo: ResolvedExtraInfo?
    ) {
        val context = LocalContext.current
        val primaryInfo = transaction.buildPrimaryInfo(context, resolvedExtraInfo, false)
        val secondaryInfo =
            transaction.buildSecondaryInfo(context, false, resolvedExtraInfo, tagStyle)
        transaction.CategoryIcon(resolvedExtraInfo)
        transaction.StatusToggle()
        Column(
            modifier = Modifier
                .padding(horizontal = 5.dp)
                .weight(1f)
        ) {
            if (!transaction.isTransfer && transaction.accountLabel != null && withAccountLabel) {
                Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                    transaction.AccountColor()
                    Text(text = transaction.accountLabel)
                }
            }
            primaryInfo.takeIf { it.isNotEmpty() }
                ?.let { info ->
                    Text(text = info)
                }
            secondaryInfo.first.takeIf { it.isNotEmpty() }?.let { info ->
                TextWithInlineContent(
                    text = info,
                    icons = secondaryInfo.second,
                    tagStyle = tagStyle
                )
            }
            if (transaction.tagList.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    transaction.tagList.forEach { (_, label, color) ->
                        InlineChip(
                            text = label,
                            color = color?.let { Color(it) },
                            tagStyle = tagStyle
                        )
                    }
                }
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            transaction.ColoredAmountText(
                style = MaterialTheme.typography.bodyLarge,
                resolvedExtraInfo = resolvedExtraInfo
            )
            dateTimeFormatter?.let {
                Text(text = it.format(transaction.date), style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    override fun Modifier.height() = this.heightIn(min = 48.dp)
}

enum class RenderType {
    Legacy,
    New
}

fun Modifier.tagBorder(color: Color) =
    border(
        border = BorderStroke(1.5.dp, color),
        shape = RoundedCornerShape(8.dp)
    )
        .padding(vertical = 1.dp, horizontal = 4.dp)

@Composable
fun Modifier.voidMarker(crStatus: CrStatus): Modifier {
    val voidMarkerHeight = with(LocalDensity.current) { 2.dp.toPx() }
    val voidStatus = stringResource(id = R.string.status_void)
    return conditional(crStatus == CrStatus.VOID) {
        drawWithContent {
            drawContent()
            drawLine(
                Color.Red,
                Offset(0F, size.height / 2),
                Offset(size.width, size.height / 2),
                voidMarkerHeight
            )
        }
            .semantics { contentDescription = voidStatus }
    }
}

@Composable
fun InlineChip(text: String, color: Color?, tagStyle: TagStyle = TagStyle.OUTLINE) {
    val chipModifier = when (tagStyle) {
        TagStyle.OUTLINE -> Modifier.tagBorder(color ?: MaterialTheme.colorScheme.onSurface)

        TagStyle.FILLED -> {
            val bgColor = color ?: MaterialTheme.colorScheme.surfaceVariant
            Modifier
                .background(
                    color = bgColor,
                    shape = RoundedCornerShape(8.dp)
                )
                .padding(vertical = 1.dp, horizontal = 4.dp)
        }
    }
    val textColor = when (tagStyle) {
        TagStyle.OUTLINE -> Color.Unspecified
        TagStyle.FILLED -> (color ?: MaterialTheme.colorScheme.surfaceVariant).calculateOnColor()
    }
    Text(
        text = text,
        color = textColor,
        modifier = chipModifier
    )
}

@Preview
@Composable
private fun RenderNew(@PreviewParameter(SampleProvider::class) transaction: Transaction2) {
    NewTransactionRenderer(
        dateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT),
        iconResolver = { _, icon -> ExtraIcons[icon] }
    )
        .Render(transaction)
}

@Preview
@Composable
private fun RenderCompact(@PreviewParameter(SampleProvider::class) transaction: Transaction2) {
    CompactTransactionRenderer(
        dateTimeFormatInfo = DateTimeFormatInfo(DateTimeFormatter.ofPattern("EEE"), 4f),
        iconResolver = { _, icon -> ExtraIcons[icon] },
        withOriginalAmount = true
    ).Render(transaction)
}

@Preview
@Composable
private fun RenderTagStyleFilled() {
    CompactTransactionRenderer(
        DateTimeFormatInfo(DateTimeFormatter.ofPattern("EEE"), 4f),
        withOriginalAmount = true,
        tagStyle = TagStyle.FILLED,
        iconResolver = { _, icon -> ExtraIcons[icon] }
    ).Render(SampleProvider().values.first())
}

@Preview
@Composable
private fun RenderExtraInfoSplit() {
    CompactTransactionRenderer(
        DateTimeFormatInfo(DateTimeFormatter.ofPattern("EEE"), 4f),
        withOriginalAmount = true,
        tagStyle = TagStyle.FILLED,
        iconResolver = { _, icon -> ExtraIcons[icon] }
    ).Render(
        SampleProvider().values.toList()[1],
        resolvedExtraInfo = ResolvedExtraInfo.Split(
            items = listOf(
                "A" to "shoe",
                "B" to "bottle",
                "C" to null
            )
        )
    )
}

@Preview
@Composable
private fun RenderExtraInfoTrade() {
    CompactTransactionRenderer(
        DateTimeFormatInfo(DateTimeFormatter.ofPattern("EEE"), 4f),
        withOriginalAmount = true,
        tagStyle = TagStyle.FILLED,
        iconResolver = { _, icon -> ExtraIcons[icon] }
    ).Render(
        SampleProvider().values.first(),
        resolvedExtraInfo = ResolvedExtraInfo.Trade(
            trade = Trade(
                id = 1,
                type = TradeType.AssetTrade.BUY,
                date = ZonedDateTime.now(),
                quantity = Money(CurrencyUnit.DebugInstance, 1),
                principal = Money(CurrencyUnit.DebugInstance, 1),
                fee = null,
                assetSymbol = "x",
                comment = null,
                price = BigDecimal.ONE,
                peerAccount = null,
                currency = CurrencyUnit.DebugInstance.code,
                portfolioId = 1
            )
        )
    )
}

class SampleProvider : PreviewParameterProvider<Transaction2> {
    private val originalCurrency = CurrencyUnit("TRY", "₺", 2)
    override val values = sequenceOf(
        Transaction2(
            id = -1,
            _date = System.currentTimeMillis() / 1000,
            displayAmount = Money(CurrencyUnit.DebugInstance, 8000),
            originalAmount = Money(originalCurrency, 1234500),
            methodLabel = "CHEQUE",
            methodIcon = "funding",
            referenceNumber = "1",
            accountId = -1,
            catId = 1,
            categoryPath = "Obst und Gemüse",
            comment = "Erika Musterfrau",
            icon = "toys",
            year = 2022,
            month = 1,
            day = 1,
            week = 1,
            tagList = listOf(
                Tag(1, "Hund", android.graphics.Color.RED),
                Tag(2, "Katz", android.graphics.Color.GREEN),
                Tag(3, "Colorless")
            ),
            accountType = 0
        ),
        Transaction2(
            id = -1,
            _date = System.currentTimeMillis() / 1000,
            displayAmount = Money(CurrencyUnit.DebugInstance, 7000),
            originalAmount = Money(originalCurrency, 2345600),
            accountId = -1,
            catId = SPLIT_CATID,
            party = DisplayParty(0, "Erika Musterfrau"),
            year = 2022,
            month = 1,
            day = 1,
            week = 1,
            crStatus = CrStatus.VOID,
            tagList = listOf(
                Tag(1, "Hund", android.graphics.Color.RED),
                Tag(2, "Katz", android.graphics.Color.GREEN),
                Tag(3, "Colorless")
            ),
            accountType = 0
        )
    )
}
