package com.manhwarec.app.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import com.manhwarec.app.R
import com.manhwarec.app.data.CatalogInfo
import com.manhwarec.app.data.CatalogScheduler
import com.manhwarec.app.graph

/**
 * A whole-screen message with one obvious next step: what's going on, why, and a single button
 * (or a progress bar when the next step is just waiting).
 */
@Composable
fun StatusPanel(
    title: String,
    text: String,
    action: String? = null,
    onAction: () -> Unit = {},
    waiting: Boolean = false,
    note: String? = null,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (waiting) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 20.dp))
        if (action != null) PrimaryButton(action, onAction, modifier = Modifier.padding(top = 16.dp))
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
    }
}

/** Opens the phone's internet (Wi-Fi / mobile data) settings. */
fun openInternetSettings(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
        else Intent(Settings.ACTION_WIRELESS_SETTINGS)
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/**
 * No catalogue on the phone yet: it's downloading, waiting for a connection, the last try failed, or
 * it simply hasn't been asked for.
 */
@Composable
fun CatalogueMissing() {
    val context = LocalContext.current
    val graph = context.graph
    val work by remember { CatalogScheduler.refreshNowInfo(context) }.collectAsStateWithLifecycle(emptyList())
    val lastCheck by graph.prefs.lastCheck.collectAsStateWithLifecycle()
    when (work.firstOrNull()?.state) {
        WorkInfo.State.RUNNING -> StatusPanel(
            "Downloading the series catalogue",
            "About 15 MB, once; after that only when the nightly update changes it. Recommendations appear here as soon as it's in.",
            waiting = true,
        )
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> StatusPanel(
            "Waiting for an internet connection",
            "The series catalogue (about 15 MB) downloads as soon as the phone is online. Recommendations appear here then.",
            action = "Open internet settings", onAction = { openInternetSettings(context) },
        )
        else -> {
            val failed = lastCheck?.takeIf { !it.ok }
            StatusPanel(
                if (failed != null) "Couldn't download the series catalogue" else "The series catalogue isn't downloaded yet",
                failed?.message ?: "Recommendations need it: manhwa and manga with their genres, ratings and popularity (about 15 MB).",
                action = if (failed != null) "Try again" else "Download now",
                onAction = { CatalogScheduler.refreshNow(context) },
            )
        }
    }
}

/** The catalogue file is there but can't be read: replace it. */
@Composable
fun CatalogueBroken() {
    val context = LocalContext.current
    val work by remember { CatalogScheduler.refreshNowInfo(context) }.collectAsStateWithLifecycle(emptyList())
    val state = work.firstOrNull()?.state
    if (state == WorkInfo.State.RUNNING) StatusPanel("Downloading the catalogue again", "Recommendations come back as soon as it's in.", waiting = true)
    else if (state == WorkInfo.State.ENQUEUED || state == WorkInfo.State.BLOCKED) StatusPanel(
        "Waiting for an internet connection", "A fresh copy of the catalogue downloads as soon as the phone is online.",
        action = "Open internet settings", onAction = { openInternetSettings(context) },
    )
    else StatusPanel(
        "The series catalogue can't be read",
        "The file on the phone is damaged. A fresh copy replaces it; your library isn't affected.",
        action = "Download it again", onAction = { CatalogScheduler.refreshNow(context, force = true) },
    )
}

/** A nightly-update source's name as people know it. */
fun sourceName(id: String): String = sourceNames[id] ?: id

private val sourceNames = mapOf(
    "anilist" to "AniList", "mangaupdates" to "MangaUpdates", "mangadex" to "MangaDex", "mangadex-links" to "MangaDex's cross-site links",
    "mangadex-links-manga" to "MangaDex's cross-site links for manga", "anilist-manga" to "AniList's manga lists",
)

/** "5,912 manhwa · 5,804 manga" (just the manhwa for a catalogue from before manga was added). */
fun catalogueCounts(info: CatalogInfo): String =
    if (info.mangaCount == 0) "${thousands(info.seriesCount)} Korean series"
    else "${thousands(info.manhwaCount)} manhwa · ${thousands(info.mangaCount)} manga"

/** How old the catalogue is in whole days, or null when unknown. */
fun CatalogInfo.ageDays(now: Long = System.currentTimeMillis()): Int? = builtAt?.let { ((now - it) / 86_400_000L).toInt() }

/** After this many days without a new catalogue, say so. The nightly update normally runs every day. */
const val STALE_DAYS = 3

/**
 * A note above the lists when the catalogue is old or a source failed in the last nightly update.
 * Null when there's nothing to say.
 */
@Composable
fun CatalogueNotice(info: CatalogInfo?) {
    if (info == null) return
    val context = LocalContext.current
    val age = info.ageDays()
    val failed = info.failedSources.map { sourceNames[it] ?: it }
    val (text, action) = when {
        age != null && age >= STALE_DAYS ->
            "The series catalogue is $age days old: the nightly update may have stopped, or the phone hasn't been on Wi-Fi lately. " +
                "Recommendations still work, but new series and recent changes are missing." to true
        failed.isNotEmpty() ->
            "In the last nightly update ${failed.joinToString(" and ")} couldn't be reached, so ${if (failed.size == 1) "its" else "their"} numbers " +
                "are from an earlier day. Nothing to do: the next update tries again." to false
        else -> return
    }
    AppCard(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh, padding = PaddingValues(start = 16.dp, end = 8.dp, top = 12.dp, bottom = if (action) 4.dp else 12.dp),
        spacing = 0.dp,
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(end = 8.dp))
        if (action) AppTextButton("Refresh data now", onClick = { CatalogScheduler.refreshNow(context) }, icon = R.drawable.ic_refresh,
            modifier = Modifier.offset(x = (-12).dp))
    }
}
