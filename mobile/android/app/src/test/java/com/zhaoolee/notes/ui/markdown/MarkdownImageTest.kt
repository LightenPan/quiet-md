package com.zhaoolee.notes.ui.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MarkdownImageTest {

    private fun tempLibrary(): File {
        val root = Files.createTempDirectory("mdimg-test").toFile()
        root.deleteOnExit()
        return root
    }

    private fun write(file: File, bytes: ByteArray = byteArrayOf(1, 2, 3)) {
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
        file.deleteOnExit()
    }

    @Test
    fun resolves_note_dir_before_library_root() {
        val root = tempLibrary()
        val noteDir = File(root, "Work").apply { mkdirs() }
        write(File(noteDir, "pic.png"))
        write(File(root, "pic.png"))
        val resolver = LibraryImageResolver(noteDir, root)

        val resolved = resolver.resolve("pic.png")

        assertEquals(File(noteDir, "pic.png").canonicalPath, resolved?.canonicalPath)
    }

    @Test
    fun falls_back_to_library_root_when_missing_in_note_dir() {
        val root = tempLibrary()
        val noteDir = File(root, "Work").apply { mkdirs() }
        write(File(root, "img/top.png"))

        val resolver = LibraryImageResolver(noteDir, root)

        assertEquals(File(root, "img/top.png").canonicalPath, resolver.resolve("img/top.png")?.canonicalPath)
    }

    @Test
    fun percent_decodes_utf8_paths() {
        val root = tempLibrary()
        val noteDir = root
        write(File(root, "img/a b.png"))

        val resolver = LibraryImageResolver(noteDir, root)

        assertEquals(File(root, "img/a b.png").canonicalPath, resolver.resolve("img/a%20b.png")?.canonicalPath)
    }

    @Test
    fun strips_dot_slash_prefix() {
        val root = tempLibrary()
        write(File(root, "x.png"))

        val resolver = LibraryImageResolver(root, root)

        assertEquals(File(root, "x.png").canonicalPath, resolver.resolve("./x.png")?.canonicalPath)
    }

    @Test
    fun falls_back_to_assets_by_file_name() {
        val root = tempLibrary()
        val noteDir = File(root, "Work").apply { mkdirs() }
        write(File(root, ".assets/uuid-pic.png"))

        val resolver = LibraryImageResolver(noteDir, root)

        assertEquals(File(root, ".assets/uuid-pic.png").canonicalPath, resolver.resolve("uuid-pic.png")?.canonicalPath)
    }

    @Test
    fun wiki_search_finds_image_in_nested_note_folders() {
        val root = tempLibrary()
        val noteDir = File(root, "Work").apply { mkdirs() }
        write(File(root, "Work/deep/screenshot.png"))

        val resolver = LibraryImageResolver(noteDir, root)

        assertEquals(File(root, "Work/deep/screenshot.png").canonicalPath, resolver.resolve("screenshot.png")?.canonicalPath)
    }

    @Test
    fun wiki_search_skips_trash_and_hidden_dirs() {
        val root = tempLibrary()
        val noteDir = File(root, "Work").apply { mkdirs() }
        write(File(root, ".trash/removed.png"))

        val resolver = LibraryImageResolver(noteDir, root)

        assertNull(resolver.resolve("removed.png"))
    }

    @Test
    fun remote_urls_are_not_loaded() {
        val root = tempLibrary()
        val resolver = LibraryImageResolver(root, root)

        assertNull(resolver.resolve("https://example.com/a.png"))
        assertNull(resolver.resolve("http://example.com/a.png"))
    }

    @Test
    fun missing_files_resolve_to_null() {
        val root = tempLibrary()
        val resolver = LibraryImageResolver(root, root)

        assertNull(resolver.resolve("no-such-file.png"))
    }

    @Test
    fun null_roots_never_crash() {
        val resolver = LibraryImageResolver(null, null)
        assertNull(resolver.resolve("anything.png"))
    }
}
