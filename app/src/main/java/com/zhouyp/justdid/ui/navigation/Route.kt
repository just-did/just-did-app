package com.zhouyp.justdid.ui.navigation

sealed class Route(val route: String) {
    data object Home : Route("home")
    data object Settings : Route("settings")
    data object Migration : Route("migration")
    data object ThemeManagement : Route("theme_management")
    // Legacy saved destinations resolve to the same screen; no visible separate entries.
    data object ThemeInstall : Route("theme_install")
    data object ThemeSelect : Route("theme_select")
}
