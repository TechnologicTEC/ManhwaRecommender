package com.manhwarec.net

import com.manhwarec.db.HttpCacheDao
import com.manhwarec.db.HttpCacheEntity
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class FakeCacheDao : HttpCacheDao {
    val map = mutableMapOf<String, HttpCacheEntity>()
    override suspend fun get(key: String) = map[key]
    override suspend fun put(entry: HttpCacheEntity) { map[entry.key] = entry }
}

class CachedHttpTest {
    @Test fun retriesAfter429ThenSucceeds() = runTest {
        var calls = 0
        val engine = MockEngine {
            calls++
            if (calls == 1) respond("slow down", HttpStatusCode.TooManyRequests, headersOf("Retry-After", "0"))
            else respond("ok")
        }
        val http = CachedHttp(HttpClient(engine), FakeCacheDao())
        assertEquals("ok", http.get("https://example.test/a", RateLimiter(0), ttlMs = 0))
        assertEquals(2, calls)
    }

    @Test fun cacheHitSkipsNetwork() = runTest {
        var calls = 0
        val engine = MockEngine { calls++; respond("fresh") }
        val cache = FakeCacheDao()
        val http = CachedHttp(HttpClient(engine), cache)
        http.get("https://example.test/b", RateLimiter(0), ttlMs = 60_000)
        http.get("https://example.test/b", RateLimiter(0), ttlMs = 60_000)
        assertEquals(1, calls)
    }

    @Test fun failingSourceFallsBackToStaleCache() = runTest {
        val engine = MockEngine { respond("down", HttpStatusCode.ServiceUnavailable) }
        val cache = FakeCacheDao().apply { map["GET https://example.test/c"] = HttpCacheEntity("GET https://example.test/c", "stale", 0) }
        val http = CachedHttp(HttpClient(engine), cache, maxRetries = 1)
        assertEquals("stale", http.get("https://example.test/c", RateLimiter(0), ttlMs = 1))
    }

    @Test fun nightlyJobDoesNotPassOffStaleDataAsFresh() = runTest {
        val engine = MockEngine { respond("down", HttpStatusCode.ServiceUnavailable) }
        val cache = FakeCacheDao().apply { map["GET https://example.test/e"] = HttpCacheEntity("GET https://example.test/e", "stale", 0) }
        val http = CachedHttp(HttpClient(engine), cache, maxRetries = 1, staleFallback = false)
        assertFailsWith<HttpStatusException> { http.get("https://example.test/e", RateLimiter(0), ttlMs = 1) }
    }

    @Test fun notFoundIsNotRetried() = runTest {
        var calls = 0
        val engine = MockEngine { calls++; respond("nope", HttpStatusCode.NotFound) }
        val http = CachedHttp(HttpClient(engine), FakeCacheDao())
        val e = assertFailsWith<HttpStatusException> { http.get("https://example.test/d", RateLimiter(0), ttlMs = 0) }
        assertEquals(404, e.status)
        assertEquals(1, calls)
    }
}
