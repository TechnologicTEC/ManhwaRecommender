package com.manhwarec.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.R
import com.manhwarec.app.data.RetryUi
import com.manhwarec.app.graph
import com.manhwarec.model.LibraryStatus
import com.manhwarec.rec.RetryFinder
import com.manhwarec.rec.RetryPick
import com.manhwarec.rec.RetryResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How many Worth another try picks the For You section shows before "See all". */
const val RETRY_SECTION_COUNT = 3

/**
 * A Worth another try pick: cover, title, when you tried it, why it's back, and Start reading again /
 * Not now / ⋯ Don't suggest again. Tap the card for Series Detail.
 */
@Composable
fun RetryCard(
    pick: RetryPick, now: Long, onOpen: () -> Unit, onRead: () -> Unit, onLater: () -> Unit, onNever: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = pick.series
    var menu by remember { mutableStateOf(false) }
    AppCard(modifier.fillMaxWidth(), padding = PaddingValues(12.dp), spacing = 12.dp, onClick = onOpen) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CoverBox(s.record.coverUrl, s.record.displayTitle, Modifier.size(84.dp, 120.dp), RoundedCornerShape(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(s.record.displayTitle, style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp, lineHeight = 22.sp),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(LibraryStatus.TRIED)
                    Text("Tried ${RetryFinder.triedAgo(pick.triedAt, now)}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(Modifier.padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    pick.reasons.forEach {
                        ReasonLine(prettyReason(it), iconSize = 14.dp, color = MaterialTheme.colorScheme.onSurface, maxLines = 2)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // No icon: the label has to fit on one line next to Not now and ⋯ on a 411 dp phone.
            PrimaryButton("Start reading again", onRead, modifier = Modifier.weight(1f), height = 40.dp)
            TonalButton("Not now", onLater)
            Box {
                RoundIconButton(R.drawable.ic_more_vert, "More for ${s.record.displayTitle}", onClick = { menu = true },
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, iconSize = 20.dp)
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Don't suggest again") }, leadingIcon = { AppIcon(R.drawable.ic_hide, null, size = 20.dp) },
                        onClick = { menu = false; onNever() })
                }
            }
        }
    }
}

/**
 * For You's "Worth another try" section, after the top 20: up to [RETRY_SECTION_COUNT] picks and
 * "See all (N)". Adds nothing at all when there are no picks.
 */
fun LazyGridScope.retrySection(
    result: RetryResult?, now: Long, onSeeAll: () -> Unit,
    onOpen: (RetryPick) -> Unit, onRead: (RetryPick) -> Unit, onLater: (RetryPick) -> Unit, onNever: (RetryPick) -> Unit,
) {
    val items = result?.items.orEmpty()
    if (items.isEmpty()) return
    item(key = "retry-head", span = { GridItemSpan(maxLineSpan) }) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Worth another try", Modifier.weight(1f))
                AppTextButton("See all (${items.size})", onSeeAll)
            }
            Text(
                "Series you tried that have a reason for another go", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 12.dp),
            )
        }
    }
    items.take(RETRY_SECTION_COUNT).forEach { p ->
        item(key = "retry-${p.series.anilistId}", span = { GridItemSpan(maxLineSpan) }) {
            RetryCard(
                p, now, onOpen = { onOpen(p) }, onRead = { onRead(p) }, onLater = { onLater(p) }, onNever = { onNever(p) },
                modifier = Modifier.animateItem().padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            )
        }
    }
}

/**
 * What the three actions do, with Undo on each message. [hide] takes a pick off the screen at once,
 * [unhide] puts it back after Undo.
 */
class RetryActions(
    private val scope: CoroutineScope, private val snackbar: SnackbarHostState,
    private val hide: (Int) -> Unit, private val unhide: (Int) -> Unit,
    private val library: com.manhwarec.app.data.LibraryRepository,
) {
    fun read(p: RetryPick) = run(p) {
        val before = library.setStatus(p.seriesKey, LibraryStatus.READING)
        if (undo("\"${p.series.record.displayTitle}\" is back in Reading") && before != null) { library.putBack(before); unhide(p.series.anilistId) }
    }

    fun later(p: RetryPick) = run(p) {
        library.snoozeRetry(p.series.anilistId)
        if (undo("Hidden for 60 days")) { library.undoSnooze(p.series.anilistId); unhide(p.series.anilistId) }
    }

    fun never(p: RetryPick) = run(p) {
        library.neverRetry(p.series.anilistId)
        if (undo("Won't suggest \"${p.series.record.displayTitle}\" again")) { library.allowRetryAgain(p.series.anilistId); unhide(p.series.anilistId) }
    }

    private fun run(p: RetryPick, block: suspend () -> Unit) {
        hide(p.series.anilistId)
        scope.launch { block() }
    }

    private suspend fun undo(message: String) =
        snackbar.showSnackbar(message, actionLabel = "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed
}

/** Works out Worth another try and keeps it current, for the For You section and the full screen. */
@Composable
fun rememberRetry(again: Int = 0): Pair<RetryUi?, Boolean> {
    val graph = LocalContext.current.graph
    val rows by graph.library.rows.collectAsStateWithLifecycle()
    val excluded by graph.library.excluded.collectAsStateWithLifecycle()
    val version by graph.catalog.version.collectAsStateWithLifecycle()
    val weights by graph.weights.current.collectAsStateWithLifecycle()
    val feedback by graph.library.retryFeedback.collectAsStateWithLifecycle()
    var ui by remember { mutableStateOf(graph.recs.cachedRetry()) }
    var busy by remember { mutableStateOf(false) }
    // Checked again each time the screen comes back to the front: a new day can change the list (cheap otherwise).
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumes++ }
    LaunchedEffect(rows, excluded, version, weights, feedback, again, resumes) {
        if (rows == null || excluded == null) return@LaunchedEffect
        busy = true
        try { ui = graph.recs.retry() } finally { busy = false }
    }
    return ui to busy
}

