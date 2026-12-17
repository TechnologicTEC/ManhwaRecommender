package com.manhwarec.model

import kotlinx.serialization.Serializable

@Serializable
data class SeriesTitles(
    val english: String? = null,
    val romaji: String? = null,
    val native: String? = null,
    val synonyms: List<String> = emptyList(),
) {
    /** One consistent title: English if it exists, otherwise romaji. */
    val display: String get() = english?.takeIf { it.isNotBlank() } ?: romaji ?: native ?: "?"
    fun all(): List<String> = listOfNotNull(english, romaji, native) + synonyms
}

@Serializable
data class Tag(val name: String, val rank: Int, val spoiler: Boolean = false)

@Serializable
data class CommunityRec(val toAnilistId: Int, val rating: Int)

/** A series as AniList describes it. */
@Serializable
data class SeriesRecord(
    val anilistId: Int,
    val idMal: Int? = null,
    val titles: SeriesTitles,
    val country: String? = null,
    val format: String? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val startYear: Int? = null,
    val startMonth: Int? = null,
    val startDay: Int? = null,
    val isAdult: Boolean = false,
    val coverUrl: String? = null,
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val meanScore: Int? = null,
    val popularity: Int? = null,
    val favourites: Int? = null,
    val trending: Int? = null,
    val recommendations: List<CommunityRec> = emptyList(),
) {
    val displayTitle: String get() = titles.display
}
