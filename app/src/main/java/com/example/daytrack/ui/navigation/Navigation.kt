package com.example.daytrack.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.example.daytrack.R
import com.example.daytrack.ui.components.BottomBarItem
import com.example.daytrack.ui.components.DtBottomBar
import com.example.daytrack.ui.theme.LocalReduceMotion
import com.example.daytrack.ui.welcome.WelcomeScreen
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.daytrack.ui.camera.CameraScreen
import com.example.daytrack.ui.debug.DebugScreen
import com.example.daytrack.ui.debug.DesignGalleryScreen
import com.example.daytrack.ui.debug.OcrTestScreen
import com.example.daytrack.ui.settings.LicencesScreen
import com.example.daytrack.ui.diamonds.DiamondsScreen
import com.example.daytrack.ui.search.SearchScreen
import com.example.daytrack.ui.stats.StatsScreen
import com.example.daytrack.ui.history.DayDetailScreen
import com.example.daytrack.ui.history.HistoryScreen
import com.example.daytrack.ui.review.ReviewScreen
import com.example.daytrack.ui.settings.SettingsScreen
import com.example.daytrack.ui.setup.SetupScreen
import com.example.daytrack.ui.today.TodayScreen

/** Route names. Camera and Review carry arguments; use the helper functions to build them. */
object Routes {
    const val SETUP = "setup"
    const val WELCOME = "welcome"
    const val TODAY = "today"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val DEBUG = "debug"
    const val DIAMONDS = "diamonds"
    const val OCR_TEST = "ocr-test"
    const val SEARCH = "search"
    const val STATS = "stats"
    const val GALLERY = "gallery"
    const val LICENCES = "licences"

    const val DAY_PATTERN = "day/{date}"

    const val CAMERA_PATTERN = "camera/{mode}?checkInId={checkInId}"
    const val REVIEW_PATTERN = "review/{date}"

    const val MODE_PLAN = "PLAN"
    const val MODE_CHECKIN = "CHECKIN"

    /** [mode] is [MODE_PLAN] or [MODE_CHECKIN]; [checkInId] is only used for check-ins. */
    fun camera(mode: String, checkInId: Long = -1L) = "camera/$mode?checkInId=$checkInId"

    /** [date] is an ISO date such as 2026-12-15. */
    fun day(date: String) = "day/$date"

    /** [date] is an ISO date such as 2026-12-15. */
    fun review(date: String) = "review/$date"
}

/** The four tabs of the bottom bar, in order. */
internal val TAB_ROUTES = listOf(Routes.TODAY, Routes.HISTORY, Routes.STATS, Routes.SETTINGS)

