package nl.roeicoach.gallery

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import nl.roeicoach.analysis.ArgbImage
import org.jetbrains.skia.Image as SkiaImage
import platform.AVFoundation.AVAssetImageGenerator
import platform.AVFoundation.AVURLAsset
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMTimeMake
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSData
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePNGRepresentation
import platform.posix.memcpy

// Single images from a video on iOS (phase 9c-2): the preview image for choosing the rider and the thumbnail of a session. The image is already rotated
// as displayed (`appliesPreferredTrackTransform`), like `getScaledFrameAtTime` on Android.

@OptIn(ExperimentalForeignApi::class)
private fun frameAt(uri: String, timeSec: Double, maxPx: Double): UIImage? {
    val asset = AVURLAsset.URLAssetWithURL(iosVideoUrl(uri), null)
    val gen = AVAssetImageGenerator.assetImageGeneratorWithAsset(asset)
    gen.appliesPreferredTrackTransform = true
    gen.maximumSize = CGSizeMake(maxPx, maxPx)
    // the closest frame (like OPTION_CLOSEST on Android)
    val zero = CMTimeMake(0, 1000)
    gen.requestedTimeToleranceBefore = zero
    gen.requestedTimeToleranceAfter = zero
    val cg = gen.copyCGImageAtTime(CMTimeMakeWithSeconds(timeSec, 600), null, null) ?: return null
    val ui = UIImage.imageWithCGImage(cg)
    CGImageRelease(cg)
    return ui
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val bytes = ByteArray(length.toInt())
    if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), this.bytes, length.convert()) }
    return bytes
}

/** Preview image (only for pointing; the analysis crops from the decoded frames at full resolution itself). Lossless (PNG), so detection sees the same pixels as the screen. */
fun iosPreviewFrame(uri: String, timeSec: Double): ImageBitmap {
    val ui = frameAt(uri, timeSec, 2000.0) ?: error("No image at $timeSec s")
    val png = UIImagePNGRepresentation(ui) ?: error("Image cannot be encoded")
    return SkiaImage.makeFromEncoded(png.toByteArray()).toComposeImageBitmap()
}

/** The image of a video at `timeSec` (the closest frame, rotated as displayed), at most `maxPx` on the longest side, for the PDF report; null if there is none. */
fun iosFrameBitmap(uri: String, timeSec: Double, maxPx: Double): ImageBitmap? {
    val ui = frameAt(uri, timeSec, maxPx) ?: return null
    val jpeg = UIImageJPEGRepresentation(ui, 0.92) ?: return null
    return SkiaImage.makeFromEncoded(jpeg.toByteArray()).toComposeImageBitmap()
}

/** JPEG thumbnail (at most 320 px) of the image at `timeSec`, or null. */
fun iosThumbnailJpeg(uri: String, timeSec: Double): ByteArray? = try {
    frameAt(uri, timeSec, 320.0)?.let { UIImageJPEGRepresentation(it, 0.8)?.toByteArray() }
} catch (_: Throwable) {
    null
}

/** The pixels of an ImageBitmap as [ArgbImage] (for the pose detector). */
fun ImageBitmap.toArgbImage(): ArgbImage {
    val px = IntArray(width * height)
    readPixels(px)
    return ArgbImage(width, height, px)
}
