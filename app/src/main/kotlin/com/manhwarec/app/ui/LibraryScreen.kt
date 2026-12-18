package com.manhwarec.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.R
import com.manhwarec.app.data.RetryUi
import com.manhwarec.app.graph
import com.manhwarec.library.LibraryQuery
import com.manhwarec.library.LibraryRow
import com.manhwarec.library.LibrarySort
import com.manhwarec.library.RatingFilter
import com.manhwarec.library.query
import com.manhwarec.library.SORT_THROUGH_STATUSES
import com.manhwarec.library.toRate
import com.manhwarec.library.toSort
import com.manhwarec.model.LibraryStatus

@Composable
fun LibraryScreen(
    onEdit: (String) -> Unit, onAdd: () -> Unit, onRate: () -> Unit, onSort: () -> Unit, onImport: () -> Unit,
    onRetry: () -> Unit = {},
) {
    val graph = LocalContext.current.graph
    val rows by graph.library.rows.collectAsStateWithLifecycle()
    val grid by graph.prefs.libraryGrid.collectAsStateWithLifecycle()
    var status by rememberSaveable { mutableStateOf<LibraryStatus?>(null) }
    var sort by rememberSaveable { mutableStateOf(LibrarySort.RECENTLY_UPDATED) }
    var rating by rememberSaveable { mutableStateOf(RatingFilter.ANY) }
    var text by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    val toRate = rows?.toRate()?.size ?: 0
    val all = rows

    Scaffold(
        contentWindowInsets = WindowInsets.statusBars,
        floatingActionButton = {
            if (!all.isNullOrEmpty()) ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { AppIcon(R.drawable.ic_add, null) },
                text = { Text("Add", style = MaterialTheme.typography.labelLarge) },
                shape = RoundedCornerShape(18.dp),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp),
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
            ScreenHeader("Library", bottom = 0.dp) {
                if (!all.isNullOrEmpty()) {
                    RoundIconButton(R.drawable.ic_search, if (searching) "Close search" else "Search by title",
                        onClick = { searching = !searching; if (!searching) text = "" })
                    Box {
                        RoundIconButton(R.drawable.ic_star, "Rate finished series", onClick = onRate)
                        if (toRate > 0) Text(
                            "$toRate", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.offset(x = 26.dp, y = 6.dp).heightIn(min = 18.dp)
                                .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(9.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            when {
                all == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                all.isEmpty() -> EmptyLibrary(onImport, onAdd)
                else -> {
                    if (searching || text.isNotEmpty()) {
                        val focus = remember { FocusRequester() }
                        LaunchedEffect(Unit) { if (text.isEmpty()) focus.requestFocus() }
                        OutlinedTextField(
                            value = text, onValueChange = { text = it }, singleLine = true,
                            placeholder = { Text("Filter by title") },
                            leadingIcon = { AppIcon(R.drawable.ic_search, null) },
                            trailingIcon = { if (text.isNotEmpty()) AppTextButton("Clear", onClick = { text = "" }) },
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp).focusRequester(focus),
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PillChip("All ${all.size}", selected = status == null, onClick = { status = null }, showCheck = false)
                        LibraryStatus.entries.forEach { s ->
                            val n = all.count { it.status == s }
                            PillChip("${s.label} $n", selected = status == s, onClick = { status = if (status == s) null else s }, showCheck = false,
                                leading = { on -> StatusDot(s, onColor = if (on) MaterialTheme.colorScheme.onPrimary else null) })
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Picker(sort.label, LibrarySort.entries.map { it to it.label }) { sort = it }
                        Picker(rating.label, RatingFilter.entries.map { it to it.label }) { rating = it }
                        Spacer(Modifier.weight(1f))
                        RoundIconButton(
                            if (grid) R.drawable.ic_list else R.drawable.ic_grid, if (grid) "Show as a list" else "Show as a cover grid",
                            onClick = { graph.prefs.setLibraryGrid(!grid) }, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val toSort = all.toSort().size
                    if (status in SORT_THROUGH_STATUSES && toSort > 0) {
                        TonalButton(
                            "Sort dropped & on-hold ($toSort)", onSort, icon = R.drawable.ic_list,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp).fillMaxWidth(),
                        )
                    }
                    if (status == LibraryStatus.TRIED) {
                        val (retry, _) = rememberRetry()
                        val n = (retry as? RetryUi.Ready)?.result?.items?.size
                        TonalButton(
                            if (n == null) "Worth another try" else "Worth another try ($n)", onRetry, icon = R.drawable.ic_sparkle,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp).fillMaxWidth(),
                        )
                    }
                    val shown = all.query(LibraryQuery(status, rating, sort, text))
                    if (shown.isEmpty()) {
                        StatusPanel("Nothing matches these filters", "No series in your library fits them.", action = "Show everything",
                            onAction = { status = null; rating = RatingFilter.ANY; text = "" })
                    } else if (grid) {
                        LazyVerticalGrid(
                            GridCells.Fixed(3), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            items(shown, key = { it.key }) { r -> LibraryTile(r, Modifier.animateItem()) { onEdit(r.key) } }
                        }
                    } else {
                        LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                            items(shown, key = { it.key }) { r -> LibraryItem(r) { onEdit(r.key) }; HorizontalDivider(color = MaterialTheme.colorScheme.outline) }
                        }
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
        AppTextButton(label, onClick = { open = true }, color = MaterialTheme.colorScheme.onSurface, trailingIcon = R.drawable.ic_expand)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (v, l) -> DropdownMenuItem(text = { Text(l) }, onClick = { onPick(v); open = false }) }
        }
    }
}

/** How far through a series you are, 0–1; null when its length isn't known. Completed counts as all of it. */
private fun LibraryRow.progress(): Float? = when {
    status == LibraryStatus.COMPLETED -> 1f
    else -> record?.chapters?.takeIf { it > 0 }?.let { (entry.chaptersRead.toFloat() / it).coerceIn(0f, 1f) }
}

/** "Reading · ch 88". */
private fun LibraryRow.caption(): String =
    listOfNotNull(status.label, if (entry.chaptersRead > 0) "ch ${entry.chaptersRead}" else null).joinToString(" · ")

/** A grid cell: cover with your rating, a reading-progress bar, title and "Status · ch N". */
@Composable
private fun LibraryTile(r: LibraryRow, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val ext = MaterialTheme.extended
    Column(modifier.clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(100f / 145f)) {
            CoverBox(r.record?.coverUrl, r.title, Modifier.matchParentSize(), RoundedCornerShape(12.dp))
            r.entry.rating?.let { stars ->
                Row(
                    Modifier.align(Alignment.BottomStart).padding(6.dp).background(ext.coverScrim, RoundedCornerShape(8.dp))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    AppIcon(R.drawable.ic_star, null, size = 12.dp, tint = ext.star)
                    Text("$stars", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.ExtraBold), color = ext.onCover)
                }
            }
        }
        val p = r.progress()
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            if (p != null && p > 0f) Box(
                Modifier.fillMaxWidth(p).fillMaxHeight()
                    .background(if (r.status == LibraryStatus.COMPLETED) ext.trendUp else MaterialTheme.colorScheme.primary),
            )
        }
        Column {
            Text(r.title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                StatusDot(r.status, size = 7.dp)
                Text(r.caption(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The list view: v1's rows, for anyone who prefers them. */
@Composable
private fun LibraryItem(r: LibraryRow, onClick: () -> Unit) {
    val details = listOfNotNull(r.caption(), r.entry.rating?.let { "★ $it" }).joinToString(" · ")
    ListItem(
        headlineContent = { Text(r.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusDot(r.status)
                Text(details, style = MaterialTheme.typography.bodySmall)
            }
        },
        leadingContent = { Cover(r.record?.coverUrl, r.title) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** No series yet: a fan of three cover shapes, and the two ways to fill the library. */
@Composable
private fun EmptyLibrary(onImport: () -> Unit, onAdd: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 32.dp, end = 32.dp, top = 96.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CoverFan()
        Text("Your library is empty", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            "Import your MangaFire export to get picks based on what you've read, or add series one at a time.",
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PrimaryButton("Import MangaFire CSV", onImport, icon = R.drawable.ic_upload)
            AppTextButton("Add a series", onAdd, icon = R.drawable.ic_add, modifier = Modifier.heightIn(min = 48.dp))
        }
    }
}

/** Three blank covers fanned out, the middle one with a book: drawn with plain shapes. */
@Composable
private fun CoverFan() {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    val border = BorderStroke(1.dp, colors.outline)
    Box(Modifier.size(220.dp, 180.dp).clipToBounds()) {
        // Card centres from the Figma frame: left (49.9, 98.6) turned 14°, right (167.3, 75.3) turned −14°.
        Box(Modifier.offset(x = 1.9.dp, y = 29.6.dp).size(96.dp, 138.dp).rotate(14f).border(border, shape).background(colors.surfaceContainerHigh, shape))
        Box(Modifier.offset(x = 119.3.dp, y = 6.3.dp).size(96.dp, 138.dp).rotate(-14f).border(border, shape).background(colors.surfaceContainerHigh, shape))
        Box(
            Modifier.offset(x = 62.dp, y = 20.dp).size(96.dp, 138.dp).background(colors.primaryContainer, shape).border(border, shape),
            contentAlignment = Alignment.Center,
        ) { AppIcon(R.drawable.ic_book, null, size = 32.dp, tint = colors.onPrimaryContainer) }
    }
}
