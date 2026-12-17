package com.manhwarec.catalog

import com.manhwarec.db.CATALOG_SCHEMA_VERSION
import com.manhwarec.db.CatalogMetaEntity
import com.manhwarec.db.DatabaseFactory
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

private fun manifest(builtAt: Long = 200, schema: Int = CATALOG_SCHEMA_VERSION, sha: String = "abc", sizeGz: Long = 3) =
    CatalogManifest(builtAt, schema, "2026-12-17", 3, 10, 0, mapOf("anilist" to true), sha, sizeGz, 100)

class CatalogSyncRulesTest {
    @Test fun downloadsWhenThereIsNoLocalCatalogue() =
        assertEquals(SyncDecision.Download, CatalogSyncRules.decide(manifest(), localBuiltAt = null))

    @Test fun skipsWhenBuiltAtIsUnchanged() =
        assertEquals(SyncDecision.UpToDate, CatalogSyncRules.decide(manifest(builtAt = 200), localBuiltAt = 200))

    @Test fun downloadsWhenBuiltAtDiffers() =
        assertEquals(SyncDecision.Download, CatalogSyncRules.decide(manifest(builtAt = 200), localBuiltAt = 100))

    @Test fun forceDownloadsAnUnchangedCatalogue() =
        assertEquals(SyncDecision.Download, CatalogSyncRules.decide(manifest(builtAt = 200), localBuiltAt = 200, force = true))

    @Test fun refusesOtherFormatsEvenWhenForced() {
        val newer = CatalogSyncRules.decide(manifest(schema = CATALOG_SCHEMA_VERSION + 1), null, force = true)
        assertIs<SyncDecision.WrongFormat>(newer)
        assertTrue(newer.newer)
        val older = CatalogSyncRules.decide(manifest(schema = CATALOG_SCHEMA_VERSION - 1), null)
        assertIs<SyncDecision.WrongFormat>(older)
        assertFalse(older.newer)
    }

    @Test fun downloadMustMatchSizeAndChecksum() {
        val m = manifest(sha = "ABCDEF", sizeGz = 10)
        assertTrue(CatalogSyncRules.matches(m, 10, "abcdef"))
        assertFalse(CatalogSyncRules.matches(m, 11, "abcdef"))
        assertFalse(CatalogSyncRules.matches(m, 10, "abcdee"))
    }
}

/** Records what the syncer did, with no real network or files. */
private class FakeIo(
    var manifestText: String?,
    var sha: String = "abc",
    var size: Long = 3,
    var sqlite: Boolean = true,
) : CatalogSyncIo {
    val calls = mutableListOf<String>()
    val files = mutableSetOf<String>()
    override suspend fun getText(url: String): String { calls += "get"; return manifestText ?: error("offline") }
    override suspend fun download(url: String, toPath: String) { calls += "download"; files += toPath }
    override fun size(path: String) = size
    override fun sha256(path: String) = sha
    override fun gunzip(fromPath: String, toPath: String) { calls += "gunzip"; files += toPath }
    override fun isSqlite(path: String) = sqlite
    override fun delete(path: String) { if (files.remove(path)) calls += "delete ${path.substringAfterLast('/')}" }
    override fun replace(fromPath: String, toPath: String) { calls += "replace"; files.remove(fromPath); files += toPath }
}

class CatalogSyncerTest {
    private val path = "/data/catalog.db"
    private var closed = 0
    private fun syncer(io: FakeIo, local: Long? = 100) =
        CatalogSyncer(io, path, localBuiltAt = { local }, closeCatalog = { closed++; io.calls += "close" })
    private fun text(m: CatalogManifest) = manifestJson.encodeToString(CatalogManifest.serializer(), m)

    @Test fun upToDateDownloadsNothing() = runTest {
        val io = FakeIo(text(manifest(builtAt = 100)))
        assertIs<SyncResult.UpToDate>(syncer(io, local = 100).sync())
        assertEquals(listOf("get"), io.calls)
        assertEquals(0, closed)
    }

    @Test fun unreadableManifestLeavesEverythingAlone() = runTest {
        val io = FakeIo(manifestText = null)
        val r = syncer(io).sync()
        assertIs<SyncResult.Failed>(r)
        assertEquals(SyncResult.FailReason.NO_MANIFEST, r.reason)
        assertEquals(0, closed)
        val garbage = FakeIo(manifestText = "<html>Not Found</html>")
        assertEquals(SyncResult.FailReason.NO_MANIFEST, (syncer(garbage).sync() as SyncResult.Failed).reason)
    }

