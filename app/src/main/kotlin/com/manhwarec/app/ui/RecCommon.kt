package com.manhwarec.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.R
import com.manhwarec.app.data.CatalogInfo
import com.manhwarec.app.data.CatalogScheduler
import com.manhwarec.app.data.GenrePick
import com.manhwarec.app.data.RecStage
import com.manhwarec.app.data.RecUi
import com.manhwarec.app.graph
import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.library.AddOutcome
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesKind
import com.manhwarec.rec.RecFilter
import com.manhwarec.rec.RecResult
import com.manhwarec.rec.Recommendation
import com.manhwarec.rec.SeriesStatusFilter
import com.manhwarec.rec.yearsText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.Locale

private val statusWords = mapOf("RELEASING" to "ongoing", "FINISHED" to "completed", "HIATUS" to "on hiatus", "CANCELLED" to "cancelled")

/** "2019 · ongoing · ~120 ch · Action, Fantasy". A "~" count is MangaUpdates' latest chapter (AniList has none for ongoing series). */
fun CatalogSeries.infoLine(withGenres: Boolean = true): String {
    val r = record
    val chapters = r.chapters?.let { "$it ch" } ?: stats?.muLatestChapter?.let { "~$it ch" }
    return listOfNotNull(
        r.startYear?.toString(), statusWords[r.status], chapters, if (withGenres) r.genres.take(3).joinToString(", ").ifEmpty { null } else null,
    ).joinToString(" · ")
}

/** The hero's info line: "Action · Fantasy · 2021 · ongoing · ~142 ch". */
private fun CatalogSeries.heroLine(): String =
    (record.genres.take(2) + infoLine(withGenres = false).ifEmpty { null }).filterNotNull().joinToString(" · ")

/** "4,812". */
fun thousands(n: Int): String = String.format(Locale.getDefault(), "%,d", n)

private val minChapterChoices = listOf(null, 30, 50, 100, 200)

/** " (3 left out: chapter count unknown; 12 left out: year unknown)", or nothing. */
fun RecResult.leftOutNote(): String = listOfNotNull(
    skippedUnknownChapters.takeIf { it > 0 }?.let { "$it left out: chapter count unknown" },
    skippedUnknownYear.takeIf { it > 0 }?.let { "$it left out: year unknown" },
).joinToString("; ").let { if (it.isEmpty()) "" else " ($it)" }

