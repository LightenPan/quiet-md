package com.zhaoolee.notes.ui.markdown

// 块级解析器，规格见 docs/design/android-markdown.md §3.1。
// 容器递归：引用与列表项剥离前缀/缩进后递归走完整块级规则。
// 两遍结构：第一遍产出原始块（文本未做行内解析）并收集脚注与链接引用定义；
// 第二遍做行内解析，脚注编号按正文首次引用顺序。


private val RE_FOOTNOTE_DEF_SCAN = Regex("^ {0,3}\\[\\^[^]]+\\]:")
private val RE_FOOTNOTE_DEF = Regex("^ {0,3}\\[\\^([^]]+)\\]:\\s?(.*)$")
private val RE_LINKREF_SCAN = Regex("^ {0,3}\\[[^]^\\s][^]]*\\]:\\s*\\S")
private val RE_LINKREF = Regex("^ {0,3}\\[([^]]+)\\]:[ \\t]*(<[^>\\n]*>|\\S+)(?:[ \\t]+(?:\"[^\"\\n]*\"|'[^'\\n]*'|\\([^()\\n]*\\)))?[ \\t]*$")
private val RE_ATX = Regex("^(#{1,6})(?:[ \\t]+(.*))?$")
private val RE_ATX_CLOSE = Regex("[ \\t]+#+[ \\t]*$")
private val RE_ORDERED_MARKER = Regex("^(\\d{1,9})[.)]([ \\t]+|$)")
private val RE_BULLET_MARKER = Regex("^[-*+]([ \\t]+|$)")
private val RE_TASK = Regex("^\\[([ xX])](?:[ \\t]+(.*))?$")
private val RE_TABLE_CELL_DELIM = Regex("^:?-+:?$")
private val RE_IMG_TAG = Regex("<img\\s+([^>]*?)/?>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val RE_BR_TAG = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
private val RE_ANY_TAG = Regex("</?[^>]+>")
private val RE_SCRIPT = Regex("^<(script|style|pre)(\\s|>|$)", RegexOption.IGNORE_CASE)
private val RE_HTML_TAGNAME = Regex("^</?([A-Za-z][A-Za-z0-9]*)")
private val RE_FOOTNOTE_REF_SCAN = Regex("\\[\\^([^]]+)\\]")
private val RE_WHITESPACE = Regex("\\s+")
private val RE_BBCODE_OPEN = Regex("^\\[code(?:=([^]]+))?]$", RegexOption.IGNORE_CASE)
private val RE_BBCODE_NUM = Regex("^\\s*\\d+(?:\\s|$)")

private class NL(val num: Int, val text: String) {
    fun strip(n: Int) = NL(num, text.drop(n))
    val indent: Int
        get() = text.length - text.trimStart(' ').length
    val isBlank: Boolean
        get() = text.isBlank()
}

private sealed interface RawBlock {
    data class Heading(val level: Int, val text: String) : RawBlock
    data class Paragraph(val lines: List<NL>) : RawBlock
    data class Quote(val children: List<RawBlock>) : RawBlock
    data class Code(val language: String?, val code: String, val indented: Boolean) : RawBlock
    data class ListB(val ordered: Boolean, val start: Int, val items: List<RawItem>) : RawBlock
    data class TableB(val header: List<String>, val aligns: List<MdBlock.Table.Align>, val rows: List<List<String>>) : RawBlock
    data class Math(val latex: String) : RawBlock
    data class Html(val text: String) : RawBlock
    data class Img(val src: String, val alt: String, val width: Int?, val height: Int?) : RawBlock
    data object Hr : RawBlock
}

private class RawItem(val checked: Boolean?, val line: Int, val children: List<RawBlock>)

private class Defs {
    val footnotes = linkedMapOf<String, List<NL>>()
    val refs = mutableMapOf<String, String>()
}

fun parseMarkdown(markdown: String): MdDocument {
    val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val numbered = lines.mapIndexed { index, s -> NL(index, expandTabs(s)) }
    val defs = Defs()
    val raw = parseBlocks(numbered, defs)
    val referenced = orderedFootnoteRefs(raw)
    val footnoteIds = referenced.filter { defs.footnotes.containsKey(it) }
    val ctx = InlineContext(defs.refs, footnoteIds)
    val blocks = raw.mapNotNull { convertBlock(it, ctx) }
    val footnotes = footnoteIds.mapIndexed { index, id ->
        val defLines = defs.footnotes.getValue(id)
        val text = defLines.joinToString("\n") { it.text.trimEnd() }
        MdFootnote(index + 1, id, parseInlineLines(text, ctx))
    }
    return MdDocument(blocks, footnotes)
}

private fun expandTabs(line: String): String {
    if (!line.startsWith('\t') && !line.startsWith(' ')) return line
    val sb = StringBuilder()
    var i = 0
    while (i < line.length && (line[i] == '\t' || line[i] == ' ')) {
        sb.append(if (line[i] == '\t') "    " else " ")
        i++
    }
    return sb.toString() + line.substring(i)
}

// ---------- 行级识别 ----------

private fun isFenceStart(line: NL): Boolean {
    if (line.indent >= 4) return false
    val t = line.text.trimStart()
    return t.startsWith("```") || t.startsWith("~~~")
}

private fun isBbCodeStart(line: NL): Boolean =
    line.indent < 4 && RE_BBCODE_OPEN.matches(line.text.trim())

// 博客园导出的代码常带语法高亮器生成的行号（"   12 代码"），几乎每行都匹配时剥掉
private fun stripBbCodeLineNumbers(body: List<String>): String {
    val numbered = body.map { line ->
        RE_BBCODE_NUM.find(line)?.let { line.substring(it.value.length) }
    }
    val hits = numbered.count { it != null }
    if (hits < 2 || hits * 10 < body.size * 8) return body.joinToString("\n")
    return numbered.mapIndexed { index, stripped -> stripped ?: body[index] }.joinToString("\n")
}

private fun isMathFence(text: String): Boolean {
    val t = text.trim()
    return t == "$$" || (t.startsWith("$$") && t.endsWith("$$") && t.length > 4)
}

private fun atxHeading(line: NL): Pair<Int, String>? {
    val t = line.text.trimStart()
    val m = RE_ATX.find(t) ?: return null
    val level = m.groupValues[1].length
    var content = m.groupValues.getOrNull(2).orEmpty()
    content = RE_ATX_CLOSE.replace(content, "").trim()
    return level to content
}

private fun isThematicBreak(line: NL): Boolean {
    if (line.indent >= 4) return false
    val t = line.text.trim()
    if (t.length < 3) return false
    val c = t[0]
    if (c != '-' && c != '*' && c != '_') return false
    return t.all { it == c || it == ' ' || it == '\t' } && t.count { it == c } >= 3
}

private fun setextLevel(line: NL): Int {
    if (line.indent >= 4) return 0
    val t = line.text.trim()
    return when {
        t.isNotEmpty() && t.all { it == '=' } -> 1
        t.length >= 1 && t.all { it == '-' } -> 2
        else -> 0
    }
}

private fun isFootnoteDef(line: NL): Boolean =
    RE_FOOTNOTE_DEF_SCAN.containsMatchIn(line.text)

private fun isLinkRefDef(line: NL): Boolean =
    RE_LINKREF_SCAN.containsMatchIn(line.text)

private fun parseLinkRefDef(text: String): Pair<String, String>? {
    val m = RE_LINKREF.find(text)
        ?: return null
    val key = m.groupValues[1].lowercase().trim()
    var url = m.groupValues[2]
    if (url.startsWith('<') && url.endsWith('>')) url = url.substring(1, url.length - 1)
    return key to url
}

private val HTML_BLOCK_TAGS = setOf(
    "address", "article", "aside", "base", "basefont", "blockquote", "body", "caption",
    "center", "col", "colgroup", "dd", "details", "dialog", "dir", "div", "dl", "dt",
    "fieldset", "figcaption", "figure", "footer", "form", "frame", "frameset", "h1", "h2",
    "h3", "h4", "h5", "h6", "head", "header", "hr", "html", "iframe", "legend", "li",
    "link", "main", "menu", "menuitem", "nav", "noframes", "ol", "optgroup", "option",
    "p", "param", "search", "section", "summary", "table", "tbody", "td", "tfoot", "th",
    "thead", "title", "tr", "track", "ul", "script", "style", "pre"
)

private fun isHtmlBlockStart(line: NL): Boolean {
    if (line.indent >= 4) return false
    val t = line.text.trimStart()
    if (!t.startsWith('<')) return false
    if (t.startsWith("<!--") || t.startsWith("<!") || t.startsWith("<?")) return true
    val m = RE_HTML_TAGNAME.find(t) ?: return false
    val name = m.groupValues[1].lowercase()
    return name in HTML_BLOCK_TAGS || name == "img"
}

private fun parseHtmlImageTag(text: String): RawBlock.Img? {
    val m = RE_IMG_TAG.find(text)
        ?: return null
    val attrs = m.groupValues[1]
    fun attr(name: String): String? {
        val a = Regex("$name\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|(\\S+))", RegexOption.IGNORE_CASE).find(attrs)
            ?: return null
        return a.groupValues.drop(1).firstOrNull { it.isNotEmpty() }
    }
    val src = attr("src") ?: return null
    val alt = attr("alt") ?: ""
    val width = attr("width")?.filter { it.isDigit() }?.toIntOrNull()
    val height = attr("height")?.filter { it.isDigit() }?.toIntOrNull()
    return RawBlock.Img(src, alt, width, height)
}

private fun isTableDelimiter(line: NL): Boolean {
    if (!line.text.contains('-')) return false
    val cells = splitTableRow(line.text)
    if (cells.isEmpty()) return false
    return cells.all { it.trim().matches(RE_TABLE_CELL_DELIM) }
}

private fun splitTableRow(text: String): List<String> {
    var s = text.trim()
    if (s.startsWith('|')) s = s.drop(1)
    if (s.endsWith('|') && !s.endsWith("\\|")) s = s.dropLast(1)
    val cells = mutableListOf<String>()
    val cur = StringBuilder()
    var i = 0
    while (i < s.length) {
        if (s[i] == '\\' && i + 1 < s.length) {
            cur.append(s[i])
            cur.append(s[i + 1])
            i += 2
            continue
        }
        if (s[i] == '|') {
            cells.add(cur.toString())
            cur.clear()
            i++
            continue
        }
        cur.append(s[i])
        i++
    }
    cells.add(cur.toString())
    return cells
}

private fun unescapePipe(s: String): String = s.replace("\\|", "|")

// 不以这些块起始的行才可作为引用/列表的懒续行
private fun startsBlockish(line: NL): Boolean {
    val t = line.text.trimStart()
    return isFenceStart(line) ||
        isBbCodeStart(line) ||
        atxHeading(line) != null ||
        isThematicBreak(line) ||
        isMathFence(line.text) ||
        (line.indent < 4 && t.startsWith('>')) ||
        matchListMarker(line) != null ||
        isFootnoteDef(line) ||
        isLinkRefDef(line) ||
        isHtmlBlockStart(line)
}

// ---------- 第一遍：块结构 ----------

private fun parseBlocks(lines: List<NL>, defs: Defs): List<RawBlock> {
    val out = mutableListOf<RawBlock>()
    var i = 0
    val n = lines.size
    var blankBefore = true

    while (i < n) {
        val line = lines[i]
        if (line.isBlank) {
            blankBefore = true
            i++
            continue
        }
        val afterBlank = blankBefore
        blankBefore = false

        // 脚注定义 [^id]: text（续行缩进 >= 4）
        if (line.indent < 4 && isFootnoteDef(line)) {
            val m = RE_FOOTNOTE_DEF.find(line.text)!!
            val id = m.groupValues[1]
            val content = mutableListOf(NL(line.num, m.groupValues[2]))
            i++
            while (i < n && !lines[i].isBlank && lines[i].indent >= 4) {
                content.add(lines[i].strip(4))
                i++
            }
            defs.footnotes.putIfAbsent(id, content)
            continue
        }

        // 链接引用定义 [id]: url "title"（单行）
        if (line.indent < 4 && isLinkRefDef(line)) {
            parseLinkRefDef(line.text)?.let { (key, url) -> defs.refs.putIfAbsent(key, url) }
            i++
            continue
        }

        // 围栏代码块
        if (isFenceStart(line)) {
            val trimmed = line.text.trimStart()
            val fenceChar = trimmed[0]
            val openLen = trimmed.takeWhile { it == fenceChar }.length
            val info = trimmed.drop(openLen).trim()
            val language = info.split(RE_WHITESPACE).firstOrNull()?.takeIf { it.isNotBlank() }
            val body = mutableListOf<String>()
            i++
            while (i < n) {
                val t = lines[i].text.trimStart()
                val closing = lines[i].indent < 4 && t.takeWhile { it == fenceChar }.length >= openLen &&
                    t.dropWhile { it == fenceChar }.isBlank()
                if (closing) {
                    i++
                    break
                }
                body.add(lines[i].text.trimEnd())
                i++
            }
            out.add(RawBlock.Code(language, body.joinToString("\n"), indented = false))
            continue
        }

        // BBCode 代码块 [code]…[/code]（为知笔记从博客园/CSDN 抓取的页面方言）
        if (isBbCodeStart(line)) {
            val open = RE_BBCODE_OPEN.find(line.text.trim())!!
            val language = open.groupValues[1].takeIf { it.isNotBlank() }
            val body = mutableListOf<String>()
            i++
            while (i < n) {
                if (lines[i].text.trim().equals("[/code]", ignoreCase = true)) {
                    i++
                    break
                }
                body.add(lines[i].text.trimEnd())
                i++
            }
            // 博客园的"复制代码"按钮文字常紧跟在 [/code] 之后，一并丢弃
            var probe = i
            while (probe < n && lines[probe].isBlank) probe++
            if (probe < n && lines[probe].text.trim() == "复制代码") {
                i = probe + 1
            }
            out.add(RawBlock.Code(language, stripBbCodeLineNumbers(body), indented = false))
            continue
        }

        // 数学块 $$
        if (line.indent < 4 && isMathFence(line.text)) {
            val t = line.text.trim()
            if (t.startsWith("$$") && t.endsWith("$$") && t.length > 4) {
                out.add(RawBlock.Math(t.substring(2, t.length - 2).trim()))
                i++
                continue
            }
            val body = mutableListOf<String>()
            i++
            while (i < n) {
                val part = lines[i].text.trim()
                if (part == "$$") {
                    i++
                    break
                }
                if (part.endsWith("$$") && part.length > 2) {
                    body.add(part.substring(0, part.length - 2))
                    i++
                    break
                }
                body.add(lines[i].text)
                i++
            }
            out.add(RawBlock.Math(body.joinToString("\n").trim()))
            continue
        }

        // ATX 标题
        if (line.indent < 4) {
            val heading = atxHeading(line)
            if (heading != null) {
                out.add(RawBlock.Heading(heading.first, heading.second))
                i++
                continue
            }
        }

        // 引用块（含懒续行）
        if (line.indent < 4 && line.text.trimStart().startsWith('>')) {
            val inner = mutableListOf<NL>()
            while (i < n) {
                val cur = lines[i]
                if (!cur.isBlank && cur.indent < 4 && cur.text.trimStart().startsWith('>')) {
                    var stripped = cur.text.trimStart().removePrefix(">")
                    if (stripped.startsWith(' ')) stripped = stripped.drop(1)
                    inner.add(NL(cur.num, stripped))
                    i++
                    continue
                }
                if (cur.isBlank) {
                    if (i + 1 < n && lines[i + 1].indent < 4 && lines[i + 1].text.trimStart().startsWith('>')) {
                        inner.add(NL(cur.num, ""))
                        i++
                        continue
                    }
                    break
                }
                if (!startsBlockish(cur) && cur.indent < 4) {
                    inner.add(NL(cur.num, cur.text))
                    i++
                    continue
                }
                break
            }
            out.add(RawBlock.Quote(parseBlocks(inner, defs)))
            continue
        }

        // 列表
        if (line.indent < 4) {
            val marker = matchListMarker(line)
            if (marker != null) {
                val (block, consumed) = parseList(lines, i, marker, defs)
                out.add(block)
                i = consumed
                continue
            }
        }

        // 分隔线
        if (isThematicBreak(line)) {
            out.add(RawBlock.Hr)
            i++
            continue
        }

        // 表格：行 + 分隔行
        if (line.indent < 4 && i + 1 < n && line.text.contains('|') && isTableDelimiter(lines[i + 1])) {
            val headerLine = line
            val delimCells = splitTableRow(lines[i + 1].text)
            val cols = delimCells.size
            val aligns = delimCells.map { cell ->
                val c = cell.trim()
                when {
                    c.startsWith(':') && c.endsWith(':') && c.length > 2 -> MdBlock.Table.Align.CENTER
                    c.endsWith(':') -> MdBlock.Table.Align.RIGHT
                    c.startsWith(':') -> MdBlock.Table.Align.LEFT
                    else -> MdBlock.Table.Align.NONE
                }
            }
            val rows = mutableListOf<List<String>>()
            i += 2
            while (i < n && !lines[i].isBlank && lines[i].text.contains('|') && lines[i].indent < 4) {
                rows.add(splitTableRow(lines[i].text))
                i++
            }
            fun normalized(cells: List<String>) =
                if (cells.size < cols) cells + List(cols - cells.size) { "" } else cells.take(cols)
            out.add(
                RawBlock.TableB(
                    normalized(splitTableRow(headerLine.text)).map { unescapePipe(it.trim()) },
                    aligns,
                    rows.map { normalized(it).map { c -> unescapePipe(c.trim()) } }
                )
            )
            continue
        }

        // HTML 块
        if (isHtmlBlockStart(line)) {
            val t = line.text.trimStart()
            var handled = false
            if (t.startsWith("<!--")) {
                while (i < n && !lines[i].text.contains("-->")) i++
                if (i < n) i++
                handled = true
            } else {
                val scriptMatch = RE_SCRIPT.find(t)
                if (scriptMatch != null) {
                    val tag = scriptMatch.groupValues[1].lowercase()
                    while (i < n && !lines[i].text.contains("</$tag", ignoreCase = true)) i++
                    if (i < n) i++
                    handled = true
                }
            }
            if (!handled) {
                val body = mutableListOf<String>()
                while (i < n && !lines[i].isBlank) {
                    body.add(lines[i].text)
                    i++
                }
                val joined = body.joinToString("\n")
                val img = parseHtmlImageTag(joined)
                if (img != null) {
                    out.add(img)
                } else {
                    val stripped = joined
                        .replace(RE_BR_TAG, "\n")
                        .replace(RE_ANY_TAG, "")
                        .trim()
                    if (stripped.isNotEmpty()) out.add(RawBlock.Html(stripped))
                }
            }
            continue
        }

        // 缩进代码块（不能紧跟段落）
        if (line.indent >= 4 && (afterBlank || out.lastOrNull() !is RawBlock.Paragraph)) {
            val body = mutableListOf<String>()
            while (i < n) {
                val cur = lines[i]
                if (cur.isBlank) {
                    if (i + 1 < n && lines[i + 1].indent >= 4 && !lines[i + 1].isBlank) {
                        body.add("")
                        i++
                        continue
                    }
                    break
                }
                if (cur.indent < 4) break
                body.add(cur.text.drop(4).trimEnd())
                i++
            }
            while (body.isNotEmpty() && body.last().isEmpty()) body.removeAt(body.lastIndex)
            out.add(RawBlock.Code(null, body.joinToString("\n"), indented = true))
            continue
        }

        // 段落（含 Setext 标题识别）
        val paraLines = mutableListOf<NL>()
        var setext = 0
        while (i < n) {
            val cur = lines[i]
            if (cur.isBlank) break
            if (paraLines.isNotEmpty()) {
                val st = setextLevel(cur)
                if (st > 0) {
                    setext = st
                    i++
                    break
                }
                if (cur.indent < 4 && startsBlockish(cur)) break
                if (cur.indent >= 4) break
            }
            paraLines.add(cur)
            i++
        }
        if (paraLines.isNotEmpty()) {
            if (setext > 0) {
                val text = paraLines.joinToString(" ") { it.text.trim() }
                out.add(RawBlock.Heading(setext, text))
            } else {
                out.add(RawBlock.Paragraph(paraLines))
            }
        }
    }
    return out
}

// ---------- 列表 ----------

private class ListMarker(
    val ordered: Boolean,
    val number: Int,
    val markerWidth: Int,
    val indent: Int,
    val contentIndent: Int,
    val content: String
)

private fun matchListMarker(line: NL): ListMarker? {
    val text = line.text
    val indent = line.indent
    val rest = text.drop(indent)
    var ordered = false
    var markerWidth = 0
    var number = 0
    val orderedMatch = RE_ORDERED_MARKER.find(rest)
    val bulletMatch = RE_BULLET_MARKER.find(rest)
    when {
        orderedMatch != null -> {
            ordered = true
            markerWidth = orderedMatch.groupValues[1].length + 1
            number = orderedMatch.groupValues[1].toInt()
        }
        bulletMatch != null -> {
            markerWidth = 1
        }
        else -> return null
    }
    val afterMarker = rest.drop(markerWidth)
    val spaces = afterMarker.takeWhile { it == ' ' }.length
    val content: String
    val contentIndent: Int
    when {
        afterMarker.isBlank() && afterMarker.length <= 1 -> {
            content = ""
            contentIndent = indent + markerWidth + 1
        }
        spaces in 1..4 -> {
            content = afterMarker.drop(spaces)
            contentIndent = indent + markerWidth + spaces
        }
        spaces > 4 -> {
            content = afterMarker.drop(1)
            contentIndent = indent + markerWidth + 1
        }
        else -> {
            content = afterMarker
            contentIndent = indent + markerWidth + 1
        }
    }
    return ListMarker(ordered, number, markerWidth, indent, contentIndent, content)
}

private fun parseList(lines: List<NL>, startIndex: Int, first: ListMarker, defs: Defs): Pair<RawBlock.ListB, Int> {
    val items = mutableListOf<RawItem>()
    var i = startIndex
    val n = lines.size
    val listIndent = first.indent
    val ordered = first.ordered
    val start = if (ordered) first.number else 0

    while (i < n) {
        val cur = lines[i]
        if (cur.isBlank) {
            i++
            continue
        }
        val marker = matchListMarker(cur)
        if (marker == null || marker.indent != listIndent || marker.ordered != ordered) break

        val contentIndent = marker.contentIndent
        var firstContent = marker.content
        var checked: Boolean? = null
        val taskMatch = RE_TASK.find(firstContent)
        if (taskMatch != null) {
            checked = taskMatch.groupValues[1].lowercase() == "x"
            firstContent = taskMatch.groupValues.getOrNull(2).orEmpty()
        }
        val itemLineNum = cur.num
        val itemLines = mutableListOf(NL(cur.num, firstContent))
        i++
        var trailingBlanks = 0
        while (i < n) {
            val next = lines[i]
            if (next.isBlank) {
                trailingBlanks++
                i++
                continue
            }
            val nextMarker = matchListMarker(next)
            if (next.indent >= contentIndent) {
                repeat(trailingBlanks) { itemLines.add(NL(next.num, "")) }
                trailingBlanks = 0
                itemLines.add(next.strip(contentIndent))
                i++
                continue
            }
            if (nextMarker != null && nextMarker.indent == listIndent && nextMarker.ordered == ordered) break
            if (nextMarker != null && nextMarker.indent <= listIndent) break
            if (trailingBlanks == 0 && nextMarker == null && !startsBlockish(next)) {
                // 懒续行：并入本项段落
                itemLines.add(NL(next.num, next.text.trimStart()))
                i++
                continue
            }
            break
        }
        val children = parseBlocks(itemLines, defs)
        items.add(RawItem(checked, itemLineNum, children))
    }
    return RawBlock.ListB(ordered, start, items) to i
}

// ---------- 第二遍：行内转换 ----------

private fun orderedFootnoteRefs(raw: List<RawBlock>): List<String> {
    val order = mutableListOf<String>()
    val seen = mutableSetOf<String>()
    val re = RE_FOOTNOTE_REF_SCAN

    fun scanText(text: String) {
        for (m in re.findAll(text)) {
            val id = m.groupValues[1]
            if (seen.add(id)) order.add(id)
        }
    }

    fun walk(blocks: List<RawBlock>) {
        for (b in blocks) {
            when (b) {
                is RawBlock.Paragraph -> b.lines.forEach { scanText(it.text) }
                is RawBlock.Heading -> scanText(b.text)
                is RawBlock.Quote -> walk(b.children)
                is RawBlock.ListB -> b.items.forEach { walk(it.children) }
                is RawBlock.TableB -> {
                    b.header.forEach { scanText(it) }
                    b.rows.forEach { row -> row.forEach { cell -> scanText(cell) } }
                }
                is RawBlock.Html -> scanText(b.text)
                else -> {}
            }
        }
    }
    walk(raw)
    return order
}

internal fun parseInlineLines(text: String, ctx: InlineContext): List<MdInline> {
    val parts = text.split('\n')
    val out = mutableListOf<MdInline>()
    parts.forEachIndexed { index, part ->
        if (index > 0) out.add(MdInline.SoftBreak)
        out.addAll(parseInline(part, ctx.refs, ctx.footnoteIds))
    }
    return out
}

private fun convertBlock(raw: RawBlock, ctx: InlineContext): MdBlock? = when (raw) {
    is RawBlock.Heading -> MdBlock.Heading(raw.level, parseInline(raw.text, ctx.refs, ctx.footnoteIds))
    is RawBlock.Paragraph -> convertParagraph(raw, ctx)
    is RawBlock.Quote -> MdBlock.BlockQuote(raw.children.mapNotNull { convertBlock(it, ctx) })
    is RawBlock.Code -> MdBlock.CodeBlock(raw.language, raw.code, raw.indented)
    is RawBlock.ListB -> MdBlock.ListBlock(
        raw.ordered, raw.start,
        raw.items.map { item ->
            MdListItem(item.checked, item.line, item.children.mapNotNull { convertBlock(it, ctx) })
        }
    )
    is RawBlock.TableB -> MdBlock.Table(
        raw.header.map { parseInline(it, ctx.refs, ctx.footnoteIds) },
        raw.aligns,
        raw.rows.map { row -> row.map { parseInline(it, ctx.refs, ctx.footnoteIds) } }
    )
    is RawBlock.Math -> MdBlock.MathBlock(raw.latex)
    is RawBlock.Html -> MdBlock.HtmlBlock(raw.text)
    is RawBlock.Img -> MdBlock.ImageBlock(raw.src, raw.alt, raw.width, raw.height)
    RawBlock.Hr -> MdBlock.HorizontalRule
}

private fun convertParagraph(raw: RawBlock.Paragraph, ctx: InlineContext): MdBlock {
    val inlines = mutableListOf<MdInline>()
    raw.lines.forEachIndexed { index, nl ->
        if (index > 0) {
            val prev = raw.lines[index - 1].text
            val hard = prev.endsWith("  ") || prev.endsWith('\\')
            inlines.add(if (hard) MdInline.LineBreak else MdInline.SoftBreak)
        }
        var text = nl.text.trim()
        if (index < raw.lines.size - 1) {
            if (text.endsWith('\\')) text = text.dropLast(1)
        }
        inlines.addAll(parseInline(text, ctx.refs, ctx.footnoteIds))
    }
    // 段落升级：独占一段的图片或 wiki 嵌入图片成为 ImageBlock
    val meaningful = inlines.filter { it !is MdInline.Text || it.text.isNotBlank() }
    if (meaningful.size == 1) {
        when (val only = meaningful[0]) {
            is MdInline.Image -> return MdBlock.ImageBlock(only.src, only.alt)
            is MdInline.WikiLink -> {
                if (only.embed) {
                    val width = only.label?.toIntOrNull()
                    val alt = if (width == null) only.label.orEmpty() else ""
                    return MdBlock.ImageBlock(only.target, alt, width)
                }
            }
            else -> {}
        }
    }
    return MdBlock.Paragraph(inlines)
}