    @Test fun wrongFormatIsNotDownloaded() = runTest {
        val io = FakeIo(text(manifest(schema = CATALOG_SCHEMA_VERSION + 1)))
        val r = syncer(io).sync()
        assertIs<SyncResult.WrongFormat>(r)
        assertTrue(r.newer)
        assertEquals(listOf("get"), io.calls)
    }

    @Test fun checksumMismatchKeepsTheOldCatalogueAndCleansUp() = runTest {
        val io = FakeIo(text(manifest(sha = "abc")), sha = "different")
        val r = syncer(io).sync()
        assertEquals(SyncResult.FailReason.MISMATCH, (r as SyncResult.Failed).reason)
        assertFalse("replace" in io.calls)
        assertEquals(0, closed)
        assertTrue(io.files.isEmpty(), "temporary download deleted: ${io.files}")
    }

    @Test fun notADatabaseIsRejected() = runTest {
        val io = FakeIo(text(manifest()), sqlite = false)
        assertEquals(SyncResult.FailReason.DOWNLOAD, (syncer(io).sync() as SyncResult.Failed).reason)
        assertFalse("replace" in io.calls)
        assertTrue(io.files.isEmpty())
    }

    @Test fun installClosesTheDatabaseBeforeSwapping() = runTest {
        val io = FakeIo(text(manifest()))
        io.files += listOf("$path-wal", "$path-shm")
        assertIs<SyncResult.Installed>(syncer(io).sync())
        assertEquals(listOf("get", "download", "gunzip", "close", "delete catalog.db-wal", "delete catalog.db-shm", "replace",
            "delete catalog.db.gz.download"), io.calls)
        assertEquals(setOf(path), io.files)
    }
}

/** The real file and network code, against a fake web server and real database files. */
class JavaCatalogSyncIoTest {
    private val dir = Files.createTempDirectory("sync").toFile()
    @AfterTest fun cleanup() { dir.deleteRecursively() }

    private suspend fun buildCatalogue(file: File, builtAt: Long) {
        val db = DatabaseFactory.catalog(file)
        db.catalog().replaceAll(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
            listOf(CatalogMetaEntity("built_at", builtAt.toString()), CatalogMetaEntity("schema_version", "$CATALOG_SCHEMA_VERSION")))
        db.close()
    }

    private suspend fun builtAt(file: File): Long? {
        val db = DatabaseFactory.catalog(file)
        try { return db.catalog().meta().firstOrNull { it.key == "built_at" }?.value?.toLong() } finally { db.close() }
    }

    @Test fun downloadsVerifiesAndSwapsARealCatalogue() = runTest {
        val published = File(dir, "published.db")
        buildCatalogue(published, builtAt = 222)
        val gz = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(published.readBytes()) } }.toByteArray()
        val gzFile = File(dir, "published.db.gz").also { it.writeBytes(gz) }
        val m = manifest(builtAt = 222, sha = sha256File(gzFile), sizeGz = gz.size.toLong())

        val local = File(dir, "catalog.db")
        buildCatalogue(local, builtAt = 111)
        File(local.path + "-wal").writeText("stale")

        val client = HttpClient(MockEngine { req ->
            when {
                req.url.encodedPath.endsWith(MANIFEST_ASSET) -> respond(manifestJson.encodeToString(CatalogManifest.serializer(), m))
                req.url.encodedPath.endsWith(CATALOG_ASSET) -> respond(gz)
                else -> respond("", HttpStatusCode.NotFound)
            }
        }) { install(HttpTimeout) }
        val syncer = CatalogSyncer(JavaCatalogSyncIo(client), local.path, localBuiltAt = { builtAt(local) }, closeCatalog = {})

        assertIs<SyncResult.Installed>(syncer.sync())
        assertEquals(222, builtAt(local))
        val wal = File(local.path + "-wal")
        assertFalse(wal.exists() && wal.readText() == "stale", "stale side file removed")
        assertFalse(File(local.path + ".gz.download").exists() || File(local.path + ".new").exists(), "temporary files removed")

        assertIs<SyncResult.UpToDate>(syncer.sync())
    }

    @Test fun missingReleaseIsReportedNotThrown() = runTest {
        val client = HttpClient(MockEngine { respond("Not Found", HttpStatusCode.NotFound) }) { install(HttpTimeout) }
        val r = CatalogSyncer(JavaCatalogSyncIo(client), File(dir, "catalog.db").path, { null }, {}).sync()
        assertEquals(SyncResult.FailReason.NO_MANIFEST, (r as SyncResult.Failed).reason)
    }
}
