package com.qomarhsn.pdfshelf

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.qomarhsn.pdfshelf.feature.books.BooksScreen
import com.qomarhsn.pdfshelf.feature.library.LibraryScreen
import com.qomarhsn.pdfshelf.feature.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable
data object LibraryRoute

@Serializable
data object BooksRoute

@Serializable
data object SettingsRoute

private data class TopDestination(
    val route: Any,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
)

private val topDestinations = listOf(
    TopDestination(LibraryRoute, R.string.nav_library, Icons.Outlined.LocalLibrary),
    TopDestination(BooksRoute, R.string.nav_books, Icons.Outlined.MenuBook),
    TopDestination(SettingsRoute, R.string.nav_settings, Icons.Outlined.Settings),
)

/**
 * Adaptive navigation shell: bottom bar on phones, navigation rail on tablets and
 * landscape (NavigationSuiteScaffold decides from the window size, see .plan/UX.md).
 */
@Composable
fun PdfshelfNavShell(modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    NavigationSuiteScaffold(
        modifier = modifier,
        navigationSuiteItems = {
            topDestinations.forEach { destination ->
                item(
                    selected = currentDestination?.hasRoute(destination.route::class) == true,
                    onClick = {
                        navController.navigate(destination.route) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    icon = {
                        Icon(
                            imageVector = destination.icon,
                            contentDescription = null, // the label carries the semantics
                        )
                    },
                    label = { Text(stringResource(destination.labelRes)) },
                )
            }
        },
    ) {
        NavHost(navController = navController, startDestination = LibraryRoute) {
            composable<LibraryRoute> { LibraryScreen() }
            composable<BooksRoute> { BooksScreen() }
            composable<SettingsRoute> { SettingsScreen() }
        }
    }
}
