package com.zhaoolee.notes.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AtomicFilesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun writeBytesHandlesNamesCloseToFilesystemLimit() {
        // 中文标题在 UTF-8 下每字占 3 字节，PathRules 允许文件名组件接近 180 字节。
        // 临时文件名若拼接原文件名会超出 ext4 单组件 255 字节上限（ENAMETOOLONG）。
        val name = "Linux下静态库_库的基本概念;如何生成静态库动态库;nm查看库中包含那些函数、" +
            "ar生成静态库，查看库中包含那些.o文件、ldd查看程序依赖的.so文件;gcc_g++与库相关的.md"
        val target = File(tmp.root, name)
        AtomicFiles.writeText(target, "正文内容")
        assertEquals("正文内容", AtomicFiles.readText(target))
        val leftovers = tmp.root.listFiles().orEmpty().filter { it.name != name }
        assertFalse(leftovers.any { it.name.endsWith(".tmp") })
    }

    @Test
    fun copyHandlesNamesCloseToFilesystemLimit() {
        val name = "很长的中文文件名".repeat(12) + ".md"
        val source = File(tmp.root, "source.md").apply { writeText("copy me") }
        val target = File(tmp.root, name)
        AtomicFiles.copy(source, target)
        assertEquals("copy me", AtomicFiles.readText(target))
    }
}
