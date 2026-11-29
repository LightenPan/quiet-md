package com.zhaoolee.notes.sync

import java.io.File

/**
 * 坚果云按时间窗口限制每个账号的 WebDAV 请求数。撞限后继续请求只会延长封禁，
 * 所以冷却期要跨同步运行持久化：冷却内的同步在发起网络请求前直接暂停。
 */
class RateLimitCooldown(
    private val file: File,
    private val nowMillis: () -> Long = System::currentTimeMillis
) {
    fun remainingMillis(): Long {
        val until = readUntil()
        if (until <= 0) return 0
        val remaining = until - nowMillis()
        if (remaining <= 0) {
            clear()
            return 0
        }
        return remaining
    }

    fun isActive(): Boolean = remainingMillis() > 0

    fun describe(): String {
        val minutes = ((remainingMillis() + 59_999) / 60_000).coerceAtLeast(1)
        return "坚果云暂时限制了访问频率，进度已保存；同步将在约 $minutes 分钟后自动继续"
    }

    fun hold(durationMillis: Long = DEFAULT_COOLDOWN_MILLIS) {
        val until = nowMillis() + durationMillis
        if (until <= readUntil()) return
        file.parentFile?.mkdirs()
        atomicWrite(file, until.toString().toByteArray(Charsets.UTF_8))
    }

    fun clear() {
        file.delete()
    }

    private fun readUntil(): Long {
        if (!file.isFile) return 0
        return runCatching { file.readText(Charsets.UTF_8).trim().toLong() }.getOrDefault(0)
    }

    companion object {
        const val DEFAULT_COOLDOWN_MILLIS = 30L * 60 * 1000
    }
}
