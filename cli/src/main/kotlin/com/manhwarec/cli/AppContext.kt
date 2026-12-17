package com.manhwarec.cli

import com.manhwarec.catalog.LoadedCatalog
import com.manhwarec.catalog.MdIndex
import com.manhwarec.catalog.load
import com.manhwarec.db.DatabaseFactory
import com.manhwarec.db.MdLinkEntity
import com.manhwarec.net.CachedHttp
import com.manhwarec.rec.RecConfig
import com.manhwarec.sources.AniListClient
import com.manhwarec.sources.MangaDexClient
import com.manhwarec.sources.MangaUpdatesClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import kotlinx.serialization.json.Json
import java.io.File

/** Where things live and the shared clients. Local data sits in data/local (git-ignored). */
class AppContext(val root: File, private val say: (String) -> Unit) : AutoCloseable {
    val dataDir = File(root, "data/local")
    val importDir = File(root, "data/import")

    private val userLazy = lazy { DatabaseFactory.user(File(dataDir, "user.db")) }
    private val catalogLazy = lazy { DatabaseFactory.catalog(File(dataDir, "catalog.db")) }
    private val cacheLazy = lazy { DatabaseFactory.cache(File(dataDir, "cache.db")) }
    val userDb by userLazy
    val catalogDb by catalogLazy
    private val cacheDb by cacheLazy

    private val clientLazy = lazy {
        HttpClient(OkHttp) {
            expectSuccess = false
            install(HttpTimeout) { requestTimeoutMillis = 90_000; connectTimeoutMillis = 30_000 }
        }
    }
    private val client by clientLazy
    private val http by lazy { CachedHttp(client, cacheDb.cache(), log = { say("  $it") }) }
    val anilist by lazy { AniListClient(http, log = say) }
    val mangaUpdates by lazy { MangaUpdatesClient(http) }
    val mangaDex by lazy { MangaDexClient(http) }

    suspend fun catalog(): LoadedCatalog = catalogDb.load()

    /** MangaDex cross-links from the catalogue, or fetched directly if there's no catalogue yet. */
    suspend fun mdIndex(catalog: LoadedCatalog): MdIndex {
        if (!catalog.md.isEmpty) return catalog.md
        say("No catalogue yet; fetching MangaDex cross-links for ID checks…")
        val links = mangaDex.crawlKorean { n, total -> if (n % 1000 == 0 || n == total) say("  $n / ${total ?: "?"}") }
        return MdIndex(links.map { MdLinkEntity(it.uuid, it.anilistId, it.malId, it.muSeriesId, it.title) })
    }

    fun config(): RecConfig {
        val f = File(dataDir, "rec-config.json")
        return if (f.exists()) Json { ignoreUnknownKeys = true }.decodeFromString(RecConfig.serializer(), f.readText()) else RecConfig()
    }

    override fun close() {
        if (userLazy.isInitialized()) runCatching { userDb.close() }
        if (catalogLazy.isInitialized()) runCatching { catalogDb.close() }
        if (cacheLazy.isInitialized()) runCatching { cacheDb.close() }
        if (clientLazy.isInitialized()) runCatching { client.close() }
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
