package com.manhwarec.app.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.graph
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesKey
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditScreen(key: String, onBack: () -> Unit, onDetails: (Int) -> Unit) {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val rows by graph.library.rows.collectAsStateWithLifecycle()
    val row = rows?.firstOrNull { it.key == key }

    var status by rememberSaveable(row != null) { mutableStateOf(row?.status) }
    var chapters by rememberSaveable(row != null) { mutableStateOf(row?.entry?.chaptersRead?.toString() ?: "") }
    var rating by rememberSaveable(row != null) { mutableStateOf(row?.entry?.rating) }
    var confirmRemove by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            AppTopBar("Edit", onBack) {
                if (row != null) IconButton(onClick = { confirmRemove = true }) { Icon(Icons.Default.Delete, "Remove from library") }
            }
        },
    ) { padding ->
        if (row == null) {
            if (rows != null && !removing) Text("This series isn't in your library any more.", Modifier.padding(padding).padding(24.dp))
            return@Scaffold
        }
        val chaptersNum = chapters.toIntOrNull()
        val changed = status != row.status || chaptersNum != row.entry.chaptersRead || rating != row.entry.rating
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp)) {
            Row {
                Cover(row.record?.coverUrl, row.title, width = 96.dp)
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(row.title, style = MaterialTheme.typography.titleLarge)
                    row.record?.let { Text(it.subtitle(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    val others = row.record?.titles?.all().orEmpty().filter { it != row.title }.take(2)
                    if (others.isNotEmpty()) Text(others.joinToString(" / "), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("Added ${shortDate(row.entry.addedAt)} · updated ${shortDate(row.entry.updatedAt)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(20.dp))
            Text("Status", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 4.dp))
            StatusChips(status) { status = it }
            Spacer(Modifier.height(16.dp))
            Text("Chapters read", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TonalButton("−", onClick = { chapters = ((chaptersNum ?: 0) - 1).coerceAtLeast(0).toString() }, height = 48.dp)
                OutlinedTextField(
                    value = chapters, onValueChange = { v -> chapters = v.filter(Char::isDigit).take(5) },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.width(110.dp),
                )
                TonalButton("+", onClick = { chapters = ((chaptersNum ?: 0) + 1).toString() }, height = 48.dp)
            }
            Text("Re-importing your MangaFire export only ever raises this number.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Text("Your rating", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 4.dp))
            RatingChips(rating) { rating = it }
            Spacer(Modifier.height(20.dp))
            PrimaryButton(
                "Save", enabled = changed && chaptersNum != null && status != null,
                onClick = { scope.launch { graph.library.update(key, status!!, chaptersNum!!, rating); onBack() } },
                modifier = Modifier.fillMaxWidth(),
            )
            SeriesKey.anilistIdOf(key)?.let { id ->
                Row {
                    AppTextButton("Series details", onClick = { onDetails(id) })
                    AppTextButton("Open on AniList", onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, "https://anilist.co/manga/$id".toUri())) })
                }
            }
            row.record?.description?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 8, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    if (confirmRemove && row != null) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove from library?") },
            text = { Text("\"${row.title}\" will be removed and future imports won't add it back. You can allow it again in Settings.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false; removing = true
                    scope.launch { graph.library.remove(key); onBack() }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}
