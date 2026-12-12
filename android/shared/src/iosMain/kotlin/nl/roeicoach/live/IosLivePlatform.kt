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
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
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

/** The iOS implementation of what differs in the live screen (phase 9c-4): permission dialogs, orientation, screen-on and the camera. `debug` is the test video of the CI (no camera in the simulator). */
@OptIn(ExperimentalForeignApi::class)
class IosLivePlatform(private val rt: LiveRuntime, private val debug: DebugVideoCameraSource? = null) : LivePlatform {
    @Composable
    override fun ScreenEffects() {
        KeepScreenOn()
        DisposableEffect(Unit) {
            OrientationBridge.backend?.apply(landscape = true, lockCurrent = false)
            onDispose { OrientationBridge.backend?.apply(landscape = false, lockCurrent = false) }
        }
        // the interface orientation is read on the main thread; the camera thread only reads the result
        LaunchedEffect(Unit) { while (true) { interfaceRotation()?.let { IosLiveOrientation.rotation = it }; delay(200) } }
    }

    @Composable
    override fun RecordingLock(recording: Boolean) {
        DisposableEffect(recording) {
            OrientationBridge.backend?.apply(landscape = true, lockCurrent = recording)
            onDispose { }
        }
    }

    @Composable
    override fun rememberPermissions(withLocation: Boolean): LivePermissionState {
        var cameraOk by remember { mutableStateOf(AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) == AVAuthorizationStatusAuthorized) }
        var asked by remember { mutableStateOf(false) }
        return LivePermissionState(
            cameraOk, locationGranted = true, asked = asked,
            request = {
                // camera first, then the microphone (may be refused: the recording then has no sound), like the two dialogs of Android
                AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { _ ->
                    AVCaptureDevice.requestAccessForMediaType(AVMediaTypeAudio) { _ ->
                        dispatch_async(dispatch_get_main_queue()) {
                            cameraOk = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) == AVAuthorizationStatusAuthorized
                            asked = true
                        }
                    }
                }
            },
            openSettings = { NSURL.URLWithString(UIApplicationOpenSettingsURLString)?.let { UIApplication.sharedApplication.openURL(it, options = emptyMap<Any?, Any?>(), completionHandler = null) } },
        )
    }

    /** No GPS on iOS yet (a stub until phase 9c-6). */
    @Composable
    override fun GpsLifecycle(vm: LiveViewModel, locationGranted: Boolean) {}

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
