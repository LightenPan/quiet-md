package com.zhaoolee.notes.ui.markdown

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// LaTeX 子集排版，见 docs/design/android-markdown.md §3.6。
// 三层结构：parseLatex（纯 Kotlin，JVM 可测）→ linearizeLatex（行内近似排版）/
// LatexBlock（块级 Compose 排版）。未知命令降级为文本，绝不破坏其余内容。

sealed interface MathAtom {
    data class Text(val text: String) : MathAtom
    data class Symbol(val text: String) : MathAtom
    data class Group(val children: List<MathAtom>) : MathAtom
    data class Frac(val numerator: List<MathAtom>, val denominator: List<MathAtom>) : MathAtom
    data class Sqrt(val inner: List<MathAtom>, val index: List<MathAtom>?) : MathAtom
    data class Sup(val base: MathAtom, val up: List<MathAtom>) : MathAtom
    data class Sub(val base: MathAtom, val down: List<MathAtom>) : MathAtom
    data class SupSub(val base: MathAtom, val up: List<MathAtom>, val down: List<MathAtom>) : MathAtom
    data class Matrix(val rows: List<List<List<MathAtom>>>, val left: String, val right: String) : MathAtom
    data class Delimited(val left: String, val inner: List<MathAtom>, val right: String) : MathAtom
    data class Styled(val children: List<MathAtom>, val bold: Boolean, val italic: Boolean) : MathAtom
}

internal val LATEX_SYMBOLS: Map<String, String> = mapOf(
    "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "epsilon" to "ϵ",
    "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η", "theta" to "θ", "vartheta" to "ϑ",
    "iota" to "ι", "kappa" to "κ", "lambda" to "λ", "mu" to "μ", "nu" to "ν",
    "xi" to "ξ", "pi" to "π", "varpi" to "ϖ", "rho" to "ρ", "varrho" to "ϱ",
    "sigma" to "σ", "varsigma" to "ς", "tau" to "τ", "upsilon" to "υ", "phi" to "ϕ",
    "varphi" to "φ", "chi" to "χ", "psi" to "ψ", "omega" to "ω",
    "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ", "Xi" to "Ξ",
    "Pi" to "Π", "Sigma" to "Σ", "Upsilon" to "Υ", "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
    "pm" to "±", "mp" to "∓", "times" to "×", "div" to "÷", "cdot" to "⋅",
    "ast" to "∗", "star" to "⋆", "circ" to "∘", "bullet" to "∙", "oplus" to "⊕",
    "ominus" to "⊖", "otimes" to "⊗", "odot" to "⊙", "leq" to "≤", "le" to "≤",
    "geq" to "≥", "ge" to "≥", "neq" to "≠", "ne" to "≠", "approx" to "≈",
    "equiv" to "≡", "sim" to "∼", "simeq" to "≃", "cong" to "≅", "propto" to "∝",
    "ll" to "≪", "gg" to "≫", "prec" to "≺", "succ" to "≻",
    "in" to "∈", "notin" to "∉", "ni" to "∋", "subset" to "⊂", "supset" to "⊃",
    "subseteq" to "⊆", "supseteq" to "⊇", "cup" to "∪", "cap" to "∩",
    "setminus" to "∖", "emptyset" to "∅", "varnothing" to "∅",
    "forall" to "∀", "exists" to "∃", "nexists" to "∄", "neg" to "¬", "lnot" to "¬",
    "land" to "∧", "wedge" to "∧", "lor" to "∨", "vee" to "∨",
    "because" to "∵", "therefore" to "∴",
    "rightarrow" to "→", "to" to "→", "leftarrow" to "←", "gets" to "←",
    "leftrightarrow" to "↔", "Rightarrow" to "⇒", "Leftarrow" to "⇐",
    "Leftrightarrow" to "⇔", "mapsto" to "↦", "uparrow" to "↑", "downarrow" to "↓",
    "longrightarrow" to "⟶", "longleftarrow" to "⟵",
    "infty" to "∞", "partial" to "∂", "nabla" to "∇", "int" to "∫", "iint" to "∬",
    "iiint" to "∭", "oint" to "∮", "sum" to "∑", "prod" to "∏", "coprod" to "∐",
    "bigcup" to "⋃", "bigcap" to "⋂", "bigoplus" to "⨁", "bigotimes" to "⨂",
    "lim" to "lim", "sup" to "sup", "inf" to "inf", "max" to "max", "min" to "min",
    "log" to "log", "ln" to "ln", "lg" to "lg", "exp" to "exp",
    "sin" to "sin", "cos" to "cos", "tan" to "tan", "cot" to "cot", "sec" to "sec",
    "csc" to "csc", "arcsin" to "arcsin", "arccos" to "arccos", "arctan" to "arctan",
    "sinh" to "sinh", "cosh" to "cosh", "tanh" to "tanh",
    "deg" to "deg", "det" to "det", "dim" to "dim", "gcd" to "gcd", "arg" to "arg",
    "ker" to "ker", "hom" to "hom", "mod" to "mod", "bmod" to "mod",
    "ldots" to "…", "dots" to "…", "cdots" to "⋯", "vdots" to "⋮", "ddots" to "⋱",
    "prime" to "′", "angle" to "∠", "perp" to "⊥",
    "parallel" to "∥", "mid" to "∣", "hbar" to "ℏ", "ell" to "ℓ", "Re" to "ℜ",
    "Im" to "ℑ", "aleph" to "ℵ", "wp" to "℘", "degree" to "°",
    "top" to "⊤", "bot" to "⊥", "vdash" to "⊢", "dashv" to "⊣", "models" to "⊨",
    "langle" to "⟨", "rangle" to "⟩", "lceil" to "⌈", "rceil" to "⌉",
    "lfloor" to "⌊", "rfloor" to "⌋", "vert" to "|", "Vert" to "‖", "dagger" to "†",
    "ddagger" to "‡"
)

