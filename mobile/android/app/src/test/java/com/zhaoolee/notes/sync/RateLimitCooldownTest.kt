package com.zhaoolee.notes.sync

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RateLimitCooldownTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private var now = 1_000_000L

    private fun cooldown(): RateLimitCooldown =
        RateLimitCooldown(File(tmp.root, "rate-limit-until")) { now }

    @Test
    fun inactiveUntilFirstHold() {
        val cooldown = cooldown()
        assertFalse(cooldown.isActive())
        assertEquals(0, cooldown.remainingMillis())
    }

    @Test
    fun holdPersistsAcrossInstances() {
        cooldown().hold()
        assertTrue(cooldown().isActive())
        assertTrue(cooldown().remainingMillis() > 29L * 60 * 1000)
        assertTrue(cooldown().describe().contains("自动继续"))
    }

    @Test
    fun expiresAfterTheCooldownPasses() {
        cooldown().hold()
        now += RateLimitCooldown.DEFAULT_COOLDOWN_MILLIS + 1
        assertFalse(cooldown().isActive())
    }

    @Test
    fun holdNeverShortensAnExistingCooldown() {
        val target = cooldown()
        target.hold(60L * 60 * 1000)
        val before = target.remainingMillis()
        target.hold(60 * 1000)
        assertEquals(before, cooldown().remainingMillis())
    }

    @Test
    fun clearReleasesImmediately() {
        val target = cooldown()
        target.hold()
        target.clear()
        assertFalse(target.isActive())
    }
}
