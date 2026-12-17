package com.manhwarec.catalog

import com.manhwarec.db.MdLinkEntity
import com.manhwarec.db.StatsDeltaEntity
import com.manhwarec.model.CommunityRec
import com.manhwarec.model.SeriesRecord
import com.manhwarec.model.SeriesTitles
import com.manhwarec.model.Tag
import com.manhwarec.sources.SourceStats
import kotlinx.io.Buffer
import kotlinx.io.Sink
import kotlinx.io.Source
import kotlinx.io.readByteArray

/**
 * Everything recommendations need from a catalogue, in a small binary file the phone writes once per
 * downloaded catalogue. Reading it skips the slow part of opening the catalogue: decoding about
 * 6,000 JSON records (with synopses the lists never show). Written by [write], read by [read].
 *
 * Left out: synopsis and start month/day (the detail screen reads those from the catalogue itself),
 * alias titles and cross-site links (only import and search need them). Records read back here are
 * therefore not complete: to store a series in the library, read its full record from the catalogue.
 *
 * Repeated words (genres, tag names, statuses) are written once in a word list and referred to by number.
 */
object RecSnapshot {
    private const val MAGIC = 0x4D52_5331 // "MRS1"
    /** Bump when the layout changes; an older file is then simply rebuilt. */
    const val FORMAT = 1

    /** The catalogue's build time, used to check a snapshot belongs to the catalogue on disk. */
    fun builtAtOf(catalog: LoadedCatalog): String = catalog.meta["built_at"].orEmpty()

    fun write(catalog: LoadedCatalog): Buffer {
        val words = LinkedHashMap<String, Int>()
        fun word(s: String): Int = words.getOrPut(s) { words.size }
        val body = Buffer()
        val series = catalog.series.values.toList()
        body.writeInt(series.size)
        for (s in series) {
            val r = s.record
            body.writeInt(r.anilistId)
            body.nInt(r.idMal)
            body.nStr(r.titles.english); body.nStr(r.titles.romaji); body.nStr(r.titles.native)
            body.writeInt(r.titles.synonyms.size); r.titles.synonyms.forEach { body.str(it) }
            body.nWord(r.country, ::word); body.nWord(r.format, ::word); body.nWord(r.status, ::word)
            body.nInt(r.chapters); body.nInt(r.startYear)
            body.writeByte(if (r.isAdult) 1 else 0)
            body.nStr(r.coverUrl)
            body.writeInt(r.genres.size); r.genres.forEach { body.writeInt(word(it)) }
            body.writeInt(r.tags.size); r.tags.forEach { body.writeInt(word(it.name)); body.writeInt(it.rank); body.writeByte(if (it.spoiler) 1 else 0) }
            body.nInt(r.meanScore); body.nInt(r.popularity); body.nInt(r.favourites); body.nInt(r.trending)
            body.writeInt(r.recommendations.size); r.recommendations.forEach { body.writeInt(it.toAnilistId); body.writeInt(it.rating) }

            val st = s.stats
            body.writeByte(if (st == null) 0 else 1)
            if (st != null) {
                body.nDouble(st.muBayesian); body.nInt(st.muVotes); body.nInt(st.muRankWeek); body.nInt(st.muRankMonth)
                body.nInt(st.muRankYear); body.nInt(st.muOldRankWeek); body.nInt(st.muOldRankMonth); body.nInt(st.muOldRankYear)
                body.nInt(st.muListReading); body.nInt(st.mdFollows); body.nDouble(st.mdBayesian); body.nInt(st.muLatestChapter)
            }
            body.nLong(s.muSeriesId)
            val d = s.delta
            body.writeByte(if (d == null) 0 else 1)
            if (d != null) {
                body.nDouble(d.pop7d); body.nDouble(d.pop7dPct); body.nDouble(d.pop30d); body.nDouble(d.pop30dPct)
                body.nDouble(d.follows7d); body.nDouble(d.follows7dPct); body.nDouble(d.follows30d); body.nDouble(d.follows30dPct)
                body.nInt(d.muRankMonthChange); body.writeInt(d.historyDays)
            }
        }

        val out = Buffer()
        out.writeInt(MAGIC)
        out.writeInt(FORMAT)
        out.writeInt(catalog.meta.size)
        catalog.meta.forEach { (k, v) -> out.str(k); out.str(v) }
        out.writeInt(words.size)
        words.keys.forEach { out.str(it) }
        out.transferFrom(body)
        return out
    }

