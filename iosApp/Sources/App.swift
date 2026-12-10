import SwiftUI
import Shared

@main
struct RoeiCoachApp: App {
    // Alleen voor de CI-schermafdrukken: `-screen home|help|settings|sessions|report|report-erg|gallery|player|crew|erg|pick|analyse` opent dat scherm direct (zonder argument: het gewone startscherm).
    private let screen: String? = UserDefaults.standard.string(forKey: "screen")
    // Alleen voor de CI-schermafdrukken: `-demo YES` zet nepsessies (in code gemaakt, geen echte beelden) in de opslag.
    private let demo: Bool = UserDefaults.standard.bool(forKey: "demo")
    private let version: String = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""

    init() {
        // de brug: de Swift-implementatie van de pose-herkenner (MediaPipe) aan Kotlin overhandigen
        PoseBridge.shared.factory = SwiftPoseBackendFactory()
    }

    var body: some Scene {
        WindowGroup {
            ComposeView(screen: screen, version: version, demo: demo).ignoresSafeArea()
        }
    }
}

/// Hangt de Compose-UIViewController uit :shared in de SwiftUI-hiërarchie.
struct ComposeView: UIViewControllerRepresentable {
    let screen: String?
    let version: String
    let demo: Bool

    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(screen: screen, version: version, demo: demo)
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