/** Manhwa | Manga, manhwa first. Shared by For You and By Genre; the app always opens on manhwa. */
@Composable
fun KindSwitch(kind: SeriesKind, onSelect: (SeriesKind) -> Unit, modifier: Modifier = Modifier) {
    SegmentedPills(
        SeriesKind.entries.map { it.label }, selected = kind.ordinal, onSelect = { onSelect(SeriesKind.entries[it]) },
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

/** Ongoing / completed and minimum chapters, shared by For You and By Genre. */
@Composable
fun RecFilterBar(filter: RecFilter, onChange: (SeriesStatusFilter?, Int?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        PillChip(
            "Ongoing", selected = filter.status == SeriesStatusFilter.ONGOING,
            onClick = { onChange(if (filter.status == SeriesStatusFilter.ONGOING) null else SeriesStatusFilter.ONGOING, filter.minChapters) },
        )
        PillChip(
            "Completed", selected = filter.status == SeriesStatusFilter.COMPLETED,
            onClick = { onChange(if (filter.status == SeriesStatusFilter.COMPLETED) null else SeriesStatusFilter.COMPLETED, filter.minChapters) },
        )
        Box {
            PillChip(
                filter.minChapters?.let { "$it+ chapters" } ?: "Any length", selected = filter.minChapters != null,
                onClick = { open = true }, trailingIcon = R.drawable.ic_expand,
            )
            LengthMenu(open, onDismiss = { open = false }) { onChange(filter.status, it) }
        }
    }
}

@Composable
private fun LengthMenu(open: Boolean, onDismiss: () -> Unit, onPick: (Int?) -> Unit) {
    DropdownMenu(expanded = open, onDismissRequest = onDismiss) {
        minChapterChoices.forEach { n ->
            DropdownMenuItem(text = { Text(n?.let { "At least $it chapters" } ?: "Any length") }, onClick = { onDismiss(); onPick(n) })
        }
    }
}

/**
 * The For You header's tune button: the same filters as the chips, in one menu, for when the chips
 * have scrolled away.
 */
@Composable
fun FilterMenuButton(filter: RecFilter, onChange: (SeriesStatusFilter?, Int?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        RoundIconButton(R.drawable.ic_tune, "Filters", onClick = { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            fun tick(on: Boolean): @Composable (() -> Unit)? = if (on) ({ AppIcon(R.drawable.ic_check, null, size = 18.dp) }) else null
            DropdownMenuItem(text = { Text("Any status") }, trailingIcon = tick(filter.status == null),
                onClick = { open = false; onChange(null, filter.minChapters) })
            DropdownMenuItem(text = { Text("Ongoing only") }, trailingIcon = tick(filter.status == SeriesStatusFilter.ONGOING),
                onClick = { open = false; onChange(SeriesStatusFilter.ONGOING, filter.minChapters) })
            DropdownMenuItem(text = { Text("Completed only") }, trailingIcon = tick(filter.status == SeriesStatusFilter.COMPLETED),
                onClick = { open = false; onChange(SeriesStatusFilter.COMPLETED, filter.minChapters) })
            HorizontalDivider()
            minChapterChoices.forEach { n ->
                DropdownMenuItem(text = { Text(n?.let { "At least $it chapters" } ?: "Any length") }, trailingIcon = tick(filter.minChapters == n),
                    onClick = { open = false; onChange(filter.status, n) })
            }
        }
    }
}

/** How a recommendation list is laid out: For You's hero and 2-column cover grid, or By Genre's rows. */
enum class RecLayout { HERO_GRID, ROWS }

/**
 * A recommendation list: works out the list off the main thread, shows progress, and handles
 * "Not interested" (with Undo) and "Add to library". Recomputes when the library, the hidden series,
 * the catalogue or [filter] change. A null [filter] shows [idleText] instead (nothing chosen yet).
 *
 * The screen's title scrolls with the list. [subtitle] is fixed, or null to show the "Top 20 of …"
 * count there (For You); otherwise the count sits after [header] ([countLine] words it).
 */
@Composable
fun RecList(
    filter: RecFilter?,
    snackbar: SnackbarHostState,
    onOpen: (Int) -> Unit,
    title: String,
    layout: RecLayout,
    /** Manhwa or manga: the two are separate lists, never mixed. */
    kind: SeriesKind = SeriesKind.MANHWA,
    subtitle: String? = null,
    idleText: String = "",
    /** Opens Import (the next step when the library is empty). */
    onImport: () -> Unit = {},
    countLine: (RecResult) -> String = { r -> "Top ${r.items.size} of ${thousands(r.poolSize)}" },
    headerActions: @Composable RowScope.() -> Unit = {},
    /** After the list, once it's ready (For You's Worth another try section). */
    footer: LazyGridScope.() -> Unit = {},
    /** Above the list (filters, the genre picker). Last, so callers can pass it as a trailing block. */
    header: LazyGridScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val rows by graph.library.rows.collectAsStateWithLifecycle()
    val excluded by graph.library.excluded.collectAsStateWithLifecycle()
    val version by graph.catalog.version.collectAsStateWithLifecycle()
    val stage by graph.recs.stage.collectAsStateWithLifecycle()
    val weights by graph.weights.current.collectAsStateWithLifecycle()
    var ui by remember(filter, kind) { mutableStateOf(filter?.let { graph.recs.cached(it, kind) }) }
    var busy by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    // Hidden at once on tap, before the new list is ready.
    var hidden by remember { mutableStateOf(setOf<Int>()) }
    var adding by remember { mutableStateOf<Recommendation?>(null) }

    var info by remember { mutableStateOf<CatalogInfo?>(null) }
    LaunchedEffect(version) { info = graph.catalog.info() }

    LaunchedEffect(filter, kind, rows, excluded, version, weights, retry) {
        if (filter == null || rows == null || excluded == null) return@LaunchedEffect
        busy = true
        try {
            ui = graph.recs.recommend(filter, kind)
            hidden = emptySet()
        } finally { busy = false }
    }

    fun notInterested(rec: Recommendation) {
        val id = rec.series.anilistId
        hidden = hidden + id
        scope.launch {
            graph.library.notInterested(id)
            val answer = snackbar.showSnackbar(
                "Hidden \"${rec.series.record.displayTitle}\"", actionLabel = "Undo", duration = SnackbarDuration.Short,
            )
            if (answer == SnackbarResult.ActionPerformed) { hidden = hidden - id; graph.library.allowAgain(id) }
        }
    }

    val current = ui
    val ready = current as? RecUi.Ready
    val shown = ready?.result?.items.orEmpty().filter { it.series.anilistId !in hidden }
    val full: LazyGridScope.(String, @Composable LazyGridItemScope.() -> Unit) -> Unit = { key, content ->
        item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(if (layout == RecLayout.HERO_GRID) 2 else 1),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        full("title") {
            // Nothing to count when the catalogue has no manga yet: the panel below says why.
            val noManga = kind == SeriesKind.MANGA && info?.mangaCount == 0
            val headerSubtitle = subtitle ?: ready?.result?.takeIf { !noManga }?.let { r ->
                "Top ${r.items.size} of ${thousands(r.poolSize)} ${kind.plural} you haven't read" + r.leftOutNote()
            }
            ScreenHeader(title, subtitle = headerSubtitle, actions = headerActions)
        }
        full("notice") { CatalogueNotice(info) }
        header()
        full("progress") {
            Box(Modifier.fillMaxWidth().height(4.dp)) {
                if (busy && current != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        when {
            // A catalogue from before manga was added: say so, rather than "nothing matches" or "pick a genre".
            kind == SeriesKind.MANGA && info?.mangaCount == 0 -> full("nomanga") { NoMangaYet() }
            filter == null -> full("idle") { Message(idleText) }
            current == null -> full("loading") { LoadingSteps(stage) }
            current is RecUi.NoCatalogue -> full("nocat") { CatalogueMissing() }
            current is RecUi.Broken -> full("broken") { CatalogueBroken() }
            current is RecUi.Failed -> full("failed") {
                StatusPanel(
                    "Couldn't work out recommendations", current.message, action = "Try again", onAction = { retry++ },
                    note = "If this keeps happening, Settings → Refresh data now replaces the catalogue.",
                )
            }
            current is RecUi.Ready -> {
                if (current.libraryEmpty && shown.isNotEmpty()) full("nolib") { NoLibraryCard(onImport) }
                if (shown.isEmpty()) full("empty") { NoMatches(filter, kind) }
                else when (layout) {
                    RecLayout.HERO_GRID -> {
                        val hero = shown.first()
                        full("hero-${hero.series.anilistId}") {
                            RecHeroCard(
                                hero, onOpen = { onOpen(hero.series.anilistId) }, onAdd = { adding = hero }, onNotInterested = { notInterested(hero) },
                                modifier = Modifier.animateItem().padding(horizontal = 16.dp),
                            )
                        }
                        if (shown.size > 1) full("more") {
                            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                SectionTitle("More for you", Modifier.weight(1f))
                                Text("${shown.size - 1} more", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        itemsIndexed(shown.drop(1), key = { _, it -> it.series.anilistId }) { i, rec ->
                            val left = i % 2 == 0
                            RecTile(
                                rank = i + 2, rec = rec, onOpen = { onOpen(rec.series.anilistId) }, onAdd = { adding = rec },
                                onNotInterested = { notInterested(rec) },
                                modifier = Modifier.animateItem()
                                    .padding(start = if (left) 16.dp else 6.dp, end = if (left) 6.dp else 16.dp, bottom = 20.dp),
                            )
                        }
                    }
                    RecLayout.ROWS -> {
                        full("count") {
                            Text(
                                countLine(current.result) + current.result.leftOutNote(),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                            )
                        }
                        itemsIndexed(shown, key = { _, it -> it.series.anilistId }) { i, rec ->
                            RecRow(
                                rank = i + 1, rec = rec, onOpen = { onOpen(rec.series.anilistId) }, onAdd = { adding = rec },
                                onNotInterested = { notInterested(rec) },
                                modifier = Modifier.animateItem().padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                            )
                        }
                    }
                }
                footer()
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

/** Shown above the picks while the library is empty: they're popular series, not personal ones yet. */
@Composable
private fun NoLibraryCard(onImport: () -> Unit) {
    AppCard(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), spacing = 8.dp) {
        Text("Your library is empty", style = MaterialTheme.typography.titleMedium)
        Text(
            "So these are simply popular, well-rated series. Import your MangaFire export for picks based on what you read.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PrimaryButton("Import MangaFire export", onImport, icon = R.drawable.ic_upload, modifier = Modifier.padding(top = 4.dp))
    }
}

/** The first list's progress: placeholder covers, and which of the three steps is running. */
@Composable
private fun LoadingSteps(stage: RecStage?) {
    AppCard(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        padding = PaddingValues(20.dp), spacing = 12.dp,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) {
                Box(Modifier.weight(1f).aspectRatio(96f / 138f).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(14.dp)))
            }
        }
        if (stage == null) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).size(28.dp), strokeWidth = 3.dp)
        else LinearProgressIndicator(progress = { (stage.step - 0.5f) / RecStage.STEPS }, modifier = Modifier.fillMaxWidth())
        Text(
            if (stage == null) "Finding series for you…" else "${stage.text}… (step ${stage.step} of ${RecStage.STEPS})",
            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** The catalogue on the phone was built before manga was added. */
@Composable
private fun NoMangaYet() {
    val context = LocalContext.current
    StatusPanel(
        "No manga in the catalogue yet",
        "Manga arrives with the next catalogue update. Manhwa recommendations are unaffected.",
        action = "Refresh data now", onAction = { CatalogScheduler.refreshNow(context) },
    )
}

/** No series left for this filter: offer the one change most likely to bring some back. */
@Composable
private fun NoMatches(filter: RecFilter, kind: SeriesKind) {
    val graph = LocalContext.current.graph
    val picks by graph.prefs.genrePicks.collectAsStateWithLifecycle()
    val pick = picks[kind] ?: GenrePick()
    val years = yearsText(filter.fromYear, filter.toYear)
    when {
        // The years are the narrowest choice, so they're the first thing to offer to drop.
        years != null -> StatusPanel(
            "Nothing from these years",
            "No series you haven't read first came out ${if (filter.fromYear != null && filter.toYear != null) "in $years" else years}" +
                (if (filter.genres.isNotEmpty() || filter.status != null || filter.minChapters != null) " and fits the other choices." else "."),
            action = "Any year", onAction = { graph.prefs.setGenrePick(kind, pick.copy(fromYear = null, toYear = null)) },
        )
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
            action = "Show series with any of them", onAction = { graph.prefs.setGenrePick(kind, pick.copy(matchAll = false)) },
        )
        else -> StatusPanel(
            "Nothing left to recommend here",
            "You've read, removed or hidden every series that fits. Series you marked \"Not interested\" can be shown again in Settings.",
        )
    }
}

@Composable
private fun Message(text: String) {
    Text(text, Modifier.padding(horizontal = 24.dp, vertical = 16.dp), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The #1 pick: the cover fills the card, with its reasons and buttons on a dark gradient. */
@Composable
fun RecHeroCard(rec: Recommendation, onOpen: () -> Unit, onAdd: () -> Unit, onNotInterested: () -> Unit, modifier: Modifier = Modifier) {
    val s = rec.series
    val ext = MaterialTheme.extended
    val scrim = ext.coverScrim
    val density = LocalDensity.current.density
    Surface(onClick = onOpen, shape = MaterialTheme.shapes.large, color = scrim, modifier = modifier.fillMaxWidth()) {
        Box(Modifier.heightIn(min = 440.dp)) {
            CoverBox(s.record.coverUrl, s.record.displayTitle, Modifier.matchParentSize(), RectangleShape)
            // The design's gradient (clear to 30%, 80% dark at 62%, 96% at the bottom). When large text
            // pushes the words higher, the dark part moves up with them so they stay readable.
            var textTop by remember { mutableFloatStateOf(Float.NaN) }
            Box(
                Modifier.matchParentSize().drawBehind {
                    val h = size.height
                    val dark = if (textTop.isNaN()) 0.62f * h else minOf(0.62f * h, textTop + 100.dp.toPx())
                    val light = (dark - 0.32f * h).coerceAtLeast(0f)
                    drawRect(
                        Brush.verticalGradient(
                            0f to scrim.copy(alpha = 0f), light / h to scrim.copy(alpha = 0.05f),
                            dark / h to scrim.copy(alpha = 0.8f), 1f to scrim.copy(alpha = 0.96f),
                        ),
                    )
                },
            )
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp)
                    .onPlaced { textTop = it.positionInParent().y + 136.dp.value * density },
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Spacer(Modifier.height(120.dp))
                Text(
                    "#1 PICK FOR YOU",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = 0.06.em),
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.background(MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
                )
                Text(s.record.displayTitle, style = MaterialTheme.typography.headlineMedium, color = ext.onCover, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(s.heroLine(), style = MaterialTheme.typography.bodySmall, color = ext.onCover)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rec.reasons.take(3).forEach {
                        ReasonLine(
                            prettyReason(it), iconSize = 16.dp, iconTint = ext.coverAccent, gap = 8.dp,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp), color = ext.onCover,
                        )
                    }
                }
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PrimaryButton("Add to library", onAdd, icon = R.drawable.ic_add, modifier = Modifier.weight(1f))
                    RoundIconButton(
                        R.drawable.ic_thumb_down, "Not interested", onNotInterested,
                        container = Color.White.copy(alpha = 0.16f), tint = ext.onCover,
                    )
                }
            }
        }
    }
}

/** A For You grid cell (#2–#20): cover with rank and a "⋯" menu, a 2-line title and the first reason. */
@Composable
fun RecTile(rank: Int, rec: Recommendation, onOpen: () -> Unit, onAdd: () -> Unit, onNotInterested: () -> Unit, modifier: Modifier = Modifier) {
    val s = rec.series
    val ext = MaterialTheme.extended
    var menu by remember { mutableStateOf(false) }
    Column(modifier.clickable(onClick = onOpen), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(158f / 226f)) {
            CoverBox(s.record.coverUrl, s.record.displayTitle, Modifier.matchParentSize(), RoundedCornerShape(16.dp))
            Text(
                "#$rank", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.ExtraBold),
                color = ext.onCover,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                    .background(ext.coverScrim, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                RoundIconButton(
                    R.drawable.ic_more_vert, "More for ${s.record.displayTitle}", onClick = { menu = true },
                    container = ext.coverScrim, tint = ext.onCover, iconSize = 18.dp, size = 32.dp,
                )
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Add to library") }, leadingIcon = { AppIcon(R.drawable.ic_add, null, size = 20.dp) },
                        onClick = { menu = false; onAdd() })
                    DropdownMenuItem(text = { Text("Not interested") }, leadingIcon = { AppIcon(R.drawable.ic_thumb_down, null, size = 20.dp) },
                        onClick = { menu = false; onNotInterested() })
                }
            }
        }
        Text(s.record.displayTitle, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        rec.reasons.firstOrNull()?.let { ReasonLine(prettyReason(it), iconSize = 14.dp, maxLines = 2) }
    }
}

/** A By Genre result: cover, rank, title, info, the first reason, and Add / Not interested. */
@Composable
fun RecRow(rank: Int, rec: Recommendation, onOpen: () -> Unit, onAdd: () -> Unit, onNotInterested: () -> Unit, modifier: Modifier = Modifier) {
    val s = rec.series
    AppCard(modifier.fillMaxWidth(), padding = PaddingValues(12.dp), onClick = onOpen) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CoverBox(s.record.coverUrl, s.record.displayTitle, Modifier.size(84.dp, 120.dp), RoundedCornerShape(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("#$rank", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.ExtraBold),
                    color = MaterialTheme.colorScheme.primary)
                Text(s.record.displayTitle, style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp, lineHeight = 22.sp),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(s.infoLine(withGenres = false), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                rec.reasons.firstOrNull()?.let {
                    ReasonLine(prettyReason(it), iconSize = 14.dp, color = MaterialTheme.colorScheme.onSurface, maxLines = 2,
                        modifier = Modifier.padding(top = 2.dp))
                }
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TonalButton("Add", onAdd, icon = R.drawable.ic_add)
                    RoundIconButton(R.drawable.ic_thumb_down, "Not interested", onNotInterested, iconSize = 20.dp,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