/** Opens a tab: one copy of each tab at most, Back from any tab goes to Today, and a tab keeps its scroll position. */
private fun NavHostController.goToTab(route: String) {
    navigate(route) {
        popUpTo(Routes.TODAY) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** A notification asked to open a screen: [route] is built with [Routes.camera] or [Routes.review]. */
data class LaunchRequest(val route: String)

@Composable
fun DayTrackNavHost(
    startDestination: String,
    launchRequest: LaunchRequest? = null,
    onLaunchRequestHandled: () -> Unit = {},
) {
    val navController = rememberNavController()
    val reduceMotion = LocalReduceMotion.current
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val tabIndex = TAB_ROUTES.indexOf(currentRoute)

    // A notification tap opens its screen on top of Today, so Back returns to Today.
    // Before setup is finished the request is dropped: the permissions are part of setup.
    LaunchedEffect(launchRequest) {
        if (launchRequest != null) {
            if (startDestination == Routes.TODAY) {
                navController.navigate(launchRequest.route) { popUpTo(Routes.TODAY) }
            }
            onLaunchRequestHandled()
        }
    }

    Scaffold(
        bottomBar = {
            if (tabIndex >= 0) {
                DtBottomBar(
                    items = listOf(
                        BottomBarItem("Today") { Icon(Icons.Default.Home, contentDescription = null) },
                        BottomBarItem("History") { Icon(Icons.Default.DateRange, contentDescription = null) },
                        BottomBarItem("Stats") { Icon(painterResource(R.drawable.ic_stats), contentDescription = null) },
                        BottomBarItem("Settings") { Icon(Icons.Default.Settings, contentDescription = null) },
                    ),
                    selectedIndex = tabIndex,
                    onSelect = { index -> if (index != tabIndex) navController.goToTab(TAB_ROUTES[index]) },
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
        // The welcome pages draw under the status bar themselves.
        contentWindowInsets = if (currentRoute == Routes.WELCOME) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets,
    ) { inner ->
    // A short fade between screens; none at all with "Remove animations" on.
    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = Modifier.padding(inner).consumeWindowInsets(inner),
        enterTransition = { if (reduceMotion) EnterTransition.None else fadeIn(tween(220)) },
        exitTransition = { if (reduceMotion) ExitTransition.None else fadeOut(tween(120)) },
        popEnterTransition = { if (reduceMotion) EnterTransition.None else fadeIn(tween(220)) },
        popExitTransition = { if (reduceMotion) ExitTransition.None else fadeOut(tween(120)) },
    ) {
        composable(Routes.WELCOME) {
            WelcomeScreen(
                onFinished = {
                    navController.navigate(Routes.TODAY) { popUpTo(Routes.WELCOME) { inclusive = true } }
                },
            )
        }
        composable(Routes.SETUP) {
            SetupScreen(
                onFinished = {
                    if (navController.previousBackStackEntry != null) {
                        // Opened again from Settings: just go back there.
                        navController.popBackStack()
                    } else {
                        navController.navigate(Routes.TODAY) {
                            popUpTo(Routes.SETUP) { inclusive = true }
                        }
                    }
                },
            )
        }
        composable(Routes.TODAY) {
            TodayScreen(
                onOpenSettings = { navController.goToTab(Routes.SETTINGS) },
                onOpenDiamonds = { navController.navigate(Routes.DIAMONDS) },
                onTakePlanPhoto = { navController.navigate(Routes.camera(Routes.MODE_PLAN)) },
                onTakeCheckInPhoto = { id -> navController.navigate(Routes.camera(Routes.MODE_CHECKIN, id)) },
                onOpenReview = { date -> navController.navigate(Routes.review(date)) },
            )
        }
        composable(
            route = Routes.CAMERA_PATTERN,
            arguments = listOf(
                navArgument("mode") { type = NavType.StringType },
                navArgument("checkInId") {
                    type = NavType.LongType
                    defaultValue = -1L
                },
            ),
        ) { entry ->
            CameraScreen(
                mode = entry.arguments?.getString("mode") ?: Routes.MODE_PLAN,
                checkInId = entry.arguments?.getLong("checkInId") ?: -1L,
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = Routes.REVIEW_PATTERN,
            arguments = listOf(navArgument("date") { type = NavType.StringType }),
        ) { entry ->
            ReviewScreen(
                date = entry.arguments?.getString("date").orEmpty(),
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.HISTORY) {
            HistoryScreen(
                onOpenDay = { date -> navController.navigate(Routes.day(date)) },
            )
        }
        composable(
            route = Routes.DAY_PATTERN,
            arguments = listOf(navArgument("date") { type = NavType.StringType }),
        ) { entry ->
            DayDetailScreen(
                date = entry.arguments?.getString("date").orEmpty(),
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onOpenDebug = { navController.navigate(Routes.DEBUG) },
                onOpenSearch = { navController.navigate(Routes.SEARCH) },
                onOpenLicences = { navController.navigate(Routes.LICENCES) },
                onRunSetup = { navController.navigate(Routes.SETUP) },
            )
        }
        composable(Routes.STATS) { StatsScreen() }
        composable(Routes.SEARCH) {
            SearchScreen(
                onBack = { navController.popBackStack() },
                onOpenDay = { date -> navController.navigate(Routes.day(date)) },
            )
        }
        composable(Routes.DIAMONDS) {
            DiamondsScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.DEBUG) {
            DebugScreen(
                onBack = { navController.popBackStack() },
                onOpenOcrTest = { navController.navigate(Routes.OCR_TEST) },
                onOpenGallery = { navController.navigate(Routes.GALLERY) },
            )
        }
        composable(Routes.GALLERY) { DesignGalleryScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.LICENCES) { LicencesScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.OCR_TEST) {
            OcrTestScreen(onBack = { navController.popBackStack() })
        }
    }
    }
}
