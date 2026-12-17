package com.manhwarec.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.graph
import com.manhwarec.library.LibraryRow
import com.manhwarec.library.toRate
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Rate your finished series one card at a time: tap 1–10, or swipe the card away to skip it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RateScreen(onBack: () -> Unit) {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    val rows by graph.library.rows.collectAsStateWithLifecycle()
    var skipped by rememberSaveable { mutableStateOf(listOf<String>()) }
    var rated by rememberSaveable { mutableStateOf(listOf<String>()) }
    val queue = rows.orEmpty().toRate().filter { it.key !in skipped && it.key !in rated }
    val current = queue.firstOrNull()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Rate finished") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (rows == null) return@Column
            if (current == null) {
                Spacer(Modifier.height(48.dp))
                Text(if (rated.isNotEmpty()) "Done: ${rated.size} rated" else "Nothing to rate", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (skipped.isNotEmpty()) "You skipped ${skipped.size}. They'll be here next time."
                    else "Every Completed series in your library has a rating.",
                    textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = onBack) { Text("Back to library") }
                return@Column
            }
            Text("${queue.size} to go · swipe to skip", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            key(current.key) { SwipeCard(current) { skipped = skipped + current.key } }
            Spacer(Modifier.height(20.dp))
            Text("How good was it?", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            listOf(1..5, 6..10).forEach { range ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                    range.forEach { n ->
                        FilledTonalButton(onClick = { rated = rated + current.key; scope.launch { graph.library.setRating(current.key, n) } }, modifier = Modifier.size(56.dp), contentPadding = PaddingValues(0.dp)) {
                            Text("$n")
                        }
                    }
                }
            }
            TextButton(onClick = { skipped = skipped + current.key }) { Text("Skip") }
        }
    }
}

@Composable
private fun SwipeCard(row: LibraryRow, onSkip: () -> Unit) {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    Card(
        Modifier.fillMaxWidth()
            .graphicsLayer { translationX = offset.value; rotationZ = offset.value / 40f; alpha = 1f - (abs(offset.value) / 1200f).coerceAtMost(0.6f) }
            .pointerInput(row.key) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (abs(offset.value) > size.width / 3f) {
                                offset.animateTo(if (offset.value > 0) size.width * 1.5f else -size.width * 1.5f)
                                onSkip()
                            } else offset.animateTo(0f)
                        }
                    },
                    onHorizontalDrag = { change, drag -> change.consume(); scope.launch { offset.snapTo(offset.value + drag) } },
                )
            },
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Cover(row.record?.coverUrl, row.title, width = 150.dp)
            Spacer(Modifier.height(12.dp))
            Text(row.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
            row.record?.let { Text(it.subtitle(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (row.entry.chaptersRead > 0) Text("You read ${row.entry.chaptersRead} chapters", style = MaterialTheme.typography.bodySmall)
        }
    }
}
