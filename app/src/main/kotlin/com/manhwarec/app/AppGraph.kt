package com.manhwarec.app

import android.content.Context
import android.util.Log
import com.manhwarec.app.data.CatalogStore
import com.manhwarec.app.data.ImportManager
import com.manhwarec.app.data.LibraryRepository
import com.manhwarec.app.data.Prefs
import com.manhwarec.app.data.RecEngine
import com.manhwarec.app.data.SeriesSearch
import com.manhwarec.app.data.Tuner
import com.manhwarec.app.data.WeightsStore
import com.manhwarec.catalog.JavaCatalogSyncIo
import com.manhwarec.db.DatabaseFactory
import com.manhwarec.library.ReviewService
import com.manhwarec.net.CachedHttp
import com.manhwarec.net.defaultHttpClient
import com.manhwarec.sources.AniListClient
import com.manhwarec.sources.MangaDexClient
import com.manhwarec.sources.MangaUpdatesClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Everything the app shares, created once (no DI framework: the app is small). */
class AppGraph(context: Context) {
    val context: Context = context.applicationContext
    /** For work that should outlive a screen, such as an import. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val userDb by lazy { DatabaseFactory.user(this.context) }
    private val cacheDb by lazy { DatabaseFactory.cache(this.context) }
    val httpClient by lazy { defaultHttpClient() }
    private val http by lazy { CachedHttp(httpClient, cacheDb.cache(), log = { Log.d(TAG, it) }) }
    val anilist by lazy { AniListClient(http, log = { Log.d(TAG, it) }) }
    val mangaUpdates by lazy { MangaUpdatesClient(http) }
    val mangaDex by lazy { MangaDexClient(http) }

    val prefs = Prefs(this.context)
    val catalog = CatalogStore(this.context) { JavaCatalogSyncIo(httpClient) }
    val library by lazy { LibraryRepository(userDb, appScope) }
    val search by lazy { SeriesSearch(this) }
    val imports by lazy { ImportManager(this) }
    val recs by lazy { RecEngine(this) }
    val weights = WeightsStore(this.context)
    val tuner by lazy { Tuner(this, appScope) }
    val review by lazy {
        ReviewService(userDb, { id -> anilist.byIds(listOf(id)).firstOrNull() }, { mangaUpdates.series(it) })
    }

    companion object {
        const val TAG = "ManhwaRec"
    }
}

val Context.graph: AppGraph get() = (applicationContext as ManhwaApp).graph
