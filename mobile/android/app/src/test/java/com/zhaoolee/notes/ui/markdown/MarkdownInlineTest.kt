package com.zhaoolee.notes.ui.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownInlineTest {
    private fun parse(text: String, refs: Map<String, String> = emptyMap(), footnotes: List<String> = emptyList()) =
        parseInline(text, refs, footnotes)

    private fun textOf(inlines: List<MdInline>) = inlineToString(inlines)

    @Test
    fun plain_text_passes_through() {
        assertEquals(listOf(MdInline.Text("hello world")), parse("hello world"))
    }

    @Test
    fun bold_and_italic_nest() {
        val nodes = parse("**bold** and *it*")
        val bold = nodes[0] as MdInline.Span
        assertTrue(bold.bold)
        assertFalse(bold.italic)
        assertEquals("bold", textOf(bold.children))
        val italic = nodes[2] as MdInline.Span
        assertTrue(italic.italic)
        assertFalse(italic.bold)
    }

    @Test
    fun bold_italic_triple_marker() {
        val nodes = parse("***both***")
        val span = nodes.single() as MdInline.Span
        assertTrue(span.bold)
        assertTrue(span.italic)
        assertEquals("both", textOf(span.children))
    }

    @Test
    fun nested_inline_inside_bold() {
        val nodes = parse("**bold with `code` inside**")
        val span = nodes.single() as MdInline.Span
        assertTrue(span.bold)
        assertTrue(span.children.any { it is MdInline.CodeSpan && it.text == "code" })
    }

    @Test
    fun underscore_intraword_is_not_italic() {
        val nodes = parse("snake_case_name")
        assertEquals(listOf(MdInline.Text("snake_case_name")), nodes)
    }

    @Test
    fun underscore_at_word_edge_is_italic() {
        val nodes = parse("_italic_ end")
        assertTrue(nodes[0] is MdInline.Span && (nodes[0] as MdInline.Span).italic)
    }

    @Test
    fun star_intraword_emphasis_works() {
        val nodes = parse("a*b*c")
        assertTrue(nodes.any { it is MdInline.Span && it.italic })
    }

    @Test
    fun unmatched_delimiters_stay_literal() {
        assertEquals(listOf(MdInline.Text("**not bold")), parse("**not bold"))
        assertEquals(listOf(MdInline.Text("*x")), parse("*x"))
    }

    @Test
    fun strikethrough() {
        val nodes = parse("~~gone~~")
        val span = nodes.single() as MdInline.Span
        assertTrue(span.strike)
    }

    @Test
    fun highlight() {
        val nodes = parse("==marked==")
        val span = nodes.single() as MdInline.Span
        assertTrue(span.highlight)
    }

    @Test
    fun sup_sub_no_spaces_inside() {
        val sup = parse("x^2^")
        assertTrue(sup.any { it is MdInline.Span && it.sup })
        val sub = parse("h~2~o")
        assertTrue(sub.any { it is MdInline.Span && it.sub })
        val spaced = parse("h~2 o~")
        assertFalse(spaced.any { it is MdInline.Span && it.sub })
    }

    @Test
    fun code_span_single_backtick() {
        assertEquals(listOf(MdInline.CodeSpan("x")), parse("`x`"))
    }

    @Test
    fun code_span_multi_backtick_with_inner_tick() {
        val nodes = parse("``a `b` c``")
        assertEquals(listOf(MdInline.CodeSpan("a `b` c")), nodes)
    }

    @Test
    fun code_span_strips_one_padding_space() {
        assertEquals(listOf(MdInline.CodeSpan("x")), parse("` x `"))
    }

    @Test
    fun unclosed_backtick_is_literal() {
        assertEquals(listOf(MdInline.Text("`x")), parse("`x"))
    }

    @Test
    fun inline_link() {
        val nodes = parse("[a link](https://x.y)")
        val link = nodes.single() as MdInline.Link
        assertEquals("https://x.y", link.url)
        assertEquals("a link", textOf(link.label))
    }

    @Test
    fun inline_link_with_title() {
        val nodes = parse("[a](https://x.y \"title\")")
        val link = nodes.single() as MdInline.Link
        assertEquals("https://x.y", link.url)
    }

    @Test
    fun link_label_parses_nested_styles() {
        val nodes = parse("[**bold** label](https://x.y)")
        val link = nodes.single() as MdInline.Link
        assertTrue(link.label.any { it is MdInline.Span && it.bold })
    }

    @Test
    fun reference_links_resolve() {
        val refs = mapOf("r1" to "https://ref.y")
        val full = parse("[label][r1]", refs).single() as MdInline.Link
        assertEquals("https://ref.y", full.url)
        val collapsed = parse("[label][]", refs + ("label" to "https://l.y")).single() as MdInline.Link
        assertEquals("https://l.y", collapsed.url)
        val shortcut = parse("[label]", refs + ("label" to "https://s.y")).single() as MdInline.Link
        assertEquals("https://s.y", shortcut.url)
    }

    @Test
    fun unknown_reference_stays_literal() {
        val nodes = parse("[label][missing]", emptyMap())
        assertEquals("[label][missing]", textOf(nodes))
    }

    @Test
    fun angle_autolinks() {
        val url = parse("<https://example.com>").single() as MdInline.Link
        assertEquals("https://example.com", url.url)
        val mail = parse("<a@b.com>").single() as MdInline.Link
        assertEquals("mailto:a@b.com", mail.url)
    }

    @Test
    fun bare_urls_autolink_and_strip_trailing_punct() {
        val nodes = parse("see https://example.com/a. end")
        val link = nodes.filterIsInstance<MdInline.Link>().single()
        assertEquals("https://example.com/a", link.url)
        val www = parse("go www.example.com now").filterIsInstance<MdInline.Link>().single()
        assertEquals("http://www.example.com", www.url)
    }

    @Test
    fun inline_math() {
        val nodes = parse("energy \$E=mc^2\$ end")
        assertTrue(nodes.any { it is MdInline.InlineMath && it.latex == "E=mc^2" })
    }

    @Test
    fun currency_dollar_not_math() {
        val nodes = parse("price $5 today")
        assertFalse(nodes.any { it is MdInline.InlineMath })
    }

    @Test
    fun wiki_links() {
        val plain = parse("[[page]]").single() as MdInline.WikiLink
        assertEquals("page", plain.target)
        assertNull(plain.label)
        assertFalse(plain.embed)
        val alias = parse("[[page|alias]]").single() as MdInline.WikiLink
        assertEquals("alias", alias.label)
        val heading = parse("[[page#heading]]").single() as MdInline.WikiLink
        assertEquals("page#heading", heading.target)
    }

    @Test
    fun wiki_embed() {
        val embed = parse("![[img.png]]").single() as MdInline.WikiLink
        assertTrue(embed.embed)
        assertEquals("img.png", embed.target)
        val sized = parse("![[img.png|300]]").single() as MdInline.WikiLink
        assertEquals("300", sized.label)
    }

    @Test
    fun inline_html_formatting_tags() {
        val u = parse("<u>under</u>").single() as MdInline.Span
        assertTrue(u.underline)
        assertEquals("under", textOf(u.children))
        val sup = parse("<sup>up</sup>").single() as MdInline.Span
        assertTrue(sup.sup)
        val sub = parse("<sub>down</sub>").single() as MdInline.Span
        assertTrue(sub.sub)
        val mark = parse("<mark>hi</mark>").single() as MdInline.Span
        assertTrue(mark.highlight)
    }

    @Test
    fun unknown_html_tags_stripped_keeping_content() {
        val nodes = parse("<span>keep</span>")
        assertEquals("keep", textOf(nodes))
    }

    @Test
    fun br_is_line_break() {
        assertTrue(parse("a<br>b").any { it is MdInline.LineBreak })
    }

    @Test
    fun footnote_ref_numbered_by_position() {
        val nodes = parse("text[^a] and [^b]", emptyMap(), listOf("b", "a"))
        val refs = nodes.filterIsInstance<MdInline.FootnoteRef>()
        assertEquals(2, refs.size)
        assertEquals(2, refs[0].index)
        assertEquals(1, refs[1].index)
    }

    @Test
    fun unknown_footnote_stays_literal() {
        val nodes = parse("text[^missing]", emptyMap(), listOf("a"))
        assertEquals("text[^missing]", textOf(nodes))
    }

    @Test
    fun emoji_shortcode() {
        assertEquals(listOf(MdInline.Text("hi 😄")), parse("hi :smile:"))
        assertEquals(listOf(MdInline.Text("hi :nosuchcode:")), parse("hi :nosuchcode:"))
    }

    @Test
    fun backslash_escapes_punctuation() {
        assertEquals(listOf(MdInline.Text("not * bold")), parse("not \\* bold"))
        assertEquals(listOf(MdInline.Text("a\\b")), parse("a\\b"))
    }

    @Test
    fun image_inline() {
        val img = parse("![alt](img/a%20b.png)").single() as MdInline.Image
        assertEquals("img/a%20b.png", img.src)
        assertEquals("alt", img.alt)
    }

    @Test
    fun inlineToString_covers_all_nodes() {
        val nodes = parse("**b** *i* ~~s~~ `c` [l](u) [[w]] \$x\$ ==h==", emptyMap())
        val s = textOf(nodes)
        assertTrue(s.contains("b") && s.contains("l") && s.contains("w"))
    }
}