/** The full Worth another try list, opened from For You's section and the Library's Tried filter. */
@Composable
fun RetryScreen(onBack: () -> Unit, onOpen: (Int) -> Unit) {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var hidden by remember { mutableStateOf(setOf<Int>()) }
    val actions = remember { RetryActions(scope, snackbar, { hidden = hidden + it }, { hidden = hidden - it }, graph.library) }
    var retryAgain by remember { mutableIntStateOf(0) }
    val (ui, busy) = rememberRetry(retryAgain)
    Scaffold(topBar = { AppTopBar("Worth another try", onBack) }, snackbarHost = { AppSnackbarHost(snackbar) }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "progress") {
                Box(Modifier.fillMaxWidth().padding(bottom = 4.dp).height(4.dp)) {
                    if (busy && ui != null) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            when (ui) {
                null -> item { Text("Looking through your Tried series…", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant) }
                is RetryUi.NoCatalogue -> item { CatalogueMissing() }
                is RetryUi.Broken -> item { CatalogueBroken() }
                is RetryUi.Failed -> item {
                    StatusPanel("Couldn't work this out", ui.message, action = "Try again", onAction = { retryAgain++ })
                }
                is RetryUi.Ready -> {
                    val shown = ui.result.items.filter { it.series.anilistId !in hidden }
                    item(key = "intro") {
                        Text(
                            "Series you marked Tried that now have a good reason for another go: highly rated, rising, very close " +
                                "to a favourite, or lots of new chapters.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        )
                    }
                    if (shown.isEmpty()) item(key = "empty") { RetryEmpty(ui.result) }
                    items(shown, key = { it.series.anilistId }) { p ->
                        RetryCard(
                            p, ui.now, onOpen = { onOpen(p.series.anilistId) }, onRead = { actions.read(p) },
                            onLater = { actions.later(p) }, onNever = { actions.never(p) },
                            modifier = Modifier.animateItem().padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RetryEmpty(result: RetryResult) {
    StatusPanel(
        "Nothing to bring back right now",
        "A series you marked Tried shows up here when it gets highly rated, starts rising, gains lots of chapters, or is very " +
            "close to a favourite. Something has to change first, or 3 months pass." +
            when {
                result.coolingOff == 1 -> " One of your Tried series has a reason already: it comes back once 3 months have passed since you tried it."
                result.coolingOff > 1 -> " ${result.coolingOff} of your Tried series have a reason already: they come back once 3 months have passed since you tried them."
                else -> ""
            } +
            when {
                result.hidden == 1 -> " One is hidden by Not now or Don't suggest again."
                result.hidden > 1 -> " ${result.hidden} are hidden by Not now or Don't suggest again."
                else -> ""
            },
    )
}

/** Settings → Hidden from Worth another try: each with Show again. */
@Composable
fun RetryHiddenScreen(onBack: () -> Unit) {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    val version by graph.catalog.version.collectAsStateWithLifecycle()
    val never by graph.library.retryNever.collectAsStateWithLifecycle()
    val rows by graph.library.rows.collectAsStateWithLifecycle()
    var titles by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    LaunchedEffect(never, version, rows) {
        // Your library's titles first (they're there even when the catalogue isn't), then the catalogue's.
        val mine = rows.orEmpty().mapNotNull { r -> r.entry.anilistId?.let { it to r.title } }.toMap()
        titles = graph.recs.titles(never.filter { it !in mine }) + mine
    }
    ListPage(
        "Hidden from Worth another try", onBack,
        intro = "Series you said not to suggest again in Worth another try. Your library isn't changed. Show one again and it can come back " +
            "there whenever it's Tried and has a good reason.",
        empty = "Nothing hidden. \"Don't suggest again\" on Worth another try puts a series here.",
        items = never, key = { it }, label = { titles[it] ?: "AniList #$it" },
        action = "Show again", onAction = { id -> scope.launch { graph.library.allowRetryAgain(id) } },
    )
}
