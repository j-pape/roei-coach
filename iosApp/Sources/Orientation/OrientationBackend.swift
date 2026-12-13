import SwiftUI
import UIKit
import Shared

// Orientation of the app (phase 9c-4): portrait everywhere, landscape in the live screen (like Android, where the coach films the boat from the bank with the phone sideways).
// During a recording the current landscape is locked. Kotlin asks for it through `OrientationBridge` (see IosLivePlatform.kt in :shared).

/// `print` to a pipe is buffered and lost when the CI terminates the app; the console log of the CI is what proves the orientation, so flush every line.
private func olog(_ line: String) {
    print(line)
    fflush(stdout)
}

enum OrientationState {
    static var mask: UIInterfaceOrientationMask = .portrait
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask {
        OrientationState.mask
    }
}

private func name(_ o: UIInterfaceOrientation) -> String {
    switch o {
    case .portrait: return "portrait"
    case .portraitUpsideDown: return "portraitUpsideDown"
    case .landscapeLeft: return "landscapeLeft"
    case .landscapeRight: return "landscapeRight"
    default: return "unknown"
    }
}

/// Tells the root view controller of every window of the scene that the supported orientations changed. (Only that: the earlier version of this also called
/// `attemptRotationToDeviceOrientation()` and walked the presented controllers, and on a real iPhone held upright the camera screens then stayed in portrait.)
private func refreshSupportedOrientations(_ scene: UIWindowScene) {
    for w in scene.windows { w.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations() }
}

final class SwiftOrientationBackend: NSObject, IosOrientationBackend {
    private var lastMask: UIInterfaceOrientationMask = .portrait
    private var generation = 0

    override init() {
        super.init()
        // back from the background (or a system dialog): put the wanted mask back, so the interface never stays in an old orientation
        NotificationCenter.default.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { [weak self] _ in
            guard let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first else { return }
            OrientationState.mask = self?.lastMask ?? .portrait
            refreshSupportedOrientations(scene)
        }
    }

    private func request(_ scene: UIWindowScene, _ mask: UIInterfaceOrientationMask, _ label: String) {
        scene.requestGeometryUpdate(.iOS(interfaceOrientations: mask)) { error in
            olog("ORIENTATION geometry request (\(label)) failed: \(error)")
        }
    }

    func apply(landscape: Bool, lockCurrent: Bool) {
        DispatchQueue.main.async {
            guard let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first else { return }
            var mask: UIInterfaceOrientationMask = .portrait
            if landscape {
                switch (lockCurrent, scene.interfaceOrientation) {
                case (true, .landscapeLeft): mask = .landscapeLeft
                case (true, .landscapeRight): mask = .landscapeRight
                default: mask = .landscape
                }
            }
            self.generation += 1
            let gen = self.generation
            self.lastMask = mask
            // order: the mask first (the app delegate answers with it), then tell the controllers, then ask for the rotation
            OrientationState.mask = mask
            olog("ORIENTATION apply landscape=\(landscape) lock=\(lockCurrent) mask=\(mask.rawValue) interface=\(name(scene.interfaceOrientation))")
            refreshSupportedOrientations(scene)
            if !lockCurrent { self.request(scene, mask, "first") }
            // what the interface really is a moment later; if a landscape was wanted and it is still portrait (an iPhone held upright), force one landscape side explicitly
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) {
                guard gen == self.generation, let s = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first else { return }
                if landscape && !lockCurrent && !s.interfaceOrientation.isLandscape {
                    OrientationState.mask = .landscape
                    refreshSupportedOrientations(s)
                    self.request(s, .landscapeRight, "retry")
                } else if !landscape && s.interfaceOrientation.isLandscape {
                    refreshSupportedOrientations(s)
                    self.request(s, .portrait, "retry")
                }
            }
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.6) {
                // only the newest request reports (an older one would describe a state that was already replaced)
                guard gen == self.generation, let s = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first else { return }
                olog("ORIENTATION now interface=\(name(s.interfaceOrientation)) wantedLandscape=\(landscape) lock=\(lockCurrent)")
            }
        }
    }
}
