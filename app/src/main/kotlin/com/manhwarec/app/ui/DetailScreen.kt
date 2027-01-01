package com.manhwarec.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.R
import com.manhwarec.app.graph
import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.catalog.SeriesDetail
import com.manhwarec.catalog.SeriesTrend
import com.manhwarec.library.LibraryRow
import com.manhwarec.model.SeriesRecord
import com.manhwarec.rec.RecConfig
import com.manhwarec.rec.Recommender.Companion.fmt1
import com.manhwarec.rec.Recommender.Companion.pct
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Everything about one series: the cover as a backdrop, why it's recommended, its numbers and how its popularity moved. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(anilistId: Int, onBack: () -> Unit, onEdit: (String) -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val rows by graph.library.rows.collectAsStateWithLifecycle()
    val notInterested by graph.library.notInterested.collectAsStateWithLifecycle()
    val version by graph.catalog.version.collectAsStateWithLifecycle()
    var detail by remember { mutableStateOf<SeriesDetail?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    LaunchedEffect(anilistId, version) { detail = graph.recs.detail(anilistId); loaded = true }

    val row = rows?.firstOrNull { it.entry.anilistId == anilistId }
    val record = detail?.record ?: row?.record
    val hidden = anilistId in notInterested
    val openAniList = { context.startActivity(Intent(Intent.ACTION_VIEW, "https://anilist.co/manga/$anilistId".toUri())) }
    val hide: () -> Unit = {
        scope.launch {
            graph.library.notInterested(anilistId)
            snackbar.showSnackbar("You won't see this in recommendations any more.")
        }
    }

    val scroll = rememberScrollState()
    var coverHeight by remember { mutableIntStateOf(0) }
    val statusTop = WindowInsets.statusBars.getTop(LocalDensity.current)
    // The cover runs under the status bar: light icons over it, then a paper strip and the usual icons once scrolled past.
    val overCover = scroll.value < coverHeight - statusTop
    if (record != null) StatusBarIcons(light = overCover)

    Scaffold(snackbarHost = { AppSnackbarHost(snackbar) }, contentWindowInsets = WindowInsets(0)) { padding ->
        if (record == null) {
            Column(Modifier.padding(padding).fillMaxSize()) {
                AppTopBar("Series", onBack)
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (!loaded || rows == null) CircularProgressIndicator()
                    else Text("This series isn't in the catalogue or your library.", Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            return@Scaffold
        }
        Box(Modifier.padding(padding).fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Backdrop(
                Modifier.onSizeChanged { coverHeight = it.height }, record, detail?.series, detail?.otherTitles ?: record.titles.all().filter { it != record.displayTitle },
                onBack = onBack, menu = { close ->
                    DropdownMenuItem(text = { Text("Open on AniList") }, leadingIcon = { AppIcon(R.drawable.ic_open, null, size = 20.dp) },
                        onClick = { close(); openAniList() })
                    if (row != null) DropdownMenuItem(text = { Text("Edit in your library") }, onClick = { close(); onEdit(row.key) })
                    else if (!hidden && detail != null) DropdownMenuItem(text = { Text("Not interested") },
                        leadingIcon = { AppIcon(R.drawable.ic_thumb_down, null, size = 20.dp) }, onClick = { close(); hide() })
                },
            )
            Column(
                Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                LibraryActions(
                    row = row, hidden = hidden, canAdd = detail != null,
                    onEdit = { row?.let { onEdit(it.key) } },
                    onAdd = { adding = true },
                    onNotInterested = hide,
                    onAllowAgain = { scope.launch { graph.library.allowAgain(anilistId) } },
                )

                if (row == null && !hidden) graph.recs.reasonsFor(anilistId)?.let { WhyCard(it) }

                GenresAndTags(record)

                val d = detail
                if (d == null) {
                    if (loaded) Text("No numbers or chart for this series: the catalogue holds manhwa and the most-read manga, and this isn't among them.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionTitle("The numbers")
                        StatGrid(statTiles(d.series))
                    }
                    TrendCard(d.trends)
                }

                record.description?.takeIf { it.isNotBlank() }?.let { Synopsis(it) }

                OutlinedPillButton("Open on AniList", openAniList, icon = R.drawable.ic_open, modifier = Modifier.fillMaxWidth())
            }
        }
        if (!overCover) Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(MaterialTheme.colorScheme.background))
        }
    }

    if (adding) detail?.series?.let { AddFromRecDialog(it, snackbar, scope, onDone = { adding = false }) }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** Light status-bar icons while [light] (they sit on the dark cover), else the theme's; the theme's again on leaving. */
@Composable
private fun StatusBarIcons(light: Boolean) {
    val view = LocalView.current
    val dark = isSystemInDarkTheme()
    DisposableEffect(view, dark, light) {
        val window = view.context.activity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = !light && !dark
        onDispose { controller?.isAppearanceLightStatusBars = !dark }
    }
}

/** "Ongoing since 2021 · ~142 chapters". */
private fun statusLine(r: SeriesRecord, s: CatalogSeries?): String {
    val y = r.startYear
    val status = when (r.status) {
        "RELEASING" -> if (y != null) "Ongoing since $y" else "Ongoing"
        "FINISHED" -> listOfNotNull("Completed", y?.toString()).joinToString(" · ")
        "HIATUS" -> if (y != null) "On hiatus · started $y" else "On hiatus"
        "CANCELLED" -> listOfNotNull("Cancelled", y?.toString()).joinToString(" · ")
        "NOT_YET_RELEASED" -> "Not yet released"
        else -> y?.toString()
    }
    val chapters = r.chapters?.let { "$it chapters" } ?: s?.stats?.muLatestChapter?.let { "~$it chapters" }
    return listOfNotNull(status, chapters).joinToString(" · ")
}

/** The cover edge to edge under a dark gradient, with back and ⋯ floating on it and the titles over the art. */
@Composable
private fun Backdrop(
    modifier: Modifier, record: SeriesRecord, series: CatalogSeries?, otherTitles: List<String>, onBack: () -> Unit,
    menu: @Composable (close: () -> Unit) -> Unit,
) {
    val ext = MaterialTheme.extended
    val scrim = ext.coverScrim
    var open by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth().heightIn(min = 480.dp).background(scrim)) {
        CoverBox(record.coverUrl, record.displayTitle, Modifier.matchParentSize(), RectangleShape)
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    0f to scrim.copy(alpha = 0.45f), 0.22f to scrim.copy(alpha = 0f),
                    0.5f to scrim.copy(alpha = 0.3f), 1f to scrim.copy(alpha = 0.97f),
                ),
            ),
        )
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 180.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val kicker = (record.genres.take(2) + listOfNotNull(record.kindLabel())).joinToString(" · ").uppercase()
            if (kicker.isNotEmpty()) Text(
                kicker, color = ext.coverAccent,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = 0.08.em),
            )
            Text(record.displayTitle, style = MaterialTheme.typography.displaySmall, color = ext.onCover)
            if (otherTitles.isNotEmpty()) Text(
                otherTitles.take(4).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = ext.onCover,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            Text(statusLine(record, series), style = MaterialTheme.typography.bodyMedium, color = ext.onCover)
        }
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            RoundIconButton(R.drawable.ic_back, "Back", onBack, container = scrim, tint = ext.onCover)
            Box {
                RoundIconButton(R.drawable.ic_more_vert, "More actions", onClick = { open = true }, container = scrim, tint = ext.onCover)
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) { menu { open = false } }
            }
        }
    }
}

