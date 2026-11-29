package com.zhaoolee.notes.sync

import com.zhaoolee.notes.library.LibraryRootLock
import com.zhaoolee.notes.library.NoteLibrary
import java.io.File
import java.time.Clock
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RootLockSerializationTest {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun canonicalSpellingsOfTheSameRootShareOneMutex() {
        val root = temporary.newFolder("Quiet.md")
        val alias = File(root.parentFile, "${root.name}${File.separator}.")
        assertSame(LibraryRootLock.mutexFor(root), LibraryRootLock.mutexFor(alias))
    }

    @Test
    fun libraryOperationsStayResponsiveWhileSyncWaitsOnTheNetwork() = runBlocking {
        val root = temporary.newFolder("library")
        val stateDir = File(temporary.newFolder("state"), "nutstore")
        val downloadStarted = CountDownLatch(1)
        val releaseDownload = CountDownLatch(1)
        val events = Collections.synchronizedList(mutableListOf<String>())
        val fake = FakeWebDav().apply {
            putFile("remote.md", "云端内容".toByteArray())
        }
        val api = object : WebDavApi by fake {
            override suspend fun get(rel: String): ByteArray {
                downloadStarted.countDown()
                check(releaseDownload.await(10, TimeUnit.SECONDS)) { "download timed out" }
                return "云端内容".toByteArray()
            }
        }
        val engine = NutstoreSyncEngine(
            SyncOptions(
                localRoot = root,
                stateDir = stateDir,
                config = WebDavConfig.create(
                    server = "https://dav.example/dav/",
                    username = "me@example.com",
                    remoteRoot = "Quiet.md"
                ),
                deviceName = "Android",
                clock = Clock.systemUTC()
            )
        )
        val secondLibrary = NoteLibrary(
            root,
            File(temporary.root, "second-library-meta.json")
        )
        val syncJob = launch(Dispatchers.IO) { engine.sync(api, InitialPolicy.DOWNLOAD_REMOTE) }
        try {
            assertTrue(downloadStarted.await(5, TimeUnit.SECONDS))
            val saveJob = launch(Dispatchers.IO) {
                secondLibrary.create("blocked", "", "body")
                events.add("save:done")
            }
            val readJob = launch(Dispatchers.IO) {
                secondLibrary.list()
                events.add("read:done")
            }
            // 同步卡在漫长的网络下载时，打开和保存笔记不能被阻塞。
            assertTrue(withTimeoutOrNull(3_000) { saveJob.join(); true } == true)
            assertTrue(withTimeoutOrNull(3_000) { readJob.join(); true } == true)
        } finally {
            releaseDownload.countDown()
        }
        syncJob.join()

        assertTrue(events.contains("save:done"))
        assertTrue(events.contains("read:done"))
        assertEquals("body", secondLibrary.get("blocked.md")?.body)
    }
}
