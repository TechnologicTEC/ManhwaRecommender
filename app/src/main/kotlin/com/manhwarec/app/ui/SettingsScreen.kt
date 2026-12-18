package com.manhwarec.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import com.manhwarec.app.R
import com.manhwarec.app.data.CatalogInfo
import com.manhwarec.app.data.CatalogScheduler
import com.manhwarec.app.data.CatalogWorker
import com.manhwarec.app.data.RemovedSeries
import com.manhwarec.app.data.WeightsSource
import com.manhwarec.app.graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.manhwarec.library.toSort

/**
 * Settings: the catalogue card, then one list of rows. Each row opens what v1 showed inline:
 * Import, the backup file pickers, the weights, and the hidden and removed series.
 */
@Composable
fun SettingsScreen(
    onImport: () -> Unit, onSort: () -> Unit, onWeights: () -> Unit, onHidden: () -> Unit, onRemoved: () -> Unit,
    onRetryHidden: () -> Unit = {},
) {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val version by graph.catalog.version.collectAsStateWithLifecycle()
    val lastCheck by graph.prefs.lastCheck.collectAsStateWithLifecycle()
    val work by remember { CatalogScheduler.refreshNowInfo(context) }.collectAsStateWithLifecycle(emptyList())
    val workState = work.firstOrNull()?.state
    var info by remember { mutableStateOf<CatalogInfo?>(null) }
    var removedVersion by remember { mutableIntStateOf(0) }
    var removedCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(version, workState) { info = graph.catalog.info() }
    LaunchedEffect(removedVersion) { removedCount = graph.library.removed().size }
    val notInterested by graph.library.notInterested.collectAsStateWithLifecycle()
    val retryNever by graph.library.retryNever.collectAsStateWithLifecycle()
    val weights by graph.weights.current.collectAsStateWithLifecycle()
    val rows by graph.library.rows.collectAsStateWithLifecycle()

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val msg = try {
                val json = graph.library.exportJson()
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray()) } }
                "Library saved."
            } catch (e: CancellationException) { throw e } catch (e: Exception) { "Couldn't save: ${e.message}" }
            snackbar.showSnackbar(msg)
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val msg = try {
                val text = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) } }
                graph.library.restoreJson(text).summary
            } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message ?: "Couldn't read that file." }
            removedVersion++
            snackbar.showSnackbar(msg)
        }
    }

    Scaffold(snackbarHost = { AppSnackbarHost(snackbar) }, contentWindowInsets = WindowInsets.statusBars) { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            ScreenHeader("Settings", bottom = 12.dp)
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                CatalogueCard(info, graph.catalog.exists, lastCheck, workState) { CatalogScheduler.refreshNow(context) }
                AppCard(Modifier.fillMaxWidth(), padding = PaddingValues(vertical = 4.dp), spacing = 0.dp) {
                    SettingsRow(R.drawable.ic_upload, "Import from MangaFire", onClick = onImport)
                    SettingsRow(R.drawable.ic_list, "Sort dropped & on-hold", value = rows?.toSort()?.size?.toString(), onClick = onSort)
                    SettingsRow(R.drawable.ic_download, "Export library backup", onClick = {
                        export.launch("manhwa-library-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.json")
                    })
                    SettingsRow(R.drawable.ic_refresh, "Restore a backup", onClick = {
                        restore.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                    })
                    SettingsRow(
                        R.drawable.ic_tune, "Recommender weights", onClick = onWeights,
                        value = when (weights.source) { WeightsSource.DEFAULT -> "Built-in"; WeightsSource.TUNED_ON_PHONE -> "Tuned"; WeightsSource.FILE -> "From file" },
                    )
                    SettingsRow(R.drawable.ic_hide, "Not interested", value = "${notInterested.size}", onClick = onHidden)
                    SettingsRow(R.drawable.ic_hide, "Hidden from Worth another try", value = "${retryNever.size}", onClick = onRetryHidden)
                    SettingsRow(R.drawable.ic_book, "Removed series", value = "$removedCount", onClick = onRemoved)
                }
                Text(
                    "Your library is also in Android's automatic backup to your Google account (when that's on in the phone's settings). " +
                        "Restoring a saved copy adds series you don't have; for ones you do, chapters only go up, and statuses and ratings stay as they are.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "Manhwa Recommender · data from AniList, MangaUpdates and MangaDex",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The catalogue's state as a dot and a headline, its details, and Refresh data now. */
@Composable
private fun CatalogueCard(info: CatalogInfo?, exists: Boolean, lastCheck: com.manhwarec.app.data.LastCheck?, workState: WorkInfo.State?, onRefresh: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val age = info?.ageDays()
    val (dot, headline) = when {
        info == null && exists -> colors.error to "The series catalogue can't be read"
        info == null -> colors.onSurfaceVariant to "Series catalogue not downloaded yet"
        age != null && age >= STALE_DAYS -> colors.error to "Series catalogue is $age days old"
        else -> MaterialTheme.extended.trendUp to "Series catalogue up to date"
    }
    AppCard(Modifier.fillMaxWidth(), spacing = 8.dp) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.padding(top = 6.dp).size(10.dp).background(dot, CircleShape))
            Text(headline, style = MaterialTheme.typography.titleSmall.copy(lineHeight = MaterialTheme.typography.titleMedium.lineHeight),
                modifier = Modifier.padding(start = 8.dp))
        }
        Text(
            if (info == null && exists) "The downloaded catalogue can't be read. Refresh data now replaces it."
            else if (info == null) "Recommendations need it: every Korean series with its genres, ratings and popularity (about 9 MB)."
            else "${thousands(info.seriesCount)} Korean series · built ${info.builtAt?.let(CatalogWorker::dateTime) ?: "?"}" +
                (info.historyDays?.let { " · $it day(s) of history" } ?: ""),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
        )
        info?.failedSources?.takeIf { it.isNotEmpty() }?.let { failed ->
            Text("In the nightly update that built it, ${failed.joinToString(" and ") { sourceName(it) }} couldn't be reached; " +
                "those numbers are carried over from an earlier day.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (age != null && age >= STALE_DAYS) Text("The nightly update normally gives a new one each day.",
            style = MaterialTheme.typography.bodySmall, color = colors.error)
        lastCheck?.let { c ->
            Text("Last check ${CatalogWorker.dateTime(c.at)}: ${c.message}", style = MaterialTheme.typography.bodySmall,
                color = if (c.ok) colors.onSurfaceVariant else colors.error)
        }
        when (workState) {
            WorkInfo.State.RUNNING -> {
                Text("Checking…", style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> Text("Waiting for an internet connection…", style = MaterialTheme.typography.bodySmall)
            else -> {}
        }
        TonalButton(
            "Refresh data now", onRefresh, icon = R.drawable.ic_refresh, modifier = Modifier.fillMaxWidth(),
            enabled = workState != WorkInfo.State.RUNNING && workState != WorkInfo.State.ENQUEUED,
        )
        Text("Also checked each night on Wi-Fi when the battery isn't low. Only downloads when the nightly build changed.",
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

/** One 56 dp row of the Settings list: icon, label, an optional count, and a chevron. */
@Composable
private fun SettingsRow(@DrawableRes icon: Int, label: String, value: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(icon, null, size = 22.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 8.dp))
        if (value != null) Text(value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 14.dp))
        AppIcon(R.drawable.ic_chevron, null, size = 20.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Settings → Recommender weights: v1's weights card on its own page. */
@Composable
fun WeightsScreen(onBack: () -> Unit) {
    val graph = LocalContext.current.graph
    val snackbar = remember { SnackbarHostState() }
    val version by graph.catalog.version.collectAsStateWithLifecycle()
    var info by remember { mutableStateOf<CatalogInfo?>(null) }
    LaunchedEffect(version) { info = graph.catalog.info() }
    Scaffold(topBar = { AppTopBar("Recommender weights", onBack) }, snackbarHost = { AppSnackbarHost(snackbar) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            WeightsCard(info?.historyDays, snackbar)
        }
    }
}

/** Settings → Not interested: series hidden from recommendations, each with Show again. */
@Composable
fun HiddenScreen(onBack: () -> Unit) {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    val version by graph.catalog.version.collectAsStateWithLifecycle()
    val notInterested by graph.library.notInterested.collectAsStateWithLifecycle()
    var titles by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    LaunchedEffect(notInterested, version) { titles = graph.recs.titles(notInterested.toList()) }
    ListPage(
        "Not interested", onBack,
        intro = "Series you hid from recommendations. Show one again and it can be recommended again.",
        empty = "Nothing hidden. \"Not interested\" on a recommendation puts it here.",
        items = notInterested.toList(), key = { it }, label = { titles[it] ?: "AniList #$it" },
        action = "Show again", onAction = { id -> scope.launch { graph.library.allowAgain(id) } },
    )
}

/** Settings → Removed series: ones future imports won't add back, each with Allow again. */
@Composable
fun RemovedScreen(onBack: () -> Unit) {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var removed by remember { mutableStateOf<List<RemovedSeries>?>(null) }
    LaunchedEffect(version) { removed = graph.library.removed() }
    ListPage(
        "Removed series", onBack,
        intro = "Future imports won't add these back. Allow one again and the next import (or adding it) brings it back.",
        empty = "Nothing removed. Series you remove from your library are listed here.",
        items = removed, key = { it.key }, label = { it.title },
        action = "Allow again", onAction = { r -> scope.launch { graph.library.allowBack(r.key); version++ } },
    )
}

@Composable
internal fun <T> ListPage(
    title: String, onBack: () -> Unit, intro: String, empty: String,
    items: List<T>?, key: (T) -> Any, label: (T) -> String, action: String, onAction: (T) -> Unit,
) {
    Scaffold(topBar = { AppTopBar(title, onBack) }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            item {
                Text(intro, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp))
            }
            if (items != null && items.isEmpty()) item {
                Text(empty, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(items.orEmpty(), key = key) { item ->
                AppCard(Modifier.fillMaxWidth().padding(bottom = 8.dp), padding = PaddingValues(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label(item), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
                        AppTextButton(action, onClick = { onAction(item) })
                    }
                }
            }
        }
    }
}
