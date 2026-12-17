package com.manhwarec.app

import android.app.Application
import android.util.Log
import com.manhwarec.app.data.CatalogScheduler
import kotlinx.coroutines.launch

class ManhwaApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        CatalogScheduler.scheduleNightly(this)
        // First run: fetch the catalogue straight away instead of waiting for the night.
        if (!graph.catalog.exists) CatalogScheduler.refreshNow(this)
        // Start reading the catalogue for For You while the first screen is still drawing. Then check whether
        // AniList has added any series you kept as MangaUpdates-only (usually done after a download already).
        else graph.appScope.launch {
            graph.recs.warmUp()
            runCatching { graph.library.upgradeMangaUpdatesOnly(graph.catalog) }
                .onSuccess { it?.let { msg -> Log.i(AppGraph.TAG, msg) } }
                .onFailure { Log.w(AppGraph.TAG, "MangaUpdates-only check failed", it) }
        }
    }
}
