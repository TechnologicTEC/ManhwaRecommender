package com.manhwarec.app.data

import com.manhwarec.app.AppGraph
import com.manhwarec.catalog.MdIndex
import com.manhwarec.db.MdLinkEntity
import com.manhwarec.importer.CsvFormatException
import com.manhwarec.importer.parseMangaFireCsv
import com.manhwarec.library.ImportReport
import com.manhwarec.library.ImportService
import com.manhwarec.library.manualChoices
import com.manhwarec.matching.TitleIndex
import com.manhwarec.model.SeriesKey
import com.manhwarec.resolve.IdResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.security.MessageDigest

sealed interface ImportState {
    data object Idle : ImportState
    data class Running(val fileName: String, val log: List<String>) : ImportState
    data class Done(val fileName: String, val report: ImportReport) : ImportState
    data class Failed(val fileName: String, val message: String, val offline: Boolean = false) : ImportState
}

/** Runs a MangaFire CSV import in the background (it keeps going if you switch screens). */
class ImportManager(private val graph: AppGraph) {
    private val _state = MutableStateFlow<ImportState>(ImportState.Idle)
    val state: StateFlow<ImportState> = _state

    fun start(fileName: String, text: String) {
        if (_state.value is ImportState.Running) return
        _state.value = ImportState.Running(fileName, listOf("Reading $fileName..."))
        graph.appScope.launch {
            _state.value = try {
                ImportState.Done(fileName, run(fileName, text))
            } catch (e: CancellationException) { throw e } catch (e: CsvFormatException) {
                ImportState.Failed(fileName, "This doesn't look like a MangaFire export: ${e.message}")
            } catch (e: Exception) {
                if (isNetworkProblem(e)) ImportState.Failed(fileName,
                    "No internet connection. Import looks every series up on AniList and MangaUpdates, so it needs one. " +
                        "Nothing was changed; connect and choose the file again.", offline = true)
                else ImportState.Failed(fileName, "Import stopped: ${e.message ?: e}. Nothing is lost; you can run it again.")
            }
            graph.library.refresh()
        }
    }

    fun dismiss() { if (_state.value !is ImportState.Running) _state.value = ImportState.Idle }

    private fun log(line: String) {
        val s = _state.value as? ImportState.Running ?: return
        _state.value = s.copy(log = (s.log + line).takeLast(6))
    }

    private suspend fun run(fileName: String, text: String): ImportReport {
        val rows = parseMangaFireCsv(text)
        log("${rows.size} rows. Looking the series up (MangaUpdates allows about one request a second, so this can take a few minutes)...")
        val db = graph.userDb
        val libTitles = db.library().allTitles().groupBy({ it.seriesKey }, { it.title })
        val fromCatalogue = graph.catalog.read { c ->
            val dao = c.catalog()
            val titles = dao.titles().groupBy({ it.anilistId }, { it.title })
            val index = dao.heads().associate { h -> SeriesKey.anilist(h.anilistId) to listOf(h.displayTitle) + titles[h.anilistId].orEmpty() }
            Triple(index, dao.mdLinks(), dao.comicCountries().associate { it.anilistId to it.country })
        }
        val catalogueTitles = fromCatalogue?.first.orEmpty().mapValues { (k, v) -> v + libTitles[k].orEmpty() }
        val links = fromCatalogue?.second?.takeIf { it.isNotEmpty() } ?: run {
            log("No catalogue yet; fetching MangaDex cross-links to check IDs...")
            graph.mangaDex.crawl("ko") { n, _ -> if (n % 2000 == 0) log("  $n MangaDex entries") }
                .map { MdLinkEntity(it.uuid, it.anilistId, it.malId, it.muSeriesId, it.title) }
        }
        val resolver = IdResolver(
            graph.anilist, { graph.mangaUpdates.series(it) }, MdIndex(links), TitleIndex(libTitles + catalogueTitles),
            db.manualChoices(), log = ::log, muSearch = { graph.mangaUpdates.search(it) },
            countries = fromCatalogue?.third.orEmpty(), inLibrary = libTitles.keys.mapNotNull(SeriesKey::anilistIdOf).toSet(),
        )
        return ImportService(db, ::log).import(rows, fileName, sha256(text), resolver)
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
