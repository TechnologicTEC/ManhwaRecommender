package com.manhwarec.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.manhwarec.app.R
import kotlinx.serialization.Serializable
import kotlin.reflect.KClass

@Serializable object ForYouRoute
@Serializable object ByGenreRoute
@Serializable object LibraryRoute
@Serializable object SettingsRoute
@Serializable object ImportRoute
@Serializable object AddRoute
@Serializable object RateRoute
@Serializable object SortRoute
@Serializable object WeightsRoute
@Serializable object HiddenRoute
@Serializable object RemovedRoute
@Serializable object RetryRoute
@Serializable object RetryHiddenRoute
@Serializable data class EditRoute(val key: String)
@Serializable data class DetailRoute(val anilistId: Int)

private data class Tab(val route: Any, val type: KClass<*>, val label: String, @param:DrawableRes val icon: Int)

/** v2 has four tabs. Import moved out of the bar: it opens from the empty Library and from Settings. */
private val tabs = listOf(
    Tab(ForYouRoute, ForYouRoute::class, "For You", R.drawable.ic_sparkle),
    Tab(ByGenreRoute, ByGenreRoute::class, "Genres", R.drawable.ic_grid),
    Tab(LibraryRoute, LibraryRoute::class, "Library", R.drawable.ic_book),
    Tab(SettingsRoute, SettingsRoute::class, "Settings", R.drawable.ic_settings),
)

private fun NavController.toTab(route: Any) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun AppNav() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val dest = entry?.destination
    val onTopLevel = dest == null || tabs.any { t -> dest.hasRoute(t.type) }

    Scaffold(
        // Each screen handles the status bar itself, so Series Detail's cover can sit under it.
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (onTopLevel) AppNavBar(
                selected = { t -> dest?.hierarchy?.any { it.hasRoute(t.type) } == true },
                onSelect = { t -> nav.toTab(t.route) },
            )
        },
    ) { padding ->
        NavHost(nav, startDestination = ForYouRoute, modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
            val toImport = { nav.navigate(ImportRoute) { launchSingleTop = true } }
            val back: () -> Unit = { nav.popBackStack() }
            composable<ForYouRoute> {
                ForYouScreen(onOpen = { nav.navigate(DetailRoute(it)) }, onImport = toImport, onRetry = { nav.navigate(RetryRoute) })
            }
            composable<ByGenreRoute> { ByGenreScreen(onOpen = { nav.navigate(DetailRoute(it)) }, onImport = toImport) }
            composable<LibraryRoute> {
                LibraryScreen(
                    onEdit = { nav.navigate(EditRoute(it)) },
                    onAdd = { nav.navigate(AddRoute) },
                    onRate = { nav.navigate(RateRoute) },
                    onSort = { nav.navigate(SortRoute) },
                    onImport = toImport,
                    onRetry = { nav.navigate(RetryRoute) },
                )
            }
            composable<SettingsRoute> {
                SettingsScreen(
                    onImport = toImport,
                    onSort = { nav.navigate(SortRoute) },
                    onWeights = { nav.navigate(WeightsRoute) },
                    onHidden = { nav.navigate(HiddenRoute) },
                    onRemoved = { nav.navigate(RemovedRoute) },
                    onRetryHidden = { nav.navigate(RetryHiddenRoute) },
                )
            }
            composable<ImportRoute> { ImportScreen(onBack = back) }
            composable<WeightsRoute> { WeightsScreen(onBack = back) }
            composable<HiddenRoute> { HiddenScreen(onBack = back) }
            composable<RemovedRoute> { RemovedScreen(onBack = back) }
            composable<RetryRoute> { RetryScreen(onBack = back, onOpen = { nav.navigate(DetailRoute(it)) }) }
            composable<RetryHiddenRoute> { RetryHiddenScreen(onBack = back) }
            composable<AddRoute> { AddScreen(onBack = back) }
            composable<RateRoute> { RateScreen(onBack = back) }
            composable<SortRoute> { SortScreen(onBack = back) }
            composable<EditRoute> { e ->
                EditScreen(e.toRoute<EditRoute>().key, onBack = back, onDetails = { nav.navigate(DetailRoute(it)) })
            }
            composable<DetailRoute> { e ->
                DetailScreen(e.toRoute<DetailRoute>().anilistId, onBack = back, onEdit = { nav.navigate(EditRoute(it)) })
            }
        }
    }
}

/** The bottom bar: four tabs, the current one marked with a terracotta-wash pill. */
@Composable
private fun AppNavBar(selected: (Tab) -> Boolean, onSelect: (Tab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surface) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().heightIn(min = 80.dp)
                .padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 12.dp).selectableGroup(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            tabs.forEach { t ->
                val on = selected(t)
                Column(
                    Modifier.weight(1f).heightIn(min = 48.dp)
                        .selectable(selected = on, onClick = { onSelect(t) }, role = Role.Tab),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier.size(56.dp, 32.dp).background(if (on) colors.primaryContainer else Color.Transparent, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        AppIcon(t.icon, null, tint = if (on) colors.onPrimaryContainer else colors.onSurfaceVariant)
                    }
                    // Labels grow with the phone's text size up to 1.5×; past that "Settings" would break in two.
                    val density = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.5f))) {
                    Text(
                        t.label, maxLines = 1, softWrap = false,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Medium),
                        color = if (on) colors.onSurface else colors.onSurfaceVariant,
                    )
                    }
                }
            }
        }
    }
}
