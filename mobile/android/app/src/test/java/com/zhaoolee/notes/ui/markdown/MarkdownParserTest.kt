package com.zhaoolee.notes.ui.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {
    private fun blocks(md: String) = parseMarkdown(md).blocks

    @Test
    fun atx_headings_all_levels() {
        val doc = parseMarkdown("# h1\n## h2\n### h3\n#### h4\n##### h5\n###### h6")
        val levels = doc.blocks.filterIsInstance<MdBlock.Heading>()
        assertEquals(6, levels.size)
        assertEquals((1..6).toList(), levels.map { it.level })
    }

    @Test
    fun atx_heading_requires_space() {
        val doc = parseMarkdown("#notheading")
        assertTrue(doc.blocks[0] is MdBlock.Paragraph)
    }

    @Test
    fun atx_closing_hashes_stripped() {
        val doc = parseMarkdown("## Title ##")
        val h = doc.blocks.single() as MdBlock.Heading
        assertEquals(2, h.level)
        assertEquals("Title", inlineToString(h.inlines))
    }

    @Test
    fun setext_headings() {
        val h1 = parseMarkdown("Title\n=====").blocks.single() as MdBlock.Heading
        assertEquals(1, h1.level)
        val h2 = parseMarkdown("Title\n-----").blocks.single() as MdBlock.Heading
        assertEquals(2, h2.level)
    }

    @Test
    fun thematic_break_not_setext_when_alone() {
        val doc = parseMarkdown("text\n\n---\n\nmore")
        assertTrue(doc.blocks.any { it is MdBlock.HorizontalRule })
    }

    @Test
    fun paragraphs_merge_lines_with_softbreak() {
        val doc = parseMarkdown("first line\nsecond line")
        val p = doc.blocks.single() as MdBlock.Paragraph
        assertTrue(p.inlines.any { it is MdInline.SoftBreak })
    }

    @Test
    fun hard_break_two_spaces() {
        val doc = parseMarkdown("first  \nsecond")
        val p = doc.blocks.single() as MdBlock.Paragraph
        assertTrue(p.inlines.any { it is MdInline.LineBreak })
    }

    @Test
    fun hard_break_backslash() {
        val doc = parseMarkdown("first\\\nsecond")
        val p = doc.blocks.single() as MdBlock.Paragraph
        assertTrue(p.inlines.any { it is MdInline.LineBreak })
    }

    @Test
    fun fenced_code_with_language() {
        val doc = parseMarkdown("```kotlin\nprintln(1)\n```")
        val code = doc.blocks.single() as MdBlock.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("println(1)", code.code)
        assertFalse(code.indented)
    }

    @Test
    fun fenced_code_tilde() {
        val doc = parseMarkdown("~~~\nx\n~~~")
        assertTrue(doc.blocks.single() is MdBlock.CodeBlock)
    }

    @Test
    fun unclosed_fence_consumes_rest() {
        val doc = parseMarkdown("```\na\nb")
        val code = doc.blocks.single() as MdBlock.CodeBlock
        assertEquals("a\nb", code.code)
    }

    @Test
    fun indented_code_block() {
        val doc = parseMarkdown("para\n\n    code line\n    more")
        val code = doc.blocks.filterIsInstance<MdBlock.CodeBlock>().single()
        assertTrue(code.indented)
        assertEquals("code line\nmore", code.code)
    }

    @Test
    fun indented_code_not_after_paragraph() {
        val doc = parseMarkdown("para\n    not code")
        assertTrue(doc.blocks.none { it is MdBlock.CodeBlock })
    }

    @Test
    fun bbcode_block_becomes_code_block() {
        val doc = parseMarkdown("intro\n[code]\nint x = 1;\nint y = 2;\n[/code]\nafter")
        val code = doc.blocks.filterIsInstance<MdBlock.CodeBlock>().single()
        assertFalse(code.indented)
        assertNull(code.language)
        assertEquals("int x = 1;\nint y = 2;", code.code)
        val texts = doc.blocks.filterIsInstance<MdBlock.Paragraph>()
            .joinToString("|") { inlineToString(it.inlines) }
        assertTrue(texts.contains("intro"))
        assertTrue(texts.contains("after"))
    }

    @Test
    fun bbcode_line_numbers_are_stripped_when_uniform() {
        val md = "[code]\n" +
            "     1 #include<iostream>\n" +
            "     2 using namespace std;\n" +
            "     3\n" +
            "     4 int main()\n" +
            "     5 {\n" +
            "     6     return 0;\n" +
            "     7 }\n" +
            "[/code]"
        val code = parseMarkdown(md).blocks.single() as MdBlock.CodeBlock
        assertEquals(
            "#include<iostream>\nusing namespace std;\n\nint main()\n{\n    return 0;\n}",
            code.code
        )
    }

    @Test
    fun bbcode_without_uniform_numbers_keeps_verbatim() {
        val md = "[code]\nx = 1\n12 个月\ny = 2\n[/code]"
        val code = parseMarkdown(md).blocks.single() as MdBlock.CodeBlock
        assertEquals("x = 1\n12 个月\ny = 2", code.code)
    }

    @Test
    fun bbcode_language_annotation() {
        val code = parseMarkdown("[code=python]\nprint(1)\n[/code]").blocks.single() as MdBlock.CodeBlock
        assertEquals("python", code.language)
    }

    @Test
    fun bbcode_unclosed_consumes_rest() {
        val code = parseMarkdown("[code]\na\nb").blocks.single() as MdBlock.CodeBlock
        assertEquals("a\nb", code.code)
    }

    @Test
    fun bbcode_inside_list_item() {
        val md = "- item\n  [code]\n  int x;\n  int y;\n  [/code]\n- next"
        val list = parseMarkdown(md).blocks.single() as MdBlock.ListBlock
        assertTrue(list.items[0].children.any { it is MdBlock.CodeBlock })
        assertEquals(2, list.items.size)
    }

    @Test
    fun bbcode_copy_button_text_is_dropped() {
        val md = "[code]\nint x;\nint y;\n[/code]\n复制代码\n\nnext para"
        val doc = parseMarkdown(md)
        assertTrue(doc.blocks[0] is MdBlock.CodeBlock)
        val texts = doc.blocks.filterIsInstance<MdBlock.Paragraph>()
            .joinToString("|") { inlineToString(it.inlines) }
        assertFalse(texts.contains("复制代码"))
        assertTrue(texts.contains("next para"))
    }

    @Test
    fun bbcode_copy_text_kept_when_not_after_code() {
        val doc = parseMarkdown("说明\n\n复制代码\n\nnext")
        val texts = doc.blocks.filterIsInstance<MdBlock.Paragraph>()
            .joinToString("|") { inlineToString(it.inlines) }
        assertTrue(texts.contains("复制代码"))
    }

    @Test
    fun quote_basic() {
        val doc = parseMarkdown("> quoted")
        val q = doc.blocks.single() as MdBlock.BlockQuote
        assertTrue(q.children.single() is MdBlock.Paragraph)
    }

    @Test
    fun quote_nested_blocks() {
        val doc = parseMarkdown("> # title\n> - item\n> - item2")
        val q = doc.blocks.single() as MdBlock.BlockQuote
        assertTrue(q.children.any { it is MdBlock.Heading })
        assertTrue(q.children.any { it is MdBlock.ListBlock })
    }

    @Test
    fun quote_nested_quote() {
        val doc = parseMarkdown("> outer\n> > inner")
        val q = doc.blocks.single() as MdBlock.BlockQuote
        val inner = q.children.filterIsInstance<MdBlock.BlockQuote>().single()
        assertTrue(inner.children.single() is MdBlock.Paragraph)
    }

    @Test
    fun quote_lazy_continuation() {
        val doc = parseMarkdown("> first\nlazy second")
        val q = doc.blocks.single() as MdBlock.BlockQuote
        val text = inlineToString((q.children[0] as MdBlock.Paragraph).inlines)
        assertTrue(text.contains("lazy second"))
    }

    @Test
    fun bullet_list_nesting() {
        val doc = parseMarkdown("- parent\n    - child\n        - grandchild")
        val list = doc.blocks.single() as MdBlock.ListBlock
        assertFalse(list.ordered)
        val child = list.items[0].children.filterIsInstance<MdBlock.ListBlock>().single()
        val grand = child.items[0].children.filterIsInstance<MdBlock.ListBlock>().single()
        assertEquals(1, grand.items.size)
    }

    @Test
    fun ordered_list_start_number() {
        val doc = parseMarkdown("3. three\n4. four")
        val list = doc.blocks.single() as MdBlock.ListBlock
        assertTrue(list.ordered)
        assertEquals(3, list.start)
        assertEquals(2, list.items.size)
    }

    @Test
    fun ordered_list_paren_marker() {
        val doc = parseMarkdown("1) one\n2) two")
        val list = doc.blocks.single() as MdBlock.ListBlock
        assertTrue(list.ordered)
        assertEquals(2, list.items.size)
    }

    @Test
    fun task_items_checked_state() {
        val doc = parseMarkdown("- [ ] todo\n- [x] done\n- [X] done2\n- plain")
        val list = doc.blocks.single() as MdBlock.ListBlock
        assertEquals(false, list.items[0].checked)
        assertEquals(true, list.items[1].checked)
        assertEquals(true, list.items[2].checked)
        assertNull(list.items[3].checked)
    }

    @Test
    fun task_item_line_numbers() {
        val doc = parseMarkdown("intro\n\n- [ ] todo")
        val list = doc.blocks.filterIsInstance<MdBlock.ListBlock>().single()
        assertEquals(2, list.items[0].line)
    }

    @Test
    fun list_item_multiple_paragraphs() {
        val doc = parseMarkdown("- first\n\n    second para")
        val list = doc.blocks.single() as MdBlock.ListBlock
        assertTrue(list.items[0].children.size >= 2)
    }

    @Test
    fun list_item_code_block() {
        val doc = parseMarkdown("- item\n\n    ```\n    code\n    ```")
        val list = doc.blocks.single() as MdBlock.ListBlock
        assertTrue(list.items[0].children.any { it is MdBlock.CodeBlock })
    }

    @Test
    fun mixed_list_types_split() {
        val doc = parseMarkdown("- bullet\n1. ordered")
        assertEquals(2, doc.blocks.size)
    }

    @Test
    fun table_basic() {
        val doc = parseMarkdown("| a | b |\n| --- | --- |\n| 1 | 2 |")
        val table = doc.blocks.single() as MdBlock.Table
        assertEquals(2, table.header.size)
        assertEquals(1, table.rows.size)
        assertEquals("1", inlineToString(table.rows[0][0]))
    }

    @Test
    fun table_alignment() {
        val doc = parseMarkdown("| a | b | c |\n| :--- | :---: | ---: |\n| 1 | 2 | 3 |")
        val table = doc.blocks.single() as MdBlock.Table
        assertEquals(MdBlock.Table.Align.LEFT, table.aligns[0])
        assertEquals(MdBlock.Table.Align.CENTER, table.aligns[1])
        assertEquals(MdBlock.Table.Align.RIGHT, table.aligns[2])
    }

    @Test
    fun table_rows_padded_and_truncated() {
        val doc = parseMarkdown("| a | b |\n| --- | --- |\n| 1 |\n| 1 | 2 | 3 |")
        val table = doc.blocks.single() as MdBlock.Table
        assertEquals(2, table.rows[0].size)
        assertEquals(2, table.rows[1].size)
    }

    @Test
    fun table_cell_inline_parsing() {
        val doc = parseMarkdown("| a |\n| --- |\n| **bold** |")
        val table = doc.blocks.single() as MdBlock.Table
        assertTrue(table.rows[0][0].any { it is MdInline.Span && it.bold })
    }

    @Test
    fun table_escaped_pipe() {
        val doc = parseMarkdown("| a |\n| --- |\n| x\\|y |")
        val table = doc.blocks.single() as MdBlock.Table
        assertEquals("x|y", inlineToString(table.rows[0][0]))
    }

    @Test
    fun math_block_multiline() {
        val doc = parseMarkdown("$$\nE = mc^2\n$$")
        val math = doc.blocks.single() as MdBlock.MathBlock
        assertEquals("E = mc^2", math.latex)
    }

    @Test
    fun math_block_single_line() {
        val doc = parseMarkdown("\$\$E = mc^2\$\$")
        val math = doc.blocks.single() as MdBlock.MathBlock
        assertEquals("E = mc^2", math.latex)
    }

    @Test
    fun image_paragraph_upgrades_to_block() {
        val doc = parseMarkdown("![alt](img/a.png)")
        val img = doc.blocks.single() as MdBlock.ImageBlock
        assertEquals("img/a.png", img.src)
        assertEquals("alt", img.alt)
    }

    @Test
    fun inline_image_in_text_stays_inline() {
        val doc = parseMarkdown("see ![alt](a.png) here")
        val p = doc.blocks.single() as MdBlock.Paragraph
        assertTrue(p.inlines.any { it is MdInline.Image })
    }

    @Test
    fun wiki_embed_upgrades_to_image_block() {
        val doc = parseMarkdown("![[photo.png]]")
        val img = doc.blocks.single() as MdBlock.ImageBlock
        assertEquals("photo.png", img.src)
    }

    @Test
    fun wiki_embed_width() {
        val doc = parseMarkdown("![[photo.png|300]]")
        val img = doc.blocks.single() as MdBlock.ImageBlock
        assertEquals(300, img.width)
    }

    @Test
    fun html_img_tag_becomes_image_block() {
        val doc = parseMarkdown("<img src=\"img/a.png\" width=\"200\" alt=\"pic\">")
        val img = doc.blocks.single() as MdBlock.ImageBlock
        assertEquals("img/a.png", img.src)
        assertEquals(200, img.width)
        assertEquals("pic", img.alt)
    }

    @Test
    fun html_block_strips_tags() {
        val doc = parseMarkdown("<div>hello <b>world</b></div>")
        val html = doc.blocks.single() as MdBlock.HtmlBlock
        assertTrue(html.text.contains("hello"))
        assertFalse(html.text.contains("<b>"))
    }

    @Test
    fun html_comment_dropped() {
        val doc = parseMarkdown("<!-- secret -->\n\ntext")
        assertTrue(doc.blocks.none { it is MdBlock.HtmlBlock })
        assertTrue(doc.blocks.single() is MdBlock.Paragraph)
    }

    @Test
    fun footnotes_collected_and_numbered_by_reference_order() {
        val doc = parseMarkdown("alpha[^b] beta[^a]\n\n[^a]: first def\n[^b]: second def")
        assertEquals(2, doc.footnotes.size)
        // [^b] referenced first -> index 1
        assertEquals("b", doc.footnotes[0].id)
        assertEquals(1, doc.footnotes[0].index)
        assertEquals("a", doc.footnotes[1].id)
        assertEquals(2, doc.footnotes[1].index)
        val p = doc.blocks[0] as MdBlock.Paragraph
        val refs = p.inlines.filterIsInstance<MdInline.FootnoteRef>()
        assertEquals(1, refs[0].index)
        assertEquals(2, refs[1].index)
    }

    @Test
    fun footnote_definitions_not_in_body() {
        val doc = parseMarkdown("text[^a]\n\n[^a]: the definition")
        assertEquals(1, doc.blocks.size)
    }

    @Test
    fun unused_footnote_definition_hidden() {
        val doc = parseMarkdown("text\n\n[^unused]: def")
        assertEquals(0, doc.footnotes.size)
    }

    @Test
    fun footnote_multiline_definition() {
        val doc = parseMarkdown("t[^a]\n\n[^a]: line one\n    line two")
        assertEquals(1, doc.footnotes.size)
        val text = inlineToString(doc.footnotes[0].inlines)
        assertTrue(text.contains("line one"))
        assertTrue(text.contains("line two"))
    }

    @Test
    fun link_reference_definitions_invisible() {
        val doc = parseMarkdown("[label]\n\n[label]: https://x.y")
        assertEquals(1, doc.blocks.size)
        val p = doc.blocks.single() as MdBlock.Paragraph
        val link = p.inlines.filterIsInstance<MdInline.Link>().single()
        assertEquals("https://x.y", link.url)
    }

    @Test
    fun desktop_dialect_sample() {
        val md = "# Heading\n\nSome **bold**, *italic*, `code` and [a link](https://x.y).\n\n" +
            "- one\n    - nested\n- two\n\n1. first\n2. second\n\n- [ ] todo\n- [x] done\n\n" +
            "> quoted\n\n```rust\nfn main() {}\n```\n\n![alt](img/a%20b.png)\n\n" +
            "| a | b |\n| --- | --- |\n| 1 | 2 |\n\n---\n"
        val doc = parseMarkdown(md)
        val kinds = doc.blocks
        assertTrue(kinds[0] is MdBlock.Heading)
        val para = kinds[1] as MdBlock.Paragraph
        assertTrue(para.inlines.any { it is MdInline.Span && it.bold })
        assertTrue(para.inlines.any { it is MdInline.Span && it.italic })
        assertTrue(para.inlines.any { it is MdInline.CodeSpan })
        assertTrue(para.inlines.any { it is MdInline.Link })
        val bullets = kinds[2] as MdBlock.ListBlock
        assertEquals(2, bullets.items.size)
        assertTrue(bullets.items[0].children.any { it is MdBlock.ListBlock })
        val ordered = kinds[3] as MdBlock.ListBlock
        assertTrue(ordered.ordered)
        val tasks = kinds[4] as MdBlock.ListBlock
        assertEquals(false, tasks.items[0].checked)
        assertEquals(true, tasks.items[1].checked)
        assertTrue(kinds[5] is MdBlock.BlockQuote)
        val code = kinds[6] as MdBlock.CodeBlock
        assertEquals("rust", code.language)
        val img = kinds[7] as MdBlock.ImageBlock
        assertEquals("img/a%20b.png", img.src)
        assertTrue(kinds[8] is MdBlock.Table)
        assertTrue(kinds[9] is MdBlock.HorizontalRule)
    }

    @Test
    fun desktop_dialect_underline_wiki_math() {
        val doc = parseMarkdown("has <u>under</u> and [[page#heading|alias]]\n\n\$\$x^2\$\$")
        val p = doc.blocks[0] as MdBlock.Paragraph
        assertTrue(p.inlines.any { it is MdInline.Span && it.underline })
        val wiki = p.inlines.filterIsInstance<MdInline.WikiLink>().single()
        assertEquals("page#heading", wiki.target)
        assertEquals("alias", wiki.label)
    }

    @Test
    fun empty_input_empty_document() {
        assertTrue(parseMarkdown("").blocks.isEmpty())
        assertTrue(parseMarkdown("\n\n\n").blocks.isEmpty())
    }

    @Test
    fun parse_performance_100k_chars() {
        val unit = "段落 with **bold** and [link](https://x.y) and `code`。\n\n- item\n- item2\n\n> quote\n\n"
        val md = unit.repeat(2000)
        assertTrue(md.length > 100_000)
        val start = System.nanoTime()
        parseMarkdown(md)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        assertTrue("parse took ${elapsedMs}ms", elapsedMs < 500)
    }
}
