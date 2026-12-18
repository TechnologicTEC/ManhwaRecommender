package com.manhwarec.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.graph
import com.manhwarec.db.LibraryEntryEntity
import com.manhwarec.library.LibraryRow
import com.manhwarec.library.toSort
import com.manhwarec.model.LibraryStatus
import kotlinx.coroutines.launch

/** The three choices, in this order. Tried first: it's what this screen is for. */
internal val SORT_CHOICES = listOf(
    LibraryStatus.TRIED to "Sampled it, not hooked yet. Might come back.",
    LibraryStatus.DROPPED to "Not for me.",
    LibraryStatus.ON_HOLD to "Hooked, just paused for now.",
)

/** One decision, for Undo. [previous] is the entry before a status change (null when kept or skipped). */
private data class SortStep(val key: String, val previous: LibraryEntryEntity?, val picked: LibraryStatus?)

/**
 * Sort dropped & on-hold: one Dropped or On-hold series at a time, to move to Tried, keep, or move
 * between the two. Nothing is pre-selected or suggested (chapter counts aren't even shown: they're
 * unreliable). A change is your own edit, so a re-import never undoes it.
 */
@Composable
fun SortScreen(onBack: () -> Unit) {
    val graph = LocalContext.current.graph
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val rows by graph.library.rows.collectAsStateWithLifecycle()
    // Decided this round: keys, and the status picked for each (same order). Kept across rotation.
    var done by rememberSaveable { mutableStateOf(listOf<String>()) }
    var picks by rememberSaveable { mutableStateOf(listOf<String>()) }
    var skipped by rememberSaveable { mutableStateOf(listOf<String>()) }
    val history = remember { mutableStateListOf<SortStep>() }
    var busy by remember { mutableStateOf(false) }
    val queue = rows.orEmpty().toSort().filter { it.key !in done && it.key !in skipped }
    val current = queue.firstOrNull()

    fun undo() {
        if (busy) return
        val step = history.removeLastOrNull() ?: return
        busy = true
        snackbar.currentSnackbarData?.dismiss()
        scope.launch {
            step.previous?.let { graph.library.putBack(it) }
            if (step.picked == null) skipped = skipped - step.key
            else {
                val i = done.lastIndexOf(step.key)
                if (i >= 0) { done = done.filterIndexed { n, _ -> n != i }; picks = picks.filterIndexed { n, _ -> n != i } }
            }
            busy = false
        }
    }

    fun pick(row: LibraryRow, status: LibraryStatus) {
        if (busy) return
        busy = true
        scope.launch {
            val previous = if (status != row.status) graph.library.setStatus(row.key, status) else null
            history += SortStep(row.key, previous, status)
            done = done + row.key
            picks = picks + status.name
            busy = false
            snackbar.currentSnackbarData?.dismiss()
            launch {
                val msg = if (previous != null) "\"${row.title}\" is now ${status.label}" else "Kept as ${status.label}"
                if (snackbar.showSnackbar(msg, "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) undo()
            }
        }
    }

    fun skip(row: LibraryRow) {
        if (busy) return
        history += SortStep(row.key, null, null)
        skipped = skipped + row.key
    }

    Scaffold(
        topBar = {
            AppTopBar("Dropped & on-hold", onBack) {
                if (history.isNotEmpty()) AppTextButton("Undo", onClick = ::undo)
            }
        },
        snackbarHost = { AppSnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (rows == null) return@Column
            val total = done.size + skipped.size + queue.size
            if (current == null) {
                SortDone(picks.map(LibraryStatus::valueOf), skipped.size, onBack)
                return@Column
            }
            Progress(done = done.size + skipped.size, total = total)
            Text("${done.size + skipped.size + 1} of $total · ${queue.size} to go", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            key(current.key) {
                SortCard(current, onPick = { pick(current, it) }, onSkip = { skip(current) })
            }
        }
    }
}

/** The series and its choices. Stateless, so it can be tested on its own. */
@Composable
internal fun SortCard(row: LibraryRow, onPick: (LibraryStatus) -> Unit, onSkip: () -> Unit) {
    val ext = MaterialTheme.extended
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(top = 12.dp).swipeToSkip(row.key, onSkip),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val shape = RoundedCornerShape(20.dp)
            CoverBox(row.record?.coverUrl, row.title, Modifier.size(156.dp, 226.dp).shadow(24.dp, shape, ambientColor = ext.glow, spotColor = ext.glow), shape)
            Text(row.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp, start = 14.dp, end = 14.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Now", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                StatusLabel(row.status, MaterialTheme.typography.labelMedium)
            }
            val about = listOfNotNull(row.record?.genres?.takeIf { it.isNotEmpty() }?.take(4)?.joinToString(" · "), row.record?.startYear?.toString())
            if (about.isNotEmpty()) Text(about.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        Text("Where does it belong?", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SORT_CHOICES.forEach { (s, hint) -> SortChoice(s, hint) { onPick(s) } }
        }
        AppTextButton("Skip for now", onClick = onSkip)
        Text("Swipe the card to skip", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A big choice: the status dot and name over a one-line explanation. All three look the same: none is suggested. */
@Composable
private fun SortChoice(status: LibraryStatus, hint: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, shape = RoundedCornerShape(20.dp), color = colors.surfaceContainerHigh, contentColor = colors.onSurface,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).semantics { contentDescription = "Mark as ${status.label}: $hint" },
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            StatusDot(status, size = 14.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(status.label, style = MaterialTheme.typography.titleMedium)
                Text(hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

/** The end of a round: what you picked, and how many you skipped. */
@Composable
private fun SortDone(picked: List<LibraryStatus>, skipped: Int, onBack: () -> Unit) {
    Spacer(Modifier.height(48.dp))
    Text(if (picked.isNotEmpty()) "All sorted" else "Nothing to sort", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    Spacer(Modifier.height(8.dp))
    val counts = picked.groupingBy { it }.eachCount()
    val lines = buildList {
        if (counts.isNotEmpty()) add(SORT_CHOICES.map { it.first }.filter { it in counts }.joinToString(" · ") { "${it.label} ${counts.getValue(it)}" })
        if (skipped > 0) add("You skipped $skipped. They'll be here next time.")
        if (isEmpty()) add("You have no Dropped or On-hold series.")
    }
    lines.forEach {
        Text(it, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.height(16.dp))
    PrimaryButton("Back", onBack)
}
