package com.manhwarec.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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

/** Top 20 within the main genres you pick; the picker lists the genres you read most first. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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

    Scaffold(topBar = { TopAppBar(title = { Text("By Genre") }) }, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Box(Modifier.padding(padding)) {
            // Genres come from the catalogue: without one (or with a damaged one) there's nothing to pick yet.
            if (looked && genres == null) {
                Column {
                    if (graph.catalog.exists) CatalogueBroken() else CatalogueMissing()
                }
                return@Box
            }
            RecList(recFilter, snackbar, onOpen, idleText = "Pick one or more genres above. The ones you read most come first.", onImport = onImport) {
                item(key = "genres") {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        val g = genres
                        if (g == null) Text("Loading genres…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            g.forEach { share ->
                                val on = share.genre in chosen
                                FilterChip(
                                    selected = on,
                                    onClick = { graph.prefs.setGenrePick(pick.copy(genres = if (on) chosen - share.genre else chosen + share.genre)) },
                                    label = { Text(share.genre) },
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                                listOf(true to "Has all of them", false to "Has any of them").forEachIndexed { i, (all, label) ->
                                    SegmentedButton(
                                        selected = pick.matchAll == all,
                                        onClick = { graph.prefs.setGenrePick(pick.copy(matchAll = all)) },
                                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                                    ) { Text(label) }
                                }
                            }
                            if (chosen.isNotEmpty()) TextButton(onClick = { graph.prefs.setGenrePick(GenrePick(matchAll = pick.matchAll)) }) { Text("Clear") }
                        }
                    }
                }
                item(key = "filters") { RecFilterBar(filter) { status, min -> graph.prefs.setRecFilter(status, min) } }
            }
        }
    }
}
