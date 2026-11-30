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
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.qomarhsn.pdfshelf.feature.books.BooksScreen
import com.qomarhsn.pdfshelf.feature.category.CategoryScreen
import com.qomarhsn.pdfshelf.feature.library.LibraryScreen
import com.qomarhsn.pdfshelf.feature.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable
data object LibraryRoute

@Serializable
data object BooksRoute

@Serializable
data object SettingsRoute

/** One shelf, pushed on top of the shell (breadcrumbs walk back through ancestors). */
@Serializable
data class CategoryRoute(val categoryId: String)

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

private fun NavHostController.switchTab(route: Any) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * Adaptive navigation shell: bottom bar on phones, navigation rail on tablets and
 * landscape (NavigationSuiteScaffold decides from the window size, see .plan/UX.md).
 * Breadcrumb taps pop to the ancestor already on the back stack, else push.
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
                    onClick = { navController.switchTab(destination.route) },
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
            composable<LibraryRoute> {
                LibraryScreen(
                    onOpenCategory = { id -> navController.openCategory(id) },
                    onOpenBooks = { navController.switchTab(BooksRoute) },
                )
            }
            composable<BooksRoute> {
                BooksScreen()
            }
            composable<SettingsRoute> { SettingsScreen() }
            composable<CategoryRoute> { entry ->
                val route = entry.toRoute<CategoryRoute>()
                CategoryScreen(
                    categoryId = route.categoryId,
                    onOpenCategory = { id -> navController.openCategory(id) },
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}

private fun NavHostController.openCategory(id: String) {
    val popped = popBackStack(CategoryRoute(id), inclusive = false)
    if (!popped) {
        navigate(CategoryRoute(id)) { launchSingleTop = true }
    }
}
