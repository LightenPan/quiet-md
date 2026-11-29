package com.zhaoolee.notes.ui.markdown

// 行内解析器，规格见 docs/design/android-markdown.md §3.2。
// 递归下降：定界符按最长匹配优先，不匹配时按字面输出。

fun parseInline(text: String, refs: Map<String, String>, footnoteIds: List<String>): List<MdInline> =
    scanInline(text, InlineContext(refs, footnoteIds))

internal data class InlineContext(val refs: Map<String, String>, val footnoteIds: List<String>)

fun inlineToString(inlines: List<MdInline>): String = inlines.joinToString("") { node ->
    when (node) {
        is MdInline.Text -> node.text
        is MdInline.Span -> inlineToString(node.children)
        is MdInline.CodeSpan -> node.text
        is MdInline.Link -> inlineToString(node.label)
        is MdInline.Image -> node.alt.ifEmpty { "🖼" }
        is MdInline.InlineMath -> node.latex
        is MdInline.WikiLink -> node.label ?: node.target
        is MdInline.FootnoteRef -> "[${node.index}]"
        MdInline.LineBreak -> "\n"
        MdInline.SoftBreak -> " "
    }
}

private val RE_EMAIL = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")
private val RE_TAG_CLOSE_OR_NAME = Regex("/?([a-zA-Z][a-zA-Z0-9]*)")
private val RE_TAG_OPEN = Regex("([a-zA-Z][a-zA-Z0-9]*)(\\s[^>]*)?/?")
private val RE_LINK_TITLE = Regex("^(.*?)[ \\t]+(?:\"[^\"\\n]*\"|'[^'\\n]*'|\\([^()\\n]*\\))$", RegexOption.DOT_MATCHES_ALL)

private const val PUNCT_ESCAPABLE = "!\"#\$%&'()*+,-./:;<=>?@[\\]^_`{|}~"

private fun isPunctuation(c: Char): Boolean = c in PUNCT_ESCAPABLE

private fun unescapeBackslash(text: String): String {
    if (!text.contains('\\')) return text
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        if (text[i] == '\\' && i + 1 < text.length && isPunctuation(text[i + 1])) {
            out.append(text[i + 1])
            i += 2
        } else {
            out.append(text[i])
            i++
        }
    }
    return out.toString()
}

