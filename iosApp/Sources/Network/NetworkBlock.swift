import Foundation
import ObjectiveC

// The app promises that everything stays on the device and has no networking of its own. The statically linked MediaPipe Tasks library does contain a usage logging client
// (`HttpLoggingClient`, https://play.googleapis.com/log) that builds its `NSURLSession` from `+[NSURLSessionConfiguration ephemeralSessionConfiguration]` and has no public
// switch to turn it off (checked in v1.2.3 and v1.4.0; see docs/app-store/app-privacy.md). CI proved that it opens a connection to Google while a video is analysed.
// So the process refuses every http(s) and websocket request before a connection is made: a `URLProtocol` that always fails, installed globally and injected into every
// default and ephemeral session configuration. It must be installed before MediaPipe is first used (`RoeiCoachApp.init`). Local file, data and Bonjour/BLE traffic is not affected.
// The CI gate "Network check" (.github/workflows/ios-screenshots.yml, scripts/network-gate.sh) fails on any outbound connection or DNS lookup of the app.
// `-nonetblock YES` (CI only, to prove that the gate detects the traffic) skips the installation.

final class BlockedNetworkProtocol: URLProtocol {
    override class func canInit(with request: URLRequest) -> Bool {
        guard let scheme = request.url?.scheme?.lowercased() else { return false }
        return scheme == "http" || scheme == "https" || scheme == "ws" || scheme == "wss"
    }

    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        print("NETWORK_BLOCKED host=\(request.url?.host ?? "?")")
        client?.urlProtocol(self, didFailWithError: URLError(.notConnectedToInternet))
    }

    override func stopLoading() {}
}

enum NetworkBlock {
    private static var installed = false

    static func install() {
        guard !installed else { return }
        installed = true
        if UserDefaults.standard.bool(forKey: "nonetblock") {
            print("NETWORK_BLOCK disabled by -nonetblock (CI self-test only)")
            return
        }
        // the shared session and NSURLConnection use the globally registered classes
        URLProtocol.registerClass(BlockedNetworkProtocol.self)
        // sessions made from a configuration (MediaPipe's logger: the ephemeral one) only use `protocolClasses` of that configuration
        for name in ["defaultSessionConfiguration", "ephemeralSessionConfiguration"] {
            let selector = NSSelectorFromString(name)
            guard let method = class_getClassMethod(URLSessionConfiguration.self, selector) else {
                print("NETWORK_BLOCK_WARNING no class method \(name)")
                continue
            }
            typealias Original = @convention(c) (AnyObject, Selector) -> AnyObject
            let original = unsafeBitCast(method_getImplementation(method), to: Original.self)
            let replacement: @convention(block) (AnyObject) -> AnyObject = { receiver in
                let object = original(receiver, selector)
                if let configuration = object as? URLSessionConfiguration {
                    let blocked: AnyClass = BlockedNetworkProtocol.self
                    configuration.protocolClasses = [blocked] + (configuration.protocolClasses ?? [])
                }
                return object
            }
            method_setImplementation(method, imp_implementationWithBlock(replacement))
        }
        print("NETWORK_BLOCK installed")
    }
}
