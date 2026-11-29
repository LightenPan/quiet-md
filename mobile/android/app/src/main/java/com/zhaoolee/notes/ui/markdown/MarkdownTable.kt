package com.zhaoolee.notes.ui.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import kotlin.math.max

// GFM 表格渲染，见 docs/design/android-markdown.md §3.4。
// Compose 单遍测量无法精确自适应列宽，这里按字符宽度估算（CJK 记 2），
// 夹在 64dp-240dp 之间，超宽单元格换行。

@Composable
fun MarkdownTable(table: MdTable, modifier: Modifier = Modifier) {
    val borderColor = MaterialTheme.colorScheme.outlineVariant
    val headerBackground = MaterialTheme.colorScheme.surfaceVariant
    val textColor = MaterialTheme.colorScheme.onSurface
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant
    val highlightColor = MaterialTheme.colorScheme.tertiaryContainer
    val columns = table.header.size
    if (columns == 0) return

    val widths = remember(table) {
        estimateColumnWidths(table, columns)
    }

    Column(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .width(IntrinsicSize.Max)
    ) {
        Row(modifier = Modifier.background(headerBackground)) {
            table.header.forEachIndexed { c, cell ->
                TableCell(
                    inlines = cell,
                    widthDp = widths[c],
                    align = table.aligns.getOrElse(c) { MdBlock.Table.Align.NONE },
                    bold = true,
                    borderColor = borderColor,
                    textColor = textColor,
                    codeBackground = codeBackground,
                    highlightColor = highlightColor
                )
            }
        }
        table.rows.forEach { row ->
            Row {
                row.forEachIndexed { c, cell ->
                    TableCell(
                        inlines = cell,
                        widthDp = widths[c],
                        align = table.aligns.getOrElse(c) { MdBlock.Table.Align.NONE },
                        bold = false,
                        borderColor = borderColor,
                        textColor = textColor,
                        codeBackground = codeBackground,
                        highlightColor = highlightColor
                    )
                }
            }
        }
    }
}

@Composable
private fun TableCell(
    inlines: List<MdInline>,
    widthDp: Int,
    align: MdBlock.Table.Align,
    bold: Boolean,
    borderColor: Color,
    textColor: Color,
    codeBackground: Color,
    highlightColor: Color
) {
    val text = remember(inlines, codeBackground, highlightColor) {
        inlinesToBasicAnnotated(inlines, codeBackground, highlightColor)
    }
    val finalText = if (bold) {
        buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text) }
        }
    } else {
        text
    }
    Box(
        modifier = Modifier
            .widthIn(min = 64.dp)
            .width(widthDp.dp)
            .border(0.5.dp, borderColor)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Text(
            finalText,
            style = MaterialTheme.typography.bodyMedium,
            color = textColor,
            textAlign = when (align) {
                MdBlock.Table.Align.LEFT, MdBlock.Table.Align.NONE -> TextAlign.Start
                MdBlock.Table.Align.CENTER -> TextAlign.Center
                MdBlock.Table.Align.RIGHT -> TextAlign.End
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

private fun estimateColumnWidths(table: MdTable, columns: Int): List<Int> {
    val widths = IntArray(columns) { 8 }
    fun measure(inlines: List<MdInline>): Int {
        var units = 0
        for (inline in inlines) {
            units += when (inline) {
                is MdInline.Text -> textUnits(inline.text)
                is MdInline.Span -> measure(inline.children)
                is MdInline.CodeSpan -> textUnits(inline.text) + 2
                is MdInline.Link -> measure(inline.label)
                is MdInline.Image -> max(2, textUnits(inline.alt) + 2)
                is MdInline.InlineMath -> minOf(20, textUnits(inline.latex))
                is MdInline.WikiLink -> textUnits(inline.label ?: inline.target)
                is MdInline.FootnoteRef -> 3
                MdInline.LineBreak, MdInline.SoftBreak -> 0
            }
        }
        return max(1, units)
    }
    table.header.forEachIndexed { c, cell ->
        widths[c] = max(widths[c], measure(cell))
    }
    table.rows.forEach { row ->
        row.forEachIndexed { c, cell ->
            widths[c] = max(widths[c], measure(cell))
        }
    }
    return widths.map { units ->
        val dp = 16 + units * 8
        dp.coerceIn(64, 240)
    }
}

private fun textUnits(text: String): Int {
    var units = 0
    for (ch in text) {
        units += if (ch.code > 0x2E7F) 2 else 1
    }
    return units
}

// 表格/脚注等不可点击场景的 AnnotatedString 转换：保留样式但不带链接行为。
internal fun inlinesToBasicAnnotated(
    inlines: List<MdInline>,
    codeBackground: Color,
    highlightColor: Color
): AnnotatedString = buildAnnotatedString {
    appendInlineNodes(inlines, SpanStyle(), codeBackground, highlightColor)
}

private fun AnnotatedString.Builder.appendInlineNodes(
    inlines: List<MdInline>,
    base: SpanStyle,
    codeBackground: Color,
    highlightColor: Color
) {
    for (inline in inlines) {
        when (inline) {
            is MdInline.Text -> withStyle(base) { append(inline.text) }
            is MdInline.Span -> {
                val style = base.merge(
                    SpanStyle(
                        fontWeight = if (inline.bold) FontWeight.Bold else null,
                        fontStyle = if (inline.italic) FontStyle.Italic else null,
                        textDecoration = when {
                            inline.strike && inline.underline -> TextDecoration.combine(
                                listOf(TextDecoration.LineThrough, TextDecoration.Underline)
                            )
                            inline.strike -> TextDecoration.LineThrough
                            inline.underline -> TextDecoration.Underline
                            else -> null
                        },
                        background = if (inline.highlight) highlightColor else Color.Unspecified,
                        baselineShift = when {
                            inline.sup -> BaselineShift.Superscript
                            inline.sub -> BaselineShift.Subscript
                            else -> null
                        },
                        fontSize = if (inline.sup || inline.sub) 0.75.em else androidx.compose.ui.unit.TextUnit.Unspecified
                    )
                )
                appendInlineNodes(inline.children, style, codeBackground, highlightColor)
            }
            is MdInline.CodeSpan -> withStyle(
                base.merge(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground))
            ) {
                append(inline.text)
            }
            is MdInline.Link -> withStyle(base.merge(SpanStyle(textDecoration = TextDecoration.Underline))) {
                appendInlineNodes(inline.label, base.merge(SpanStyle(textDecoration = TextDecoration.Underline)), codeBackground, highlightColor)
            }
            is MdInline.Image -> withStyle(base) {
                append(if (inline.alt.isBlank()) "🖼" else "🖼 ${inline.alt}")
            }
            is MdInline.InlineMath -> append(linearizeLatex(inline.latex))
            is MdInline.WikiLink -> withStyle(base) {
                append(inline.label ?: inline.target)
            }
            is MdInline.FootnoteRef -> withStyle(
                base.merge(SpanStyle(fontSize = 0.75.em, baselineShift = BaselineShift.Superscript))
            ) {
                append("[${inline.index}]")
            }
            MdInline.LineBreak -> append("\n")
            MdInline.SoftBreak -> append(" ")
        }
    }
}
