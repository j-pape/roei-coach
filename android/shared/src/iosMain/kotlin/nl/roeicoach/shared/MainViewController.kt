package nl.roeicoach.shared

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

/**
 * Ingang voor de iOS-app: SwiftUI hangt deze UIViewController in zijn hiërarchie (iosApp/Sources/App.swift).
 * - `screen` komt uit `-screen home|help|settings|sessions|report|report-erg|gallery|player|crew|erg` (alleen voor de CI-schermafdrukken: opent dat scherm direct).
 * - `demo` komt uit `-demo YES`: zet nepsessies in de opslag (zie `DemoData`), voor de schermen die gegevens tonen.
 * - `version` is de app-versie uit de Info.plist.
 * Zonder argumenten zie je het gewone startscherm.
 */
fun MainViewController(screen: String?, version: String, demo: Boolean): UIViewController = ComposeUIViewController {
    IosApp(startScreen = screen, version = version, demo = demo)
}