internal fun scanInline(text: String, ctx: InlineContext): List<MdInline> {
    val out = mutableListOf<MdInline>()
    val buf = StringBuilder()

    fun flush() {
        if (buf.isNotEmpty()) {
            val s = buf.toString()
            buf.clear()
            val last = out.lastOrNull()
            if (last is MdInline.Text) out[out.lastIndex] = MdInline.Text(last.text + s)
            else out.add(MdInline.Text(s))
        }
    }

    fun emit(node: MdInline) {
        flush()
        out.add(node)
    }

    // 从 from 开始找第一个与 delim 相同的闭合定界，内容非空且首尾非空白。
    fun findClosing(delim: String, from: Int): Int {
        var pos = text.indexOf(delim, from)
        while (pos >= 0) {
            val inner = text.substring(from, pos)
            if (inner.isNotEmpty() && !inner.first().isWhitespace() && !inner.last().isWhitespace()) return pos
            pos = text.indexOf(delim, pos + delim.length)
        }
        return -1
    }

    fun spanOf(inner: String, style: MdSpanStyle): MdInline {
        val children = scanInline(inner, ctx)
        return MdInline.Span(
            children,
            bold = style.bold, italic = style.italic, strike = style.strike,
            underline = style.underline, highlight = style.highlight,
            sup = style.sup, sub = style.sub
        )
    }

    var i = 0
    val n = text.length
    while (i < n) {
        val c = text[i]

        // \ 转义 ASCII 标点
        if (c == '\\') {
            if (i + 1 < n && isPunctuation(text[i + 1])) {
                buf.append(text[i + 1])
                i += 2
            } else {
                buf.append(c)
                i++
            }
            continue
        }

        // 多反引号代码段
        if (c == '`') {
            var run = 0
            while (i + run < n && text[i + run] == '`') run++
            val delim = "`".repeat(run)
            val close = text.indexOf(delim, i + run)
            if (close > i + run) {
                var inner = text.substring(i + run, close).replace('\n', ' ')
                if (inner.length >= 2 && inner.startsWith(' ') && inner.endsWith(' ') &&
                    inner.any { it != ' ' }
                ) {
                    inner = inner.substring(1, inner.length - 1)
                }
                emit(MdInline.CodeSpan(inner))
                i = close + run
            } else {
                buf.append(delim)
                i += run
            }
            continue
        }

        // ![[wiki 嵌入]] / ![image](url)
        if (c == '!' && i + 1 < n && text[i + 1] == '[') {
            if (i + 2 < n && text[i + 2] == '[') {
                val end = text.indexOf("]]", i + 3)
                if (end > i + 3) {
                    val inner = text.substring(i + 3, end)
                    val pipe = inner.indexOf('|')
                    val target = if (pipe >= 0) inner.substring(0, pipe).trim() else inner.trim()
                    val label = if (pipe >= 0) inner.substring(pipe + 1).trim() else null
                    emit(MdInline.WikiLink(target, label, embed = true))
                    i = end + 2
                    continue
                }
            }
            val labelEnd = text.indexOf(']', i + 2)
            if (labelEnd > i + 1 && labelEnd + 1 < n && text[labelEnd + 1] == '(') {
                val parsed = parseParenDestination(text, labelEnd + 1)
                if (parsed != null) {
                    val alt = unescapeBackslash(text.substring(i + 2, labelEnd))
                    emit(MdInline.Image(alt, parsed.url))
                    i = parsed.end
                    continue
                }
            }
            buf.append(c)
            i++
            continue
        }

        // [ 脚注 / wiki / 链接
        if (c == '[') {
            if (i + 1 < n && text[i + 1] == '[') {
                val end = text.indexOf("]]", i + 2)
                if (end > i + 2) {
                    val inner = text.substring(i + 2, end)
                    val pipe = inner.indexOf('|')
                    val target = if (pipe >= 0) inner.substring(0, pipe).trim() else inner.trim()
                    val label = if (pipe >= 0) inner.substring(pipe + 1).trim() else null
                    emit(MdInline.WikiLink(target, label, embed = false))
                    i = end + 2
                    continue
                }
            }
            if (i + 1 < n && text[i + 1] == '^') {
                val end = text.indexOf(']', i + 2)
                if (end > i + 2) {
                    val id = text.substring(i + 2, end)
                    val pos = ctx.footnoteIds.indexOf(id)
                    if (pos >= 0) {
                        emit(MdInline.FootnoteRef(pos + 1))
                        i = end + 1
                        continue
                    }
                }
            }
            val labelEnd = text.indexOf(']', i + 1)
            if (labelEnd > i + 1) {
                val labelText = text.substring(i + 1, labelEnd)
                if (!labelText.contains('[') && labelEnd + 1 < n && text[labelEnd + 1] == '(') {
                    val parsed = parseParenDestination(text, labelEnd + 1)
                    if (parsed != null) {
                        emit(MdInline.Link(scanInline(labelText, ctx), parsed.url))
                        i = parsed.end
                        continue
                    }
                }
                if (!labelText.contains('[') && labelEnd + 1 < n && text[labelEnd + 1] == '[') {
                    val refEnd = text.indexOf(']', labelEnd + 2)
                    if (refEnd >= 0) {
                        val refName = text.substring(labelEnd + 2, refEnd)
                        val key = refName.ifEmpty { labelText }
                        val url = ctx.refs[key.lowercase().trim()]
                        if (url != null) {
                            emit(MdInline.Link(scanInline(labelText, ctx), url))
                            i = refEnd + 1
                            continue
                        }
                    }
                }
                if (!labelText.contains('[')) {
                    val url = ctx.refs[labelText.lowercase().trim()]
                    if (url != null) {
                        emit(MdInline.Link(scanInline(labelText, ctx), url))
                        i = labelEnd + 1
                        continue
                    }
                }
            }
            buf.append(c)
            i++
            continue
        }

        // < 自动链接 / 行内 HTML
        if (c == '<') {
            val gt = text.indexOf('>', i + 1)
            if (gt > i + 1) {
                val inner = text.substring(i + 1, gt)
                val noSpace = !inner.any { it.isWhitespace() }
                if (noSpace && (inner.startsWith("http://") || inner.startsWith("https://"))) {
                    emit(MdInline.Link(listOf(MdInline.Text(inner)), inner))
                    i = gt + 1
                    continue
                }
                if (noSpace && inner.matches(RE_EMAIL)) {
                    emit(MdInline.Link(listOf(MdInline.Text(inner)), "mailto:$inner"))
                    i = gt + 1
                    continue
                }
                if (inner == "br" || inner == "br/" || inner == "br /") {
                    emit(MdInline.LineBreak)
                    i = gt + 1
                    continue
                }
                val tagMatch = RE_TAG_CLOSE_OR_NAME.matchEntire(inner.trimEnd('/').trim())
                val openMatch = RE_TAG_OPEN.matchEntire(inner)
                val tagName = openMatch?.groupValues?.get(1)?.lowercase()
                    ?: tagMatch?.groupValues?.get(1)?.lowercase()
                val isClose = inner.trimStart().startsWith('/')
                val selfClose = inner.trimEnd().endsWith('/') || tagName in setOf("img", "hr", "br", "input", "meta", "link")
                if (tagName != null) {
                    if (!isClose && !selfClose && tagName in setOf("u", "sup", "sub", "mark")) {
                        val closeTag = "</$tagName>"
                        val close = text.indexOf(closeTag, gt + 1, ignoreCase = true)
                        if (close > gt + 1) {
                            val innerContent = text.substring(gt + 1, close)
                            val children = scanInline(innerContent, ctx)
                            emit(
                                MdInline.Span(
                                    children,
                                    underline = tagName == "u",
                                    sup = tagName == "sup",
                                    sub = tagName == "sub",
                                    highlight = tagName == "mark"
                                )
                            )
                            i = close + closeTag.length
                            continue
                        }
                    }
                    i = gt + 1
                    continue
                }
            }
            buf.append(c)
            i++
            continue
        }

        // $ 行内数学
        if (c == '$' && i + 1 < n && text[i + 1] != '$' && !text[i + 1].isWhitespace() && !text[i + 1].isDigit()) {
            var j = i + 1
            var close = -1
            while (j < n) {
                if (text[j] == '\\' && j + 1 < n) {
                    j += 2
                    continue
                }
                if (text[j] == '$') {
                    close = j
                    break
                }
                j++
            }
            if (close > i + 1) {
                val inner = text.substring(i + 1, close)
                if (!inner.last().isWhitespace()) {
                    emit(MdInline.InlineMath(inner))
                    i = close + 1
                    continue
                }
            }
            buf.append(c)
            i++
            continue
        }

        // 裸 URL 自动链接
        if ((c == 'h' || c == 'w') && (i == 0 || !isBareUrlWordChar(text[i - 1]))) {
            val rest = text.substring(i)
            val prefix = when {
                rest.startsWith("https://") -> "https://"
                rest.startsWith("http://") -> "http://"
                rest.startsWith("www.") -> "www."
                else -> null
            }
            if (prefix != null) {
                var end = i + prefix.length
                while (end < n && !text[end].isWhitespace() && text[end] != '<' && text[end] != ']' && text[end] != '|') end++
                var url = text.substring(i, end)
                var trail = ""
                while (url.isNotEmpty() && url.length > prefix.length && url.last() in ".,;:!?)'\"") {
                    trail = url.last() + trail
                    url = url.dropLast(1)
                }
                if (url.length > prefix.length) {
                    val href = if (prefix == "www.") "http://$url" else url
                    emit(MdInline.Link(listOf(MdInline.Text(url)), href))
                    buf.append(trail)
                    i = i + url.length + trail.length
                    continue
                }
            }
        }

        // == 高亮
        if (c == '=' && i + 1 < n && text[i + 1] == '=') {
            val close = findClosing("==", i + 2)
            if (close > 0) {
                emit(spanOf(text.substring(i + 2, close), MdSpanStyle(highlight = true)))
                i = close + 2
                continue
            }
            buf.append("==")
            i += 2
            continue
        }

        // ~~ 删除线 / ~ 下标
        if (c == '~') {
            if (i + 1 < n && text[i + 1] == '~') {
                val close = findClosing("~~", i + 2)
                if (close > 0) {
                    emit(spanOf(text.substring(i + 2, close), MdSpanStyle(strike = true)))
                    i = close + 2
                    continue
                }
                buf.append("~~")
                i += 2
                continue
            }
            val close = findClosing("~", i + 1)
            if (close > 0) {
                val inner = text.substring(i + 1, close)
                if (!inner.any { it.isWhitespace() }) {
                    emit(spanOf(inner, MdSpanStyle(sub = true)))
                    i = close + 1
                    continue
                }
            }
            buf.append(c)
            i++
            continue
        }

        // ^ 上标
        if (c == '^') {
            val close = findClosing("^", i + 1)
            if (close > 0) {
                val inner = text.substring(i + 1, close)
                if (!inner.any { it.isWhitespace() }) {
                    emit(spanOf(inner, MdSpanStyle(sup = true)))
                    i = close + 1
                    continue
                }
            }
            buf.append(c)
            i++
            continue
        }

        // :emoji:
        if (c == ':') {
            val close = text.indexOf(':', i + 1)
            if (close in (i + 2)..(i + 40)) {
                val code = text.substring(i + 1, close)
                if (code.all { it.isLetterOrDigit() || it in "_+-" }) {
                    val emoji = EMOJI_SHORTCODES[code]
                    if (emoji != null) {
                        buf.append(emoji)
                        i = close + 1
                        continue
                    }
                }
            }
            buf.append(c)
            i++
            continue
        }

        // * / _ 强调（最长匹配优先，_ 有词内规则）
        if (c == '*' || c == '_') {
            var run = 0
            while (i + run < n && text[i + run] == c) run++
            val prev = if (i > 0) text[i - 1] else ' '
            val after = if (i + run < n) text[i + run] else ' '
            val wordRule = c == '_' && prev.isLetterOrDigit() && after.isLetterOrDigit()
            if (!wordRule) {
                var matched = false
                var len = minOf(run, 3)
                while (len >= 1 && !matched) {
                    val delim = c.toString().repeat(len)
                    val close = findClosing(delim, i + len)
                    if (close > 0) {
                        val style = when (len) {
                            3 -> MdSpanStyle(bold = true, italic = true)
                            2 -> MdSpanStyle(bold = true)
                            else -> MdSpanStyle(italic = true)
                        }
                        emit(spanOf(text.substring(i + len, close), style))
                        i = close + len
                        matched = true
                    }
                    len--
                }
                if (matched) continue
            }
            buf.append(c.toString().repeat(run))
            i += run
            continue
        }

        buf.append(c)
        i++
    }
    flush()
    return out
}

