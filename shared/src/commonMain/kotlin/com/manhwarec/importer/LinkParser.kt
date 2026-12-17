package com.manhwarec.importer

/** Extracts series IDs from the links in an export row. Titles are never used for identity. */
object LinkParser {
    private val anilist = Regex("""anilist\.co/manga/(\d+)""", RegexOption.IGNORE_CASE)
    private val mal = Regex("""myanimelist\.net/manga/(\d+)""", RegexOption.IGNORE_CASE)
    private val mu = Regex("""mangaupdates\.com/series/([0-9a-z]+)""", RegexOption.IGNORE_CASE)

    fun anilistId(url: String): Int? = anilist.find(url)?.groupValues?.get(1)?.toIntOrNull()
    fun malId(url: String): Int? = mal.find(url)?.groupValues?.get(1)?.toIntOrNull()
    fun muSlug(url: String): String? = mu.find(url)?.groupValues?.get(1)?.lowercase()

    /** MangaUpdates' URL slug is the API series_id written in base 36. */
    fun muSlugToId(slug: String): Long? = slug.lowercase().toLongOrNull(36)
}
