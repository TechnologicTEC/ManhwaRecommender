package com.manhwarec.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import com.manhwarec.app.data.CatalogInfo
import com.manhwarec.app.data.CatalogScheduler
import com.manhwarec.app.data.CatalogWorker
import com.manhwarec.app.data.RemovedSeries
import com.manhwarec.app.graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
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
    var removed by remember { mutableStateOf<List<RemovedSeries>>(emptyList()) }
    LaunchedEffect(version, workState) { info = graph.catalog.info() }
    LaunchedEffect(removedVersion) { removed = graph.library.removed() }
    val notInterested by graph.library.notInterested.collectAsStateWithLifecycle()
    var hiddenTitles by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    LaunchedEffect(notInterested, version) { hiddenTitles = graph.recs.titles(notInterested) }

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

    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }) }, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Series catalogue", style = MaterialTheme.typography.titleMedium)
                    val i = info
                    Text(
                        if (i == null && graph.catalog.exists) "The downloaded catalogue can't be read. Refresh data now replaces it."
                        else if (i == null) "Not downloaded yet."
                        else "${i.seriesCount} series, built ${i.builtAt?.let(CatalogWorker::dateTime) ?: "?"}" +
                            (i.historyDays?.let { " · $it day(s) of history" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    i?.failedSources?.takeIf { it.isNotEmpty() }?.let { failed ->
                        Text("In the nightly update that built it, ${failed.joinToString(" and ") { sourceName(it) }} couldn't be reached; " +
                            "those numbers are carried over from an earlier day.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    }
                    i?.ageDays()?.takeIf { it >= STALE_DAYS }?.let { age ->
                        Text("It's $age days old. The nightly update normally gives a new one each day.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp))
                    }
                    lastCheck?.let { c ->
                        Text("Last check ${CatalogWorker.dateTime(c.at)}: ${c.message}", style = MaterialTheme.typography.bodySmall,
                            color = if (c.ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 4.dp))
                    }
                    when (workState) {
                        WorkInfo.State.RUNNING -> { Text("Checking…", Modifier.padding(top = 8.dp)); LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp)) }
                        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> Text("Waiting for an internet connection…", Modifier.padding(top = 8.dp))
                        else -> {}
                    }
                    Button(
                        onClick = { CatalogScheduler.refreshNow(context) },
                        enabled = workState != WorkInfo.State.RUNNING && workState != WorkInfo.State.ENQUEUED,
                        modifier = Modifier.padding(top = 8.dp),
                    ) { Text("Refresh data now") }
                    Text("Also checked automatically each night, on Wi-Fi and when the battery isn't low. Only downloads when the nightly build changed.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            WeightsCard(info?.historyDays, snackbar)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Backup", style = MaterialTheme.typography.titleMedium)
                    Text("Your library is included in Android's automatic backup to your Google account (when that's on in the phone's settings). " +
                        "You can also save a copy as a file.", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        OutlinedButton(onClick = { export.launch("manhwa-library-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.json") }) {
                            Text("Export library")
                        }
                        OutlinedButton(onClick = { restore.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }) {
                            Text("Import library")
                        }
                    }
                    Text("Importing a saved copy adds series you don't have. For ones you do, chapters only go up; statuses and ratings stay as they are.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                }
            }
            if (notInterested.isNotEmpty()) Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Not interested (${notInterested.size})", style = MaterialTheme.typography.titleMedium)
                    Text("Series you hid from recommendations. Show one again and it can be recommended again.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    notInterested.forEach { id ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(hiddenTitles[id] ?: "AniList #$id", Modifier.weight(1f))
                            TextButton(onClick = { scope.launch { graph.library.allowAgain(id) } }) { Text("Show again") }
                        }
                    }
                }
            }
            if (removed.isNotEmpty()) Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Removed series (${removed.size})", style = MaterialTheme.typography.titleMedium)
                    Text("Future imports won't add these back. Allow one again and the next import (or adding it) brings it back.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    removed.forEach { r ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(r.title, Modifier.weight(1f))
                            TextButton(onClick = { scope.launch { graph.library.allowBack(r.key); removedVersion++ } }) { Text("Allow again") }
                        }
                    }
                }
            }
        }
    }
}
