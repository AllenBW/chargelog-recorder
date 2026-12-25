// SPDX-FileCopyrightText: 2026 BluffWorks LLC
// SPDX-License-Identifier: GPL-3.0-only

package io.github.allenbw.chargelog.capture

internal class QuietWatch(
    private val clock: () -> Long,
    private val repost: (force: Boolean) -> Unit,
    private val rearm: () -> Unit,
) {
    companion object {
        const val PERIOD_MS = 60_000L
    }

    @Volatile private var lastBeatMs = clock()
    @Volatile private var missed = false
    @Volatile private var misses = 0
    private var answered = 0
    private var wasQuiet = false

    fun opened() {
        wasQuiet = false
        answered = misses
    }

    fun beat() {
        lastBeatMs = clock()
        missed = false
    }

    fun miss() {
        missed = true
        misses++
    }

    // TRAP docs/recording-service-threading.md — silence on broadcasts is quiet only after a refused write
    fun isQuiet(mode: SamplingMode): Boolean =
        (missed || mode == SamplingMode.TICK) && clock() - lastBeatMs >= PERIOD_MS

    // TRAP docs/recording-service-threading.md — a miss owes a re-post even when no check saw the quiet
    fun check(recording: Boolean, mode: SamplingMode, tickerAlive: Boolean) {
        if (!recording) return
        val seen = misses
        val quiet = isQuiet(mode)
        val healed = !quiet && !missed
        val recovered = healed && (wasQuiet || seen != answered) && mode == SamplingMode.EVENT
        val entered = quiet && !wasQuiet
        wasQuiet = quiet
        if (healed) answered = seen
        if (quiet || recovered) repost(entered || recovered)
        if (quiet && mode == SamplingMode.TICK && !tickerAlive) rearm()
    }
}
