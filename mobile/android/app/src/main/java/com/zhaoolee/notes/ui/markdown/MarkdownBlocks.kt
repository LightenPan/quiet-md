package com.zhaoolee.notes.ui.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 渲染状态：块分发递归时透传的回调与图片解析器。见 docs/design/android-markdown.md §4。
class MdRenderState(
    val resolver: MarkdownImageResolver?,
    val onOpenLink: (String) -> Unit,
    val onWikiLink: (String) -> Unit,
    val onToggleTask: (line: Int, checked: Boolean) -> Unit
)

val HeadingSizes = listOf(28.sp, 24.sp, 20.sp, 17.sp, 15.sp, 13.sp)

@Composable
internal fun MdBlockView(block: MdBlock, state: MdRenderState, depth: Int) {
    when (block) {
        is MdBlock.Heading -> Text(
            renderInlines(block.inlines, state),
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = HeadingSizes[(block.level - 1).coerceIn(0, 5)],
                fontWeight = FontWeight.Bold,
                lineHeight = HeadingSizes[(block.level - 1).coerceIn(0, 5)] * 1.4
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
        is MdBlock.Paragraph -> {
            val wikiEmbed = block.inlines.singleOrNull() as? MdInline.WikiLink
            if (wikiEmbed != null && wikiEmbed.embed) {
                // 独占段落的 wiki 嵌入按块级图片渲染，|300 后缀为宽度
                MarkdownImage(
                    wikiEmbed.target, "", wikiEmbedWidth(wikiEmbed.label), null,
                    state.resolver, modifier = Modifier.fillMaxWidth()
                )
            } else {
                Text(
                    renderInlines(block.inlines, state),
                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
        is MdBlock.BlockQuote -> Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                .height(IntrinsicSize.Min)
        ) {
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.primary)
            )
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)
            ) {
                block.children.forEach { child -> MdBlockView(child, state, depth) }
            }
        }
        is MdBlock.CodeBlock -> CodeBlockView(block)
        is MdBlock.ListBlock -> ListBlockContent(block, state, depth)
        is MdBlock.Table -> MarkdownTable(block)
        is MdBlock.MathBlock -> LatexBlock(block.latex, modifier = Modifier.fillMaxWidth())
        is MdBlock.ImageBlock -> MarkdownImage(
            block.src, block.alt, block.width, block.height, state.resolver,
            modifier = Modifier.fillMaxWidth()
        )
        is MdBlock.HtmlBlock -> Text(
            block.text,
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
            color = MaterialTheme.colorScheme.onSurface
        )
        MdBlock.HorizontalRule -> HorizontalDivider()
    }
}

