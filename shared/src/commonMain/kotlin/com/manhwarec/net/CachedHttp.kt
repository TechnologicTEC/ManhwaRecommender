package com.manhwarec.net

import com.manhwarec.currentTimeMillis
import com.manhwarec.db.HttpCacheDao
import com.manhwarec.db.HttpCacheEntity
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

class HttpStatusException(val status: Int, message: String) : Exception(message)

/** What every adapter uses: rate limiting, retries with backoff, and a response cache. */
class CachedHttp(
    private val client: HttpClient,
    private val cache: HttpCacheDao?,
    private val userAgent: String = "ManhwaRecommender/0.1 (personal, non-commercial)",
    private val maxRetries: Int = 5,
    private val log: (String) -> Unit = {},
    /**
     * When a source keeps failing, answer from an expired cached response instead. Handy on the PC;
     * off in the nightly job, where a failure must show as one (its numbers are carried forward and
     * marked as old) rather than as yesterday's data passed off as today's.
     */
    private val staleFallback: Boolean = true,
) {
    suspend fun get(url: String, limiter: RateLimiter, ttlMs: Long, onHeaders: (HttpResponse) -> Unit = {}): String =
        exec("GET $url", limiter, ttlMs, onHeaders) {
            client.get(url) { header("User-Agent", userAgent); header("Accept", "application/json") }
        }

    suspend fun postJson(url: String, body: String, limiter: RateLimiter, ttlMs: Long, onHeaders: (HttpResponse) -> Unit = {}): String =
        exec("POST $url $body", limiter, ttlMs, onHeaders) {
            client.post(url) {
                header("User-Agent", userAgent)
                header("Accept", "application/json")
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }

    private suspend fun exec(
        key: String,
        limiter: RateLimiter,
        ttlMs: Long,
        onHeaders: (HttpResponse) -> Unit,
        call: suspend () -> HttpResponse,
    ): String {
        val cached = cache?.get(key)
        if (cached != null && currentTimeMillis() - cached.fetchedAt < ttlMs) return cached.body

        var lastError: Exception? = null
        for (attempt in 0..maxRetries) {
            try {
                limiter.acquire()
                val resp = call()
                onHeaders(resp)
                val status = resp.status.value
                when {
                    status in 200..299 -> {
                        val text = resp.bodyAsText()
                        cache?.put(HttpCacheEntity(key, text, currentTimeMillis()))
                        return text
                    }
                    status == 404 -> throw HttpStatusException(404, "Not found: ${key.take(200)}")
                    status == 429 -> {
                        val wait = (resp.headers["Retry-After"]?.toLongOrNull() ?: 60L) * 1000 + 1000
                        log("Rate limited; waiting ${wait / 1000}s")
                        limiter.pauseFor(wait)
                        lastError = HttpStatusException(429, "Rate limited")
                    }
                    status >= 500 -> {
                        lastError = HttpStatusException(status, "Server error $status")
                        delay(backoffMs(attempt))
                    }
                    else -> throw HttpStatusException(status, "HTTP $status for ${key.take(200)}: ${resp.bodyAsText().take(300)}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpStatusException) {
                if (e.status != 429 && e.status < 500) throw e
                lastError = e
            } catch (e: Exception) {
                lastError = e
                delay(backoffMs(attempt))
            }
        }
        // Source is failing: fall back to stale data rather than breaking the run.
        if (cached != null && staleFallback) {
            log("Using stale cached response (${lastError?.message})")
            return cached.body
        }
        throw lastError ?: IllegalStateException("Request failed")
    }

    private fun backoffMs(attempt: Int): Long = (1000L shl attempt.coerceAtMost(5))
}