internal fun parseLatex(src: String): List<MathAtom> {
    val parser = LatexCursor(src)
    return parser.parseSequence()
}

private class LatexCursor(val src: String) {
    var pos = 0

    fun parseSequence(stopAtRight: Boolean = false, keepSpaces: Boolean = false): List<MathAtom> {
        val atoms = mutableListOf<MathAtom>()
        while (pos < src.length) {
            val ch = src[pos]
            if (stopAtRight && startsWith("\\right")) break
            if (startsWith("\\end")) break
            if (ch == '}') break
            if (ch == '&') break
            if (startsWith("\\\\")) break
            when {
                ch == '^' || ch == '_' -> {
                    pos++
                    val script = parseScriptArg()
                    val base = if (atoms.isEmpty()) MathAtom.Text("") else atoms.removeAt(atoms.lastIndex)
                    val holder = mutableListOf<MathAtom>()
                    attachScript(holder, base, script, ch == '^')
                    atoms.addAll(holder)
                }
                ch == '{' -> {
                    pos++
                    atoms.add(group(parseSequence()))
                    expectCloseBrace()
                }
                ch == ']' -> pos++
                ch == '\\' -> atoms.add(parseCommand())
                ch == ' ' || ch == '\n' || ch == '\t' -> {
                    if (keepSpaces && ch == ' ') atoms.add(MathAtom.Text(" "))
                    pos++
                }
                ch == '~' -> {
                    atoms.add(MathAtom.Text(" "))
                    pos++
                }
                else -> {
                    atoms.add(MathAtom.Text(ch.toString()))
                    pos++
                }
            }
        }
        return mergeText(atoms)
    }

    private fun attachScript(atoms: MutableList<MathAtom>, base: MathAtom, script: List<MathAtom>, sup: Boolean) {
        val merged = when {
            sup && base is MathAtom.Sub -> MathAtom.SupSub(base.base, script, base.down)
            !sup && base is MathAtom.Sup -> MathAtom.SupSub(base.base, base.up, script)
            sup && base is MathAtom.SupSub -> MathAtom.SupSub(base.base, script, base.down)
            !sup && base is MathAtom.SupSub -> MathAtom.SupSub(base.base, base.up, script)
            sup -> MathAtom.Sup(base, script)
            else -> MathAtom.Sub(base, script)
        }
        atoms.add(merged)
    }

    private fun parseScriptArg(): List<MathAtom> {
        skipWhitespace()
        if (pos < src.length && src[pos] == '{') {
            pos++
            val inner = parseSequence()
            expectCloseBrace()
            return inner
        }
        if (pos < src.length && src[pos] == '\\') {
            return listOf(parseCommand())
        }
        return if (pos < src.length) {
            val c = src[pos]
            pos++
            listOf(MathAtom.Text(c.toString()))
        } else {
            emptyList()
        }
    }