private data class MdSpanStyle(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val strike: Boolean = false,
    val underline: Boolean = false,
    val highlight: Boolean = false,
    val sup: Boolean = false,
    val sub: Boolean = false
)

private fun isBareUrlWordChar(c: Char): Boolean = c.isLetterOrDigit() || c in "-._~:/?#@!\$&'()*+,;=%"

private data class ParenDestination(val url: String, val end: Int)

// 从 '(' 位置解析行内链接目标：(url)、(url "title")、(<url> "title")
private fun parseParenDestination(text: String, open: Int): ParenDestination? {
    if (open >= text.length || text[open] != '(') return null
    var j = open + 1
    var depth = 1
    val n = text.length
    while (j < n) {
        val ch = text[j]
        if (ch == '\\' && j + 1 < n) {
            j += 2
            continue
        }
        if (ch == '(') depth++
        if (ch == ')') {
            depth--
            if (depth == 0) break
        }
        j++
    }
    if (j >= n) return null
    val inner = text.substring(open + 1, j).trim()
    if (inner.isEmpty()) return ParenDestination("", j + 1)
    var body = inner
    // 去掉尾部标题 "title" / 'title' / (title)
    val titleMatch = RE_LINK_TITLE.find(body)
    if (titleMatch != null) body = titleMatch.groupValues[1].trim()
    if (body.startsWith('<') && body.endsWith('>') && body.length >= 2) {
        body = body.substring(1, body.length - 1)
    }
    if (body.any { it.isWhitespace() } && !body.contains("%20")) {
        // 含未编码空白的 URL 不合法，但宽容处理：只有完全裸露空格才拒绝
        if (body.contains(' ') || body.contains('\t') || body.contains('\n')) return null
    }
    return ParenDestination(unescapeBackslash(body), j + 1)
}
