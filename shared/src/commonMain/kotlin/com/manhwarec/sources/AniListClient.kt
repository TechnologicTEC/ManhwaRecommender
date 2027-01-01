package com.manhwarec.sources

import com.manhwarec.model.CommunityRec
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import com.manhwarec.model.Tag
import com.manhwarec.net.CachedHttp
import com.manhwarec.net.RateLimiter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What the rest of the app needs from AniList (an interface so tests can fake it). */
interface AniListApi {
    suspend fun byIds(ids: Collection<Int>): List<SeriesRecord>
    suspend fun byMalIds(malIds: Collection<Int>): List<SeriesRecord>
    suspend fun search(query: String, limit: Int = 10): List<SeriesRecord>
    /**
     * The most popular series of one country ("KR", "JP"). AniList files light novels and one-shots under
     * manga too; [comicsOnly] leaves them out, so the entries aren't spent on series that are never recommended.
     */
    suspend fun byPopularity(country: String, maxEntries: Int = 5000, comicsOnly: Boolean = false, progress: (Int) -> Unit = {}): List<SeriesRecord>
    /** The newest entries of one country. */
    suspend fun newest(country: String, maxEntries: Int = 1000, comicsOnly: Boolean = false, progress: (Int) -> Unit = {}): List<SeriesRecord>
}

/** AniList GraphQL. Assumes 30 req/min unless the server's headers allow more. */
class AniListClient(
    private val http: CachedHttp,
    private val limiter: RateLimiter = RateLimiter(2_100),
    private val ttlMs: Long = 20 * HOUR,
    private val log: (String) -> Unit = {},
) : AniListApi {
    override suspend fun byIds(ids: Collection<Int>): List<SeriesRecord> =
        ids.distinct().chunked(50).flatMap { page("media(id_in: \$ids, type: MANGA)", "\$ids: [Int]", ids = it) }

    override suspend fun byMalIds(malIds: Collection<Int>): List<SeriesRecord> =
        malIds.distinct().chunked(50).flatMap { page("media(idMal_in: \$ids, type: MANGA)", "\$ids: [Int]", ids = it) }

    override suspend fun search(query: String, limit: Int): List<SeriesRecord> =
        page("media(search: \$q, type: MANGA, sort: SEARCH_MATCH)", "\$q: String", q = query, perPage = limit)

    /** Most popular series of a country. AniList refuses to page past 5000 entries. */
    override suspend fun byPopularity(country: String, maxEntries: Int, comicsOnly: Boolean, progress: (Int) -> Unit): List<SeriesRecord> =
        countryList(country, "POPULARITY_DESC", maxEntries, comicsOnly, progress)

    /** Newest entries of a country, so brand-new series are picked up even before they're popular. */
    override suspend fun newest(country: String, maxEntries: Int, comicsOnly: Boolean, progress: (Int) -> Unit): List<SeriesRecord> =
        countryList(country, "ID_DESC", maxEntries, comicsOnly, progress)

    private suspend fun countryList(country: String, sort: String, maxEntries: Int, comicsOnly: Boolean, progress: (Int) -> Unit): List<SeriesRecord> {
        require(country.length == 2 && country.all { it in 'A'..'Z' }) { "Not a country code: $country" }
        if (maxEntries <= 0) return emptyList()
        val out = mutableListOf<SeriesRecord>()
        val pages = (minOf(maxEntries, 5000) + 49) / 50
        for (p in 1..pages) {
            val (items, hasNext) = pageWithInfo(listQuery(country, sort, comicsOnly), "", page = p)
            out += items
            progress(out.size)
            if (!hasNext) break
        }
        return out
    }

    private suspend fun page(
        selection: String, varDecl: String, ids: List<Int>? = null, q: String? = null, perPage: Int = 50,
    ): List<SeriesRecord> = pageWithInfo(selection, varDecl, ids = ids, q = q, perPage = perPage).first

    private suspend fun pageWithInfo(
        selection: String, varDecl: String, page: Int = 1, ids: List<Int>? = null, q: String? = null, perPage: Int = 50,
    ): Pair<List<SeriesRecord>, Boolean> {
        val decl = listOf("\$page: Int", "\$perPage: Int", varDecl).filter { it.isNotEmpty() }.joinToString(", ")
        val query = "query($decl) { Page(page: \$page, perPage: \$perPage) { pageInfo { hasNextPage } $selection { $MEDIA_FIELDS } } }"
        val body = buildJsonObject {
            put("query", query)
            put("variables", buildJsonObject {
                put("page", page)
                put("perPage", perPage)
                if (ids != null) put("ids", JsonArray(ids.map { JsonPrimitive(it) }))
                if (q != null) put("q", q)
            })
        }.toString()
        val text = http.postJson(ENDPOINT, body, limiter, ttlMs) { resp ->
            resp.headers["X-RateLimit-Limit"]?.toIntOrNull()?.let { limiter.adaptToPerMinute(it, floorMs = 700) }
        }
        val parsed = json.decodeFromString(AlResponse.serializer(), text)
        if (parsed.data?.page == null) {
            throw IllegalStateException("AniList error: ${parsed.errors?.joinToString { it.message } ?: "no data"}")
        }
        return parsed.data.page.media.map { it.toRecord() } to (parsed.data.page.pageInfo?.hasNextPage ?: false)
    }

    companion object {
        const val ENDPOINT = "https://graphql.anilist.co"
        const val HOUR = 3_600_000L
        val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }

        /** The list selection for one country. `format: MANGA` is AniList's name for comics, as opposed to NOVEL and ONE_SHOT. */
        fun listQuery(country: String, sort: String, comicsOnly: Boolean): String =
            "media(type: MANGA, countryOfOrigin: \"$country\"" + (if (comicsOnly) ", format: MANGA" else "") + ", sort: $sort)"

        const val MEDIA_FIELDS = "id idMal title { romaji english native } synonyms countryOfOrigin format status " +
            "chapters startDate { year month day } isAdult coverImage { large } description(asHtml: false) genres " +
            "tags { name rank isMediaSpoiler isGeneralSpoiler } meanScore popularity favourites trending " +
            "recommendations(perPage: 10, sort: RATING_DESC) { nodes { rating mediaRecommendation { id } } }"

        fun parseMedia(text: String): List<SeriesRecord> =
            json.decodeFromString(AlResponse.serializer(), text).data?.page?.media?.map { it.toRecord() } ?: emptyList()
    }
}

