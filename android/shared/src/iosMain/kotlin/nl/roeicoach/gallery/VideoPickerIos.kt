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
 * iOS: `PHPickerViewController` (alleen video, één tegelijk; geen toestemming voor de fotobibliotheek nodig, de kiezer draait buiten de app).
 * PHPicker geeft een tijdelijk bestand dat na de terugroep verdwijnt: dat kopiëren we naar `<Application Support>/videos/<uuid>.<ext>` (buiten de iCloud-back-up),
 * en het pad daarvan is het resultaat (de URI voor de rest van de app, ook voor de analyse in 9c-2).
 */
@Composable
actual fun rememberVideoPicker(onPicked: (String) -> Unit): VideoPicker {
    val latest = rememberUpdatedState(onPicked)
    return remember { VideoPicker(true) { showIosVideoPicker { path -> latest.value(path) } } }
}

/** De kiezer heeft de delegate alleen zwak: houd hem vast zolang de kiezer open staat. */
private var activeDelegate: PickerDelegate? = null

private fun topViewController(): UIViewController? {
    var top = UIApplication.sharedApplication.keyWindow?.rootViewController
    while (top?.presentedViewController != null) top = top.presentedViewController
    return top
}

@OptIn(ExperimentalForeignApi::class)
/** Opent de kiezer (ook voor de CI, die hem met `-demopicker YES` toont). `onPicked` krijgt het pad van de kopie in de app-opslag. */
fun showIosVideoPicker(onPicked: (String) -> Unit) {
    val config = PHPickerConfiguration()
    config.filter = PHPickerFilter.videosFilter
    config.selectionLimit = 1
    // het bestand zoals het is, zonder omzetten (de analyse leest het origineel; omzetten kost tijd)
    config.preferredAssetRepresentationMode = PHPickerConfigurationAssetRepresentationModeCurrent
    val picker = PHPickerViewController(configuration = config)
    val delegate = PickerDelegate { path -> activeDelegate = null; onPicked(path) }
    activeDelegate = delegate
    picker.delegate = delegate
    val host = topViewController()
    if (host == null) { activeDelegate = null; logError("RoeiCoach", "geen scherm om de videokiezer op te tonen", null); return }
    host.presentViewController(picker, animated = true, completion = null)
}

private class PickerDelegate(private val onPicked: (String) -> Unit) : NSObject(), PHPickerViewControllerDelegateProtocol {
    @OptIn(ExperimentalForeignApi::class)
    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, completion = null)
        val result = didFinishPicking.firstOrNull() as? PHPickerResult
        if (result == null) { activeDelegate = null; return } // geannuleerd
        // de terugroep komt op een achtergrondrij; het tijdelijke bestand bestaat alleen tijdens de terugroep, dus daar kopiëren
        result.itemProvider.loadFileRepresentationForTypeIdentifier("public.movie") { url, error ->
            val copied = if (url != null) copyPickedVideo(url, pickedVideoName(result.itemProvider.suggestedName, url)) else null
            if (copied == null) logError("RoeiCoach", "video kopiëren mislukt: ${error?.localizedDescription}", null)
            dispatch_async(dispatch_get_main_queue()) {
                if (copied != null) onPicked(copied) else activeDelegate = null
            }
        }
    }
}

/** Kopieert het tijdelijke bestand van de kiezer naar de app-opslag (en bewaart de weergavenaam ernaast, zie [IosVideoStore.setName]); geeft het nieuwe pad, of null als het niet lukt. Ook gebruikt door de CI-demo (`-screen pick`) met een bestand uit de bundle. */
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
