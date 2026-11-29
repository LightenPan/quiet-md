package com.zhaoolee.notes.ui.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 由旧 MarkdownPreviewTest 适配到新 AST，保留原语义覆盖：
// 常见块解析、嵌套列表层级、闭合 # 标题。
class MarkdownPreviewTest {
    @Test
    fun parses_common_markdown_blocks() {
        val markdown = buildString {
            appendLine("# Heading")
            appendLine("Paragraph with **bold** and [link](https://example.com).")
            appendLine("- [x] done")
            appendLine("- [ ] todo")
            appendLine("1. first")
            appendLine("> quote")
            appendLine("```kotlin")
            appendLine("println(\"hi\")")
            appendLine("```")
            appendLine("---")
        }

        val blocks = parseMarkdown(markdown).blocks

        val heading = blocks[0] as MdBlock.Heading
        assertEquals(1, heading.level)
        assertEquals("Heading", inlineToString(heading.inlines))

        val paragraph = blocks[1] as MdBlock.Paragraph
        assertTrue(inlineToString(paragraph.inlines).contains("bold"))

        val tasks = blocks[2] as MdBlock.ListBlock
        assertEquals(true, tasks.items[0].checked)
        assertEquals(false, tasks.items[1].checked)
        assertEquals("done", inlineToString((tasks.items[0].children[0] as MdBlock.Paragraph).inlines))
        assertEquals("todo", inlineToString((tasks.items[1].children[0] as MdBlock.Paragraph).inlines))

        val numbered = blocks[3] as MdBlock.ListBlock
        assertTrue(numbered.ordered)
        assertEquals(1, numbered.start)

        assertTrue(blocks[4] is MdBlock.BlockQuote)

        val code = blocks[5] as MdBlock.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("println(\"hi\")", code.code)

        assertEquals(MdBlock.HorizontalRule, blocks[6])
    }

    @Test
    fun keeps_nested_list_depth_and_groups_paragraph_lines() {
        val markdown = """
            - parent
              - child

            first line
            second line
        """.trimIndent()

        val blocks = parseMarkdown(markdown).blocks

        val list = blocks[0] as MdBlock.ListBlock
        assertEquals("parent", inlineToString((list.items[0].children[0] as MdBlock.Paragraph).inlines))
        val nested = list.items[0].children.filterIsInstance<MdBlock.ListBlock>().single()
        assertEquals("child", inlineToString((nested.items[0].children[0] as MdBlock.Paragraph).inlines))

        val paragraph = blocks[1] as MdBlock.Paragraph
        assertEquals("first line second line", inlineToString(paragraph.inlines))
    }

    @Test
    fun strips_closing_hashes_from_headings() {
        val blocks = parseMarkdown("## Title ##").blocks

        val heading = blocks.single() as MdBlock.Heading
        assertEquals(2, heading.level)
        assertEquals("Title", inlineToString(heading.inlines))
    }

    @Test
    fun empty_markdown_has_no_blocks() {
        assertTrue(parseMarkdown("").blocks.isEmpty())
        assertTrue(parseMarkdown("   \n\n").blocks.isEmpty())
    }

    @Test
    fun footnotes_appear_in_document_not_in_blocks() {
        val doc = parseMarkdown("text[^a]\n\n[^a]: note text")
        assertEquals(1, doc.footnotes.size)
        assertEquals("note text", inlineToString(doc.footnotes[0].inlines))
        assertEquals(1, doc.blocks.size)
    }

    @Test
    fun unchecked_items_have_null_checked() {
        val blocks = parseMarkdown("- plain item").blocks
        assertNull((blocks.single() as MdBlock.ListBlock).items[0].checked)
    }
}
