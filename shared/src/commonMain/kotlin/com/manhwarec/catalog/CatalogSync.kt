package com.manhwarec.catalog

import com.manhwarec.db.CATALOG_SCHEMA_VERSION
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Describes a published catalogue; downloaded first so the PC and the phone can skip unchanged ones. */
@Serializable
data class CatalogManifest(
    @SerialName("built_at") val builtAt: Long,
    @SerialName("schema_version") val schemaVersion: Int,
    @SerialName("snapshot_date") val snapshotDate: String,
    @SerialName("history_days") val historyDays: Int,
    val series: Int,
    @SerialName("series_with_changes") val seriesWithChanges: Int,
    @SerialName("source_health") val sourceHealth: Map<String, Boolean>,
    /** Of catalog.db.gz. */
    val sha256: String,
    @SerialName("size_gz") val sizeGz: Long,
    val size: Long,
)

val manifestJson = Json { prettyPrint = true; ignoreUnknownKeys = true }

const val DEFAULT_REPO = "TechnologicTEC/ManhwaRecommender"
const val CATALOG_ASSET = "catalog.db.gz"
const val MANIFEST_ASSET = "catalog-meta.json"

/** Where the nightly job publishes the catalogue for [repo] ("owner/name"). */
fun catalogReleaseUrl(repo: String = DEFAULT_REPO) = "https://github.com/$repo/releases/download/catalog-latest"

/** What to do about a published catalogue, given the one we already have. */
sealed interface SyncDecision {
    data object UpToDate : SyncDecision
    data object Download : SyncDecision
    /** Published in a format this program doesn't read. [newer]: the program needs updating; otherwise wait for the next nightly run. */
    data class WrongFormat(val published: Int, val expected: Int) : SyncDecision {
        val newer: Boolean get() = published > expected
    }
}

object CatalogSyncRules {
    /**
     * Download only a format we understand, and only when it differs from ours ([localBuiltAt] is the
     * local catalogue's `built_at`, null when there is none). [force] re-downloads an unchanged one.
     */
    fun decide(manifest: CatalogManifest, localBuiltAt: Long?, force: Boolean = false, expectedSchema: Int = CATALOG_SCHEMA_VERSION): SyncDecision = when {
        manifest.schemaVersion != expectedSchema -> SyncDecision.WrongFormat(manifest.schemaVersion, expectedSchema)
        !force && localBuiltAt == manifest.builtAt -> SyncDecision.UpToDate
        else -> SyncDecision.Download
    }

    /** True if the downloaded file is exactly the one the manifest describes. */
    fun matches(manifest: CatalogManifest, size: Long, sha256: String): Boolean =
        size == manifest.sizeGz && sha256.equals(manifest.sha256, ignoreCase = true)
}

/** Network and file operations the syncer needs; one java.io implementation serves the PC and the phone. */
interface CatalogSyncIo {
    suspend fun getText(url: String): String
    suspend fun download(url: String, toPath: String)
    fun size(path: String): Long
    fun sha256(path: String): String
    fun gunzip(fromPath: String, toPath: String)
    /** The file starts with SQLite's header. */
    fun isSqlite(path: String): Boolean
    fun delete(path: String)
    /** Renames [fromPath] over [toPath] in one step (same folder), replacing it. */
    fun replace(fromPath: String, toPath: String)
}

sealed interface SyncResult {
    data class UpToDate(val manifest: CatalogManifest) : SyncResult
    data class Installed(val manifest: CatalogManifest) : SyncResult
    data class WrongFormat(val manifest: CatalogManifest, val newer: Boolean) : SyncResult
    data class Failed(val reason: FailReason, val detail: String) : SyncResult

    enum class FailReason {
        /** catalog-meta.json couldn't be fetched or read (no network, or the nightly job hasn't published yet). */
        NO_MANIFEST,
        /** The download's size or checksum differs from the manifest (often: the nightly job is uploading right now). */
        MISMATCH,
        /** Network error while downloading, or the file isn't a database. */
        DOWNLOAD,
    }
}

/**
 * Downloads the published catalogue when it changed and swaps it in. The current catalogue is only
 * touched after the new file is fully downloaded, verified and unpacked next to it; then the
 * database is closed, its side files deleted and the new file renamed over the old one in one step.
 * Your library is a separate file and never touched.
 */
class CatalogSyncer(
    private val io: CatalogSyncIo,
    private val catalogPath: String,
    /** `built_at` of the local catalogue, or null if there is none (or it can't be read). */
    private val localBuiltAt: suspend () -> Long?,
    /** Closes the open catalogue database so its file can be replaced; the next use reopens it. */
    private val closeCatalog: suspend () -> Unit,
    private val baseUrl: String = catalogReleaseUrl(),
    private val log: (String) -> Unit = {},
) {
    suspend fun sync(force: Boolean = false): SyncResult {
        val manifest = try {
            manifestJson.decodeFromString(CatalogManifest.serializer(), io.getText("$baseUrl/$MANIFEST_ASSET"))
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            return SyncResult.Failed(SyncResult.FailReason.NO_MANIFEST, e.message ?: e.toString())
        }
        val local = try { localBuiltAt() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        when (val d = CatalogSyncRules.decide(manifest, local, force)) {
            SyncDecision.UpToDate -> return SyncResult.UpToDate(manifest)
            is SyncDecision.WrongFormat -> return SyncResult.WrongFormat(manifest, d.newer)
            SyncDecision.Download -> {}
        }

        log("Downloading catalogue (${manifest.sizeGz / 1024} KB)...")
        val gz = "$catalogPath.gz.download"
        val fresh = "$catalogPath.new"
        try {
            io.download("$baseUrl/$CATALOG_ASSET", gz)
            if (!CatalogSyncRules.matches(manifest, io.size(gz), io.sha256(gz))) {
                return SyncResult.Failed(SyncResult.FailReason.MISMATCH, "download doesn't match catalog-meta.json")
            }
            io.gunzip(gz, fresh)
            if (!io.isSqlite(fresh)) return SyncResult.Failed(SyncResult.FailReason.DOWNLOAD, "not a database file")

            closeCatalog()
            // Side files belong to the old database; left behind they would corrupt the new one.
            SIDE_FILES.forEach { io.delete(catalogPath + it) }
            io.replace(fresh, catalogPath)
            return SyncResult.Installed(manifest)
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            return SyncResult.Failed(SyncResult.FailReason.DOWNLOAD, e.message ?: e.toString())
        } finally {
            io.delete(gz)
            io.delete(fresh)
        }
    }

    companion object {
        val SIDE_FILES = listOf("-wal", "-shm", "-journal")
    }
}
