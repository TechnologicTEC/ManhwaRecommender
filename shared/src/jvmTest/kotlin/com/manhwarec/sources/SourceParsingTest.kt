package com.manhwarec.sources

import com.manhwarec.fixture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SourceParsingTest {
    @Test fun anilistMedia() {
        val r = AniListClient.parseMedia(fixture("anilist-tower-of-god.json")).single()
        assertEquals(85143, r.anilistId)
        assertEquals(122663, r.idMal)
        assertEquals("KR", r.country)
        assertEquals("Tower of God", r.displayTitle)
        assertTrue(r.genres.isNotEmpty())
        assertTrue(r.tags.all { it.rank in 0..100 })
        assertTrue(r.recommendations.isNotEmpty() && r.recommendations.all { it.rating > 0 })
        assertTrue(r.description.orEmpty().none { it == '<' })
    }

    @Test fun anilistListQueries() {
        // The Korean query is exactly what it was before manga was added.
        assertEquals("media(type: MANGA, countryOfOrigin: \"KR\", sort: POPULARITY_DESC)", AniListClient.listQuery("KR", "POPULARITY_DESC", comicsOnly = false))
        assertEquals("media(type: MANGA, countryOfOrigin: \"JP\", format: MANGA, sort: ID_DESC)", AniListClient.listQuery("JP", "ID_DESC", comicsOnly = true))
    }

    @Test fun mangaUpdatesSeries() {
        val s = MangaUpdatesClient.parse(fixture("mangaupdates-tower-of-god.json"))
        assertEquals(13015731700L, s.seriesId)
        assertEquals("Tower of God", s.title)
        assertNotNull(s.bayesian)
        assertNotNull(s.rankMonth)
        assertNotNull(s.oldRankMonth)
        assertTrue(s.associated.isNotEmpty())
    }

    @Test fun mangaDexListLinks() {
        val (items, _) = MangaDexClient.parseList(fixture("mangadex-list-tower-of-god.json"))
        val main = items.single { it.uuid == "c0ee660b-f9f2-45c3-8068-5123ff53f84a" }
        assertEquals(85143, main.anilistId)
        assertEquals(122663, main.malId)
        assertEquals(13015731700L, main.muSeriesId)
        assertTrue(main.createdAt.startsWith("2018-01-18"))
    }

    @Test fun mangaDexLegacyMuIdsAreIgnored() {
        assertNull(MangaDexClient.muLinkToId("142233"))
        assertEquals(13015731700L, MangaDexClient.muLinkToId("5z98aus"))
        assertNull(MangaDexClient.muLinkToId(""))
    }

    @Test fun mangaDexStats() {
        val s = MangaDexClient.parseStats(fixture("mangadex-stats-tower-of-god.json")).values.single()
        assertNotNull(s.mdFollows)
        assertNotNull(s.mdBayesian)
    }
}
