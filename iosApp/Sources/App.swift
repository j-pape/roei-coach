import SwiftUI
import Shared

@main
struct RoeiCoachApp: App {
    // HAALBAARHEIDSPROEVEN (fase 9b-1a): met het startargument `-spike pose` of `-spike overlay` draait een proef in plaats van het gewone scherm.
    private let spike: String? = UserDefaults.standard.string(forKey: "spike")

    init() {
        // de brug: de Swift-implementatie van de pose-herkenner aan Kotlin overhandigen
        PoseBridge.shared.detector = SwiftPoseDetector()
    }

    var body: some Scene {
        WindowGroup {
            ComposeView(spike: spike).ignoresSafeArea()
        }
    }
}

/// Hangt de Compose-UIViewController uit :shared in de SwiftUI-hiërarchie.
struct ComposeView: UIViewControllerRepresentable {
    let spike: String?

    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(spike: spike)
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
