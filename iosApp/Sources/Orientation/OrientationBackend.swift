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

private func name(_ o: UIInterfaceOrientation) -> String {
    switch o {
    case .portrait: return "portrait"
    case .portraitUpsideDown: return "portraitUpsideDown"
    case .landscapeLeft: return "landscapeLeft"
    case .landscapeRight: return "landscapeRight"
    default: return "unknown"
    }
}

/// Tells the view controllers of the key window (not just `windows.first`: that can be the keyboard or a share-sheet window) that the supported orientations changed.
private func refreshSupportedOrientations(_ scene: UIWindowScene) {
    let window = scene.windows.first(where: { $0.isKeyWindow }) ?? scene.windows.first
    var vc = window?.rootViewController
    while let v = vc {
        v.setNeedsUpdateOfSupportedInterfaceOrientations()
        vc = v.presentedViewController
    }
    window?.rootViewController?.children.forEach { $0.setNeedsUpdateOfSupportedInterfaceOrientations() }
    UIViewController.attemptRotationToDeviceOrientation()
}

final class SwiftOrientationBackend: NSObject, IosOrientationBackend {
    private var lastMask: UIInterfaceOrientationMask = .portrait

    override init() {
        super.init()
        // back from the background (or the settings): apply the wanted mask again, so the interface never stays in an old orientation
        NotificationCenter.default.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { [weak self] _ in
            guard let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first else { return }
            OrientationState.mask = self?.lastMask ?? .portrait
            refreshSupportedOrientations(scene)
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
            self.lastMask = mask
            OrientationState.mask = mask
            print("ORIENTATION apply landscape=\(landscape) lock=\(lockCurrent) mask=\(mask.rawValue) interface=\(name(scene.interfaceOrientation))")
            refreshSupportedOrientations(scene)
            if !lockCurrent {
                scene.requestGeometryUpdate(.iOS(interfaceOrientations: mask)) { error in
                    print("ORIENTATION request failed: \(error)")
                }
            }
            // what the interface really is a moment later (the CI and the TestFlight log read this)
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.0) {
                if let s = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first {
                    print("ORIENTATION now interface=\(name(s.interfaceOrientation)) wantedLandscape=\(landscape)")
                }
            }
        }
    }
}
