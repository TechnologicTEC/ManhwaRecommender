package com.manhwarec.cli

import com.manhwarec.catalog.LoadedCatalog
import com.manhwarec.catalog.MdIndex
import com.manhwarec.catalog.load
import com.manhwarec.db.CatalogDatabase
import com.manhwarec.db.DatabaseFactory
import com.manhwarec.db.MdLinkEntity
import com.manhwarec.library.describeUpgrades
import com.manhwarec.library.upgradeMangaUpdatesOnly
import com.manhwarec.net.CachedHttp
import com.manhwarec.net.defaultHttpClient
import com.manhwarec.rec.RecConfig
import com.manhwarec.sources.AniListClient
import com.manhwarec.sources.MangaDexClient
import com.manhwarec.sources.MangaUpdatesClient
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Where things live and the shared clients. Local data sits in data/local (git-ignored); the
 * nightly job points [dataDir] somewhere else so it never touches a library.
 */
class AppContext(
    val root: File,
    private val say: (String) -> Unit,
    val dataDir: File = File(root, "data/local"),
    /** See [CachedHttp]: off for the nightly job. */
    private val staleFallback: Boolean = true,
) : AutoCloseable {
    val importDir = File(root, "data/import")
    val catalogFile get() = File(dataDir, "catalog.db")
    val historyFile get() = File(dataDir, "history.db")

    private val userLazy = lazy { DatabaseFactory.user(File(dataDir, "user.db")) }
    private val cacheLazy = lazy { DatabaseFactory.cache(File(dataDir, "cache.db")) }
    private val historyLazy = lazy { DatabaseFactory.history(historyFile) }
    val userDb by userLazy
    private val cacheDb by cacheLazy
    val historyDb by historyLazy

    private var catalogHolder: CatalogDatabase? = null
    val catalogDb: CatalogDatabase get() = catalogHolder ?: DatabaseFactory.catalog(catalogFile).also { catalogHolder = it }

    /** Closes the catalogue so its file can be published or swapped; the next use reopens it. */
    fun closeCatalog() {
        catalogHolder?.let { runCatching { it.close() } }
        catalogHolder = null
    }

    fun closeHistory() {
        if (historyLazy.isInitialized()) runCatching { historyDb.close() }
    }

    private val clientLazy = lazy { defaultHttpClient() }
    val httpClient by clientLazy
    private val http by lazy { CachedHttp(httpClient, cacheDb.cache(), log = { say("  $it") }, staleFallback = staleFallback) }
    val anilist by lazy { AniListClient(http, log = say) }
    val mangaUpdates by lazy { MangaUpdatesClient(http) }
    val mangaDex by lazy { MangaDexClient(http) }

    suspend fun catalog(): LoadedCatalog = catalogDb.load()

    /** MangaDex cross-links from the catalogue, or fetched directly if there's no catalogue yet. */
    suspend fun mdIndex(catalog: LoadedCatalog): MdIndex {
        if (!catalog.md.isEmpty) return catalog.md
        say("No catalogue yet; fetching MangaDex cross-links for ID checks...")
        val links = mangaDex.crawlKorean { n, _ -> if (n % 2000 == 0) say("  $n entries") }
        return MdIndex(links.map { MdLinkEntity(it.uuid, it.anilistId, it.malId, it.muSeriesId, it.title) })
    }

    /** Moves library series kept as MangaUpdates-only to their AniList entry once the catalogue links them. */
    suspend fun upgradeMangaUpdatesOnly() {
        if (!catalogFile.exists()) return
        describeUpgrades(userDb.upgradeMangaUpdatesOnly(catalogDb))?.let { say(it) }
    }

    fun config(): RecConfig {
        val f = File(dataDir, "rec-config.json")
        return if (f.exists()) Json { ignoreUnknownKeys = true }.decodeFromString(RecConfig.serializer(), f.readText()) else RecConfig()
    }

    override fun close() {
        if (userLazy.isInitialized()) runCatching { userDb.close() }
        closeCatalog()
        closeHistory()
        if (cacheLazy.isInitialized()) runCatching { cacheDb.close() }
        if (clientLazy.isInitialized()) runCatching { httpClient.close() }
    }

    companion object {
        /** The repository root: the nearest folder upwards containing settings.gradle.kts. */
        fun findRoot(start: File = File(System.getProperty("user.dir"))): File {
            var d: File? = start.absoluteFile
            while (d != null) {
                if (File(d, "settings.gradle.kts").exists()) return d
                d = d.parentFile
            }
            return start.absoluteFile
        }
    }
}
