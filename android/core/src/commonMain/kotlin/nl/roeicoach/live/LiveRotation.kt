package nl.roeicoach.live

/** The orientation of the app's interface (UIKit: `UIInterfaceOrientation`), without UIKit, so the decision below can be tested everywhere. */
enum class InterfaceOrientation { Portrait, PortraitUpsideDown, LandscapeLeft, LandscapeRight }

/**
 * The rotation (degrees, clockwise) that the frames of the back camera need to be upright on the screen. The sensor delivers its frames as if the phone is in landscape with the home
 * indicator on the right, which is `UIInterfaceOrientation.landscapeRight`: no rotation. The same angle is used for the preview layer (`videoRotationAngle`), for the frames that go to the
 * pose detector (`PooledFrame.rotation`), for the sidecar (`rotation`) and for the transform of the recorded video track, so they always agree.
 */
fun cameraRotationFor(o: InterfaceOrientation): Int = when (o) {
    InterfaceOrientation.LandscapeRight -> 0
    InterfaceOrientation.LandscapeLeft -> 180
    InterfaceOrientation.PortraitUpsideDown -> 270
    InterfaceOrientation.Portrait -> 90
}
