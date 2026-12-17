package com.manhwarec.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.data.CatalogInfo
import com.manhwarec.app.data.RecStage
import com.manhwarec.app.data.RecUi
import com.manhwarec.app.graph
import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.library.AddOutcome
import com.manhwarec.model.LibraryStatus
import com.manhwarec.rec.RecFilter
import com.manhwarec.rec.Recommendation
import com.manhwarec.rec.SeriesStatusFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val statusWords = mapOf("RELEASING" to "ongoing", "FINISHED" to "completed", "HIATUS" to "on hiatus", "CANCELLED" to "cancelled")

/** "2019 · ongoing · ~120 ch · Action, Fantasy". A "~" count is MangaUpdates' latest chapter (AniList has none for ongoing series). */
fun CatalogSeries.infoLine(withGenres: Boolean = true): String {
    val r = record
    val chapters = r.chapters?.let { "$it ch" } ?: stats?.muLatestChapter?.let { "~$it ch" }
    return listOfNotNull(
        r.startYear?.toString(), statusWords[r.status], chapters, if (withGenres) r.genres.take(3).joinToString(", ").ifEmpty { null } else null,
    ).joinToString(" · ")
}

private val minChapterChoices = listOf(null, 30, 50, 100, 200)

/** Ongoing / completed and minimum chapters, shared by For You and By Genre. */
@Composable
fun RecFilterBar(filter: RecFilter, onChange: (SeriesStatusFilter?, Int?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = filter.status == SeriesStatusFilter.ONGOING,
            onClick = { onChange(if (filter.status == SeriesStatusFilter.ONGOING) null else SeriesStatusFilter.ONGOING, filter.minChapters) },
            label = { Text("Ongoing") },
        )
        FilterChip(
            selected = filter.status == SeriesStatusFilter.COMPLETED,
            onClick = { onChange(if (filter.status == SeriesStatusFilter.COMPLETED) null else SeriesStatusFilter.COMPLETED, filter.minChapters) },
            label = { Text("Completed") },
        )
        Box {
            FilterChip(
                selected = filter.minChapters != null,
                onClick = { open = true },
                label = { Text(filter.minChapters?.let { "$it+ chapters" } ?: "Any length") },
                trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) },
            )
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                minChapterChoices.forEach { n ->
                    DropdownMenuItem(
                        text = { Text(n?.let { "At least $it chapters" } ?: "Any length") },
                        onClick = { open = false; onChange(filter.status, n) },
                    )
                }
            }
        }
    }
}

/**
 * A recommendation list: works out the list off the main thread, shows progress, and handles
 * "Not interested" (with Undo) and "Add to library". Recomputes when the library, the hidden series,
 * the catalogue or [filter] change. A null [filter] shows [idleText] instead (nothing chosen yet).
 */
