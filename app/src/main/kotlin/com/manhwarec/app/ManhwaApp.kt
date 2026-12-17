package com.manhwarec.app

import android.app.Application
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
        // Start reading the catalogue for For You while the first screen is still drawing.
        else graph.appScope.launch { graph.recs.warmUp() }
    }
}
