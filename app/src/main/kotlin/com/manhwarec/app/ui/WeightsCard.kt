package com.manhwarec.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.data.TuneState
import com.manhwarec.app.data.WeightsSource
import com.manhwarec.app.graph
import com.manhwarec.rec.ComponentWeights
import com.manhwarec.rec.EvalReport
import com.manhwarec.rec.MIN_POSITIVES_TO_TUNE
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val partNames = listOf(
    ComponentWeights.TASTE to "your taste", ComponentWeights.NEIGHBOURS to "like your favourites",
    ComponentWeights.COMMUNITY to "AniList readers' picks", ComponentWeights.QUALITY to "ratings",
    ComponentWeights.POPULARITY to "popularity", ComponentWeights.MOMENTUM to "rising",
)

/** "your taste 30% · like your favourites 20% · …": each part's share of the score. */
fun ComponentWeights.describe(): String {
    val m = asMap()
    val total = m.values.sum().takeIf { it > 0 } ?: 1.0
    return partNames.joinToString(" · ") { (k, name) -> "$name ${((m[k] ?: 0.0) / total * 100).roundToInt()}%" }
}

private fun pct(d: Double) = "${(d * 1000).roundToInt() / 10.0}%"
private fun EvalReport.line() = "top 20: ${pct(hitRate20)}, top 50: ${pct(hitRate50)}"

/** Settings: which weights the recommender uses, tuning them on this phone, or loading a file from the PC. */
@Composable
fun WeightsCard(historyDays: Int?, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val graph = context.graph
    val scope = rememberCoroutineScope()
    val current by graph.weights.current.collectAsStateWithLifecycle()
    val tune by graph.tuner.state.collectAsStateWithLifecycle()
    val rows by graph.library.rows.collectAsStateWithLifecycle()
    val rated = rows?.count { it.entry.rating != null } ?: 0

    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val msg = try {
                val text = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) } }
                graph.weights.loadFromFile(text)
                "Weights loaded. Recommendations now use them."
            } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message ?: "Couldn't read that file." }
            snackbar.showSnackbar(msg)
        }
    }

    AppCard(Modifier.fillMaxWidth(), spacing = 0.dp) {
        Column {
            Text("Which weights recommendations use", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 4.dp))
            Text(
                when (current.source) {
                    WeightsSource.DEFAULT -> "Using the built-in weights."
                    WeightsSource.TUNED_ON_PHONE -> "Using weights tuned on this phone${current.savedAt?.let { ", ${shortDate(it)}" } ?: ""}." +
                        (current.note?.let { " $it" } ?: "")
                    WeightsSource.FILE -> "Using weights from a file${current.savedAt?.let { ", loaded ${shortDate(it)}" } ?: ""}."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(current.weights.describe(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp))

            when (val t = tune) {
                is TuneState.Running -> {
                    Text("${t.text}… This takes a minute or two; you can leave this screen.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(progress = { t.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
                is TuneState.Done -> {
                    val s = t.summary
                    Text("Series you liked, hidden and looked for again (${s.positives} in all; higher is better):", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
                    Text("Current weights: ${s.current.line()}", style = MaterialTheme.typography.bodySmall)
                    Text("Tuned weights: ${s.tuned.line()}", style = MaterialTheme.typography.bodySmall)
                    Text("(Popularity alone: top 20: ${pct(s.current.baselineHitRate20)}, top 50: ${pct(s.current.baselineHitRate50)})",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (s.improves) {
                        Text("Tuned: ${s.tunedWeights.describe()}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                            PrimaryButton("Use tuned weights", onClick = {
                                graph.weights.useTuned(s.tunedWeights, "Found ${pct(s.tuned.hitRate50)} of hidden series in the top 50 (was ${pct(s.current.hitRate50)}).")
                                graph.tuner.dismiss()
                            })
                            AppTextButton("Keep current", onClick = { graph.tuner.dismiss() })
                        }
                    } else {
                        Text("The tuned weights aren't better than the current ones, so there's nothing to change.", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium)
                        AppTextButton("OK", onClick = { graph.tuner.dismiss() })
                    }
                }
                TuneState.NotEnough -> {
                    Text("Not enough to tune on yet: it needs at least $MIN_POSITIVES_TO_TUNE series you're reading, finished or rated 6 or more.",
                        Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
                    AppTextButton("OK", onClick = { graph.tuner.dismiss() })
                }
                is TuneState.Failed -> {
                    Text("Tuning didn't finish: ${t.message}", Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error)
                    AppTextButton("OK", onClick = { graph.tuner.dismiss() })
                }
                TuneState.Idle -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    PrimaryButton("Tune on my library", onClick = { graph.tuner.start() }, enabled = graph.catalog.exists)
                    TonalButton("Load from file", onClick = { load.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }, height = 48.dp)
                }
            }
            if (current.source != WeightsSource.DEFAULT && tune !is TuneState.Running) {
                AppTextButton("Back to the built-in weights", onClick = { graph.weights.reset() }, modifier = Modifier.padding(top = 4.dp))
            }
            Text(
                "Tuning hides some series you like, checks which weights find them again, and only offers weights that do better. " +
                    "It's most useful after you've rated your finished series (Library → Rate finished; $rated rated so far) and once the " +
                    "catalogue has about 25 days of history, when 30-day changes count (now: ${historyDays ?: 0}). Tune again then.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}
