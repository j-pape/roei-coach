package nl.roeicoach.gallery

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.cinterop.ExperimentalForeignApi
import nl.roeicoach.data.appSupportDir
import nl.roeicoach.ui.logError
import nl.roeicoach.ui.logInfo
import nl.roeicoach.ui.formatDateTimeNl
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.creationDate
import platform.AVFoundation.dateValue
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUUID
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerConfigurationAssetRepresentationModeCurrent
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIApplication
import platform.UIKit.UIViewController
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * iOS: `PHPickerViewController` (video only, one at a time; no photo library permission needed, the picker runs outside the app).
 * PHPicker gives a temporary file that disappears after the callback: we copy that to `<Application Support>/videos/<uuid>.<ext>` (outside the iCloud backup),
 * and the path of that is the result (the URI for the rest of the app, also for the analysis in 9c-2).
 */
@Composable
actual fun rememberVideoPicker(onPicked: (String) -> Unit): VideoPicker {
    val latest = rememberUpdatedState(onPicked)
    return remember { VideoPicker(true) { showIosVideoPicker { path -> latest.value(path) } } }
}

/** The picker holds the delegate only weakly: hold on to it as long as the picker is open. */
private var activeDelegate: PickerDelegate? = null

internal fun topViewController(): UIViewController? {
    var top = UIApplication.sharedApplication.keyWindow?.rootViewController
    while (top?.presentedViewController != null) top = top.presentedViewController
    return top
}

@OptIn(ExperimentalForeignApi::class)
/** Opens the picker (also for the CI, which shows it with `-demopicker YES`). `onPicked` gets the path of the copy in the app storage. */
fun showIosVideoPicker(onPicked: (String) -> Unit) {
    val config = PHPickerConfiguration()
    config.filter = PHPickerFilter.videosFilter
    config.selectionLimit = 1
    // the file as it is, without conversion (the analysis reads the original; converting takes time)
    config.preferredAssetRepresentationMode = PHPickerConfigurationAssetRepresentationModeCurrent
    val picker = PHPickerViewController(configuration = config)
    val delegate = PickerDelegate { path -> activeDelegate = null; onPicked(path) }
    activeDelegate = delegate
    picker.delegate = delegate
    val host = topViewController()
    if (host == null) { activeDelegate = null; logError("RoeiCoach", "no screen to present the video picker on", null); return }
    host.presentViewController(picker, animated = true, completion = null)
}

private class PickerDelegate(private val onPicked: (String) -> Unit) : NSObject(), PHPickerViewControllerDelegateProtocol {
    @OptIn(ExperimentalForeignApi::class)
    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, completion = null)
        val result = didFinishPicking.firstOrNull() as? PHPickerResult
        if (result == null) { activeDelegate = null; return } // cancelled
        // the callback arrives on a background queue; the temporary file exists only during the callback, so copy there
        result.itemProvider.loadFileRepresentationForTypeIdentifier("public.movie") { url, error ->
            val copied = if (url != null) copyPickedVideo(url, pickedVideoName(result.itemProvider.suggestedName, url)) else null
            if (copied == null) logError("RoeiCoach", "copying the video failed: ${error?.localizedDescription}", null)
            dispatch_async(dispatch_get_main_queue()) {
                if (copied != null) onPicked(copied) else activeDelegate = null
            }
        }
    }
}

/** Copies the picker's temporary file to the app storage (and keeps the display name next to it, see [IosVideoStore.setName]); returns the new path, or null if it fails. Also used by the CI demo (`-screen pick`) with a file from the bundle. */
@OptIn(ExperimentalForeignApi::class)
fun copyPickedVideo(src: NSURL, displayName: String? = null): String? {
    val fm = NSFileManager.defaultManager
    val dir = appSupportDir().toString() + "/videos"
    fm.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = null, error = null)
    val ext = (src.path ?: "").substringAfterLast('.', "mov").lowercase().ifEmpty { "mov" }
    val dest = "$dir/${NSUUID().UUIDString}.$ext"
    val destUrl = NSURL.fileURLWithPath(dest)
    if (!fm.copyItemAtURL(src, destUrl, error = null)) return null
    destUrl.setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
    if (displayName != null) IosVideoStore.setName(dest, displayName)
    logInfo("RoeiCoach", "VIDEO_PICKED $dest name=$displayName")
    return dest
}

/**
 * The name to show for a picked video: the provider's suggested name (the original name, PHPicker passes no file name), else a readable name from the creation date
 * of the video ("Video 11 dec 2026 14:05"), else the date of today.
 */
@OptIn(ExperimentalForeignApi::class)
internal fun pickedVideoName(suggested: String?, tempUrl: NSURL): String {
    suggested?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    val created = AVURLAsset.URLAssetWithURL(tempUrl, null).creationDate?.dateValue
    val ms = ((created ?: NSDate()).timeIntervalSince1970 * 1000.0).toLong()
    return "Video " + formatDateTimeNl(ms)
}
