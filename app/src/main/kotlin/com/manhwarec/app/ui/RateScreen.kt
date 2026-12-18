package com.manhwarec.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.graph
import com.manhwarec.library.LibraryRow
import com.manhwarec.library.toRate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Rate your finished series one card at a time: tap 1–10, or swipe the card away to skip it. */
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
            AppTopBar("Rate finished", onBack) {
                if (current != null) Text("${queue.size} to go", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 12.dp))
            }
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (rows == null) return@Column
            if (current == null) {
                Spacer(Modifier.height(48.dp))
                Text(if (rated.isNotEmpty()) "Done: ${rated.size} rated" else "Nothing to rate", style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (skipped.isNotEmpty()) "You skipped ${skipped.size}. They'll be here next time."
                    else "Every Completed series in your library has a rating.",
                    style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                PrimaryButton("Back to library", onBack)
                return@Column
            }
            Progress(done = rated.size + skipped.size, total = rated.size + skipped.size + queue.size)
            key(current.key) {
                var picked by remember { mutableStateOf<Int?>(null) }
                SwipeCard(current) { skipped = skipped + current.key }
                Column(Modifier.padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("How good was it?", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    ScoreGrid(picked) { n ->
                        if (picked == null) {
                            picked = n
                            scope.launch {
                                graph.library.setRating(current.key, n)
                                delay(180) // long enough to see which score was taken
                                rated = rated + current.key
                            }
                        }
                    }
                    Row(Modifier.widthIn(max = 328.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text("1 · not for me", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f))
                        Text("10 · all-time favourite", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                    }
                    AppTextButton("Skip for now", onClick = { skipped = skipped + current.key })
                }
            }
        }
    }
}

/** One short bar per series in this round; the ones done are terracotta. Past 30 it's one bar. */
@Composable
internal fun Progress(done: Int, total: Int) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (total <= 30) repeat(total) { i ->
            Box(Modifier.weight(1f).height(4.dp).background(if (i < done) colors.primary else colors.surfaceContainerHigh, RoundedCornerShape(2.dp)))
        } else Box(Modifier.weight(1f).height(4.dp).background(colors.surfaceContainerHigh, RoundedCornerShape(2.dp))) {
            Box(Modifier.fillMaxWidth(done.toFloat() / total).height(4.dp).background(colors.primary, RoundedCornerShape(2.dp)))
        }
    }
}

/** 1–10 as two rows of five round 56 dp buttons; the chosen one fills terracotta. */
@Composable
private fun ScoreGrid(picked: Int?, onPick: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(1..5, 6..10).forEach { range ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                range.forEach { n ->
                    val on = picked == n
                    Surface(
                        onClick = { onPick(n) }, shape = CircleShape, modifier = Modifier.size(56.dp).semantics { contentDescription = "Rate it $n out of 10" },
                        color = if (on) colors.primary else colors.surfaceContainerHigh, contentColor = if (on) colors.onPrimary else colors.onSurface,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("$n", style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.ExtraBold))
                        }
                    }
                }
            }
        }
    }
}

/** "Completed · 2017 · you read all 210 chapters". */
private fun LibraryRow.readLine(): String {
    val total = record?.chapters
    val read = entry.chaptersRead
    val reading = when {
        total != null && read >= total -> "you read all $total chapters"
        read > 0 -> "you read $read chapters"
        else -> null
    }
    return listOfNotNull(status.label, record?.startYear?.toString(), reading).joinToString(" · ")
}

/** Drag sideways past a third of the width to fling it away and call [onSkip]; less springs back. */
@Composable
internal fun Modifier.swipeToSkip(key: Any, onSkip: () -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val offset = remember(key) { Animatable(0f) }
    return graphicsLayer { translationX = offset.value; rotationZ = offset.value / 40f; alpha = 1f - (abs(offset.value) / 1200f).coerceAtMost(0.6f) }
        .pointerInput(key) {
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
        }
}

@Composable
private fun SwipeCard(row: LibraryRow, onSkip: () -> Unit) {
    val ext = MaterialTheme.extended
    Column(
        Modifier.fillMaxWidth().padding(top = 12.dp).swipeToSkip(row.key, onSkip),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val shape = RoundedCornerShape(20.dp)
        CoverBox(
            row.record?.coverUrl, row.title,
            Modifier.size(208.dp, 300.dp).shadow(28.dp, shape, ambientColor = ext.glow, spotColor = ext.glow),
            shape,
        )
        Text(row.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp, start = 14.dp, end = 14.dp))
        Text(row.readLine(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Text("Swipe the card to skip", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
