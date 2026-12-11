package nl.roeicoach.shared

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

/**
 * Entry point for the iOS app: SwiftUI hangs this UIViewController in its hierarchy (iosApp/Sources/App.swift).
 * - `screen` comes from `-screen home|help|settings|sessions|report|report-erg|gallery|player|crew|erg` (only for the CI screenshots: opens that screen directly).
 * - `demo` comes from `-demo YES`: puts fake sessions in the storage (see `DemoData`), for the screens that show data.
 * - `version` is the app version from the Info.plist.
 * Without arguments you see the normal start screen.
 */
fun MainViewController(screen: String?, version: String, demo: Boolean): UIViewController = ComposeUIViewController {
    IosApp(startScreen = screen, version = version, demo = demo)
}