private val htmlTag = Regex("<[^>]+>")

@Serializable internal data class AlResponse(val data: AlData? = null, val errors: List<AlError>? = null)
@Serializable internal data class AlError(val message: String = "")
@Serializable internal data class AlData(@SerialName("Page") val page: AlPage? = null)
@Serializable internal data class AlPage(val pageInfo: AlPageInfo? = null, val media: List<AlMedia> = emptyList())
@Serializable internal data class AlPageInfo(val hasNextPage: Boolean = false)
@Serializable internal data class AlTitle(val romaji: String? = null, val english: String? = null, val native: String? = null)
@Serializable internal data class AlDate(val year: Int? = null, val month: Int? = null, val day: Int? = null)
@Serializable internal data class AlCover(val large: String? = null)
@Serializable internal data class AlTag(
    val name: String,
    val rank: Int? = null,
    val isMediaSpoiler: Boolean? = null,
    val isGeneralSpoiler: Boolean? = null,
)
@Serializable internal data class AlRecConn(val nodes: List<AlRecNode?> = emptyList())
@Serializable internal data class AlRecNode(val rating: Int? = null, val mediaRecommendation: AlRef? = null)
@Serializable internal data class AlRef(val id: Int)
@Serializable internal data class AlMedia(
    val id: Int,
    val idMal: Int? = null,
    val title: AlTitle? = null,
    val synonyms: List<String?> = emptyList(),
    val countryOfOrigin: String? = null,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val startDate: AlDate? = null,
    val isAdult: Boolean? = null,
    val coverImage: AlCover? = null,
    val description: String? = null,
    val genres: List<String?> = emptyList(),
    val tags: List<AlTag?> = emptyList(),
    val meanScore: Int? = null,
    val popularity: Int? = null,
    val favourites: Int? = null,
    val trending: Int? = null,
    val recommendations: AlRecConn? = null,
) {
    fun toRecord() = SeriesRecord(
        anilistId = id,
        idMal = idMal,
        titles = SeriesTitles(title?.english, title?.romaji, title?.native, synonyms.filterNotNull().filter { it.isNotBlank() }),
        country = countryOfOrigin,
        format = format,
        status = status,
        chapters = chapters,
        startYear = startDate?.year,
        startMonth = startDate?.month,
        startDay = startDate?.day,
        isAdult = isAdult ?: false,
        coverUrl = coverImage?.large,
        description = description?.replace("<br>", "\n")?.replace(htmlTag, "")?.trim(),
        genres = genres.filterNotNull(),
        tags = tags.filterNotNull().map { Tag(it.name, it.rank ?: 0, (it.isMediaSpoiler ?: false) || (it.isGeneralSpoiler ?: false)) },
        meanScore = meanScore,
        popularity = popularity,
        favourites = favourites,
        trending = trending,
        recommendations = recommendations?.nodes.orEmpty().filterNotNull().mapNotNull { n ->
            val to = n.mediaRecommendation?.id ?: return@mapNotNull null
            val r = n.rating ?: 0
            if (r > 0) CommunityRec(to, r) else null
        },
    )
}
