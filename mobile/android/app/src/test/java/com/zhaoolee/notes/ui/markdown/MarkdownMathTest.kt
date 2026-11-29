package com.zhaoolee.notes.ui.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownMathTest {

    @Test
    fun replaces_greek_letters_and_symbols() {
        val atoms = parseLatex("\\alpha + \\beta \\times \\infty \\leq \\pi")

        val text = linearizeLatex("\\alpha + \\beta \\times \\infty \\leq \\pi").text
        assertTrue(text.contains("α"))
        assertTrue(text.contains("β"))
        assertTrue(text.contains("×"))
        assertTrue(text.contains("∞"))
        assertTrue(text.contains("≤"))
        assertTrue(text.contains("π"))
        assertTrue(atoms.any { it is MathAtom.Symbol })
    }

    @Test
    fun parses_fractions() {
        val atoms = parseLatex("\\frac{a+b}{c}")

        val frac = atoms.filterIsInstance<MathAtom.Frac>().single()
        assertEquals("a+b", flattenText(frac.numerator))
        assertEquals("c", flattenText(frac.denominator))
    }

    @Test
    fun linearizes_fractions_with_parentheses() {
        val text = linearizeLatex("\\frac{x}{y}").text
        assertEquals("(x)/(y)", text)
    }

    @Test
    fun parses_square_root_with_and_without_index() {
        val atoms = parseLatex("\\sqrt{x} \\sqrt[3]{y}")
        val roots = atoms.filterIsInstance<MathAtom.Sqrt>()

        assertEquals(2, roots.size)
        assertNull(roots[0].index)
        assertEquals("3", flattenText(roots[1].index.orEmpty()))
    }

    @Test
    fun parses_superscript_and_subscript() {
        val atoms = parseLatex("x^{2} + a_i")

        val sup = atoms.filterIsInstance<MathAtom.Sup>().single()
        assertEquals("2", flattenText(sup.up))
        val sub = atoms.filterIsInstance<MathAtom.Sub>().single()
        assertEquals("i", flattenText(sub.down))
    }

    @Test
    fun merges_superscript_and_subscript_on_same_base() {
        val atoms = parseLatex("\\sum_{i=1}^{n}")

        val supSub = atoms.filterIsInstance<MathAtom.SupSub>().single()
        assertEquals("∑", flattenText(listOf(supSub.base)))
        assertEquals("i=1", flattenText(supSub.down))
        assertEquals("n", flattenText(supSub.up))
    }

    @Test
    fun single_char_scripts_without_braces() {
        val atoms = parseLatex("x^2")
        val sup = atoms.filterIsInstance<MathAtom.Sup>().single()
        assertEquals("2", flattenText(sup.up))
    }

    @Test
    fun parses_pmatrix_rows_and_columns() {
        val atoms = parseLatex("\\begin{pmatrix} a & b \\\\ c & d \\end{pmatrix}")

        val matrix = atoms.filterIsInstance<MathAtom.Matrix>().single()
        assertEquals(2, matrix.rows.size)
        assertEquals(2, matrix.rows[0].size)
        assertEquals("(", matrix.left)
        assertEquals(")", matrix.right)
        assertEquals("a", flattenText(matrix.rows[0][0]))
        assertEquals("d", flattenText(matrix.rows[1][1]))
    }

    @Test
    fun aligned_environment_parses_as_matrix() {
        val atoms = parseLatex("\\begin{aligned} x &= 1 \\end{aligned}")
        assertTrue(atoms.filterIsInstance<MathAtom.Matrix>().isNotEmpty())
    }

    @Test
    fun left_right_delimiters_parse() {
        val atoms = parseLatex("\\left( x + 1 \\right)")

        val delimited = atoms.filterIsInstance<MathAtom.Delimited>().single()
        assertEquals("(", delimited.left)
        assertEquals(")", delimited.right)
        assertEquals("x+1", flattenText(delimited.inner).replace(" ", ""))
    }

    @Test
    fun unknown_commands_degrade_to_text() {
        val text = linearizeLatex("\\foo + \\unknowncmd{x}").text

        assertTrue(text.contains("foo"))
        assertTrue(text.contains("unknowncmd"))
    }

    @Test
    fun text_commands_strip_to_plain_text() {
        val atoms = parseLatex("\\text{if } x > 0")

        val styled = atoms.filterIsInstance<MathAtom.Styled>().single()
        assertEquals("if ", flattenText(styled.children))
    }

    @Test
    fun linearize_has_baseline_shift_spans_for_scripts() {
        val result = linearizeLatex("x^{n}")

        assertTrue(result.spanStyles.isNotEmpty())
    }

    @Test
    fun linearize_symbols_in_larger_expression() {
        val result = linearizeLatex("\\int_0^1 x^2 \\, dx = \\frac{1}{3}")

        assertTrue(result.text.contains("∫"))
        assertTrue(result.text.contains("(1)/(3)"))
    }

    @Test
    fun malformed_input_never_throws() {
        linearizeLatex("\\frac{")
        linearizeLatex("x^{")
        linearizeLatex("\\left(")
        linearizeLatex("\\begin{pmatrix} a &")
        linearizeLatex("}}}}")
        linearizeLatex("")
    }

    @Test
    fun bare_matrix_environment_parses() {
        val atoms = parseLatex("\\begin{matrix} 1 & 2 \\\\ 3 & 4 \\end{matrix}")
        val matrix = atoms.filterIsInstance<MathAtom.Matrix>().single()

        assertEquals("", matrix.left)
        assertEquals("", matrix.right)
        assertEquals(2, matrix.rows.size)
    }

    @Test
    fun cases_environment_has_left_brace() {
        val atoms = parseLatex("\\begin{cases} x & a \\\\ y & b \\end{cases}")
        val matrix = atoms.filterIsInstance<MathAtom.Matrix>().single()

        assertEquals("{", matrix.left)
        assertEquals("", matrix.right)
    }

    @Test
    fun array_environment_consumes_column_spec() {
        val atoms = parseLatex("\\begin{array}{cc} a & b \\end{array}")
        val matrix = atoms.filterIsInstance<MathAtom.Matrix>().single()

        assertEquals("a", flattenText(matrix.rows[0][0]))
    }

    @Test
    fun scripts_attach_to_symbols() {
        val atoms = parseLatex("\\sum^n")
        val sup = atoms.filterIsInstance<MathAtom.Sup>().single()

        assertTrue(sup.base is MathAtom.Symbol)
    }

    @Test
    fun bold_and_italic_styles_parse() {
        val atoms = parseLatex("\\mathbf{v} \\mathit{x}")

        assertTrue(atoms.filterIsInstance<MathAtom.Styled>().any { it.bold })
        assertTrue(atoms.filterIsInstance<MathAtom.Styled>().any { it.italic })
    }

    private fun flattenText(atoms: List<MathAtom>): String = atoms.joinToString("") { atom ->
        when (atom) {
            is MathAtom.Text -> atom.text
            is MathAtom.Symbol -> atom.text
            is MathAtom.Group -> flattenText(atom.children)
            is MathAtom.Styled -> flattenText(atom.children)
            is MathAtom.Frac -> flattenText(atom.numerator) + "/" + flattenText(atom.denominator)
            is MathAtom.Sqrt -> "√" + flattenText(atom.inner)
            is MathAtom.Sup -> flattenText(listOf(atom.base)) + flattenText(atom.up)
            is MathAtom.Sub -> flattenText(listOf(atom.base)) + flattenText(atom.down)
            is MathAtom.SupSub -> flattenText(listOf(atom.base))
            is MathAtom.Delimited -> atom.left + flattenText(atom.inner) + atom.right
            is MathAtom.Matrix -> atom.rows.joinToString(";") { row -> row.joinToString(",") { flattenText(it) } }
        }
    }

    private fun assertNull(value: Any?) {
        org.junit.Assert.assertNull(value)
    }
}
