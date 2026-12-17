package com.manhwarec.app.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.data.CatalogScheduler
import com.manhwarec.app.data.ImportState
import com.manhwarec.app.graph
import com.manhwarec.db.ReviewItemEntity
import com.manhwarec.library.ImportReport
import com.manhwarec.library.ReviewChoice
import com.manhwarec.model.LibraryStatus
import com.manhwarec.resolve.ReviewCandidate
import com.manhwarec.resolve.ReviewReason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen() {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val state by graph.imports.state.collectAsStateWithLifecycle()
    val catalogVersion by graph.catalog.version.collectAsStateWithLifecycle()
    var reviewVersion by remember { mutableIntStateOf(0) }
    var review by remember { mutableStateOf<List<ReviewItemEntity>?>(null) }
    LaunchedEffect(state, reviewVersion) { if (state !is ImportState.Running) review = graph.review.open() }

    val running = state is ImportState.Running
    // Keep the screen on while importing so the phone doesn't put the app to sleep halfway.
    val view = LocalView.current
    DisposableEffect(running) { view.keepScreenOn = running; onDispose { view.keepScreenOn = false } }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                val (name, text) = withContext(Dispatchers.IO) { readText(context, uri) }
                graph.imports.start(name, text)
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                snackbar.showSnackbar("Couldn't read that file: ${e.message}")
            }
        }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Import") }) }, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("MangaFire export", style = MaterialTheme.typography.titleMedium)
                        Text("Pick the CSV file MangaFire gave you. Safe to repeat with a newer export: new series are added and " +
                            "chapters read only ever go up. Statuses and ratings you set in the app are never changed.",
                            style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = { pick.launch(CSV_TYPES) }, enabled = !running, modifier = Modifier.padding(top = 12.dp)) {
                            Text("Choose CSV file")
                        }
                    }
                }
            }
            if (catalogVersion >= 0 && !graph.catalog.exists) item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                    Column(Modifier.padding(16.dp)) {
                        Text("The series catalogue isn't downloaded yet. Import still works, but rows without links match better with it, " +
                            "and it saves a slow lookup.")
                        TextButton(onClick = { CatalogScheduler.refreshNow(context) }) { Text("Download it now") }
                    }
                }
            }
            when (val s = state) {
                is ImportState.Running -> item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Importing ${s.fileName}", style = MaterialTheme.typography.titleMedium)
                            LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                            s.log.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
                is ImportState.Done -> item { Summary(s.fileName, s.report) { graph.imports.dismiss() } }
                is ImportState.Failed -> item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Column(Modifier.padding(16.dp)) {
                            Text(s.message)
                            Row {
                                if (s.offline) TextButton(onClick = { openInternetSettings(context) }) { Text("Open internet settings") }
                                TextButton(onClick = { graph.imports.dismiss() }) { Text("OK") }
                            }
                        }
                    }
                }
                ImportState.Idle -> {}
            }
            val items = review.orEmpty()
            if (items.isNotEmpty()) {
                item {
                    Text("Needs your review (${items.size})", style = MaterialTheme.typography.titleMedium)
                    Text("These rows couldn't be matched with confidence. Pick the right series, or leave it out. Nothing is guessed.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(items, key = { it.id }) { item ->
                    ReviewCard(item, enabled = !running) { choice ->
                        scope.launch {
                            val msg = try { graph.review.apply(item, choice) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                                "Couldn't apply that: ${e.message ?: e}"
                            }
                            graph.library.refresh()
                            reviewVersion++
                            snackbar.showSnackbar(msg)
                        }
                    }
                }
            }
        }
    }
}

private val CSV_TYPES = arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream")

private fun readText(context: Context, uri: Uri): Pair<String, String> {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: "export.csv"
    val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: error("empty file")
    return name to text
}

@Composable
private fun Summary(fileName: String, r: ImportReport, onDismiss: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Imported $fileName", style = MaterialTheme.typography.titleMedium)
            SummaryLine("Rows in the file", r.total)
            SummaryLine("Added to your library", r.added)
            SummaryLine("Chapters raised", r.raised)
            SummaryLine("Already up to date", r.unchanged)
            if (r.skippedRemoved > 0) SummaryLine("Skipped (you removed them)", r.skippedRemoved)
            if (r.leftOut > 0) SummaryLine("Left out (your earlier choice)", r.leftOut)
            SummaryLine("Need your review", r.review)
            if (r.viaCounts.isNotEmpty()) Text("Matched by: " + r.viaCounts.entries.joinToString { "${VIA[it.key] ?: it.key} ${it.value}" },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            r.raisedLines.take(5).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            TextButton(onClick = onDismiss) { Text("OK") }
        }
    }
}

