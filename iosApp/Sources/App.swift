import SwiftUI
import Shared

@main
struct RoeiCoachApp: App {
    // portrait everywhere except the live screen (see Orientation/OrientationBackend.swift)
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    // CI screenshots only: `-screen home|help|settings|sessions|report|report-erg|gallery|player|crew|erg|pick|analyse` opens that screen directly (without argument: the normal start screen).
    private let screen: String? = UserDefaults.standard.string(forKey: "screen")
    // CI screenshots only: `-demo YES` puts fake sessions (made in code, no real footage) in storage.
    private let demo: Bool = UserDefaults.standard.bool(forKey: "demo")
    private let version: String = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""

    init() {
        // first of all: no outbound networking, also not from the MediaPipe library (see Network/NetworkBlock.swift)
        NetworkBlock.install()
        // the bridge: hand the Swift implementation of the pose detector (MediaPipe) to Kotlin
        PoseBridge.shared.factory = SwiftPoseBackendFactory()
        OrientationBridge.shared.backend = SwiftOrientationBackend()
        BleBridge.shared.backend = SwiftBleBackend()
    }

    var body: some Scene {
        WindowGroup {
            ComposeView(screen: screen, version: version, demo: demo).ignoresSafeArea()
        }
    }
}

/// Hangs the Compose UIViewController from :shared in the SwiftUI hierarchy.
struct ComposeView: UIViewControllerRepresentable {
    let screen: String?
    let version: String
    let demo: Bool

    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(screen: screen, version: version, demo: demo)
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