    /**
     * Reads a snapshot. Null when it isn't one, has another layout, or (when [expectedBuiltAt] is given)
     * belongs to a different catalogue build; the caller then reads the catalogue and writes a new one.
     */
    fun read(src: Source, expectedBuiltAt: String? = null): LoadedCatalog? {
        if (src.exhausted() || src.readInt() != MAGIC || src.readInt() != FORMAT) return null
        val meta = LinkedHashMap<String, String>()
        repeat(src.readInt()) { meta[src.str()] = src.str() }
        if (expectedBuiltAt != null && meta["built_at"].orEmpty() != expectedBuiltAt) return null
        val words = Array(src.readInt()) { src.str() }

        val n = src.readInt()
        val series = HashMap<Int, CatalogSeries>(n * 2)
        repeat(n) {
            val id = src.readInt()
            val idMal = src.nInt()
            val titles = SeriesTitles(src.nStr(), src.nStr(), src.nStr(), List(src.readInt()) { src.str() })
            val country = src.nWord(words); val format = src.nWord(words); val status = src.nWord(words)
            val chapters = src.nInt(); val startYear = src.nInt()
            val adult = src.readByte().toInt() == 1
            val cover = src.nStr()
            val genres = List(src.readInt()) { words[src.readInt()] }
            val tags = List(src.readInt()) { Tag(words[src.readInt()], src.readInt(), src.readByte().toInt() == 1) }
            val meanScore = src.nInt(); val popularity = src.nInt(); val favourites = src.nInt(); val trending = src.nInt()
            val recs = List(src.readInt()) { CommunityRec(src.readInt(), src.readInt()) }
            val record = SeriesRecord(
                anilistId = id, idMal = idMal, titles = titles, country = country, format = format, status = status,
                chapters = chapters, startYear = startYear, isAdult = adult, coverUrl = cover, genres = genres, tags = tags,
                meanScore = meanScore, popularity = popularity, favourites = favourites, trending = trending, recommendations = recs,
            )
            val stats = if (src.readByte().toInt() == 0) null else SourceStats(
                muBayesian = src.nDouble(), muVotes = src.nInt(), muRankWeek = src.nInt(), muRankMonth = src.nInt(),
                muRankYear = src.nInt(), muOldRankWeek = src.nInt(), muOldRankMonth = src.nInt(), muOldRankYear = src.nInt(),
                muListReading = src.nInt(), mdFollows = src.nInt(), mdBayesian = src.nDouble(), muLatestChapter = src.nInt(),
            )
            val mu = src.nLong()
            val delta = if (src.readByte().toInt() == 0) null else StatsDeltaEntity(
                anilistId = id, pop7d = src.nDouble(), pop7dPct = src.nDouble(), pop30d = src.nDouble(), pop30dPct = src.nDouble(),
                follows7d = src.nDouble(), follows7dPct = src.nDouble(), follows30d = src.nDouble(), follows30dPct = src.nDouble(),
                muRankMonthChange = src.nInt(), historyDays = src.readInt(),
            )
            series[id] = CatalogSeries(record, stats, mu, delta)
        }
        return LoadedCatalog(series, emptyMap(), MdIndex(emptyList<MdLinkEntity>()), meta)
    }

    private fun Sink.str(s: String) { val b = s.encodeToByteArray(); writeInt(b.size); write(b) }
    private fun Source.str(): String = readByteArray(readInt()).decodeToString()
    private fun Sink.nStr(s: String?) { if (s == null) writeInt(-1) else str(s) }
    private fun Source.nStr(): String? { val len = readInt(); return if (len < 0) null else readByteArray(len).decodeToString() }
    private fun Sink.nWord(s: String?, word: (String) -> Int) = writeInt(if (s == null) -1 else word(s))
    private fun Source.nWord(words: Array<String>): String? = readInt().let { if (it < 0) null else words[it] }
    private fun Sink.nInt(v: Int?) { if (v == null) writeByte(0) else { writeByte(1); writeInt(v) } }
    private fun Source.nInt(): Int? = if (readByte().toInt() == 0) null else readInt()
    private fun Sink.nLong(v: Long?) { if (v == null) writeByte(0) else { writeByte(1); writeLong(v) } }
    private fun Source.nLong(): Long? = if (readByte().toInt() == 0) null else readLong()
    private fun Sink.nDouble(v: Double?) { if (v == null) writeByte(0) else { writeByte(1); writeLong(v.toRawBits()) } }
    private fun Source.nDouble(): Double? = if (readByte().toInt() == 0) null else Double.fromBits(readLong())
}
