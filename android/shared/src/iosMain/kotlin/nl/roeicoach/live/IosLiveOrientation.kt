package nl.roeicoach.live

import kotlinx.cinterop.ExperimentalForeignApi
import nl.roeicoach.ui.logInfo
import platform.UIKit.UIApplication
import platform.UIKit.UIInterfaceOrientationLandscapeLeft
import platform.UIKit.UIInterfaceOrientationLandscapeRight
import platform.UIKit.UIInterfaceOrientationPortraitUpsideDown
import platform.UIKit.UIWindowScene
import kotlin.concurrent.Volatile

/**
 * The rotation that the camera frames need to be upright ([cameraRotationFor]) for the interface orientation as it is now. [refresh] reads the real orientation of the window scene (main thread)
 * and tells the listeners (the preview layer) the moment it changes, so the preview, the frames for the pose detector and the recording transform never disagree. The camera thread only reads [rotation].
 * Before this, the preview angle was set only when the view was laid out, from a value polled every 200 ms: when the forced rotation to landscape came after that, the preview stayed at the portrait angle
 * until something laid it out again (switching the lens did).
 */
@OptIn(ExperimentalForeignApi::class)
object IosLiveOrientation {
    @Volatile var rotation = 0
        private set
    private val listeners = ArrayList<() -> Unit>() // main thread only

    private fun current(): InterfaceOrientation? {
        val scene = UIApplication.sharedApplication.connectedScenes.firstOrNull { it is UIWindowScene } as? UIWindowScene ?: return null
        return when (scene.interfaceOrientation) {
            UIInterfaceOrientationLandscapeRight -> InterfaceOrientation.LandscapeRight
            UIInterfaceOrientationLandscapeLeft -> InterfaceOrientation.LandscapeLeft
            UIInterfaceOrientationPortraitUpsideDown -> InterfaceOrientation.PortraitUpsideDown
            else -> InterfaceOrientation.Portrait
        }
    }

    /** Main thread. Reads the interface orientation; if the rotation changed, the listeners run. Returns the (new) rotation. */
    fun refresh(): Int {
        val o = current() ?: return rotation
        val r = cameraRotationFor(o)
        if (r != rotation) {
            rotation = r
            logInfo("RoeiCoach", "LIVE_ROTATION interface=$o rotation=$r listeners=${listeners.size}")
            for (l in listeners.toList()) l()
        }
        return r
    }

    /** Main thread. */
    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
}
