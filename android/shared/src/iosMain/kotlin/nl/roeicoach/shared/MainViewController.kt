package nl.roeicoach.shared

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

/** Ingang voor de iOS-app: SwiftUI hangt deze UIViewController in zijn hiërarchie (iosApp/Sources/App.swift). */
fun MainViewController(): UIViewController = ComposeUIViewController { SkeletonScreen() }