@Composable
internal fun ListBlockContent(block: MdListBlock, state: MdRenderState, depth: Int) {
    val indent = (depth * 16).dp
    Column(modifier = Modifier.padding(start = indent)) {
        block.items.forEachIndexed { index, item ->
            val firstText = item.children.filterIsInstance<MdBlock.Paragraph>().firstOrNull()
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                when {
                    item.checked != null -> Icon(
                        if (item.checked) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                        contentDescription = if (item.checked) "已完成" else "未完成",
                        modifier = Modifier
                            .padding(top = 3.dp)
                            .size(20.dp)
                            .clickable { state.onToggleTask(item.line, !item.checked) },
                        tint = MaterialTheme.colorScheme.primary
                    )
                    block.ordered -> Text(
                        "${block.start + index}.",
                        modifier = Modifier.width(30.dp),
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                        color = MaterialTheme.colorScheme.primary
                    )
                    else -> Text(
                        when (depth % 3) { 0 -> "•"; 1 -> "◦"; else -> "▪" },
                        modifier = Modifier.width(22.dp),
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (firstText != null) {
                    Text(
                        renderInlines(firstText.inlines, state),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
            }
            item.children.forEach { child ->
                when (child) {
                    is MdBlock.Paragraph -> Unit // 首段已在行内渲染；额外表述段落独立成段
                    else -> Box(Modifier.padding(start = 30.dp, top = 2.dp, bottom = 2.dp)) {
                        MdBlockView(child, state, depth + 1)
                    }
                }
            }
            item.children.filterIsInstance<MdBlock.Paragraph>().drop(1).forEach { extra ->
                Text(
                    renderInlines(extra.inlines, state),
                    modifier = Modifier.padding(start = 30.dp),
                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
fun ListBlockView(
    block: MdListBlock,
    onToggleTask: (MdListItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val itemsByLine = androidx.compose.runtime.remember(block) { block.items.associateBy { it.line } }
    val state = androidx.compose.runtime.remember(itemsByLine, onToggleTask) {
        MdRenderState(null, {}, {}) { line, _ -> itemsByLine[line]?.let(onToggleTask) }
    }
    Box(modifier) {
        ListBlockContent(block, state, 0)
    }
}

@Composable
fun CodeBlockView(block: MdCodeBlock, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val colors = CodeColors(
        keyword = scheme.primary,
        string = Color(0xFF2E7D32),
        comment = scheme.onSurfaceVariant.copy(alpha = 0.72f),
        number = scheme.tertiary,
        typeName = scheme.secondary,
        plain = scheme.onSurface
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(scheme.surfaceVariant)
            .padding(10.dp)
    ) {
        block.language?.takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
        }
        Text(
            highlightCode(block.code, block.language, colors),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                lineHeight = 20.sp
            )
        )
    }
}

// ---- 语法高亮（规格 §6）：语言无关扫描器 + 每语言配置 ----

data class CodeColors(
    val keyword: Color,
    val string: Color,
    val comment: Color,
    val number: Color,
    val typeName: Color,
    val plain: Color
)

private class LangSpec(
    val keywords: Set<String>,
    val lineComment: String? = "//",
    val blockComment: Pair<String, String>? = "/*" to "*/",
    val strings: List<Pair<Char, Char>> = listOf('"' to '"', '\'' to '\''),
    val tripleString: String? = null,
    val hashComment: Boolean = false,
    val typePattern: Regex? = Regex("[A-Z][A-Za-z0-9_]*")
)

private val KEYWORDS_KOTLIN = setOf(
    "as", "break", "class", "continue", "do", "else", "false", "for", "fun", "if", "in",
    "interface", "is", "null", "object", "package", "return", "super", "this", "throw",
    "true", "try", "typealias", "typeof", "val", "var", "when", "while", "by", "data",
    "enum", "sealed", "companion", "init", "override", "private", "public", "internal",
    "protected", "abstract", "open", "final", "import", "constructor", "lateinit", "vararg",
    "suspend", "inline", "reified", "out", "actual", "expect", "annotation", "it", "where"
)
private val KEYWORDS_JAVA = setOf(
    "abstract", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
    "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally",
    "float", "for", "if", "implements", "import", "instanceof", "int", "interface", "long",
    "native", "new", "package", "private", "protected", "public", "return", "short",
    "static", "strictfp", "super", "switch", "synchronized", "this", "throw", "throws",
    "transient", "try", "void", "volatile", "while", "true", "false", "null", "var", "record", "sealed"
)
private val KEYWORDS_PYTHON = setOf(
    "and", "as", "assert", "async", "await", "break", "class", "continue", "def", "del",
    "elif", "else", "except", "finally", "for", "from", "global", "if", "import", "in",
    "is", "lambda", "nonlocal", "not", "or", "pass", "raise", "return", "try", "while",
    "with", "yield", "True", "False", "None", "self", "print", "len", "range", "str",
    "int", "float", "list", "dict", "set", "tuple", "type", "isinstance", "super"
)
private val KEYWORDS_RUST = setOf(
    "as", "async", "await", "break", "const", "continue", "crate", "dyn", "else", "enum",
    "extern", "false", "fn", "for", "if", "impl", "in", "let", "loop", "match", "mod",
    "move", "mut", "pub", "ref", "return", "self", "Self", "static", "struct", "super",
    "trait", "true", "type", "unsafe", "use", "where", "while", "macro_rules"
)
private val KEYWORDS_JS = setOf(
    "async", "await", "break", "case", "catch", "class", "const", "continue", "debugger",
    "default", "delete", "do", "else", "export", "extends", "finally", "for", "from",
    "function", "if", "import", "in", "instanceof", "let", "new", "of", "return", "static",
    "super", "switch", "this", "throw", "try", "typeof", "var", "void", "while", "with",
    "yield", "true", "false", "null", "undefined", "type", "interface", "implements",
    "readonly", "private", "public", "protected", "enum", "namespace", "declare", "abstract", "as"
)
private val KEYWORDS_SQL = setOf(
    "select", "from", "where", "insert", "into", "values", "update", "set", "delete",
    "create", "table", "drop", "alter", "add", "join", "left", "right", "inner", "outer",
    "on", "group", "by", "order", "having", "limit", "offset", "as", "and", "or", "not",
    "null", "distinct", "union", "all", "in", "exists", "between", "like", "is", "primary",
    "key", "foreign", "references", "index", "view", "case", "when", "then", "else", "end",
    "SELECT", "FROM", "WHERE", "INSERT", "UPDATE", "DELETE", "CREATE", "TABLE", "JOIN", "GROUP", "ORDER", "LIMIT"
)
private val KEYWORDS_GO = setOf(
    "break", "case", "chan", "const", "continue", "default", "defer", "else", "fallthrough",
    "for", "func", "go", "goto", "if", "import", "interface", "map", "package", "range",
    "return", "select", "struct", "switch", "type", "var", "true", "false", "nil", "iota"
)
private val KEYWORDS_C = setOf(
    "auto", "break", "case", "char", "const", "continue", "default", "do", "double", "else",
    "enum", "extern", "float", "for", "goto", "if", "inline", "int", "long", "register",
    "restrict", "return", "short", "signed", "sizeof", "static", "struct", "switch",
    "typedef", "union", "unsigned", "void", "volatile", "while", "class", "namespace",
    "template", "typename", "using", "new", "delete", "this", "public", "private",
    "protected", "virtual", "override", "final", "nullptr", "constexpr", "noexcept", "auto"
)
private val KEYWORDS_YAML = setOf("true", "false", "null", "yes", "no", "on", "off")
private val KEYWORDS_BASH = setOf(
    "if", "then", "else", "elif", "fi", "for", "while", "until", "do", "done", "case",
    "esac", "in", "function", "return", "exit", "echo", "printf", "local", "export",
    "cd", "set", "unset", "shift", "eval", "exec", "source", "readonly", "declare",
    "let", "select", "time", "coproc", "true", "false", "test", "read", "trap"
)

private fun langSpec(language: String?): LangSpec? {
    return when (language?.lowercase()?.takeWhile { it.isLetterOrDigit() || it == '+' || it == '#' }) {
        "kotlin", "kt", "kts" -> LangSpec(KEYWORDS_KOTLIN, tripleString = "\"\"\"")
        "java" -> LangSpec(KEYWORDS_JAVA)
        "python", "py" -> LangSpec(KEYWORDS_PYTHON, lineComment = null, blockComment = null, hashComment = true, tripleString = "\"\"\"")
        "rust", "rs" -> LangSpec(KEYWORDS_RUST)
        "javascript", "js", "jsx", "typescript", "ts", "tsx", "mermaid" -> LangSpec(KEYWORDS_JS)
        "json" -> LangSpec(emptySet(), lineComment = null, blockComment = null, typePattern = null)
        "xml", "html", "svg" -> LangSpec(emptySet(), lineComment = null, blockComment = "<!--" to "-->", strings = listOf('"' to '"'), typePattern = null)
        "bash", "sh", "shell", "zsh" -> LangSpec(KEYWORDS_BASH, lineComment = null, blockComment = null, hashComment = true, typePattern = null)
        "sql" -> LangSpec(KEYWORDS_SQL, lineComment = "--")
        "yaml", "yml" -> LangSpec(KEYWORDS_YAML, lineComment = null, blockComment = null, hashComment = true, typePattern = null)
        "c", "h" -> LangSpec(KEYWORDS_C)
        "cpp", "cc", "cxx", "hpp", "c++" -> LangSpec(KEYWORDS_C)
        "go", "golang" -> LangSpec(KEYWORDS_GO)
        else -> null
    }
}

private enum class Tok { PLAIN, KEYWORD, STRING, COMMENT, NUMBER, TYPE }

internal fun highlightCode(code: String, language: String?, colors: CodeColors): AnnotatedString {
    val spec = langSpec(language) ?: return AnnotatedString(code)
    val spans = mutableListOf<Triple<Int, Int, Tok>>()
    var index = 0
    val length = code.length
    var plainStart = 0

    fun flushPlain(until: Int) {
        if (until > plainStart) spans += Triple(plainStart, until, Tok.PLAIN)
    }

    while (index < length) {
        val rest = code.substring(index)
        // 注释
        val lineMarker = if (spec.hashComment) "#" else spec.lineComment
        if (lineMarker != null && rest.startsWith(lineMarker)) {
            val end = code.indexOf('\n', index).let { if (it < 0) length else it }
            flushPlain(index)
            spans += Triple(index, end, Tok.COMMENT)
            index = end
            plainStart = end
            continue
        }
        if (spec.blockComment != null && rest.startsWith(spec.blockComment.first)) {
            val close = code.indexOf(spec.blockComment.second, index + spec.blockComment.first.length)
            val end = if (close < 0) length else close + spec.blockComment.second.length
            flushPlain(index)
            spans += Triple(index, end, Tok.COMMENT)
            index = end
            plainStart = end
            continue
        }
        // 三引号字符串
        if (spec.tripleString != null && rest.startsWith(spec.tripleString)) {
            val close = code.indexOf(spec.tripleString, index + spec.tripleString.length)
            val end = if (close < 0) length else close + spec.tripleString.length
            flushPlain(index)
            spans += Triple(index, end, Tok.STRING)
            index = end
            plainStart = end
            continue
        }
        // 普通字符串
        val stringPair = spec.strings.firstOrNull { it.first == code[index] }
        if (stringPair != null) {
            var cursor = index + 1
            var closed = false
            while (cursor < length) {
                if (code[cursor] == '\\') { cursor += 2; continue }
                if (code[cursor] == stringPair.second) { closed = true; break }
                if (code[cursor] == '\n') break
                cursor++
            }
            val end = if (closed) cursor + 1 else cursor
            flushPlain(index)
            spans += Triple(index, end, Tok.STRING)
            index = end
            plainStart = end
            continue
        }
        // 数字
        if (code[index].isDigit() && (index == 0 || !code[index - 1].isLetterOrDigit() && code[index - 1] != '_')) {
            var cursor = index
            while (cursor < length && (code[cursor].isDigit() || code[cursor] in "._xXaAbBcCdDeEfF")) cursor++
            flushPlain(index)
            spans += Triple(index, cursor, Tok.NUMBER)
            index = cursor
            plainStart = cursor
            continue
        }
        // 标识符：关键字 / 类型名
        if (code[index].isLetter() || code[index] == '_') {
            var cursor = index
            while (cursor < length && (code[cursor].isLetterOrDigit() || code[cursor] == '_')) cursor++
            val word = code.substring(index, cursor)
            val tok = when {
                word in spec.keywords -> Tok.KEYWORD
                spec.typePattern != null && spec.typePattern.matches(word) -> {
                    val prevChar = if (index > 0) code[index - 1] else ' '
                    if (prevChar == '.') Tok.PLAIN else Tok.TYPE
                }
                else -> null
            }
            if (tok != null && tok != Tok.PLAIN) {
                flushPlain(index)
                spans += Triple(index, cursor, tok)
                plainStart = cursor
            }
            index = cursor
            continue
        }
        index++
    }
    flushPlain(length)

    return AnnotatedString.Builder(code).apply {
        val styleFor = { tok: Tok ->
            when (tok) {
                Tok.KEYWORD -> androidx.compose.ui.text.SpanStyle(color = colors.keyword, fontWeight = FontWeight.Medium)
                Tok.STRING -> androidx.compose.ui.text.SpanStyle(color = colors.string)
                Tok.COMMENT -> androidx.compose.ui.text.SpanStyle(color = colors.comment)
                Tok.NUMBER -> androidx.compose.ui.text.SpanStyle(color = colors.number)
                Tok.TYPE -> androidx.compose.ui.text.SpanStyle(color = colors.typeName)
                Tok.PLAIN -> androidx.compose.ui.text.SpanStyle(color = colors.plain)
            }
        }
        spans.forEach { (start, end, tok) ->
            if (tok != Tok.PLAIN) addStyle(styleFor(tok), start, end)
        }
    }.toAnnotatedString()
}
