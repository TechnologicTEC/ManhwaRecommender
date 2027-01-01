package com.manhwarec.app.data

import android.content.Context
import com.manhwarec.catalog.CatalogSyncIo
import com.manhwarec.catalog.CatalogSyncer
import com.manhwarec.catalog.SyncResult
import com.manhwarec.db.CatalogDatabase
import com.manhwarec.db.DatabaseFactory
import com.manhwarec.model.SeriesKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

data class CatalogInfo(
    val builtAt: Long?,
    val snapshotDate: String?,
    val historyDays: Int?,
    val seriesCount: Int,
    /** How many of them are manhwa and manga (an older catalogue holds no manga). */
    val manhwaCount: Int = seriesCount,
    val mangaCount: Int = 0,
    /** Sources that failed in the nightly update that built it (their numbers were carried forward). */
    val failedSources: List<String> = emptyList(),
)

/**
 * The downloaded catalogue. Screens read it through [read]; a download swaps the file underneath,
 * holding the lock only for the moment between closing the old database and renaming the new file in.
 */
class CatalogStore(private val context: Context, private val io: () -> CatalogSyncIo) {
    private val file = DatabaseFactory.catalogFile(context)
    private val lock = Mutex()
    private val syncLock = Mutex()
    private var db: CatalogDatabase? = null

    private val _version = MutableStateFlow(0)
    /** Goes up each time a new catalogue is installed, so screens reload. */
    val version: StateFlow<Int> = _version

    val exists: Boolean get() = file.exists()

    /** The recommender's quick-start copy of this catalogue (see RecSnapshot); rebuilt after each download. */
    val snapshotFile: java.io.File get() = java.io.File(file.parentFile, "catalog-rec.bin")

    /** Runs [block] on the catalogue, or returns null when none has been downloaded yet. */
    suspend fun <T> read(block: suspend (CatalogDatabase) -> T): T? = lock.withLock {
        if (!file.exists()) return null
        block(openLocked())
    }

    suspend fun info(): CatalogInfo? = runCatching {
        read { d ->
            val meta = d.catalog().meta().associate { it.key to it.value }
            val health = meta["source_health"]?.let { runCatching { Json.decodeFromString<Map<String, Boolean>>(it) }.getOrNull() }.orEmpty()
            CatalogInfo(meta["built_at"]?.toLongOrNull(), meta["snapshot_date"], meta["history_days"]?.toIntOrNull(), d.catalog().seriesCount(),
                d.catalog().countOfCountry(SeriesKind.MANHWA.country), d.catalog().countOfCountry(SeriesKind.MANGA.country),
                health.filterValues { !it }.keys.sorted())
        }
    }.getOrNull()

    /** Downloads the published catalogue if it changed. One sync at a time. */
    suspend fun sync(force: Boolean = false): SyncResult = syncLock.withLock {
        file.parentFile?.mkdirs()
        val owner = Any()
        try {
            val result = CatalogSyncer(
                io(), file.path,
                localBuiltAt = { read { it.catalog().meta().firstOrNull { m -> m.key == "built_at" }?.value?.toLongOrNull() } },
                // Released in finally, right after the new file is renamed into place.
                closeCatalog = { lock.lock(owner); db?.close(); db = null },
            ).sync(force)
            if (result is SyncResult.Installed) { snapshotFile.delete(); _version.value++ }
            result
        } finally {
            if (lock.holdsLock(owner)) lock.unlock(owner)
        }
    }

    private fun openLocked(): CatalogDatabase = db ?: DatabaseFactory.catalog(context, file).also { db = it }
}
