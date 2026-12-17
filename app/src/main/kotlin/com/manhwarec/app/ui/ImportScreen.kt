package com.manhwarec.app.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.sp
import com.manhwarec.app.R
import com.manhwarec.model.SeriesRecord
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

/** Import a MangaFire export, see what it did, and settle the rows it couldn't match on its own. */
@Composable
fun ImportScreen(onBack: () -> Unit) {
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

    Scaffold(topBar = { AppTopBar("Import", onBack) }, snackbarHost = { AppSnackbarHost(snackbar) }) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                AppCard(Modifier.fillMaxWidth(), padding = PaddingValues(20.dp), spacing = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                            AppIcon(R.drawable.ic_upload, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("MangaFire export", style = MaterialTheme.typography.titleMedium)
                            Text("The CSV from MangaFire → Export", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(
                        "Safe to repeat with a newer export: new series are added and chapter counts only go up. " +
                            "Statuses and ratings you set in the app are never changed.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    PrimaryButton("Choose CSV file", onClick = { pick.launch(CSV_TYPES) }, icon = R.drawable.ic_upload, enabled = !running,
                        modifier = Modifier.fillMaxWidth())
                }
            }
            if (catalogVersion >= 0 && !graph.catalog.exists) item {
                AppCard(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh, spacing = 0.dp,
                    padding = PaddingValues(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
                    Text("The series catalogue isn't downloaded yet. Import still works, but rows without links match better with it, " +
                        "and it saves a slow lookup.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(end = 8.dp))
                    AppTextButton("Download it now", onClick = { CatalogScheduler.refreshNow(context) }, modifier = Modifier.offset(x = (-12).dp))
                }
            }
            when (val s = state) {
                is ImportState.Running -> item {
                    AppCard(Modifier.fillMaxWidth()) {
                        Text("Importing ${s.fileName}", style = MaterialTheme.typography.titleSmall)
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
                        s.log.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                is ImportState.Done -> item { Summary(s.fileName, s.report) { graph.imports.dismiss() } }
                is ImportState.Failed -> item {
                    AppCard(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.errorContainer, spacing = 4.dp) {
                        Text(s.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                        Row {
                            if (s.offline) AppTextButton("Open internet settings", onClick = { openInternetSettings(context) },
                                color = MaterialTheme.colorScheme.onErrorContainer)
                            AppTextButton("OK", onClick = { graph.imports.dismiss() }, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
                ImportState.Idle -> {}
            }
            val items = review.orEmpty()
            if (items.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionTitle("Needs your review (${items.size})")
                        Text("These rows couldn't be matched with confidence. Pick the right series, or leave it out. Nothing is guessed.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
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
    AppCard(Modifier.fillMaxWidth(), spacing = 12.dp) {
        Text("Imported $fileName", style = MaterialTheme.typography.titleSmall.copy(lineHeight = 22.sp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CountTile(r.added, "added", Modifier.weight(1f))
            CountTile(r.raised, "updated", Modifier.weight(1f))
            CountTile(r.review, "to review", Modifier.weight(1f), highlight = r.review > 0)
        }
        val more = listOfNotNull(
            "${r.total} rows in the file",
            "${r.unchanged} already up to date",
            r.skippedRemoved.takeIf { it > 0 }?.let { "$it skipped (you removed them)" },
            r.leftOut.takeIf { it > 0 }?.let { "$it left out (your earlier choice)" },
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(more.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (r.viaCounts.isNotEmpty()) Text("Matched by: " + r.viaCounts.entries.joinToString(" · ") { "${VIA[it.key] ?: it.key} ${it.value}" },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            r.raisedLines.take(5).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        AppTextButton("OK", onClick = onDismiss, modifier = Modifier.offset(x = (-12).dp))
    }
}

/** One of the three result numbers; "to review" is highlighted when there's something to do. */
@Composable
private fun CountTile(n: Int, label: String, modifier: Modifier, highlight: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.background(if (highlight) colors.primaryContainer else colors.surfaceContainerHigh, RoundedCornerShape(14.dp)).padding(12.dp),
    ) {
        Text("$n", style = MaterialTheme.typography.headlineSmall, color = if (highlight) colors.onPrimaryContainer else colors.onSurface)
        Text(label, style = MaterialTheme.typography.bodySmall, color = if (highlight) colors.onPrimaryContainer else colors.onSurfaceVariant)
    }
}

private val VIA = mapOf("link" to "links", "via_mal" to "MAL link", "via_mangadex" to "MangaUpdates link", "fuzzy" to "title", "manual" to "your earlier choice")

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

    var covers by remember(item.id) { mutableStateOf<Map<Int, SeriesRecord>>(emptyMap()) }
    LaunchedEffect(item.id) { covers = graph.recs.records(candidates.mapNotNull { it.anilistId }) }

    AppCard(Modifier.fillMaxWidth(), spacing = 10.dp) {
        Text(row.title, style = MaterialTheme.typography.titleMedium)
        Text("CSV line ${row.line} · ${row.folder} · ${row.chapters} ch", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            REASONS[item.reason] ?: item.reason,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
        )
        if (item.detail.isNotBlank()) Text(item.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        candidates.forEach { c ->
            val rec = c.anilistId?.let { covers[it] }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CoverBox(rec?.coverUrl, c.title, Modifier.size(40.dp, 58.dp), RoundedCornerShape(6.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(c.title, style = MaterialTheme.typography.labelMedium)
                    val bits = listOfNotNull(
                        rec?.subtitle()?.ifEmpty { null },
                        c.anilistId?.let { "AniList $it" } ?: if (c.note.isEmpty()) "MangaUpdates only" else null,
                        c.score.takeIf { it > 0 }?.let { "match ${(it * 100).toInt()}%" },
                        c.note.ifEmpty { null },
                    )
                    Text(bits.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AppTextButton("This one", enabled = enabled, onClick = { if (needsStatus) pending = c else choose(c, null) })
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.offset(x = (-12).dp)) {
            AppTextButton("Other AniList link…", enabled = enabled, onClick = { askLink = true })
            AppTextButton("Leave out", enabled = enabled, onClick = { onChoice(ReviewChoice.Dismiss) })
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
