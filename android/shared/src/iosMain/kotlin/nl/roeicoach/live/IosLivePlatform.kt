package nl.roeicoach.live

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.delay
import nl.roeicoach.ui.KeepScreenOn
import nl.roeicoach.ui.logInfo
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIInterfaceOrientationLandscapeLeft
import platform.UIKit.UIInterfaceOrientationLandscapeRight
import platform.UIKit.UIInterfaceOrientationPortraitUpsideDown
import platform.UIKit.UIWindowScene
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** What the Swift side does for the orientation: the app is portrait everywhere except in the live screen (landscape, like Android); during a recording the current landscape is locked. */
interface IosOrientationBackend {
    fun apply(landscape: Boolean, lockCurrent: Boolean)
}

/** Where the Swift side puts its implementation (`OrientationBridge.shared.backend = SwiftOrientationBackend()`). Without it (tests) the orientation stays as it is. */
object OrientationBridge {
    var backend: IosOrientationBackend? = null
}

@OptIn(ExperimentalForeignApi::class)
private fun interfaceRotation(): Int? {
    val scene = UIApplication.sharedApplication.connectedScenes.firstOrNull { it is UIWindowScene } as? UIWindowScene ?: return null
    // the back camera delivers its frames as if the phone is in landscape with the home indicator on the right (UIInterfaceOrientationLandscapeRight): no rotation
    return when (scene.interfaceOrientation) {
        UIInterfaceOrientationLandscapeRight -> 0
        UIInterfaceOrientationLandscapeLeft -> 180
        UIInterfaceOrientationPortraitUpsideDown -> 270
        else -> 90
    }
}

private fun openAppSettings() {
    NSURL.URLWithString(UIApplicationOpenSettingsURLString)?.let { UIApplication.sharedApplication.openURL(it, options = emptyMap<Any?, Any?>(), completionHandler = null) }
}

/** The iOS implementation of what differs in the live screen (phase 9c-4): permission dialogs, orientation, screen-on and the camera. `debug` is the test video of the CI (no camera in the simulator). */
@OptIn(ExperimentalForeignApi::class)
class IosLivePlatform(private val rt: LiveRuntime, private val debug: DebugVideoCameraSource? = null) : LivePlatform {
    /** One policy per live screen visit: the requests to the Swift side go through it, so a late recording flip after leaving can never put the app back in landscape. */
    private val orientation = OrientationPolicy { r ->
        logInfo("RoeiCoach", "ORIENTATION request=$r")
        OrientationBridge.backend?.apply(landscape = r != OrientationRequest.FREE_PORTRAIT, lockCurrent = r == OrientationRequest.LANDSCAPE_LOCKED)
    }

    @Composable
    override fun ScreenEffects() {
        KeepScreenOn()
        DisposableEffect(Unit) {
            orientation.enter()
            onDispose { orientation.leave() }
        }
        // the interface orientation is read on the main thread; the camera thread only reads the result
        LaunchedEffect(Unit) { while (true) { interfaceRotation()?.let { IosLiveOrientation.rotation = it }; delay(200) } }
    }

    @Composable
    override fun RecordingLock(recording: Boolean) {
        DisposableEffect(recording) {
            orientation.setRecording(recording)
            onDispose { }
        }
    }

    @Composable
    override fun rememberPermissions(withLocation: Boolean): LivePermissionState {
        var cameraOk by remember { mutableStateOf(AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) == AVAuthorizationStatusAuthorized) }
        var asked by remember { mutableStateOf(false) }
        return LivePermissionState(
            cameraOk, locationGranted = IosLocation.granted, asked = asked,
            request = {
                // camera first, then the microphone (may be refused: the recording then has no sound), like the two dialogs of Android
                AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { _ ->
                    AVCaptureDevice.requestAccessForMediaType(AVMediaTypeAudio) { _ ->
                        dispatch_async(dispatch_get_main_queue()) {
                            // location last ("while using the app"; may be refused: Live then has no speed and split)
                            if (withLocation) IosLocation.requestWhenInUse()
                            cameraOk = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) == AVAuthorizationStatusAuthorized
                            asked = true
                        }
                    }
                }
            },
            openSettings = ::openAppSettings,
        )
    }

    override val openLocationSettings: (() -> Unit) = ::openAppSettings

    /**
     * GPS runs while the screen is open and the app is in the foreground (Android: lifecycle START/STOP); there is no background mode, so iOS would stop the updates anyway, this makes it explicit
     * and starts them again on return. If the permission was never asked (the camera was already allowed), the dialog comes now: Live is the place where location is needed.
     */
    @Composable
    override fun GpsLifecycle(vm: LiveViewModel, locationGranted: Boolean) {
        DisposableEffect(locationGranted) {
            if (!locationGranted && IosLocation.notDetermined) IosLocation.requestWhenInUse()
            vm.startGps(locationGranted)
            val center = NSNotificationCenter.defaultCenter
            val toBackground = center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) { _ -> vm.stopGps() }
            val toForeground = center.addObserverForName(UIApplicationWillEnterForegroundNotification, null, NSOperationQueue.mainQueue) { _ -> vm.startGps(locationGranted) }
            onDispose { center.removeObserver(toBackground); center.removeObserver(toForeground); vm.stopGps() }
        }
    }

    override fun createCamera(vm: LiveViewModel): LiveCameraUi = debug?.let { DebugCameraUi(it) } ?: IosLiveCameraUi(vm, rt)
}

/** The test video as camera: there is no picture to bind (the screen shows the frames of the test video itself, see `LiveViewModel.replayFrame`). */
class DebugCameraUi(private val cam: DebugVideoCameraSource) : LiveCameraUi {
    override val source: CameraSource get() = cam.core

    @Composable
    override fun Preview(modifier: androidx.compose.ui.Modifier) {}

    @Composable
    override fun Bind(vm: LiveViewModel) {}
}
