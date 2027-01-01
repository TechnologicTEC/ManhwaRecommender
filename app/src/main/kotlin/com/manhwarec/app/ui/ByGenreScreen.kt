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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import com.manhwarec.app.R
import com.manhwarec.app.data.GenrePick
import com.manhwarec.rec.yearsText
import com.manhwarec.app.graph
import com.manhwarec.rec.GenreShare
import kotlin.math.roundToInt

private const val SUBTITLE = "Your most-read genres come first"

/** Top 20 within the main genres and the years you pick; the picker lists the genres you read most first. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ByGenreScreen(onOpen: (Int) -> Unit, onImport: () -> Unit) {
    val graph = LocalContext.current.graph
    val snackbar = remember { SnackbarHostState() }
    val filter by graph.prefs.recFilter.collectAsStateWithLifecycle()
    val kind by graph.prefs.kind.collectAsStateWithLifecycle()
    val picks by graph.prefs.genrePicks.collectAsStateWithLifecycle()
    val pick = picks[kind] ?: GenrePick()
    val setPick = { p: GenrePick -> graph.prefs.setGenrePick(kind, p) }
    val rows by graph.library.rows.collectAsStateWithLifecycle()
    val version by graph.catalog.version.collectAsStateWithLifecycle()
    // Remembered per kind, so switching never shows the other kind's genres for a moment.
    var genres by remember(kind) { mutableStateOf<List<GenreShare>?>(null) }
    var yearRange by remember(kind) { mutableStateOf<IntRange?>(null) }
    var looked by remember(kind) { mutableStateOf(false) }
    LaunchedEffect(rows, version, kind) {
        if (rows != null) { genres = graph.recs.genreOrder(kind); yearRange = graph.recs.yearRange(kind); looked = true }
    }

    // A genre no longer in the catalogue is simply ignored.
    val known = genres?.map { it.genre }?.toSet()
    val chosen = if (known == null) pick.genres else pick.genres.filter { it in known }.toSet()
    // A list needs a genre or a year. The years only ever apply here: For You never sees them.
    val recFilter = if (chosen.isEmpty() && !pick.hasYears) null
        else filter.copy(genres = chosen, matchAll = pick.matchAll, fromYear = pick.fromYear, toYear = pick.toYear)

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
                recFilter, snackbar, onOpen, title = "By Genre", layout = RecLayout.ROWS, kind = kind, subtitle = SUBTITLE,
                idleText = "Pick a genre or a year above. The genres you read most come first.", onImport = onImport,
                countLine = { r -> genreCountLine(r.items.size, r.poolSize, chosen, pick.matchAll, pick.fromYear, pick.toYear) },
            ) {
                item(key = "kind", span = { GridItemSpan(maxLineSpan) }) { KindSwitch(kind, graph.prefs::setKind) }
                item(key = "genres", span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
                        val g = genres
                        if (g == null) Text("Loading genres…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else if (g.isEmpty()) Text("No genres yet for ${kind.plural}.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            g.forEach { share ->
                                val on = share.genre in chosen
                                val pct = (share.share * 100).roundToInt()
                                PillChip(
                                    share.genre, selected = on, extra = if (pct > 0) "$pct%" else null,
                                    onClick = { setPick(pick.copy(genres = if (on) chosen - share.genre else chosen + share.genre)) },
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SegmentedPills(
                                listOf("Has all of them", "Has any"), selected = if (pick.matchAll) 0 else 1,
                                onSelect = { setPick(pick.copy(matchAll = it == 0)) },
                                modifier = Modifier.weight(1f),
                            )
                            if (chosen.isNotEmpty()) AppTextButton("Clear", onClick = { setPick(pick.copy(genres = emptySet())) })
                        }
                    }
                }
                item(key = "years", span = { GridItemSpan(maxLineSpan) }) {
                    YearRow(pick.fromYear, pick.toYear, yearRange) { from, to -> setPick(pick.copy(fromYear = from, toYear = to)) }
                }
                item(key = "filters", span = { GridItemSpan(maxLineSpan) }) {
                    RecFilterBar(filter) { status, min -> graph.prefs.setRecFilter(status, min) }
                }
            }
        }
    }
}

/** "Top 20 of 340 with Action and Fantasy, 2019–2023" / "Top 20 of 1,204 since 2020". */
fun genreCountLine(shown: Int, pool: Int, genres: Set<String>, matchAll: Boolean, fromYear: Int?, toYear: Int?): String {
    val years = yearsText(fromYear, toYear)?.let { if (fromYear != null && toYear != null) "from $it" else it }
    val withGenres = genres.takeIf { it.isNotEmpty() }?.let { "with " + it.joinToString(if (matchAll) " and " else " or ") }
    return "Top $shown of ${thousands(pool)} " + listOfNotNull(withGenres, years).joinToString(", ")
}

/**
 * Picking one end later (or earlier) than the other moves the other end along, so the range is never
 * empty by mistake: From 2022 with To 2019 becomes 2022–2022.
 */
fun yearsAfterPick(from: Int?, to: Int?, changedFrom: Boolean): Pair<Int?, Int?> =
    if (from != null && to != null && from > to) { if (changedFrom) from to from else to to to } else from to to

/** "First came out: From [Any ▾] To [Any ▾]". Either end can stay open. */
@Composable
internal fun YearRow(from: Int?, to: Int?, range: IntRange?, onChange: (Int?, Int?) -> Unit) {
    // Newest first: recent years are what's usually wanted. A saved year outside the catalogue's range stays pickable.
    val years = remember(range, from, to) {
        val all = sortedSetOf<Int>()
        range?.let { all.addAll(it) }
        from?.let(all::add); to?.let(all::add)
        all.descendingSet().toList()
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("First came out", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        YearChip("From", from, years) { y -> yearsAfterPick(y, to, changedFrom = true).let { onChange(it.first, it.second) } }
        YearChip("To", to, years) { y -> yearsAfterPick(from, y, changedFrom = false).let { onChange(it.first, it.second) } }
        if (from != null || to != null) AppTextButton("Any year", onClick = { onChange(null, null) })
    }
}

@Composable
private fun YearChip(label: String, year: Int?, years: List<Int>, onPick: (Int?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // The list is long (manga goes back decades): open it at the chosen year, not always at the newest.
    val scroll = rememberScrollState()
    val rowHeight = with(LocalDensity.current) { 48.dp.roundToPx() }
    LaunchedEffect(open) {
        val at = years.indexOf(year)
        if (open && at > 2) scroll.scrollTo((at - 2) * rowHeight)
    }
    Box {
        PillChip(
            "$label: ${year ?: "Any"}", selected = year != null, onClick = { open = true }, showCheck = false,
            trailingIcon = R.drawable.ic_expand,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 360.dp), scrollState = scroll) {
            DropdownMenuItem(text = { Text("Any") }, onClick = { open = false; onPick(null) })
            years.forEach { y ->
                DropdownMenuItem(
                    text = { Text(y.toString()) }, onClick = { open = false; onPick(y) },
                    trailingIcon = if (y == year) ({ AppIcon(R.drawable.ic_check, null, size = 18.dp) }) else null,
                )
            }
        }
    }
}
