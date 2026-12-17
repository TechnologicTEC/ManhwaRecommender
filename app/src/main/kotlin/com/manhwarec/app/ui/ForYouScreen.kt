package com.manhwarec.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manhwarec.app.graph

/** Your top 20 overall, each with why. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForYouScreen(onOpen: (Int) -> Unit, onImport: () -> Unit) {
    val graph = LocalContext.current.graph
    val snackbar = remember { SnackbarHostState() }
    val filter by graph.prefs.recFilter.collectAsStateWithLifecycle()
    Scaffold(topBar = { TopAppBar(title = { Text("For You") }) }, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Box(Modifier.padding(padding)) {
            RecList(filter, snackbar, onOpen, onImport = onImport) {
                item(key = "filters") { RecFilterBar(filter) { status, min -> graph.prefs.setRecFilter(status, min) } }
            }
        }
    }
}
