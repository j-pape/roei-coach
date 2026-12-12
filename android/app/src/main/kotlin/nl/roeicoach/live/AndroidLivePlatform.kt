package nl.roeicoach.live

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

private fun granted(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

/** The Android implementation of what differs in the live screen (phase 9c-4): CameraX, permission dialogs, orientation and screen-on; the code that used to be in `LiveScreen`. */
class AndroidLivePlatform(private val activity: Activity) : LivePlatform {
    @Composable
    override fun ScreenEffects() {
        DisposableEffect(Unit) {
            // landscape as the main orientation, screen on during live
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            activity.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose {
                activity.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    @Composable
    override fun RecordingLock(recording: Boolean) {
        DisposableEffect(recording) {
            if (recording) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
            else activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            onDispose { }
        }
    }

    @Composable
    override fun rememberPermissions(withLocation: Boolean): LivePermissionState {
        val ctx = LocalContext.current
        var cameraOk by remember { mutableStateOf(granted(ctx, Manifest.permission.CAMERA)) }
        var asked by remember { mutableStateOf(false) }
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            cameraOk = granted(ctx, Manifest.permission.CAMERA)
            asked = true
        }
        // location can be requested separately if the rest has already been granted (the first time together with the rest)
        val locGranted = granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION) || granted(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)
        return LivePermissionState(
            cameraOk, locGranted, asked,
            request = {
                launcher.launch(
                    if (!withLocation) arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                    else arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                )
            },
            openSettings = { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))) },
        )
    }

    @Composable
    override fun GpsLifecycle(vm: LiveViewModel, locationGranted: Boolean) {
        val owner = LocalLifecycleOwner.current
        DisposableEffect(owner, locationGranted) {
            val obs = LifecycleEventObserver { _, e ->
                if (e == Lifecycle.Event.ON_START) vm.startGps(locationGranted)
                if (e == Lifecycle.Event.ON_STOP) vm.stopGps()
            }
            owner.lifecycle.addObserver(obs)
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) vm.startGps(locationGranted)
            onDispose { owner.lifecycle.removeObserver(obs); vm.stopGps() }
        }
    }

    override fun createCamera(vm: LiveViewModel): LiveCameraUi = AndroidLiveCameraUi(activity, vm)
}

/** CameraX behind the shared [LiveCameraUi]: a `PreviewView` (FIT_CENTER, COMPATIBLE) and [LiveCamera], bound to the lifecycle of the screen. */
class AndroidLiveCameraUi(private val ctx: Context, vm: LiveViewModel) : LiveCameraUi {
    private val previewView = PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FIT_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
    private val camera = LiveCamera(ctx.applicationContext, vm.engine)
    override val source: CameraSource get() = camera
    val liveCamera: LiveCamera get() = camera

    @Composable
    override fun Preview(modifier: Modifier) {
        AndroidView(factory = { previewView }, modifier = modifier)
    }

    @Composable
    override fun Bind(vm: LiveViewModel) {
        val owner = LocalLifecycleOwner.current
        DisposableEffect(owner, vm.lensId, vm.record4k, vm.stabilization, vm.replay) {
            if (vm.replay) return@DisposableEffect onDispose { }
            vm.cameraError = null
            camera.bind(
                owner, previewView, LiveCamera.Config(vm.lensId, vm.record4k, vm.stabilization),
                onBound = { caps ->
                    vm.caps = caps
                    vm.displayRotationText = (camera.displayRotation * 90).toString()
                    vm.zoomSetter = { z -> camera.setZoom(z) }
                    camera.zoomState()?.observe(owner) { z -> vm.onZoomChanged(z.zoomRatio) }
                },
                onError = { vm.cameraError = it.message ?: it.javaClass.simpleName },
            )
            onDispose { camera.release(); vm.zoomSetter = null }
        }
    }
}
