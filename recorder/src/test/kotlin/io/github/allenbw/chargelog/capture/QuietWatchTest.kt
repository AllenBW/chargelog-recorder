// SPDX-FileCopyrightText: 2026 BluffWorks LLC
// SPDX-License-Identifier: GPL-3.0-only

package io.github.allenbw.chargelog.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietWatchTest {

    private var now = 10_000_000L
    private val actions = mutableListOf<String>()
    private val forced = mutableListOf<Boolean>()
    private val watch = QuietWatch(
        clock = { now },
        repost = { force ->
            actions += "repost"
            forced += force
        },
        rearm = { actions += "rearm" },
    )

    private var recording = true
    private var mode = SamplingMode.TICK
    private var tickerAlive = true

    private fun pass(ms: Long) {
        now += ms
    }

    private fun tickFor(ms: Long) {
        repeat((ms / 1_000L).toInt()) {
            pass(1_000L)
            watch.beat()
        }
    }

    private fun check() = watch.check(recording, mode, tickerAlive)

    @Test fun `ticks still landing need nothing`() {
        tickFor(5 * 60_000L)
        check()
        assertEquals(emptyList<String>(), actions)
    }

    @Test fun `a ticker that stops beating is re-posted once it has been quiet a minute, not before`() {
        tickFor(10_000L)
        pass(QuietWatch.PERIOD_MS - 1)
        check()
        assertEquals(emptyList<String>(), actions)
        pass(1)
        check()
        assertEquals(listOf("repost"), actions)
    }

    @Test fun `a settled hold is never quiet, however long the broadcasts stay away`() {
        tickFor(60_000L)
        mode = SamplingMode.EVENT
        tickerAlive = false
        pass(3 * 3_600_000L)
        check()
        assertEquals(emptyList<String>(), actions)
    }

    @Test fun `a resume whose ticker never started is re-posted and re-armed`() {
        tickFor(60_000L)
        mode = SamplingMode.EVENT
        tickerAlive = false
        pass(3 * 3_600_000L)
        watch.beat()
        mode = SamplingMode.TICK
        check()
        assertEquals(emptyList<String>(), actions)
        pass(QuietWatch.PERIOD_MS)
        check()
        assertEquals(listOf("repost", "rearm"), actions)
    }

    @Test fun `a resume whose ticker did start stays quiet while it beats`() {
        tickFor(60_000L)
        mode = SamplingMode.EVENT
        tickerAlive = false
        pass(3 * 3_600_000L)
        mode = SamplingMode.TICK
        tickerAlive = true
        watch.beat()
        tickFor(5 * 60_000L)
        check()
        assertEquals(emptyList<String>(), actions)
    }

    @Test fun `a ticker that is alive but hung is re-posted, never re-armed`() {
        tickFor(10_000L)
        pass(5 * 60_000L)
        check()
        assertEquals(listOf("repost"), actions)
    }

    @Test fun `only the first re-post of a quiet spell is forced past the gate`() {
        tickFor(10_000L)
        repeat(3) {
            pass(QuietWatch.PERIOD_MS)
            check()
        }
        assertEquals(listOf(true, false, false), forced)

        tickFor(QuietWatch.PERIOD_MS)
        check()
        pass(QuietWatch.PERIOD_MS)
        check()
        assertEquals("the next quiet spell's first re-post was not forced", listOf(true, false, false, true), forced)
    }

    @Test fun `a tick loop is quiet from the minute the pump stops beating until the next beat`() {
        tickFor(10_000L)
        pass(QuietWatch.PERIOD_MS - 1)
        assertFalse(watch.isQuiet(mode))
        pass(1)
        assertTrue(watch.isQuiet(mode))
        watch.beat()
        assertFalse(watch.isQuiet(mode))
    }

    @Test fun `a settled hold whose reading was refused is quiet, and says so when the next one lands`() {
        tickFor(60_000L)
        mode = SamplingMode.EVENT
        tickerAlive = false
        pass(3 * 3_600_000L)
        assertFalse(watch.isQuiet(mode))
        watch.miss()
        assertTrue(watch.isQuiet(mode))
        check()
        assertEquals("a broadcast-sampled session has no ticker to re-arm", listOf("repost"), actions)

        watch.beat()
        check()
        check()
        assertEquals("the recovery was not re-posted once", listOf(true, true), forced)
    }

    @Test fun `a charge that opens during the last one's quiet spell forces its own first re-post`() {
        tickFor(10_000L)
        pass(QuietWatch.PERIOD_MS)
        check()
        pass(5_000L)
        watch.opened()
        watch.beat()
        pass(QuietWatch.PERIOD_MS)
        check()
        assertEquals("the second charge's first re-post was left to the gate", listOf(true, true), forced)
    }

    @Test fun `a settled hold that missed one reading and took the next is re-posted, though no check saw it quiet`() {
        tickFor(60_000L)
        mode = SamplingMode.EVENT
        tickerAlive = false
        pass(3 * 3_600_000L)
        check()
        watch.miss()
        pass(5_000L)
        assertTrue("the good reading's own post is dropped until the pump has written it", watch.isQuiet(mode))
        watch.beat()
        check()
        check()
        assertEquals("the reading that was written never reached the shade", listOf(true), forced)
    }

    @Test fun `a miss still standing under a fresh beat is answered only once a reading lands`() {
        tickFor(60_000L)
        mode = SamplingMode.EVENT
        tickerAlive = false
        watch.miss()
        check()
        assertEquals(emptyList<Boolean>(), forced)
        watch.beat()
        check()
        assertEquals(listOf(true), forced)
    }

    @Test fun `no open session, nothing at all`() {
        recording = false
        tickerAlive = false
        pass(3 * 3_600_000L)
        check()
        assertEquals(emptyList<String>(), actions)
    }

    @Test fun `a re-armed ticker gets its minute before the next verdict`() {
        tickerAlive = false
        pass(QuietWatch.PERIOD_MS)
        check()
        watch.beat()
        tickerAlive = true
        pass(QuietWatch.PERIOD_MS - 1)
        check()
        assertEquals(listOf("repost", "rearm"), actions)
    }

    @Test fun `the period is slack for at least three of the slowest ticks`() {
        assertTrue(QuietWatch.PERIOD_MS >= 3 * 5_000L)
    }
}
