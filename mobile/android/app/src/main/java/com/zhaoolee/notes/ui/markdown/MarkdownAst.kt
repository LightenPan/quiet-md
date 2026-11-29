// 公共契约，详见 docs/design/android-markdown.md §4。
// 本文件定义 AST 与跨文件 API 签名；签名冻结后由解析、渲染、组件三条线并行实现。
package com.zhaoolee.notes.ui.markdown

sealed interface MdInline {
    data class Text(val text: String) : MdInline
    data class Span(
        val children: List<MdInline>,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val strike: Boolean = false,
        val underline: Boolean = false,
        val highlight: Boolean = false,
        val sup: Boolean = false,
        val sub: Boolean = false
    ) : MdInline
    data class CodeSpan(val text: String) : MdInline
    data class Link(val label: List<MdInline>, val url: String) : MdInline
    data class Image(val alt: String, val src: String) : MdInline
    data class InlineMath(val latex: String) : MdInline
    data class WikiLink(val target: String, val label: String?, val embed: Boolean) : MdInline
    data class FootnoteRef(val index: Int) : MdInline
    data object LineBreak : MdInline
    data object SoftBreak : MdInline
}

sealed interface MdBlock {
    data class Heading(val level: Int, val inlines: List<MdInline>) : MdBlock
    data class Paragraph(val inlines: List<MdInline>) : MdBlock
    data class BlockQuote(val children: List<MdBlock>) : MdBlock
    data class CodeBlock(val language: String?, val code: String, val indented: Boolean = false) : MdBlock
    data class ListBlock(val ordered: Boolean, val start: Int, val items: List<MdListItem>) : MdBlock
    data class Table(
        val header: List<List<MdInline>>,
        val aligns: List<Align>,
        val rows: List<List<List<MdInline>>>
    ) : MdBlock {
        enum class Align { LEFT, CENTER, RIGHT, NONE }
    }
    data class MathBlock(val latex: String) : MdBlock
    data class ImageBlock(val src: String, val alt: String, val width: Int? = null, val height: Int? = null) : MdBlock
    data class HtmlBlock(val text: String) : MdBlock
    data object HorizontalRule : MdBlock
}

data class MdListItem(
    val checked: Boolean?,
    val line: Int,
    val children: List<MdBlock>
)

data class MdFootnote(val index: Int, val id: String, val inlines: List<MdInline>)

data class MdDocument(val blocks: List<MdBlock>, val footnotes: List<MdFootnote>)

typealias MdTable = MdBlock.Table
typealias MdListBlock = MdBlock.ListBlock
typealias MdCodeBlock = MdBlock.CodeBlock

// MarkdownParser.kt 导出：
//   fun parseMarkdown(markdown: String): MdDocument
// MarkdownInline.kt 导出：
//   fun parseInline(text: String, refs: Map<String, String>, footnoteIds: List<String>): List<MdInline>
//   （refs 为小写引用名 -> url；footnoteIds 为已收集的脚注 id 顺序表，用于编号）
