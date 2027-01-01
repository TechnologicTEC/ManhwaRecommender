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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.data.RetryUi
import com.manhwarec.app.graph
import com.manhwarec.model.SeriesKind
import com.manhwarec.rec.SeriesStatusFilter

/** Your top 20 overall: the #1 pick as a big cover card, then a 2-column grid, each with why. */
@Composable
fun ForYouScreen(onOpen: (Int) -> Unit, onImport: () -> Unit, onRetry: () -> Unit = {}) {
    val graph = LocalContext.current.graph
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var retryHidden by remember { mutableStateOf(setOf<Int>()) }
    val actions = remember { RetryActions(scope, snackbar, { retryHidden = retryHidden + it }, { retryHidden = retryHidden - it }, graph.library) }
    val (retry, _) = rememberRetry()
    val ready = retry as? RetryUi.Ready
    val filter by graph.prefs.recFilter.collectAsStateWithLifecycle()
    val setFilter = { status: SeriesStatusFilter?, min: Int? -> graph.prefs.setRecFilter(status, min) }
    val kind by graph.prefs.kind.collectAsStateWithLifecycle()
    Scaffold(snackbarHost = { AppSnackbarHost(snackbar) }, contentWindowInsets = WindowInsets.statusBars) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
            RecList(
                filter, snackbar, onOpen, title = "For You", layout = RecLayout.HERO_GRID, kind = kind, onImport = onImport,
                headerActions = { FilterMenuButton(filter, setFilter) },
                footer = {
                    // Worth another try is about manhwa; it stays off the manga list.
                    if (kind == SeriesKind.MANHWA) retrySection(
                        ready?.result?.let { r -> r.copy(items = r.items.filter { it.series.anilistId !in retryHidden }) }, ready?.now ?: 0L,
                        onSeeAll = onRetry, onOpen = { onOpen(it.series.anilistId) }, onRead = actions::read,
                        onLater = actions::later, onNever = actions::never,
                    )
                },
                header = {
                    item(key = "kind", span = { GridItemSpan(maxLineSpan) }) { KindSwitch(kind, graph.prefs::setKind) }
                    item(key = "filters", span = { GridItemSpan(maxLineSpan) }) { RecFilterBar(filter, setFilter) }
                },
            )
        }
    }
}
