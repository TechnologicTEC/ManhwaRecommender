package com.manhwarec.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.manhwarec.model.LibraryStatus
import com.manhwarec.model.SeriesRecord
import kotlin.math.roundToInt

/** A series cover, [width] wide and about 1.45 times as tall, or a letter tile when there's no picture. */
@Composable
fun Cover(url: String?, title: String, width: Dp = 48.dp, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(if (width < 64.dp) 6.dp else 12.dp)) {
    CoverBox(url, title, modifier.size(width, width * 1.45f), shape)
}

/**
 * A cover filling [modifier]'s size (the real AniList art, cropped to fit). Without a picture it's a
 * surface-high tile with the title's first letter.
 */
@Composable
fun CoverBox(url: String?, title: String, modifier: Modifier, shape: Shape = RoundedCornerShape(12.dp)) {
    val m = modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
    if (url != null) {
        AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = m)
    } else {
        Box(m, contentAlignment = Alignment.Center) {
            Text(title.take(1).uppercase(), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val kinds = mapOf("KR" to "Manhwa", "JP" to "Manga", "CN" to "Manhua", "TW" to "Manhua")
private val statuses = mapOf("RELEASING" to "ongoing", "FINISHED" to "completed", "HIATUS" to "on hiatus", "CANCELLED" to "cancelled", "NOT_YET_RELEASED" to "not yet released")

/** "Manhwa", "Manga"… (or AniList's format when the country is unknown). */
fun SeriesRecord.kindLabel(): String? = kinds[country] ?: format?.lowercase()?.replaceFirstChar { it.uppercase() }

/** "Manhwa · 2019 · ongoing · 120 ch" */
fun SeriesRecord.subtitle(): String = listOfNotNull(
    kindLabel(),
    startYear?.toString(),
    statuses[status],
    chapters?.let { "$it ch" },
).joinToString(" · ")

/**
 * A small dot in the status's colour, always next to the status's name (never the only sign of it).
 * Plan to Read is a ring: nothing read yet. [onColor] replaces the colour on a filled terracotta chip.
 */
@Composable
fun StatusDot(status: LibraryStatus, modifier: Modifier = Modifier, size: Dp = 8.dp, onColor: androidx.compose.ui.graphics.Color? = null) {
    val c = onColor ?: MaterialTheme.extended.status.getValue(status)
    val m = modifier.size(size)
    if (status == LibraryStatus.PLAN_TO_READ) Box(m.border(1.5.dp, c, CircleShape)) else Box(m.background(c, CircleShape))
}

/** "● Tried": the dot and the status's name. */
@Composable
fun StatusLabel(status: LibraryStatus, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.labelMedium, dot: Dp = 8.dp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StatusDot(status, size = dot)
        Text(status.label, style = style)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatusChips(selected: LibraryStatus?, onSelect: (LibraryStatus) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LibraryStatus.entries.forEach { s ->
            PillChip(s.label, selected = s == selected, onClick = { onSelect(s) }, leading = { StatusDot(s) })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RatingChips(rating: Int?, onChange: (Int?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PillChip("None", selected = rating == null, onClick = { onChange(null) }, showCheck = false)
        (1..10).forEach { n -> PillChip("$n", selected = rating == n, onClick = { onChange(n) }, showCheck = false) }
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
                        StatusLabel(s, MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(choice) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

fun shortDate(ms: Long): String = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(ms))

/** "120K", "3.1K", "1.2M", "940": a count short enough for a stat tile or a chart label. [precise] keeps a decimal: "121.4K". */
fun shortNumber(n: Int, precise: Boolean = false): String {
    fun one(d: Double): String = ((d * 10).roundToInt() / 10.0).let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }
    val a = kotlin.math.abs(n)
    val sign = if (n < 0) "−" else ""
    return sign + when {
        a >= 1_000_000 -> one(a / 1_000_000.0) + "M"
        a >= 10_000 && !precise -> (a / 1000.0).roundToInt().toString() + "K"
        a >= 1_000 -> one(a / 1_000.0) + "K"
        else -> a.toString()
    }
}