@Composable
private fun LibraryActions(
    row: LibraryRow?, hidden: Boolean, canAdd: Boolean,
    onEdit: () -> Unit, onAdd: () -> Unit, onNotInterested: () -> Unit, onAllowAgain: () -> Unit,
) {
    when {
        row != null -> AppCard(Modifier.fillMaxWidth(), padding = PaddingValues(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val e = row.entry
                Column(Modifier.weight(1f).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("In your library", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusDot(row.status, size = 10.dp)
                        Text(
                            listOfNotNull(row.status.label, if (e.chaptersRead > 0) "ch ${e.chaptersRead}" else null, e.rating?.let { "★ $it" })
                                .joinToString(" · "),
                            style = MaterialTheme.typography.titleSmall.copy(lineHeight = 22.sp),
                        )
                    }
                }
                AppTextButton("Edit", onEdit)
            }
        }
        hidden -> AppCard(Modifier.fillMaxWidth(), padding = PaddingValues(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppIcon(R.drawable.ic_hide, null, size = 20.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("You said you're not interested, so it's never recommended.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                AppTextButton("Show again", onAllowAgain)
            }
        }
        canAdd -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton("Add to library", onAdd, icon = R.drawable.ic_add, modifier = Modifier.weight(1f))
            TonalButton("Not interested", onNotInterested, icon = R.drawable.ic_thumb_down, height = 48.dp, modifier = Modifier.weight(1f))
        }
    }
}

/** "Why it's recommended", on the terracotta wash. */
@Composable
private fun WhyCard(reasons: List<String>) {
    val on = MaterialTheme.colorScheme.onPrimaryContainer
    AppCard(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primaryContainer, spacing = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppIcon(R.drawable.ic_sparkle, null, size = 20.dp, tint = on)
            Text("Why it's recommended", style = MaterialTheme.typography.titleMedium, color = on)
        }
        reasons.forEach { reason ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.padding(top = 7.dp).size(6.dp).background(on, RoundedCornerShape(3.dp)))
                Text(prettyReason(reason), style = MaterialTheme.typography.bodyMedium, color = on, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Genres as outline chips (plus the strongest tags), then the remaining tags as a muted line. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GenresAndTags(record: SeriesRecord) {
    val skipTags = remember { RecConfig().let { it.ignoredTags + it.reasonSkipTags } }
    val tags = record.tags.filter { !it.spoiler && it.rank >= 60 && it.name !in skipTags }.sortedByDescending { it.rank }.take(8).map { it.name }
    val chips = record.genres + tags.take(3)
    val more = tags.drop(3)
    if (chips.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(if (tags.isEmpty()) "Genres" else "Genres & tags")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            chips.forEach {
                Text(
                    it, style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.heightIn(min = 32.dp).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
        if (more.isNotEmpty()) Text("Also tagged: " + more.joinToString(", ").lowercase(),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One stat tile: a big number, what it is, and a smaller line (sage when it's good news). */
private data class Stat(val value: String, val label: String, val sub: String? = null, val good: Boolean = false)

private fun signed(n: Double) = (if (n >= 0) "+" else "−") + shortNumber(abs(n).roundToInt())
private fun signedPct(p: Double) = (if (p >= 0) "+" else "") + pct(p)

/** The numbers v1 listed as long lines, as tiles. */
private fun statTiles(s: CatalogSeries): List<Stat> {
    val r = s.record
    val st = s.stats
    val d = s.delta
    val tiles = mutableListOf<Stat>()
    val members = r.popularity?.let { "${shortNumber(it)} members" }
    val favourites = r.favourites?.let { "${shortNumber(it)} favourites" }
    when {
        r.meanScore != null -> tiles += Stat("${r.meanScore}%", "AniList score", listOfNotNull(members, favourites).joinToString(" · ").ifEmpty { null })
        r.popularity != null -> tiles += Stat(shortNumber(r.popularity!!), "AniList members", favourites)
    }
    st?.muBayesian?.let { b -> tiles += Stat(fmt1(b), "MangaUpdates rating", st.muVotes?.let { "${shortNumber(it)} votes" }) }
    st?.muRankMonth?.let { m ->
        val old = st.muOldRankMonth
        val move = when {
            old == null -> null
            old > m -> "up from #$old"
            old < m -> "down from #$old"
            else -> "no change"
        }
        tiles += Stat("#$m", "MU chart this month", listOfNotNull(move, st.muListReading?.let { "${shortNumber(it)} reading" }).joinToString(" · ").ifEmpty { null },
            good = old != null && old > m)
    } ?: st?.muListReading?.let { tiles += Stat(shortNumber(it), "Reading on MangaUpdates") }
    when {
        st?.mdFollows != null -> tiles += Stat(shortNumber(st.mdFollows!!), "MangaDex follows", st.mdBayesian?.let { "rated ${fmt1(it)}" })
        st?.mdBayesian != null -> tiles += Stat(fmt1(st.mdBayesian!!), "MangaDex rating")
    }
    fun change(label: String, v30: Double?, p30: Double?, v7: Double?, p7: Double?) {
        val (v, p, days) = if (v30 != null) Triple(v30, p30, 30) else if (v7 != null) Triple(v7, p7, 7) else return
        val week = if (days == 30 && v7 != null) "${signed(v7)} in 7 days" else null
        tiles += Stat(signed(v), "$label, $days days", listOfNotNull(p?.let { signedPct(it) }, week).joinToString(" · ").ifEmpty { null }, good = v > 0)
    }
    if (d != null) {
        change("AniList members", d.pop30d, d.pop30dPct, d.pop7d, d.pop7dPct)
        change("MangaDex follows", d.follows30d, d.follows30dPct, d.follows7d, d.follows7dPct)
    }
    return tiles
}

@Composable
private fun StatGrid(tiles: List<Stat>) {
    if (tiles.isEmpty()) {
        Text("No numbers yet for this series.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tiles.chunked(2).forEach { pair ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { StatTile(it, Modifier.weight(1f).fillMaxHeight()) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StatTile(s: Stat, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.background(colors.surface, RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(s.value, style = MaterialTheme.typography.headlineSmall)
        Text(s.label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        s.sub?.let {
            Text(it, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                color = if (s.good) MaterialTheme.extended.trendUp else colors.onSurfaceVariant)
        }
    }
}

/** "Popularity, last 90 days": a switch between the sources, the chart, and a plain-language caption. */
@Composable
private fun TrendCard(trends: List<SeriesTrend>) {
    AppCard(Modifier.fillMaxWidth(), spacing = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Popularity, last 90 days", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            AppIcon(R.drawable.ic_trend, null, size = 20.dp,
                tint = if (trends.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.extended.trendUp)
        }
        if (trends.isEmpty()) {
            TrendChartEmpty()
            return@AppCard
        }
        var metric by rememberSaveable { mutableStateOf(trends.first().metric) }
        val shown = trends.firstOrNull { it.metric == metric } ?: trends.first()
        if (trends.size > 1) SegmentedPills(
            trends.map { t -> when (t.metric) { SeriesTrend.POPULARITY -> "AniList"; SeriesTrend.FOLLOWS -> "MangaDex"; else -> "MU chart" } },
            selected = trends.indexOf(shown), onSelect = { metric = trends[it].metric }, modifier = Modifier.fillMaxWidth(),
        )
        TrendChart(shown)
        Text(trendCaption(shown), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun trendCaption(t: SeriesTrend): String {
    val first = t.points.first().value
    val last = t.points.last().value
    val days = t.points.last().day - t.points.first().day
    val move = if (t.lowerIsBetter) {
        val places = (first - last).roundToInt()
        when {
            places > 0 -> "up $places places"
            places < 0 -> "down ${-places} places"
            else -> "no change"
        } + " (#${first.roundToInt()} → #${last.roundToInt()}; a smaller number is better)"
    } else {
        val change = last - first
        val p = if (first > 0) " (${signedPct(change / first * 100)})" else ""
        signed(change) + p
    }
    return "${t.label}: $move over $days days, from ${t.points.size} daily readings."
}

@Composable
private fun Synopsis(html: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val text = remember(html) { AnnotatedString.fromHtml(html.replace("\n", "<br>")) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle("About")
        Text(text, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
            maxLines = if (expanded) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis)
        AppTextButton(if (expanded) "Less" else "More", onClick = { expanded = !expanded }, modifier = Modifier.padding(start = 0.dp))
    }
}