private val VIA = mapOf("link" to "links", "via_mal" to "MAL link", "via_mangadex" to "MangaUpdates link", "fuzzy" to "title", "manual" to "your earlier choice")

@Composable
private fun SummaryLine(label: String, n: Int) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f))
        Text("$n", fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ReviewCard(item: ReviewItemEntity, enabled: Boolean, onChoice: (ReviewChoice) -> Unit) {
    val graph = LocalContext.current.graph
    val row = remember(item.id) { graph.review.row(item) }
    val candidates = remember(item.id) { graph.review.candidates(item) }
    val needsStatus = LibraryStatus.fromMangaFire(row.folder) == null
    var pending by remember { mutableStateOf<ReviewCandidate?>(null) }
    var askLink by remember { mutableStateOf(false) }
    var linkStatusFor by remember { mutableStateOf<Int?>(null) }

    fun choose(c: ReviewCandidate, status: LibraryStatus?) = onChoice(
        if (c.anilistId != null) ReviewChoice.Pick(c.anilistId!!, status) else ReviewChoice.KeepMangaUpdatesOnly(c.muSeriesId!!, status)
    )

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(row.title, style = MaterialTheme.typography.titleMedium)
            Text("CSV line ${row.line} · ${row.folder} · ${row.chapters} ch", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(REASONS[item.reason] ?: item.reason, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
            Text(item.detail, style = MaterialTheme.typography.bodySmall)
            if (candidates.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 8.dp))
            candidates.forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(c.title, style = MaterialTheme.typography.bodyLarge)
                        val bits = listOfNotNull(
                            c.anilistId?.let { "AniList $it" } ?: if (c.note.isEmpty()) "MangaUpdates only" else null,
                            c.score.takeIf { it > 0 }?.let { "match ${(it * 100).toInt()}%" },
                            c.note.ifEmpty { null },
                        )
                        Text(bits.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(enabled = enabled, onClick = { if (needsStatus) pending = c else choose(c, null) }) { Text("This one") }
                }
            }
            Row {
                TextButton(enabled = enabled, onClick = { askLink = true }) { Text("Other AniList link…") }
                TextButton(enabled = enabled, onClick = { onChoice(ReviewChoice.Dismiss) }) { Text("Leave out") }
            }
        }
    }

    pending?.let { c ->
        StatusDialog(title = "Status for \"${c.title}\"", onDismiss = { pending = null }) { s -> pending = null; choose(c, s) }
    }
    linkStatusFor?.let { id ->
        StatusDialog(title = "Status for AniList $id", onDismiss = { linkStatusFor = null }) { s -> linkStatusFor = null; onChoice(ReviewChoice.Pick(id, s)) }
    }
    if (askLink) {
        var text by remember { mutableStateOf("") }
        val id = (Regex("""anilist\.co/manga/(\d+)""").find(text)?.groupValues?.get(1) ?: text.trim()).toIntOrNull()
        AlertDialog(
            onDismissRequest = { askLink = false },
            title = { Text("Which series is it?") },
            text = {
                Column {
                    Text("Paste its AniList link (anilist.co/manga/…) or type its AniList number.")
                    OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = {
                TextButton(enabled = id != null, onClick = {
                    askLink = false
                    if (needsStatus) linkStatusFor = id else onChoice(ReviewChoice.Pick(id!!))
                }) { Text("Use it") }
            },
            dismissButton = { TextButton(onClick = { askLink = false }) { Text("Cancel") } },
        )
    }
}

private val REASONS = mapOf(
    ReviewReason.NO_LINKS.name to "No links, and no confident title match",
    ReviewReason.CONFLICT.name to "Its links point to different series",
    ReviewReason.LOW_CONFIDENCE.name to "No confident title match",
    ReviewReason.UNKNOWN_STATUS.name to "Unknown MangaFire status",
    ReviewReason.NOT_ON_ANILIST.name to "Not on AniList",
    ReviewReason.DUPLICATE.name to "Same series as another row",
)