@Composable
fun RecList(
    filter: RecFilter?,
    snackbar: SnackbarHostState,
    onOpen: (Int) -> Unit,
    idleText: String = "",
    /** Opens the Import tab (the next step when the library is empty). */
    onImport: () -> Unit = {},
    header: LazyListScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val rows by graph.library.rows.collectAsStateWithLifecycle()
    val excluded by graph.library.excluded.collectAsStateWithLifecycle()
    val version by graph.catalog.version.collectAsStateWithLifecycle()
    val stage by graph.recs.stage.collectAsStateWithLifecycle()
    val weights by graph.weights.current.collectAsStateWithLifecycle()
    var ui by remember(filter) { mutableStateOf(filter?.let { graph.recs.cached(it) }) }
    var busy by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    // Hidden at once on tap, before the new list is ready.
    var hidden by remember { mutableStateOf(setOf<Int>()) }
    var adding by remember { mutableStateOf<Recommendation?>(null) }

    var info by remember { mutableStateOf<CatalogInfo?>(null) }
    LaunchedEffect(version) { info = graph.catalog.info() }

    LaunchedEffect(filter, rows, excluded, version, weights, retry) {
        if (filter == null || rows == null || excluded == null) return@LaunchedEffect
        busy = true
        try {
            ui = graph.recs.recommend(filter)
            hidden = emptySet()
        } finally { busy = false }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "notice") { CatalogueNotice(info) }
        header()
        item(key = "progress") {
            Box(Modifier.fillMaxWidth().height(4.dp)) {
                if (busy && ui != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        val current = ui
        when {
            filter == null -> item(key = "idle") { Message(idleText) }
            current == null -> item(key = "loading") { LoadingSteps(stage) }
            current is RecUi.NoCatalogue -> item(key = "nocat") { CatalogueMissing() }
            current is RecUi.Broken -> item(key = "broken") { CatalogueBroken() }
            current is RecUi.Failed -> item(key = "failed") {
                StatusPanel(
                    "Couldn't work out recommendations", current.message, action = "Try again", onAction = { retry++ },
                    note = "If this keeps happening, Settings → Refresh data now replaces the catalogue.",
                )
            }
            current is RecUi.Ready -> {
                val r = current.result
                val shown = r.items.filter { it.series.anilistId !in hidden }
                if (current.libraryEmpty && shown.isNotEmpty()) item(key = "nolib") {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Your library is empty", style = MaterialTheme.typography.titleSmall)
                            Text("So these are simply popular, well-rated series. Import your MangaFire export for picks based on what you read.",
                                style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = onImport, modifier = Modifier.padding(top = 8.dp)) { Text("Import MangaFire export") }
                        }
                    }
                }
                if (shown.isEmpty()) item(key = "empty") { NoMatches(filter) } else item(key = "count") {
                    Text(
                        "Top ${r.items.size} of ${r.poolSize} Korean series you haven't read" +
                            if (r.skippedUnknownChapters > 0) " (${r.skippedUnknownChapters} left out: chapter count unknown)" else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                itemsIndexed(shown, key = { _, it -> it.series.anilistId }) { i, rec ->
                    RecCard(
                        rank = i + 1, rec = rec,
                        onOpen = { onOpen(rec.series.anilistId) },
                        onAdd = { adding = rec },
                        onNotInterested = {
                            val id = rec.series.anilistId
                            hidden = hidden + id
                            scope.launch {
                                graph.library.notInterested(id)
                                val answer = snackbar.showSnackbar(
                                    "Hidden \"${rec.series.record.displayTitle}\"", actionLabel = "Undo", duration = SnackbarDuration.Short,
                                )
                                if (answer == SnackbarResult.ActionPerformed) { hidden = hidden - id; graph.library.allowAgain(id) }
                            }
                        },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }

    adding?.let { rec ->
        AddFromRecDialog(rec.series, snackbar, scope, onDone = { adding = null }, onAdding = { hidden = hidden + rec.series.anilistId })
    }
}

/**
 * Asks for a status, then adds the series to the library (it leaves the lists straight away).
 * [scope] must belong to the screen, not the dialog: closing the dialog would cancel the save.
 */
@Composable
fun AddFromRecDialog(
    series: CatalogSeries, snackbar: SnackbarHostState, scope: CoroutineScope, onDone: () -> Unit, onAdding: () -> Unit = {},
) {
    val graph = LocalContext.current.graph
    StatusDialog(title = series.record.displayTitle, initial = LibraryStatus.PLAN_TO_READ, onDismiss = onDone) { status ->
        onDone()
        onAdding()
        scope.launch {
            // Lists hold shortened records; store the complete one (synopsis, every title) in the library.
            val record = graph.recs.fullRecord(series.anilistId) ?: series.record
            val outcome = graph.library.addFromRecommendation(record, series.muSeriesId, status)
            snackbar.showSnackbar(when (outcome) {
                is AddOutcome.Added -> "Added \"${series.record.displayTitle}\" as ${status.label}"
                is AddOutcome.AlreadyInLibrary -> "Already in your library"
            })
        }
    }
}

/** The first list's progress: which of the three steps is running. */
@Composable
private fun LoadingSteps(stage: RecStage?) {
    Column(Modifier.fillMaxWidth().padding(top = 48.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (stage == null) CircularProgressIndicator()
        else LinearProgressIndicator(
            progress = { (stage.step - 0.5f) / RecStage.STEPS },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            if (stage == null) "Finding series for you…" else "${stage.text}… (step ${stage.step} of ${RecStage.STEPS})",
            textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** No series left for this filter: offer the one change most likely to bring some back. */
@Composable
private fun NoMatches(filter: RecFilter) {
    val graph = LocalContext.current.graph
    val pick by graph.prefs.genrePick.collectAsStateWithLifecycle()
    when {
        filter.status != null || filter.minChapters != null -> StatusPanel(
            "Nothing matches these filters",
            "No series you haven't read is " + listOfNotNull(
                filter.status?.let { if (it == SeriesStatusFilter.ONGOING) "ongoing" else "completed" },
                filter.minChapters?.let { "at least $it chapters long" },
            ).joinToString(" and ") + (if (filter.genres.isNotEmpty()) " in these genres." else "."),
            action = "Clear filters", onAction = { graph.prefs.setRecFilter(null, null) },
        )
        filter.genres.size > 1 && filter.matchAll -> StatusPanel(
            "No series has all of these genres",
            "Among series you haven't read, none is ${filter.genres.joinToString(" + ")}.",
            action = "Show series with any of them", onAction = { graph.prefs.setGenrePick(pick.copy(matchAll = false)) },
        )
        else -> StatusPanel(
            "Nothing left to recommend here",
            "You've read, removed or hidden every series that fits. Series you marked \"Not interested\" can be shown again in Settings.",
        )
    }
}

@Composable
private fun Message(text: String) {
    Text(text, Modifier.padding(horizontal = 24.dp, vertical = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun RecCard(rank: Int, rec: Recommendation, onOpen: () -> Unit, onAdd: () -> Unit, onNotInterested: () -> Unit, modifier: Modifier = Modifier) {
    val s = rec.series
    Card(onClick = onOpen, modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row {
                Cover(s.record.coverUrl, s.record.displayTitle, width = 64.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("$rank. ${s.record.displayTitle}", style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(s.infoLine(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    rec.reasons.forEach { reason ->
                        Text("• ${reason.replace(" -> ", " → ")}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onNotInterested) { Text("Not interested") }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = onAdd) { Text("Add to library") }
            }
        }
    }
}
