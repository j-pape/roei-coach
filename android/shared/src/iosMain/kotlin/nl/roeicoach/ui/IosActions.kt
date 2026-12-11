package nl.roeicoach.ui

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import nl.roeicoach.gallery.topViewController
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSURL
import platform.UIKit.NSTextAlignmentCenter
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIColor
import platform.UIKit.UILabel
import platform.UIKit.UIPasteboard
import platform.UIKit.popoverPresentationController
import platform.UIKit.UIFont
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time
import platform.darwin.NSEC_PER_SEC

/**
 * Opens the iOS share sheet (`UIActivityViewController`) with the file at [path]: save to Files, AirDrop, Mail, Messages, ... Always on the main thread.
 * The app is iPhone-only, but if it runs on an iPad the sheet needs an anchor for its popover (without it iOS throws): the centre of the screen, no arrow.
 */
@OptIn(ExperimentalForeignApi::class)
fun shareIosFile(path: String) {
    dispatch_async(dispatch_get_main_queue()) {
        val host = topViewController() ?: return@dispatch_async
        val sheet = UIActivityViewController(activityItems = listOf(NSURL.fileURLWithPath(path)), applicationActivities = null)
        sheet.popoverPresentationController?.let { popover ->
            val view = host.view
            popover.sourceView = view
            val (cx, cy) = view.bounds.useContents { size.width / 2 to size.height / 2 }
            popover.sourceRect = CGRectMake(cx, cy, 0.0, 0.0)
            popover.permittedArrowDirections = 0uL
        }
        host.presentViewController(sheet, animated = true, completion = null)
    }
}

/** The iOS implementation of [PlatformActions]: a short message at the bottom of the screen, the pasteboard, and the share sheet. */
object IosPlatformActions : PlatformActions {
    @OptIn(ExperimentalForeignApi::class)
    override fun toast(text: String) {
        dispatch_async(dispatch_get_main_queue()) {
            val window = UIApplication.sharedApplication.keyWindow ?: return@dispatch_async
            val (w, h) = window.bounds.useContents { size.width to size.height }
            val label = UILabel(frame = CGRectMake(24.0, h - 140.0, w - 48.0, 44.0))
            label.text = text
            label.textAlignment = NSTextAlignmentCenter
            label.font = UIFont.systemFontOfSize(14.0)
            label.textColor = UIColor.whiteColor
            label.backgroundColor = UIColor.blackColor.colorWithAlphaComponent(0.8)
            label.layer.cornerRadius = 10.0
            label.layer.masksToBounds = true
            window.addSubview(label)
            dispatch_after(dispatch_time(DISPATCH_TIME_NOW, 2L * NSEC_PER_SEC.toLong()), dispatch_get_main_queue()) { label.removeFromSuperview() }
        }
    }

    override fun copyText(label: String, text: String) {
        UIPasteboard.generalPasteboard.string = text
    }

    override fun shareFile(path: String, mimeType: String, chooserTitle: String) = shareIosFile(path)
}
