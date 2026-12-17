package com.manhwarec.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.graph
import com.manhwarec.library.LibraryQuery
import com.manhwarec.library.LibraryRow
import com.manhwarec.library.LibrarySort
import com.manhwarec.library.RatingFilter
import com.manhwarec.library.query
import com.manhwarec.library.toRate
import com.manhwarec.model.LibraryStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(onEdit: (String) -> Unit, onAdd: () -> Unit, onRate: () -> Unit, onImport: () -> Unit) {
    val graph = LocalContext.current.graph
    val rows by graph.library.rows.collectAsStateWithLifecycle()
    var status by rememberSaveable { mutableStateOf<LibraryStatus?>(null) }
    var sort by rememberSaveable { mutableStateOf(LibrarySort.RECENTLY_UPDATED) }
    var rating by rememberSaveable { mutableStateOf(RatingFilter.ANY) }
    var text by rememberSaveable { mutableStateOf("") }
    val toRate = rows?.toRate()?.size ?: 0

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("My Library") },
                actions = {
                    IconButton(onClick = onRate) {
                        BadgedBox(badge = { if (toRate > 0) Badge { Text("$toRate") } }) {
                            Icon(Icons.Default.Star, contentDescription = "Rate finished series")
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onAdd, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Add") })
        },
    ) { padding ->
        val all = rows
        Column(Modifier.padding(padding).fillMaxSize()) {
            when {
                all == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                all.isEmpty() -> EmptyLibrary(onImport, onAdd)
                else -> {
                    OutlinedTextField(
                        value = text, onValueChange = { text = it }, singleLine = true,
                        placeholder = { Text("Filter by title") },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { text = "" }) { Icon(Icons.Default.Clear, "Clear") } },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    )
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = status == null, onClick = { status = null }, label = { Text("All ${all.size}") })
                        LibraryStatus.entries.forEach { s ->
                            val n = all.count { it.status == s }
                            FilterChip(selected = status == s, onClick = { status = if (status == s) null else s }, label = { Text("${s.label} $n") })
                        }
                    }
                    Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Picker("Sort: ${sort.label}", LibrarySort.entries.map { it to it.label }) { sort = it }
                        Picker(rating.label, RatingFilter.entries.map { it to it.label }) { rating = it }
                    }
                    val shown = all.query(LibraryQuery(status, rating, sort, text))
                    if (shown.isEmpty()) {
                        StatusPanel("Nothing matches these filters", "No series in your library fits them.", action = "Show everything",
                            onAction = { status = null; rating = RatingFilter.ANY; text = "" })
                    }
                    LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
                        items(shown, key = { it.key }) { r -> LibraryItem(r) { onEdit(r.key) }; HorizontalDivider() }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> Picker(label: String, options: List<Pair<T, String>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text(label); Icon(Icons.Default.ArrowDropDown, null) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (v, l) -> DropdownMenuItem(text = { Text(l) }, onClick = { onPick(v); open = false }) }
        }
    }
}

@Composable
private fun LibraryItem(r: LibraryRow, onClick: () -> Unit) {
    val e = r.entry
    val details = listOfNotNull(
        r.status.label,
        if (e.chaptersRead > 0) "ch ${e.chaptersRead}" else null,
        e.rating?.let { "★ $it" },
    ).joinToString(" · ")
    ListItem(
        headlineContent = { Text(r.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(details) },
        leadingContent = { Cover(r.record?.coverUrl, r.title) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun EmptyLibrary(onImport: () -> Unit, onAdd: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Your library is empty", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text("Import your MangaFire export, or add series one at a time.", textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onImport) { Text("Import MangaFire CSV") }
        TextButton(onClick = onAdd) { Text("Add a series") }
    }
}