    private fun parseCommand(): MathAtom {
        pos++
        if (pos >= src.length) return MathAtom.Text("")
        if (!src[pos].isLetter()) {
            val c = src[pos]
            pos++
            return MathAtom.Text(if (c == ',' || c == ';' || c == ':' || c == ' ') " " else if (c == '!' || c == '\\') "" else c.toString())
        }
        val start = pos
        while (pos < src.length && src[pos].isLetter()) pos++
        val name = src.substring(start, pos)
        return when (name) {
            "frac", "dfrac", "tfrac" -> {
                val num = parseBraceGroup()
                val den = parseBraceGroup()
                MathAtom.Frac(num, den)
            }
            "sqrt" -> {
                skipWhitespace()
                var index: List<MathAtom>? = null
                if (pos < src.length && src[pos] == '[') {
                    pos++
                    val inner = mutableListOf<MathAtom>()
                    while (pos < src.length && src[pos] != ']') {
                        if (src[pos] == '\\') inner.add(parseCommand())
                        else if (src[pos] == '{') {
                            pos++
                            inner.add(group(parseSequence()))
                            expectCloseBrace()
                        } else {
                            inner.add(MathAtom.Text(src[pos].toString()))
                            pos++
                        }
                    }
                    if (pos < src.length) pos++
                    index = mergeText(inner)
                }
                MathAtom.Sqrt(parseBraceGroup(), index)
            }
            "left" -> {
                val left = parseDelimiter()
                val inner = parseSequence(stopAtRight = true)
                if (startsWith("\\right")) {
                    pos += "\\right".length
                }
                val right = parseDelimiter()
                MathAtom.Delimited(left, mergeText(inner), right)
            }
            "right" -> MathAtom.Text("")
            "begin" -> parseEnvironment()
            "end" -> {
                parseBraceGroupRaw()
                MathAtom.Text("")
            }
            "text", "mathrm", "textrm", "textnormal" -> MathAtom.Styled(parseBraceGroup(keepSpaces = true), bold = false, italic = false)
            "mathbf", "bm", "boldsymbol" -> MathAtom.Styled(parseBraceGroup(), bold = true, italic = false)
            "mathit", "textit" -> MathAtom.Styled(parseBraceGroup(), bold = false, italic = true)
            "mathbb", "mathcal", "mathfrak", "mathsf", "mathtt", "operatorname" ->
                MathAtom.Styled(parseBraceGroup(), bold = false, italic = false)
            "hat", "bar", "vec", "dot", "ddot", "tilde", "overline", "widehat",
            "overbrace", "underbrace", "boxed" -> MathAtom.Group(parseBraceGroup())
            "limits", "nolimits", "displaystyle", "scriptstyle", "nonumber",
            "quad", "qquad", "hspace", "vspace", "kern", "mkern", "mskip" -> MathAtom.Text(" ")
            else -> {
                val symbol = LATEX_SYMBOLS[name]
                if (symbol != null) MathAtom.Symbol(symbol) else MathAtom.Text(name)
            }
        }
    }

    private fun parseEnvironment(): MathAtom {
        val env = parseBraceGroupRaw()
        val matrixLike = env == "matrix" || env == "pmatrix" || env == "bmatrix" ||
            env == "vmatrix" || env == "Bmatrix" || env == "Vmatrix" || env == "array" ||
            env == "aligned" || env == "align" || env == "cases" || env == "gathered" ||
            env == "smallmatrix" || env == "split"
        if (!matrixLike) {
            skipPastEnd()
            return MathAtom.Text("")
        }
        if (env == "array") parseBraceGroupRaw()
        val rows = mutableListOf<List<List<MathAtom>>>()
        var row = mutableListOf<List<MathAtom>>()
        var cell = mutableListOf<MathAtom>()
        while (pos < src.length && !startsWith("\\end")) {
            when {
                startsWith("\\\\") -> {
                    pos += 2
                    row.add(mergeText(cell))
                    rows.add(row)
                    row = mutableListOf()
                    cell = mutableListOf()
                }
                src[pos] == '&' -> {
                    pos++
                    row.add(mergeText(cell))
                    cell = mutableListOf()
                }
                src[pos] == '\\' -> cell.add(parseCommand())
                src[pos] == '^' || src[pos] == '_' -> {
                    val marker = src[pos]
                    pos++
                    val script = parseScriptArg()
                    val base = if (cell.isEmpty()) MathAtom.Text("") else cell.removeAt(cell.lastIndex)
                    val holder = mutableListOf<MathAtom>()
                    attachScript(holder, base, script, marker == '^')
                    cell.addAll(holder)
                }
                src[pos] == '{' -> {
                    pos++
                    cell.add(group(parseSequence()))
                    expectCloseBrace()
                }
                src[pos] == ' ' || src[pos] == '\n' || src[pos] == '\t' -> pos++
                else -> {
                    cell.add(MathAtom.Text(src[pos].toString()))
                    pos++
                }
            }
        }
        row.add(mergeText(cell))
        rows.add(row)
        if (startsWith("\\end")) {
            pos += "\\end".length
            parseBraceGroupRaw()
        }
        val (left, right) = when (env) {
            "pmatrix" -> "(" to ")"
            "bmatrix", "Bmatrix" -> "[" to "]"
            "vmatrix" -> "|" to "|"
            "Vmatrix" -> "‖" to "‖"
            "cases" -> "{" to ""
            else -> "" to ""
        }
        return MathAtom.Matrix(rows, left, right)
    }

