package com.manhwarec.sources

import com.manhwarec.fixture
import com.manhwarec.net.CachedHttp
import com.manhwarec.net.RateLimiter
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MangaUpdatesOutageTest {
    private val targets = (1..500).map { StatsTarget(it, it.toLong(), null) }

    private fun client(answer: (call: Int) -> HttpStatusCode): Pair<MangaUpdatesClient, () -> Int> {
        var calls = 0
        val engine = MockEngine {
            calls++
            val status = answer(calls)
            if (status == HttpStatusCode.OK) respond(fixture("mangaupdates-tower-of-god.json")) else respond("down", status)
        }
        val http = CachedHttp(HttpClient(engine), cache = null, maxRetries = 1, staleFallback = false)
        return MangaUpdatesClient(http, RateLimiter(0)) to { calls }
    }

    /**
     * MangaUpdates going down halfway through the night must not keep the job asking about every
     * remaining series (minutes of retries each, past the job's time limit, so nothing is published).
     */
    @Test fun stopsSoonAfterTheSourceGoesDownAndKeepsWhatItGot() = runTest {
        val (mu, calls) = client { n -> if (n <= 3) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable }
        val e = assertFailsWith<SourceFailedException> { mu.fetchStats(targets) }
        assertEquals(setOf(1, 2, 3), e.partial.keys)
        assertTrue(calls() < 60, "asked ${calls()} times")
    }

    @Test fun aFewBadEntriesAreSkipped() = runTest {
        val (mu, _) = client { n -> if (n % 50 == 0) HttpStatusCode.InternalServerError else HttpStatusCode.OK }
        val got = mu.fetchStats(targets)
        assertTrue(got.size > 480, "got ${got.size}")
    }

    @Test fun downFromTheStartFailsWithNothing() = runTest {
        val (mu, calls) = client { HttpStatusCode.ServiceUnavailable }
        val e = assertFailsWith<SourceFailedException> { mu.fetchStats(targets) }
        assertTrue(e.partial.isEmpty())
        assertTrue(calls() < 60, "asked ${calls()} times")
    }
}
