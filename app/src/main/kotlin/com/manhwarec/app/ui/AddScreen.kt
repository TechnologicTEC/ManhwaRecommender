package com.manhwarec.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.manhwarec.app.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.data.SearchHit
import com.manhwarec.app.data.isNetworkProblem
import com.manhwarec.app.graph
import com.manhwarec.library.AddOutcome
import com.manhwarec.model.SeriesKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Add a series by searching any of its titles: the catalogue first, then AniList on request. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddScreen(onBack: () -> Unit) {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val rows by graph.library.rows.collectAsStateWithLifecycle()
    val inLibrary = rows.orEmpty().map { it.key }.toSet()

    var query by rememberSaveable { mutableStateOf("") }
    var local by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var online by remember { mutableStateOf<List<SearchHit>?>(null) }
    var onlineQuery by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf<SearchHit?>(null) }
    val focus = remember { FocusRequester() }

    var preparing by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(Unit) { graph.search.warmUp(); preparing = false }
    LaunchedEffect(query) {
        if (query.trim().length < 2) { local = emptyList(); return@LaunchedEffect }
        delay(250)
        local = graph.search.catalogue(query)
    }

    fun searchOnline() {
        val q = query.trim()
        if (q.length < 2 || busy) return
        busy = true
        scope.launch {
            try {
                online = graph.search.anilist(q); onlineQuery = q
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                snackbar.showSnackbar(if (isNetworkProblem(e)) "No internet connection, so AniList can't be searched right now."
                    else "AniList search failed: ${e.message ?: e}")
            } finally { busy = false }
        }
    }

    Scaffold(
        topBar = { AppTopBar("Add a series", onBack) },
        snackbarHost = { AppSnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            OutlinedTextField(
                value = query, onValueChange = { query = it; online = null }, singleLine = true,
                placeholder = { Text("Any title: English, romanised, Korean or Japanese") },
                leadingIcon = { AppIcon(R.drawable.ic_search, null) },
                trailingIcon = { if (query.isNotEmpty()) AppTextButton("Clear", onClick = { query = ""; online = null }) },
                shape = RoundedCornerShape(24.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { searchOnline() }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus),
            )
            if (busy || (preparing && query.trim().length >= 2)) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                if (preparing) Text("Preparing search…", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
            }
            val onlineExtra = online.orEmpty().filter { o -> local.none { it.record.anilistId == o.record.anilistId } }
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                if (query.trim().length >= 2 && local.isEmpty() && !graph.catalog.exists) item {
                    Text("The catalogue hasn't been downloaded yet, so only AniList search works.",
                        Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(local, key = { "c" + it.record.anilistId }) { hit -> HitRow(hit, SeriesKey.anilist(hit.record.anilistId) in inLibrary) { adding = hit } }
                if (online != null) {
                    item { SectionLabel(if (onlineExtra.isEmpty()) "Nothing more on AniList for \"$onlineQuery\"" else "More from AniList") }
                    items(onlineExtra, key = { "a" + it.record.anilistId }) { hit -> HitRow(hit, SeriesKey.anilist(hit.record.anilistId) in inLibrary) { adding = hit } }
                }
                if (query.trim().length >= 2 && online == null) item {
                    TonalButton("Not here? Search AniList", onClick = { searchOnline() }, enabled = !busy, height = 48.dp, modifier = Modifier.padding(16.dp))
                }
            }
        }
    }

    adding?.let { hit ->
        StatusDialog(title = hit.record.displayTitle, onDismiss = { adding = null }) { status ->
            adding = null
            scope.launch {
                val outcome = graph.library.add(hit.record, hit.muSeriesId, status)
                snackbar.showSnackbar(when (outcome) {
                    is AddOutcome.Added -> "Added \"${hit.record.displayTitle}\" as ${status.label}"
                    is AddOutcome.AlreadyInLibrary -> "Already in your library"
                })
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
}

@Composable
private fun HitRow(hit: SearchHit, inLibrary: Boolean, onAdd: () -> Unit) {
    val r = hit.record
    val alt = r.titles.all().firstOrNull { it != r.displayTitle && it != r.titles.native }
    ListItem(
        headlineContent = { Text(r.displayTitle, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(listOfNotNull(r.subtitle().ifEmpty { null }, alt).joinToString("\n"), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        leadingContent = { Cover(r.coverUrl, r.displayTitle) },
        trailingContent = {
            if (inLibrary) Text("In library", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else TonalButton("Add", onAdd, icon = R.drawable.ic_add)
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
    )
    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
}