    private fun skipPastEnd() {
        val idx = src.indexOf("\\end", pos)
        if (idx < 0) {
            pos = src.length
        } else {
            pos = idx + "\\end".length
            parseBraceGroupRaw()
        }
    }

    private fun parseDelimiter(): String {
        skipWhitespace()
        if (pos >= src.length) return ""
        if (src[pos] == '\\') {
            pos++
            val start = pos
            while (pos < src.length && src[pos].isLetter()) pos++
            if (start == pos && pos < src.length) {
                val c = src[pos]
                pos++
                return c.toString()
            }
            val name = src.substring(start, pos)
            return LATEX_SYMBOLS[name] ?: name
        }
        val c = src[pos]
        pos++
        return if (c == '.') "" else c.toString()
    }

    private fun parseBraceGroup(keepSpaces: Boolean = false): List<MathAtom> {
        skipWhitespace()
        if (pos < src.length && src[pos] == '{') {
            pos++
            val inner = parseSequence(keepSpaces = keepSpaces)
            expectCloseBrace()
            return inner
        }
        if (pos < src.length && src[pos] == '\\') return listOf(parseCommand())
        return if (pos < src.length) {
            val c = src[pos]
            pos++
            listOf(MathAtom.Text(c.toString()))
        } else {
            emptyList()
        }
    }

    private fun parseBraceGroupRaw(): String {
        skipWhitespace()
        if (pos >= src.length || src[pos] != '{') return ""
        pos++
        val start = pos
        while (pos < src.length && src[pos] != '}') pos++
        val name = src.substring(start, pos)
        expectCloseBrace()
        return name.trim()
    }

    private fun expectCloseBrace() {
        if (pos < src.length && src[pos] == '}') pos++
    }

    private fun skipWhitespace() {
        while (pos < src.length && src[pos] == ' ') pos++
    }

    fun startsWith(prefix: String): Boolean = src.startsWith(prefix, pos)

    private fun group(children: List<MathAtom>): MathAtom =
        if (children.size == 1) children[0] else MathAtom.Group(children)

    private fun mergeText(atoms: List<MathAtom>): List<MathAtom> {
        val out = mutableListOf<MathAtom>()
        for (atom in atoms) {
            val last = out.lastOrNull()
            if (last is MathAtom.Text && atom is MathAtom.Text) {
                out[out.lastIndex] = MathAtom.Text(last.text + atom.text)
            } else if (atom !is MathAtom.Text || atom.text.isNotEmpty()) {
                out.add(atom)
            }
        }
        return out
    }
}

// ---------- 行内线形化 ----------

fun linearizeLatex(src: String): AnnotatedString {
    val atoms = parseLatex(src)
    return linearizeAtoms(atoms)
}

internal fun linearizeAtoms(atoms: List<MathAtom>): AnnotatedString = buildAnnotatedString {
    appendAtoms(atoms)
}

