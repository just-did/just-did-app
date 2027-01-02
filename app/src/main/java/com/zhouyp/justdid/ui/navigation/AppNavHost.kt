package com.zhouyp.justdid.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalConfiguration
import androidx.navigation.compose.currentBackStackEntryAsState
import com.zhouyp.justdid.ui.theme.LocalThemeSession
import com.zhouyp.justdid.ui.theme.LocalSystemBarChrome
import com.zhouyp.justdid.ui.theme.resolveSystemBarPalette
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.zhouyp.justdid.ui.theme.ThemedHomeScreen
import com.zhouyp.justdid.ui.theme.NativePageTypographyScope
import com.zhouyp.justdid.ui.migration.MigrationScreen
import com.zhouyp.justdid.ui.settings.SettingsScreen
import com.zhouyp.justdid.ui.theme.management.ThemeManagementScreen

@Composable
fun AppNavHost() {
    val navController = rememberNavController()
    val entry by navController.currentBackStackEntryAsState()
    val chrome=LocalSystemBarChrome.current
    val colors=MaterialTheme.colorScheme
    // ThemeLayout requires the actual native topbar first and composer last.
    val visual=if(entry?.destination?.route==Route.Home.route)LocalThemeSession.current?.prepared?.visualStyle else null
    val palette=resolveSystemBarPalette(visual,colors.background,colors.surface,
        LocalConfiguration.current.screenWidthDp.toFloat())
    SideEffect{chrome?.palette=palette}
    DisposableEffect(chrome){onDispose{chrome?.palette=null}}

    NavHost(
        navController = navController,
        startDestination = Route.Home.route
    ) {
        composable(Route.Home.route) { homeEntry ->
            ThemedHomeScreen(navController = navController, homeEntry = homeEntry)
        }
        composable(Route.Settings.route) {
            NativePageTypographyScope { SettingsScreen(navController = navController) }
        }
        composable(Route.Migration.route) {
            NativePageTypographyScope { MigrationScreen(onBack = { navController.popBackStack() }) }
        }
        listOf(Route.ThemeManagement,Route.ThemeInstall,Route.ThemeSelect).forEach { route ->
            composable(route.route) {
                NativePageTypographyScope { ThemeManagementScreen(onBack = { navController.popBackStack() }) }
            }
        }
    }
}
