package com.qomarhsn.pdfshelf

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import com.qomarhsn.pdfshelf.feature.reader.ReaderScreen
import com.qomarhsn.pdfshelf.core.ui.LocalNavAnimatedVisibilityScope
import com.qomarhsn.pdfshelf.core.ui.LocalSharedTransitionScope
import com.qomarhsn.pdfshelf.feature.settings.LicenseTextScreen
import com.qomarhsn.pdfshelf.feature.settings.LicensesScreen
import com.qomarhsn.pdfshelf.feature.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable
data object LibraryRoute

@Serializable
data object BooksRoute

@Serializable
data object SettingsRoute

/** The offline open-source licences list (PRD F12). */
@Serializable
data object LicensesRoute

/** The full text of one licence, addressed by its registry id. */
@Serializable
data class LicenseTextRoute(val licenseId: String)

/** One shelf, pushed on top of the shell (breadcrumbs walk back through ancestors). */
@Serializable
data class CategoryRoute(val categoryId: String)

/**
 * The reader. A library book is addressed by [bookId]; a document opened from outside the
 * app (ACTION_VIEW) by [uri] and stays outside the library until the reader adds it.
 */
@Serializable
data class ReaderRoute(
    val bookId: String?,
    val uri: String?,
    /**
     * Key of the grid cover this reader was opened from (per origin screen), the shared
     * element that morphs cover → reader loading state (UX.md motion). Null for a document
     * opened from outside the app, which has no library cover yet.
     */
    val coverKey: String? = null,
    /**
     * Shelf the reader was opened from (a Category screen passes its id), pinning the
     * toolbar's prev/next book lookup. Other origins fall back to the book's first shelf.
     */
    val categoryId: String? = null,
)

/**
 * A document handed to the app by another app (ACTION_VIEW). [sequence] counts deliveries in
 * this process so opening the same file twice still navigates; a rotation delivers nothing new.
 */
data class ExternalDocument(val uri: String, val sequence: Long)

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
 * The suite bar disappears on the reader, which is full screen. Breadcrumb taps pop to the
 * ancestor already on the back stack, else push. An ACTION_VIEW document opens straight into
 * the reader.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun PdfshelfNavShell(
    modifier: Modifier = Modifier,
    externalDocument: ExternalDocument? = null,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val onReader = currentDestination?.hasRoute(ReaderRoute::class) == true

    LaunchedEffect(externalDocument) {
        externalDocument?.let { document ->
            navController.navigate(ReaderRoute(bookId = null, uri = document.uri))
        }
    }

    NavigationSuiteScaffold(
        modifier = modifier,
        // None (not just empty items) so the reader gets the whole width: an empty rail in
        // landscape still reserved 112 px of the screen.
        layoutType = if (onReader) {
            NavigationSuiteType.None
        } else {
            NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfo())
        },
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
        // material3 1.5.0 passes no padding here; screens keep their own bottom clearance.
        SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                NavHost(navController = navController, startDestination = LibraryRoute) {
                    composable<LibraryRoute> {
                        CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                            LibraryScreen(
                                onOpenCategory = { id -> navController.openCategory(id) },
                                onOpenBooks = { navController.switchTab(BooksRoute) },
                                onOpenReader = { bookId ->
                                    navController.navigate(
                                        ReaderRoute(bookId, null, coverKey = "cover/lib/$bookId"),
                                    )
                                },
                            )
                        }
                    }
                    composable<BooksRoute> {
                        CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                            BooksScreen(
                                onOpenReader = { bookId ->
                                    navController.navigate(
                                        ReaderRoute(bookId, null, coverKey = "cover/books/$bookId"),
                                    )
                                },
                            )
                        }
                    }
                    composable<SettingsRoute> {
                        SettingsScreen(onOpenLicenses = { navController.navigate(LicensesRoute) })
                    }
                    composable<LicensesRoute> {
                        LicensesScreen(
                            onOpenLicense = { id -> navController.navigate(LicenseTextRoute(id)) },
                        )
                    }
                    composable<LicenseTextRoute> { entry ->
                        val route = entry.toRoute<LicenseTextRoute>()
                        LicenseTextScreen(licenseId = route.licenseId, onBack = { navController.popBackStack() })
                    }
                    composable<CategoryRoute> { entry ->
                        val route = entry.toRoute<CategoryRoute>()
                        CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                            CategoryScreen(
                                categoryId = route.categoryId,
                                onOpenCategory = { id -> navController.openCategory(id) },
                                onBack = { navController.popBackStack() },
                                onOpenReader = { bookId ->
                                    navController.navigate(
                                        ReaderRoute(
                                            bookId,
                                            null,
                                            coverKey = "cover/cat/$bookId",
                                            categoryId = route.categoryId,
                                        ),
                                    )
                                },
                            )
                        }
                    }
                    composable<ReaderRoute> { entry ->
                        val route = entry.toRoute<ReaderRoute>()
                        CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                            ReaderScreen(
                                bookId = route.bookId,
                                uri = route.uri,
                                coverKey = route.coverKey,
                                categoryId = route.categoryId,
                                onBack = { navController.popBackStack() },
                                // Replace, not stack: the sibling's reader takes this entry's
                                // place, so Back still leaves the reader in one step.
                                onSwitchBook = { targetId ->
                                    navController.navigate(ReaderRoute(targetId, null)) {
                                        popUpTo<ReaderRoute> { inclusive = true }
                                    }
                                },
                            )
                        }
                    }
                }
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
