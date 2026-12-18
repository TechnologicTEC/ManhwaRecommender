package com.manhwarec.rec

import com.manhwarec.model.LibraryStatus
import kotlinx.serialization.Serializable

@Serializable
data class ComponentWeights(
    val taste: Double = 0.30,
    val neighbours: Double = 0.20,
    val community: Double = 0.20,
    val quality: Double = 0.15,
    val popularity: Double = 0.08,
    val momentum: Double = 0.07,
) {
    fun asMap() = mapOf(
        TASTE to taste, NEIGHBOURS to neighbours, COMMUNITY to community,
        QUALITY to quality, POPULARITY to popularity, MOMENTUM to momentum,
    )

    companion object {
        const val TASTE = "taste"
        const val NEIGHBOURS = "neighbours"
        const val COMMUNITY = "community"
        const val QUALITY = "quality"
        const val POPULARITY = "popularity"
        const val MOMENTUM = "momentum"
    }
}

val DEFAULT_STATUS_WEIGHTS: Map<LibraryStatus, Double> = mapOf(
    LibraryStatus.COMPLETED to 1.0,
    LibraryStatus.READING to 0.8,
    LibraryStatus.ON_HOLD to 0.1,
    LibraryStatus.PLAN_TO_READ to 0.0,
    // Sampled without getting hooked: mildly negative, far softer than Dropped, since some favourites
    // only click on a second try.
    LibraryStatus.TRIED to -0.3,
    LibraryStatus.DROPPED to -0.8,
)

/** Every tunable number of the recommender. Overridable from data/local/rec-config.json. */
@Serializable
data class RecConfig(
    val weights: ComponentWeights = ComponentWeights(),
    val countries: Set<String> = setOf("KR"),
    val excludedFormats: Set<String> = setOf("NOVEL", "ONE_SHOT"),
    val includeAdult: Boolean = false,
    /**
     * Taste weight of an unrated series by status. Chapters read play no part. A status missing here
     * (a config file saved before it existed) uses its default from [DEFAULT_STATUS_WEIGHTS].
     */
    val statusWeights: Map<LibraryStatus, Double> = DEFAULT_STATUS_WEIGHTS,
    /** A rating maps to (rating − 5.5) / 4.5 × ratingScale, so 1 → −2 and 10 → +2. */
    val ratingScale: Double = 2.0,
    /** How much the status can still shift a rated series. */
    val ratingStatusNudge: Double = 0.1,
    /** How far drop depth can soften a Dropped weight (only when chapters > 0 and the total is known). */
    val dropDepthMax: Double = 0.1,
    /** AniList tags ranked below this (0–100) are too uncertain to use. */
    val minTagRank: Int = 30,
    /** How many of your closest series make up the "similar to" score. */
    val neighbourCount: Int = 3,
    /** Format tags that say nothing about taste. */
    val ignoredTags: Set<String> = setOf("Long Strip", "Full Color", "Webtoon"),
    /** Tags too common to explain anything; still used for scoring, never shown as a reason. */
    val reasonSkipTags: Set<String> = setOf("Male Protagonist", "Female Protagonist", "Heterosexual", "Primarily Male Cast", "Primarily Female Cast"),
    /**
     * Similarity is shrunk by shared / (shared + this), so two series that only share "Action, Fantasy"
     * don't look identical. Higher = more evidence needed.
     */
    val overlapShrink: Double = 3.0,
    /** Below this similarity a series isn't named in a "similar to" reason. */
    val reasonSimilarity: Double = 0.45,
    /**
     * Momentum from our own history: monthly gain / (current size + this), so a small series needs a
     * real jump to count, not just +5 members. One for AniList members, one for MangaDex follows.
     */
    val momentumPopularityPrior: Double = 1000.0,
    val momentumFollowsPrior: Double = 300.0,
)
