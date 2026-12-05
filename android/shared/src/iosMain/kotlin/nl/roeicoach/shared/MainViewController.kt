package nl.roeicoach.shared

import androidx.compose.ui.window.ComposeUIViewController
import nl.roeicoach.shared.spike.OverlaySpikeScreen
import nl.roeicoach.shared.spike.PoseSpikeScreen
import platform.UIKit.UIViewController

/**
 * Ingang voor de iOS-app: SwiftUI hangt deze UIViewController in zijn hiërarchie (iosApp/Sources/App.swift).
 * `spike` komt uit het startargument `-spike <naam>` (alleen haalbaarheidsproeven, fase 9b-1a); zonder zie je het gewone scherm.
 */
fun MainViewController(spike: String?): UIViewController = ComposeUIViewController {
    when (spike) {
        "pose" -> PoseSpikeScreen()
        "overlay" -> OverlaySpikeScreen()
        else -> SkeletonScreen()
    }
}
