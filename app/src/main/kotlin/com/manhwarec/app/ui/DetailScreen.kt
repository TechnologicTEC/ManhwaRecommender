package com.manhwarec.app.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.graph
import com.manhwarec.catalog.CatalogSeries
import com.manhwarec.catalog.SeriesDetail
import com.manhwarec.catalog.SeriesTrend
import com.manhwarec.library.LibraryRow
import com.manhwarec.rec.RecConfig
import com.manhwarec.rec.Recommender.Companion.compact
import com.manhwarec.rec.Recommender.Companion.fmt1
import com.manhwarec.rec.Recommender.Companion.pct
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Everything about one series: cover, titles, synopsis, genres, numbers and how its popularity moved. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(record?.displayTitle ?: "Series", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (record == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                if (!loaded || rows == null) CircularProgressIndicator()
                else Text("This series isn't in the catalogue or your library.", Modifier.padding(24.dp))
            }
            return@Scaffold
        }
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row {
                Cover(record.coverUrl, record.displayTitle, width = 110.dp)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(record.displayTitle, style = MaterialTheme.typography.titleLarge)
                    val info = detail?.series?.infoLine(withGenres = false) ?: record.subtitle()
                    Text(info, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val others = detail?.otherTitles ?: record.titles.all().filter { it != record.displayTitle }
                    if (others.isNotEmpty()) Text(others.take(4).joinToString(" / "), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp))
                }
            }

            LibraryActions(
                row = row, hidden = anilistId in notInterested, canAdd = detail != null,
                onEdit = { row?.let { onEdit(it.key) } },
                onAdd = { adding = true },
                onNotInterested = {
                    scope.launch {
                        graph.library.notInterested(anilistId)
                        snackbar.showSnackbar("You won't see this in recommendations any more.")
                    }
                },
                onAllowAgain = { scope.launch { graph.library.allowAgain(anilistId) } },
            )

            if (row == null && anilistId !in notInterested) graph.recs.reasonsFor(anilistId)?.let { reasons ->
                Section("Why it's recommended") {
                    reasons.forEach { Text("• ${it.replace(" -> ", " → ")}", style = MaterialTheme.typography.bodyMedium) }
                }
            }

            if (record.genres.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                record.genres.forEach { SuggestionChip(onClick = {}, label = { Text(it) }) }
            }
            val skipTags = remember { RecConfig().let { it.ignoredTags + it.reasonSkipTags } }
            val tags = record.tags.filter { !it.spoiler && it.rank >= 60 && it.name !in skipTags }.sortedByDescending { it.rank }.take(8)
            if (tags.isNotEmpty()) Text("Tags: " + tags.joinToString(", ") { it.name }, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)

            val d = detail
            if (d == null) {
                if (loaded) Text("No numbers or chart for this series: the catalogue only holds Korean series.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Section("Numbers") { statLines(d.series).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) } }
                Trends(d.trends)
            }

            record.description?.takeIf { it.isNotBlank() }?.let { Synopsis(it) }

            TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, "https://anilist.co/manga/$anilistId".toUri())) }) {
                Text("Open on AniList")
            }
        }
    }

    if (adding) detail?.series?.let { AddFromRecDialog(it, snackbar, scope, onDone = { adding = false }) }
}

@Composable
private fun LibraryActions(
    row: LibraryRow?, hidden: Boolean, canAdd: Boolean,
    onEdit: () -> Unit, onAdd: () -> Unit, onNotInterested: () -> Unit, onAllowAgain: () -> Unit,
) {
    when {
        row != null -> Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val e = row.entry
                Text(
                    "In your library: " + listOfNotNull(row.status.label, if (e.chaptersRead > 0) "ch ${e.chaptersRead}" else null, e.rating?.let { "★ $it" })
                        .joinToString(" · "),
                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = onEdit) { Text("Edit") }
            }
        }
        hidden -> Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("You said you're not interested, so it's never recommended.", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onAllowAgain) { Text("Show it again") }
            }
        }
        canAdd -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onAdd) { Text("Add to library") }
            OutlinedButton(onClick = onNotInterested) { Text("Not interested") }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

