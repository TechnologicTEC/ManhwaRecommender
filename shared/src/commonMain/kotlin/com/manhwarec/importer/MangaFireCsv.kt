package com.manhwarec.importer

import com.github.doyaaaaaken.kotlincsv.dsl.csvReader
import kotlinx.serialization.Serializable

/** One row of a MangaFire export, as written (no interpretation yet). */
@Serializable
data class CsvRow(
    val line: Int,
    val title: String,
    val chapters: Int,
    val folder: String,
    val malUrl: String,
    val alUrl: String,
    val muUrl: String,
)

class CsvFormatException(message: String) : Exception(message)

val MANGAFIRE_COLUMNS = listOf("title", "chapter", "folder", "url_mal", "url_al", "url_mu")

/** Parses a MangaFire CSV export. Throws [CsvFormatException] if expected columns are missing. */
fun parseMangaFireCsv(text: String): List<CsvRow> {
    val clean = text.removePrefix("\uFEFF")
    if (clean.isBlank()) throw CsvFormatException("File is empty")
    val rows = csvReader().readAll(clean)
    if (rows.isEmpty()) throw CsvFormatException("File is empty")
    val header = rows.first().map { it.trim().removePrefix("\uFEFF") }
    val missing = MANGAFIRE_COLUMNS.filter { it !in header }
    if (missing.isNotEmpty()) {
        throw CsvFormatException("Missing column(s): ${missing.joinToString()}; found: ${header.joinToString()}")
    }
    val idx = MANGAFIRE_COLUMNS.associateWith { header.indexOf(it) }
    return rows.drop(1).mapIndexedNotNull { i, cells ->
        if (cells.all { it.isBlank() }) return@mapIndexedNotNull null
        fun cell(name: String) = cells.getOrNull(idx.getValue(name))?.trim().orEmpty()
        CsvRow(
            line = i + 2,
            title = cell("title"),
            chapters = cell("chapter").toIntOrNull()?.coerceAtLeast(0) ?: 0,
            folder = cell("folder"),
            malUrl = cell("url_mal"),
            alUrl = cell("url_al"),
            muUrl = cell("url_mu"),
        )
    }
}
