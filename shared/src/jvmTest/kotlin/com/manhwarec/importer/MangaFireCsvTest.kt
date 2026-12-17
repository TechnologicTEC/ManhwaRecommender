package com.manhwarec.importer

import com.manhwarec.model.LibraryStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MangaFireCsvTest {
    private val header = "title,chapter,folder,url_mal,url_al,url_mu"

    @Test fun headerOnlyGivesNoRows() {
        assertTrue(parseMangaFireCsv(header + "\n").isEmpty())
    }

    @Test fun quotedCommasSurvive() {
        val rows = parseMangaFireCsv(
            "$header\n\"66,666 Years: Advent of the Dark Mage\",0,\"On-Hold\",\"https://myanimelist.net/manga/147337\",\"https://anilist.co/manga/137595\",\"https://mangaupdates.com/series/zo4943i\"\n"
        )
        assertEquals("66,666 Years: Advent of the Dark Mage", rows.single().title)
        assertEquals("On-Hold", rows.single().folder)
        assertEquals(2, rows.single().line)
    }

    @Test fun emptyChapterIsZeroAndBomTolerated() {
        val rows = parseMangaFireCsv("\uFEFF$header\n\"Ünïcödé Tïtle\",,\"Reading\",\"\",\"https://anilist.co/manga/1\",\"\"\n")
        assertEquals(0, rows.single().chapters)
        assertEquals("Ünïcödé Tïtle", rows.single().title)
    }

    @Test fun missingColumnIsRejected() {
        assertFailsWith<CsvFormatException> { parseMangaFireCsv("title,chapter,folder,url_mal,url_mu\nA,1,Reading,,\n") }
    }

    @Test fun folderMapping() {
        assertEquals(LibraryStatus.READING, LibraryStatus.fromMangaFire("Reading"))
        assertEquals(LibraryStatus.COMPLETED, LibraryStatus.fromMangaFire("Completed"))
        assertEquals(LibraryStatus.ON_HOLD, LibraryStatus.fromMangaFire("On-Hold"))
        assertEquals(LibraryStatus.DROPPED, LibraryStatus.fromMangaFire("Dropped"))
        assertEquals(LibraryStatus.PLAN_TO_READ, LibraryStatus.fromMangaFire("Plan to Read"))
        assertEquals(LibraryStatus.READING, LibraryStatus.fromMangaFire("Reading "))
        assertNull(LibraryStatus.fromMangaFire("Favourite"))
        assertNull(LibraryStatus.fromMangaFire("reading"))
    }

    @Test fun links() {
        assertEquals(50369844984L, LinkParser.muSlugToId("n50wl4o"))
        assertEquals("n50wl4o", LinkParser.muSlug("https://mangaupdates.com/series/n50wl4o"))
        assertEquals("n50wl4o", LinkParser.muSlug("https://www.mangaupdates.com/series/n50wl4o/omniscient-reader"))
        assertEquals(119257, LinkParser.anilistId("https://anilist.co/manga/119257/"))
        assertEquals(132214, LinkParser.malId("https://myanimelist.net/manga/132214"))
        assertNull(LinkParser.anilistId(""))
        assertNull(LinkParser.malId("https://anilist.co/manga/1"))
    }
}
