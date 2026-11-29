package com.zhaoolee.notes.ui.markdown

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.io.File

// 便签预览入口。语法矩阵见 docs/design/android-markdown.md。
@Composable
fun MarkdownPreview(
    markdown: String,
    modifier: Modifier = Modifier,
    noteDir: File? = null,
    libraryRoot: File? = null,
    onOpenLink: (String) -> Unit = {},
    onWikiLink: (String) -> Unit = {},
    onToggleTask: (line: Int, checked: Boolean) -> Unit = { _, _ -> }
) {
    val document = remember(markdown) { parseMarkdown(markdown) }
    if (document.blocks.isEmpty() && document.footnotes.isEmpty()) {
        Text(
            "空白便签",
            modifier = modifier,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    val resolver = remember(noteDir, libraryRoot) {
        if (noteDir == null && libraryRoot == null) null else LibraryImageResolver(noteDir, libraryRoot)
    }
    val state = remember(resolver, onOpenLink, onWikiLink, onToggleTask) {
        MdRenderState(resolver, onOpenLink, onWikiLink, onToggleTask)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        document.blocks.forEach { block -> MdBlockView(block, state, 0) }
        if (document.footnotes.isNotEmpty()) {
            HorizontalDivider()
            document.footnotes.forEach { footnote ->
                val line = buildAnnotatedString {
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)) {
                        append("${footnote.index}. ")
                    }
                    append(renderInlines(footnote.inlines, state))
                }
                Text(
                    line,
                    style = MaterialTheme.typography.labelLarge.copy(lineHeight = 18.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// 行内渲染：递归应用 Span 样式，链接/wiki 链接生成可点击注解。
@Composable
internal fun renderInlines(inlines: List<MdInline>, state: MdRenderState): AnnotatedString {
    val primary = MaterialTheme.colorScheme.primary
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant
    val highlight = if (isSystemInDarkTheme()) Color(0xFF7A6A00) else Color(0xFFFFF176)
    val onCode = MaterialTheme.colorScheme.onSurface
    return remember(inlines, primary, codeBackground, highlight, onCode, state) {
        buildAnnotatedString {
            appendInlines(
                inlines, state, InlineStyle(),
                RenderColors(primary, codeBackground, highlight, onCode)
            )
        }
    }
}

internal data class InlineStyle(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val strike: Boolean = false,
    val underline: Boolean = false,
    val highlight: Boolean = false,
    val sup: Boolean = false,
    val sub: Boolean = false
)

internal data class RenderColors(
    val primary: Color,
    val codeBackground: Color,
    val highlight: Color,
    val plain: Color
)

private fun InlineStyle.spanStyle(colors: RenderColors): SpanStyle {
    val decorations = mutableListOf<TextDecoration>()
    if (strike) decorations += TextDecoration.LineThrough
    if (underline) decorations += TextDecoration.Underline
    return SpanStyle(
        fontWeight = if (bold) FontWeight.Bold else null,
        fontStyle = if (italic) FontStyle.Italic else null,
        textDecoration = if (decorations.isEmpty()) TextDecoration.None else TextDecoration.combine(decorations),
        background = if (highlight) colors.highlight else Color.Unspecified,
        baselineShift = when {
            sup -> BaselineShift.Superscript
            sub -> BaselineShift.Subscript
            else -> null
        },
        fontSize = if (sup || sub) 0.72.em else androidx.compose.ui.unit.TextUnit.Unspecified
    )
}

private fun AnnotatedString.Builder.appendInlines(
    inlines: List<MdInline>,
    state: MdRenderState,
    base: InlineStyle,
    colors: RenderColors
) {
    inlines.forEach { node ->
        when (node) {
            is MdInline.Text -> append(node.text)
            is MdInline.Span -> {
                val merged = base.copy(
                    bold = base.bold || node.bold,
                    italic = base.italic || node.italic,
                    strike = base.strike || node.strike,
                    underline = base.underline || node.underline,
                    highlight = base.highlight || node.highlight,
                    sup = base.sup || node.sup,
                    sub = base.sub || node.sub
                )
                withStyle(merged.spanStyle(colors)) {
                    appendInlines(node.children, state, merged, colors)
                }
            }
            is MdInline.CodeSpan -> withStyle(
                base.spanStyle(colors).merge(
                    SpanStyle(fontFamily = FontFamily.Monospace, background = colors.codeBackground, fontSize = 0.92.em)
                )
            ) {
                append(node.text)
            }
            is MdInline.Link -> {
                val linkStyle = base.spanStyle(colors).merge(
                    SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline)
                )
                val listener = LinkInteractionListener { state.onOpenLink(node.url) }
                val annotation = LinkAnnotation.Clickable(
                    tag = "link",
                    linkInteractionListener = listener,
                    styles = TextLinkStyles(style = linkStyle)
                )
                withLink(annotation) {
                    appendInlines(node.label, state, base, colors)
                }
            }
            is MdInline.Image -> withStyle(SpanStyle(color = colors.primary)) {
                append(if (node.alt.isBlank()) "🖼 图片" else "🖼 ${node.alt}")
            }
            is MdInline.InlineMath -> {
                val math = linearizeLatex(node.latex)
                withStyle(base.spanStyle(colors)) { append(math) }
            }
            is MdInline.WikiLink -> {
                if (node.embed) {
                    withStyle(SpanStyle(color = colors.primary)) {
                        append("🖼 ${node.target}")
                    }
                } else {
                    val listener = LinkInteractionListener { state.onWikiLink(node.target) }
                    val annotation = LinkAnnotation.Clickable(
                        tag = "wiki",
                        linkInteractionListener = listener,
                        styles = TextLinkStyles(
                            style = base.spanStyle(colors).merge(
                                SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline)
                            )
                        )
                    )
                    withLink(annotation) {
                        append(node.label?.takeIf { it.isNotBlank() } ?: node.target)
                    }
                }
            }
            is MdInline.FootnoteRef -> withStyle(
                SpanStyle(
                    color = colors.primary,
                    baselineShift = BaselineShift.Superscript,
                    fontSize = 0.72.em
                )
            ) {
                append("[${node.index}]")
            }
            MdInline.LineBreak -> append("\n")
            MdInline.SoftBreak -> append(" ")
        }
    }
}
