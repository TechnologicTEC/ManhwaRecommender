package com.manhwarec.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.graph
import com.manhwarec.rec.SeriesStatusFilter

/** Your top 20 overall: the #1 pick as a big cover card, then a 2-column grid, each with why. */
@Composable
fun ForYouScreen(onOpen: (Int) -> Unit, onImport: () -> Unit) {
    val graph = LocalContext.current.graph
    val snackbar = remember { SnackbarHostState() }
    val filter by graph.prefs.recFilter.collectAsStateWithLifecycle()
    val setFilter = { status: SeriesStatusFilter?, min: Int? -> graph.prefs.setRecFilter(status, min) }
    Scaffold(snackbarHost = { AppSnackbarHost(snackbar) }, contentWindowInsets = WindowInsets.statusBars) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
            RecList(
                filter, snackbar, onOpen, title = "For You", layout = RecLayout.HERO_GRID, onImport = onImport,
                headerActions = { FilterMenuButton(filter, setFilter) },
            ) {
                item(key = "filters", span = { GridItemSpan(maxLineSpan) }) { RecFilterBar(filter, setFilter) }
            }
        }
    }
}
