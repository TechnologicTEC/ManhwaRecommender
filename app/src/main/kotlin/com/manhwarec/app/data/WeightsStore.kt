package com.manhwarec.app.data

import android.content.Context
import android.util.Log
import com.manhwarec.app.AppGraph
import com.manhwarec.library.libraryItems
import com.manhwarec.rec.ComponentWeights
import com.manhwarec.rec.RecConfig
import com.manhwarec.rec.TuneSummary
import com.manhwarec.rec.tuneAndCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

/** Where the recommender's weights came from. */
enum class WeightsSource { DEFAULT, TUNED_ON_PHONE, FILE }

data class Weights(val config: RecConfig, val source: WeightsSource, val savedAt: Long?, val note: String?) {
    val weights: ComponentWeights get() = config.weights
}

/**
 * The recommender's settings on the phone: the built-in defaults, weights tuned on this phone, or a
 * `rec-config.json` made by `mr eval --tune --save` on the PC. Kept as that same JSON file in the
 * app's private folder (not backed up: it's quick to tune again).
 */
class WeightsStore(context: Context) {
    private val file = File(context.filesDir, "rec-config.json")
    private val sp = context.getSharedPreferences("weights", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    private val _current = MutableStateFlow(read())
    val current: StateFlow<Weights> = _current

    /** Uses tuned weights (keeping every other setting). */
    fun useTuned(weights: ComponentWeights, note: String) =
        save(_current.value.config.copy(weights = weights), WeightsSource.TUNED_ON_PHONE, note)

    /** Reads a rec-config.json. Throws with a readable message if it isn't one. */
    fun loadFromFile(text: String) {
        val cfg = try { json.decodeFromString(RecConfig.serializer(), text) } catch (e: Exception) {
            throw IllegalArgumentException("That isn't a recommender settings file (rec-config.json from mr eval --tune --save).")
        }
        val sum = cfg.weights.asMap().values.sum()
        require(cfg.weights.asMap().values.all { it >= 0 } && sum > 0) { "The weights in that file can't be used (all zero or negative)." }
        save(cfg, WeightsSource.FILE, null)
    }

    fun reset() {
        file.delete()
        sp.edit().clear().apply()
        _current.value = Weights(RecConfig(), WeightsSource.DEFAULT, null, null)
    }

    private fun save(cfg: RecConfig, source: WeightsSource, note: String?) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.encodeToString(RecConfig.serializer(), cfg))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        val at = System.currentTimeMillis()
        sp.edit().putString("source", source.name).putLong("saved_at", at).putString("note", note).apply()
        _current.value = Weights(cfg, source, at, note)
    }

    private fun read(): Weights {
        if (!file.exists()) return Weights(RecConfig(), WeightsSource.DEFAULT, null, null)
        return try {
            Weights(
                json.decodeFromString(RecConfig.serializer(), file.readText()),
                sp.getString("source", null)?.let { s -> WeightsSource.entries.firstOrNull { it.name == s } } ?: WeightsSource.FILE,
                sp.getLong("saved_at", 0).takeIf { it > 0 }, sp.getString("note", null),
            )
        } catch (e: Exception) {
            Log.w(AppGraph.TAG, "Saved weights unreadable; using the defaults", e)
            Weights(RecConfig(), WeightsSource.DEFAULT, null, null)
        }
    }
}

/** Tuning on the phone, as `mr eval --tune` does on the PC. */
sealed interface TuneState {
    data object Idle : TuneState
    data class Running(val text: String, val fraction: Float) : TuneState
    data class Done(val summary: TuneSummary) : TuneState
    data object NotEnough : TuneState
    data class Failed(val message: String) : TuneState
}

/**
 * Runs tuning in the app's own scope, so leaving the Settings screen doesn't stop it. Takes about a
 * minute on a phone: ~30 rankings of every series.
 */
class Tuner(private val graph: AppGraph, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<TuneState>(TuneState.Idle)
    val state: StateFlow<TuneState> = _state

    fun start() {
        if (_state.value is TuneState.Running) return
        _state.value = TuneState.Running("Getting ready", 0f)
        scope.launch {
            _state.value = try {
                val catalog = graph.recs.loadedCatalog() ?: throw IllegalStateException("No catalogue downloaded yet.")
                val library = graph.userDb.libraryItems(catalog)
                val cfg = graph.weights.current.value.config
                val summary = withContext(Dispatchers.Default) {
                    tuneAndCheck(catalog.series.values, library, cfg) { step, done, total ->
                        // Searching is about a third of the work, checking the rest.
                        val f = if (step == "tune") done.toFloat() / total / 3 else 1f / 3 + done.toFloat() / total * 2 / 3
                        _state.value = TuneState.Running(if (step == "tune") "Trying weight combinations" else "Checking them on fresh series", f)
                    }
                }
                if (summary == null) TuneState.NotEnough else TuneState.Done(summary)
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.w(AppGraph.TAG, "Tuning failed", e)
                TuneState.Failed(e.message ?: e.toString())
            }
        }
    }

    fun dismiss() { if (_state.value !is TuneState.Running) _state.value = TuneState.Idle }
}
