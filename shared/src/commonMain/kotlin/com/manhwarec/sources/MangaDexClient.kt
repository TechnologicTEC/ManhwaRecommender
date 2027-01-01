package com.manhwarec.sources

import com.manhwarec.importer.LinkParser
import com.manhwarec.net.CachedHttp
import com.manhwarec.net.RateLimiter
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One MangaDex entry's links to other sites. */
data class MdXref(
    val uuid: String,
    val anilistId: Int?,
    val malId: Int?,
    val muSeriesId: Long?,
    val title: String,
    val createdAt: String,
)

/** Source of cross-site links (an interface so tests can fake it). */
interface MdLinkSource {
    /** Every MangaDex entry in one original language ("ko", "ja") with its links to other sites. */
    suspend fun crawl(language: String = "ko", progress: (Int, Int?) -> Unit = { _, _ -> }): List<MdXref>
}

/** MangaDex public API. Its list endpoint can't page past 10,000, so we walk by creation date. */
class MangaDexClient(
    private val http: CachedHttp,
    private val limiter: RateLimiter = RateLimiter(500),
    private val ttlMs: Long = 20 * AniListClient.HOUR,
) : StatsSource, MdLinkSource {
    override val id = "mangadex"

    override suspend fun crawl(language: String, progress: (Int, Int?) -> Unit): List<MdXref> {
        require(language.length in 2..5 && language.all { it in 'a'..'z' || it == '-' }) { "Not a language code: $language" }
        val seen = LinkedHashMap<String, MdXref>()
        var since: String? = null
        while (true) {
            val url = buildString {
                append("$BASE/manga?limit=100&originalLanguage%5B%5D=$language&order%5BcreatedAt%5D=asc")
                listOf("safe", "suggestive", "erotica", "pornographic").forEach { append("&contentRating%5B%5D=$it") }
                if (since != null) append("&createdAtSince=$since")
            }
            val (items, total) = parseList(http.get(url, limiter, ttlMs))
            val fresh = items.filter { it.uuid !in seen }
            fresh.forEach { seen[it.uuid] = it }
            progress(seen.size, total)
            if (items.size < 100 || fresh.isEmpty()) break
            since = items.last().createdAt.take(19) // "YYYY-MM-DDTHH:MM:SS", as the API expects
        }
        return seen.values.toList()
    }

    override suspend fun fetchStats(targets: List<StatsTarget>, progress: (Int, Int) -> Unit): Map<Int, SourceStats> {
        val byUuid = targets.filter { it.mangadexUuid != null }.associateBy { it.mangadexUuid!! }
        val out = mutableMapOf<Int, SourceStats>()
        var done = 0
        for (chunk in byUuid.keys.chunked(100)) {
            val url = "$BASE/statistics/manga?" + chunk.joinToString("&") { "manga%5B%5D=$it" }
            // Keep the chunks already fetched if MangaDex fails partway (the rest are carried forward).
            val text = try { http.get(url, limiter, ttlMs) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                throw SourceFailedException("MangaDex stopped answering after $done of ${byUuid.size} series: ${e.message}", out.toMap(), e)
            }
            parseStats(text).forEach { (uuid, stats) ->
                byUuid[uuid]?.let { out[it.anilistId] = stats }
            }
            done += chunk.size
            progress(done, byUuid.size)
        }
        return out
    }

    companion object {
        const val BASE = "https://api.mangadex.org"
        private val json = Json { ignoreUnknownKeys = true }

        fun parseList(text: String): Pair<List<MdXref>, Int?> {
            val root = json.parseToJsonElement(text).jsonObject
            val total = root["total"]?.jsonPrimitive?.intOrNull
            val items = root["data"]?.jsonArray.orEmpty().map { el ->
                val o = el.jsonObject
                val attrs = o["attributes"]!!.jsonObject
                // "links" is an object, but MangaDex sends [] or null when there are none.
                val links = (attrs["links"] as? JsonObject)?.mapValues { it.value.jsonPrimitive.contentOrNull } ?: emptyMap()
                val titleMap = (attrs["title"] as? JsonObject)?.mapValues { it.value.jsonPrimitive.contentOrNull }.orEmpty()
                MdXref(
                    uuid = o["id"]!!.jsonPrimitive.content,
                    anilistId = links["al"]?.trim()?.toIntOrNull(),
                    malId = links["mal"]?.trim()?.toIntOrNull(),
                    muSeriesId = links["mu"]?.let { muLinkToId(it) },
                    title = titleMap["en"] ?: titleMap.values.firstOrNull { it != null } ?: "",
                    createdAt = attrs["createdAt"]?.jsonPrimitive?.contentOrNull ?: "",
                )
            }
            return items to total
        }

        /**
         * MangaDex stores MangaUpdates links either as the new base-36 slug or as an old numeric ID
         * (6 digits or fewer) that doesn't convert. Old IDs are ignored rather than guessed.
         */
        fun muLinkToId(raw: String): Long? {
            val v = raw.trim().lowercase()
            if (v.isEmpty()) return null
            if (v.all { it.isDigit() } && v.length <= 6) return null
            return LinkParser.muSlugToId(v)
        }

        fun parseStats(text: String): Map<String, SourceStats> {
            val stats = json.parseToJsonElement(text).jsonObject["statistics"] as? JsonObject ?: return emptyMap()
            return stats.mapValues { (_, v) ->
                val o = v.jsonObject
                SourceStats(
                    mdFollows = o["follows"]?.jsonPrimitive?.intOrNull,
                    mdBayesian = (o["rating"] as? JsonObject)?.get("bayesian")?.jsonPrimitive?.doubleOrNull,
                )
            }
        }
    }
}