/** Plain-language lines for whatever numbers this series has. */
private fun statLines(s: CatalogSeries): List<String> {
    val r = s.record
    val st = s.stats
    val d = s.delta
    fun signed(n: Double) = (if (n >= 0) "+" else "−") + compact(abs(n).roundToInt())
    return listOfNotNull(
        listOfNotNull(
            r.meanScore?.let { "score $it%" }, r.popularity?.let { "${compact(it)} members" }, r.favourites?.let { "${compact(it)} favourites" },
        ).takeIf { it.isNotEmpty() }?.let { "AniList: " + it.joinToString(" · ") },
        listOfNotNull(
            st?.muBayesian?.let { b -> "rated ${fmt1(b)}" + (st.muVotes?.let { " (${compact(it)} votes)" } ?: "") },
            st?.muRankMonth?.let { m -> "#$m this month" + (st.muOldRankMonth?.let { " (was #$it)" } ?: "") },
            st?.muListReading?.let { "${compact(it)} reading" },
        ).takeIf { it.isNotEmpty() }?.let { "MangaUpdates: " + it.joinToString(" · ") },
        listOfNotNull(
            st?.mdBayesian?.let { "rated ${fmt1(it)}" }, st?.mdFollows?.let { "${compact(it)} follows" },
        ).takeIf { it.isNotEmpty() }?.let { "MangaDex: " + it.joinToString(" · ") },
        listOfNotNull(
            d?.pop7d?.let { "${signed(it)}${d.pop7dPct?.let { p -> " (${pct(p)})" } ?: ""} in 7 days" },
            d?.pop30d?.let { "${signed(it)}${d.pop30dPct?.let { p -> " (${pct(p)})" } ?: ""} in 30 days" },
        ).takeIf { it.isNotEmpty() }?.let { "AniList members: " + it.joinToString(" · ") },
        listOfNotNull(
            d?.follows7d?.let { "${signed(it)}${d.follows7dPct?.let { p -> " (${pct(p)})" } ?: ""} in 7 days" },
            d?.follows30d?.let { "${signed(it)}${d.follows30dPct?.let { p -> " (${pct(p)})" } ?: ""} in 30 days" },
        ).takeIf { it.isNotEmpty() }?.let { "MangaDex follows: " + it.joinToString(" · ") },
    ).ifEmpty { listOf("No numbers yet for this series.") }
}

@Composable
private fun Trends(trends: List<SeriesTrend>) {
    Section("Popularity, last 90 days") {
        if (trends.isEmpty()) {
            Text("Not enough history yet. The chart appears once the nightly update has seen this series on a few days.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Section
        }
        var metric by rememberSaveable { mutableStateOf(trends.first().metric) }
        val shown = trends.firstOrNull { it.metric == metric } ?: trends.first()
        if (trends.size > 1) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            trends.forEachIndexed { i, t ->
                SegmentedButton(selected = t.metric == shown.metric, onClick = { metric = t.metric },
                    shape = SegmentedButtonDefaults.itemShape(i, trends.size)) {
                    Text(when (t.metric) { SeriesTrend.POPULARITY -> "AniList"; SeriesTrend.FOLLOWS -> "MangaDex"; else -> "MU chart" })
                }
            }
        }
        TrendChart(shown, Modifier.padding(top = 4.dp))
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
        val p = if (first > 0) " (${if (change >= 0) "+" else ""}${pct(change / first * 100)})" else ""
        "${if (change >= 0) "+" else "−"}${compact(abs(change).roundToInt())}$p"
    }
    return "${t.label}: $move over $days days, from ${t.points.size} daily readings."
}

@Composable
private fun Synopsis(html: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val text = remember(html) { AnnotatedString.fromHtml(html.replace("\n", "<br>")) }
    Section("About") {
        Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = if (expanded) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Less" else "More") }
    }
}
