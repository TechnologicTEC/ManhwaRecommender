package com.manhwarec.net

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.max

/** Spaces requests to one host at least [minIntervalMs] apart. One limiter per source. */
class RateLimiter(
    minIntervalMs: Long,
    private val clock: () -> Long = { com.manhwarec.currentTimeMillis() },
) {
    var minIntervalMs: Long = minIntervalMs
        private set
    private val mutex = Mutex()
    private var nextAllowedAt = 0L

    suspend fun acquire() = mutex.withLock {
        val wait = nextAllowedAt - clock()
        if (wait > 0) delay(wait)
        nextAllowedAt = clock() + minIntervalMs
    }

    /** Called after a 429: nothing is sent for [ms]. */
    fun pauseFor(ms: Long) {
        nextAllowedAt = max(nextAllowedAt, clock() + ms)
    }

    /** Adapts to a server-announced per-minute limit, never going faster than [floorMs]. */
    fun adaptToPerMinute(limit: Int, floorMs: Long) {
        if (limit > 0) minIntervalMs = max(floorMs, 60_000L / limit + 100)
    }
}
