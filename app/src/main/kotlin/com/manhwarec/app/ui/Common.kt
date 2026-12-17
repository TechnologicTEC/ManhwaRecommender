package com.manhwarec.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesRecord

/** A series cover, or a plain tile with the first letter when there's no picture. */
@Composable
fun Cover(url: String?, title: String, width: Dp = 48.dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(6.dp)
    val m = modifier.size(width, width * 1.45f).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
    if (url != null) {
        AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = m)
    } else {
        Box(m, contentAlignment = Alignment.Center) {
            Text(title.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val kinds = mapOf("KR" to "Manhwa", "JP" to "Manga", "CN" to "Manhua", "TW" to "Manhua")
private val statuses = mapOf("RELEASING" to "ongoing", "FINISHED" to "completed", "HIATUS" to "on hiatus", "CANCELLED" to "cancelled", "NOT_YET_RELEASED" to "not yet released")

/** "Manhwa · 2019 · ongoing · 120 ch" */
fun SeriesRecord.subtitle(): String = listOfNotNull(
    kinds[country] ?: format?.lowercase()?.replaceFirstChar { it.uppercase() },
    startYear?.toString(),
    statuses[status],
    chapters?.let { "$it ch" },
).joinToString(" · ")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatusChips(selected: LibraryStatus?, onSelect: (LibraryStatus) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LibraryStatus.entries.forEach { s ->
            FilterChip(selected = s == selected, onClick = { onSelect(s) }, label = { Text(s.label) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RatingChips(rating: Int?, onChange: (Int?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = rating == null, onClick = { onChange(null) }, label = { Text("None") })
        (1..10).forEach { n -> FilterChip(selected = rating == n, onClick = { onChange(n) }, label = { Text("$n") }) }
    }
}

/** Asks which status to use; [onPick] gets the choice. */
@Composable
fun StatusDialog(title: String, initial: LibraryStatus = LibraryStatus.READING, onDismiss: () -> Unit, onPick: (LibraryStatus) -> Unit) {
    var choice by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                LibraryStatus.entries.forEach { s ->
                    Row(Modifier.fillMaxWidth().clickable { choice = s }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = choice == s, onClick = { choice = s })
                        Text(s.label)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(choice) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

fun shortDate(ms: Long): String = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(ms))
