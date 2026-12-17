package com.manhwarec.app.ui

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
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
@Serializable object ImportRoute
@Serializable object SettingsRoute
@Serializable object AddRoute
@Serializable object RateRoute
@Serializable data class EditRoute(val key: String)
@Serializable data class DetailRoute(val anilistId: Int)

private data class Tab(val route: Any, val type: KClass<*>, val label: String, val icon: ImageVector? = null, val iconRes: Int? = null)

private val tabs = listOf(
    Tab(ForYouRoute, ForYouRoute::class, "For You", icon = Icons.Default.Favorite),
    Tab(ByGenreRoute, ByGenreRoute::class, "By Genre", iconRes = R.drawable.ic_genre),
    Tab(LibraryRoute, LibraryRoute::class, "Library", iconRes = R.drawable.ic_library),
    Tab(ImportRoute, ImportRoute::class, "Import", iconRes = R.drawable.ic_import),
    Tab(SettingsRoute, SettingsRoute::class, "Settings", icon = Icons.Default.Settings),
)

@Composable
fun AppNav() {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val dest = entry?.destination
    val onTopLevel = dest == null || tabs.any { t -> dest.hasRoute(t.type) }

    Scaffold(
        bottomBar = {
            if (onTopLevel) NavigationBar {
                tabs.forEach { t ->
                    NavigationBarItem(
                        selected = dest?.hierarchy?.any { it.hasRoute(t.type) } == true,
                        onClick = {
                            nav.navigate(t.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            if (t.icon != null) Icon(t.icon, contentDescription = null)
                            else Icon(painterResource(t.iconRes!!), contentDescription = null)
                        },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = ForYouRoute, modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
            val toImport = {
                nav.navigate(ImportRoute) {
                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
            composable<ForYouRoute> { ForYouScreen(onOpen = { nav.navigate(DetailRoute(it)) }, onImport = toImport) }
            composable<ByGenreRoute> { ByGenreScreen(onOpen = { nav.navigate(DetailRoute(it)) }, onImport = toImport) }
            composable<LibraryRoute> {
                LibraryScreen(
                    onEdit = { nav.navigate(EditRoute(it)) },
                    onAdd = { nav.navigate(AddRoute) },
                    onRate = { nav.navigate(RateRoute) },
                    onImport = { nav.navigate(ImportRoute) { launchSingleTop = true } },
                )
            }
            composable<ImportRoute> { ImportScreen() }
            composable<SettingsRoute> { SettingsScreen() }
            composable<AddRoute> { AddScreen(onBack = { nav.popBackStack() }) }
            composable<RateRoute> { RateScreen(onBack = { nav.popBackStack() }) }
            composable<EditRoute> { e ->
                EditScreen(e.toRoute<EditRoute>().key, onBack = { nav.popBackStack() }, onDetails = { nav.navigate(DetailRoute(it)) })
            }
            composable<DetailRoute> { e ->
                DetailScreen(e.toRoute<DetailRoute>().anilistId, onBack = { nav.popBackStack() }, onEdit = { nav.navigate(EditRoute(it)) })
            }
        }
    }
}
