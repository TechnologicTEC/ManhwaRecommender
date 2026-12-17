package com.manhwarec.model

/**
 * Library identity. AniList ID is the key ("al:<id>"); a series AniList doesn't have yet is kept
 * under its MangaUpdates ID ("mu:<id>") until AniList adds it.
 */
object SeriesKey {
    fun anilist(id: Int): String = "al:$id"
    fun mangaUpdates(id: Long): String = "mu:$id"
    fun anilistIdOf(key: String): Int? = if (key.startsWith("al:")) key.drop(3).toIntOrNull() else null
    fun mangaUpdatesIdOf(key: String): Long? = if (key.startsWith("mu:")) key.drop(3).toLongOrNull() else null
}
