package com.manhwarec.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.data.GenrePick
import com.manhwarec.app.graph
import com.manhwarec.rec.GenreShare
import kotlin.math.roundToInt

private const val SUBTITLE = "Your most-read genres come first"

/** Top 20 within the main genres you pick; the picker lists the genres you read most first. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ByGenreScreen(onOpen: (Int) -> Unit, onImport: () -> Unit) {
    val graph = LocalContext.current.graph
    val snackbar = remember { SnackbarHostState() }
    val filter by graph.prefs.recFilter.collectAsStateWithLifecycle()
    val pick by graph.prefs.genrePick.collectAsStateWithLifecycle()
    val rows by graph.library.rows.collectAsStateWithLifecycle()
    val version by graph.catalog.version.collectAsStateWithLifecycle()
    var genres by remember { mutableStateOf<List<GenreShare>?>(null) }
    var looked by remember { mutableStateOf(false) }
    LaunchedEffect(rows, version) { if (rows != null) { genres = graph.recs.genreOrder(); looked = true } }

    // A genre no longer in the catalogue is simply ignored.
    val known = genres?.map { it.genre }?.toSet()
    val chosen = if (known == null) pick.genres else pick.genres.filter { it in known }.toSet()
    val recFilter = if (chosen.isEmpty()) null else filter.copy(genres = chosen, matchAll = pick.matchAll)

    Scaffold(snackbarHost = { AppSnackbarHost(snackbar) }, contentWindowInsets = WindowInsets.statusBars) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
            // Genres come from the catalogue: without one (or with a damaged one) there's nothing to pick yet.
            if (looked && genres == null) {
                Column {
                    ScreenHeader("By Genre", subtitle = SUBTITLE, bottom = 12.dp)
                    if (graph.catalog.exists) CatalogueBroken() else CatalogueMissing()
                }
                return@Box
            }
            RecList(
                recFilter, snackbar, onOpen, title = "By Genre", layout = RecLayout.ROWS, subtitle = SUBTITLE,
                idleText = "Pick one or more genres above. The ones you read most come first.", onImport = onImport,
                countLine = { r -> "Top ${r.items.size} of ${thousands(r.poolSize)} with " + chosen.joinToString(if (pick.matchAll) " and " else " or ") },
            ) {
                item(key = "genres", span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
                        val g = genres
                        if (g == null) Text("Loading genres…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            g.forEach { share ->
                                val on = share.genre in chosen
                                val pct = (share.share * 100).roundToInt()
                                PillChip(
                                    share.genre, selected = on, extra = if (pct > 0) "$pct%" else null,
                                    onClick = { graph.prefs.setGenrePick(pick.copy(genres = if (on) chosen - share.genre else chosen + share.genre)) },
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SegmentedPills(
                                listOf("Has all of them", "Has any"), selected = if (pick.matchAll) 0 else 1,
                                onSelect = { graph.prefs.setGenrePick(pick.copy(matchAll = it == 0)) },
                                modifier = Modifier.weight(1f),
                            )
                            if (chosen.isNotEmpty()) AppTextButton("Clear", onClick = { graph.prefs.setGenrePick(GenrePick(matchAll = pick.matchAll)) })
                        }
                    }
                }
                item(key = "filters", span = { GridItemSpan(maxLineSpan) }) {
                    RecFilterBar(filter) { status, min -> graph.prefs.setRecFilter(status, min) }
                }
            }
        }
    }
}
