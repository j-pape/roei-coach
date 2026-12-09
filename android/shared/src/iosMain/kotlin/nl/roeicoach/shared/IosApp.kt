package nl.roeicoach.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import nl.roeicoach.ui.AppSettings
import nl.roeicoach.ui.HelpScreen
import nl.roeicoach.ui.HomeScreen
import nl.roeicoach.ui.IosPlatformContext
import nl.roeicoach.ui.SettingsScreen
import nl.roeicoach.ui.theme.RoeiCoachTheme
import platform.Foundation.NSURL
import platform.UIKit.UIApplication

private enum class Screen { Home, Help, Settings }

/**
 * De iOS-app voor nu (fase 9b-2): Home met Help en Instellingen. De standen (Live, Opname, Ergometer, Analyse) zijn op de iPhone nog niet beschikbaar
 * en staan daarom uitgeschakeld (`null`); ze komen in 9b-6 en 9c. Dezelfde schermen als Android, uit `nl.roeicoach.ui`.
 */
@Composable
fun IosApp(startScreen: String?, version: String) {
    var screen by remember { mutableStateOf(Screen.entries.firstOrNull { it.name.equals(startScreen, ignoreCase = true) } ?: Screen.Home) }
    RoeiCoachTheme {
        when (screen) {
            Screen.Home -> HomeScreen(
                version = version, onSettings = { screen = Screen.Settings }, onHelp = { screen = Screen.Help },
                onGallery = null, onLive = null, onAnalysis = null, onErg = null,
            )
            Screen.Help -> HelpScreen(version = version, onBack = { screen = Screen.Home }, onOpenUrl = { url, _ ->
                NSURL.URLWithString(url)?.let { UIApplication.sharedApplication.openURL(it, options = emptyMap<Any?, Any?>(), completionHandler = null) }
            })
            Screen.Settings -> SettingsScreen(AppSettings.get(IosPlatformContext), onBack = { screen = Screen.Home })
        }
    }
}
