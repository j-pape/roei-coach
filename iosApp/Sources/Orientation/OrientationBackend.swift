import SwiftUI
import UIKit
import Shared

// Orientation of the app (phase 9c-4): portrait everywhere, landscape in the live screen (like Android, where the coach films the boat from the bank with the phone sideways).
// During a recording the current landscape is locked. Kotlin asks for it through `OrientationBridge` (see IosLivePlatform.kt in :shared).

enum OrientationState {
    static var mask: UIInterfaceOrientationMask = .portrait
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask {
        OrientationState.mask
    }
}

final class SwiftOrientationBackend: NSObject, IosOrientationBackend {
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
            OrientationState.mask = mask
            scene.windows.first?.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
            if !lockCurrent {
                scene.requestGeometryUpdate(.iOS(interfaceOrientations: mask)) { error in
                    print("ORIENTATION request failed: \(error)")
                }
            }
        }
    }
}