private fun AnnotatedString.Builder.appendAtoms(atoms: List<MathAtom>) {
    val scriptStyle = SpanStyle(fontSize = 0.7.em)
    for (atom in atoms) {
        when (atom) {
            is MathAtom.Text -> append(atom.text)
            is MathAtom.Symbol -> append(atom.text)
            is MathAtom.Group -> appendAtoms(atom.children)
            is MathAtom.Styled -> withStyle(
                SpanStyle(
                    fontWeight = if (atom.bold) FontWeight.Bold else null,
                    fontStyle = if (atom.italic) FontStyle.Italic else null
                )
            ) {
                appendAtoms(atom.children)
            }
            is MathAtom.Frac -> {
                append("(")
                appendAtoms(atom.numerator)
                append(")/(")
                appendAtoms(atom.denominator)
                append(")")
            }
            is MathAtom.Sqrt -> {
                append("√")
                atom.index?.let {
                    withStyle(scriptStyle.merge(SpanStyle(baselineShift = BaselineShift.Superscript))) {
                        appendAtoms(it)
                    }
                }
                append("(")
                appendAtoms(atom.inner)
                append(")")
            }
            is MathAtom.Sup -> {
                appendAtoms(listOf(atom.base))
                withStyle(scriptStyle.merge(SpanStyle(baselineShift = BaselineShift.Superscript))) {
                    appendAtoms(atom.up)
                }
            }
            is MathAtom.Sub -> {
                appendAtoms(listOf(atom.base))
                withStyle(scriptStyle.merge(SpanStyle(baselineShift = BaselineShift.Subscript))) {
                    appendAtoms(atom.down)
                }
            }
            is MathAtom.SupSub -> {
                appendAtoms(listOf(atom.base))
                withStyle(scriptStyle.merge(SpanStyle(baselineShift = BaselineShift.Superscript))) {
                    appendAtoms(atom.up)
                }
                withStyle(scriptStyle.merge(SpanStyle(baselineShift = BaselineShift.Subscript))) {
                    appendAtoms(atom.down)
                }
            }
            is MathAtom.Delimited -> {
                append(atom.left)
                appendAtoms(atom.inner)
                append(atom.right)
            }
            is MathAtom.Matrix -> {
                append(atom.left)
                atom.rows.forEachIndexed { r, row ->
                    if (r > 0) append("; ")
                    row.forEachIndexed { c, cell ->
                        if (c > 0) append("  ")
                        appendAtoms(cell)
                    }
                }
                append(atom.right)
            }
        }
    }
}

// ---------- 块级排版 ----------

@Composable
fun LatexBlock(src: String, modifier: Modifier = Modifier) {
    val atoms = remember(src) { parseLatex(src) }
    val color = MaterialTheme.colorScheme.onSurface
    Box(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            atoms.forEach { atom ->
                MathAtomView(atom, color)
            }
        }
    }
}

@Composable
private fun MathAtomView(atom: MathAtom, color: Color) {
    when (atom) {
        is MathAtom.Frac -> Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(IntrinsicSize.Max).padding(horizontal = 3.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                atom.numerator.forEach { MathAtomView(it, color) }
            }
            Canvas(modifier = Modifier.fillMaxWidth().height(1.dp)) {
                drawLine(color, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                atom.denominator.forEach { MathAtomView(it, color) }
            }
        }
        is MathAtom.Sqrt -> Row(verticalAlignment = Alignment.CenterVertically) {
            if (atom.index != null) {
                Text(
                    linearizeAtoms(atom.index),
                    fontSize = 11.sp,
                    color = color,
                    modifier = Modifier.padding(end = 1.dp)
                )
            }
            Text("√", fontSize = 22.sp, color = color)
            Box(
                modifier = Modifier.drawBehind {
                    drawLine(color, Offset(0f, 1.dp.toPx()), Offset(size.width, 1.dp.toPx()), strokeWidth = 1.dp.toPx())
                }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    atom.inner.forEach { MathAtomView(it, color) }
                }
            }
        }
        is MathAtom.Matrix -> Row(verticalAlignment = Alignment.CenterVertically) {
            if (atom.left.isNotEmpty()) Text(atom.left, fontSize = 24.sp, color = color)
            Row {
                val cols = atom.rows.maxOfOrNull { it.size } ?: 0
                for (c in 0 until cols) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    ) {
                        atom.rows.forEach { row ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                row.getOrNull(c)?.forEach { MathAtomView(it, color) }
                            }
                        }
                    }
                }
            }
            if (atom.right.isNotEmpty()) Text(atom.right, fontSize = 24.sp, color = color)
        }
        is MathAtom.Delimited -> Row(verticalAlignment = Alignment.CenterVertically) {
            if (atom.left.isNotEmpty()) Text(atom.left, fontSize = 22.sp, color = color)
            atom.inner.forEach { MathAtomView(it, color) }
            if (atom.right.isNotEmpty()) Text(atom.right, fontSize = 22.sp, color = color)
        }
        is MathAtom.Group -> Row(verticalAlignment = Alignment.CenterVertically) {
            atom.children.forEach { MathAtomView(it, color) }
        }
        is MathAtom.Styled -> {
            val text = buildAnnotatedString {
                withStyle(
                    SpanStyle(
                        fontWeight = if (atom.bold) FontWeight.Bold else null,
                        fontStyle = if (atom.italic) FontStyle.Italic else null
                    )
                ) {
                    appendAtoms(atom.children)
                }
            }
            Text(text, fontSize = 16.sp, color = color)
        }
        is MathAtom.Sup, is MathAtom.Sub, is MathAtom.SupSub,
        is MathAtom.Text, is MathAtom.Symbol -> {
            Text(
                linearizeAtoms(listOf(atom)),
                fontSize = 16.sp,
                color = color
            )
        }
    }
}
