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

// Losse beelden uit een video op iOS (fase 9c-2): het voorbeeldbeeld voor het kiezen van de roeier en de miniatuur van een sessie. Het beeld komt al gedraaid
// zoals getoond (`appliesPreferredTrackTransform`), net als `getScaledFrameAtTime` op Android.

@OptIn(ExperimentalForeignApi::class)
private fun frameAt(uri: String, timeSec: Double, maxPx: Double): UIImage? {
    val asset = AVURLAsset.URLAssetWithURL(iosVideoUrl(uri), null)
    val gen = AVAssetImageGenerator.assetImageGeneratorWithAsset(asset)
    gen.appliesPreferredTrackTransform = true
    gen.maximumSize = CGSizeMake(maxPx, maxPx)
    // het dichtstbijzijnde frame (zoals OPTION_CLOSEST op Android)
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

/** Voorbeeldbeeld (alleen voor het aanwijzen; de analyse knipt zelf op volle resolutie uit de gedecodeerde frames). Lossless (PNG), zodat de herkenning dezelfde pixels ziet als op het scherm. */
fun iosPreviewFrame(uri: String, timeSec: Double): ImageBitmap {
    val ui = frameAt(uri, timeSec, 2000.0) ?: error("Geen beeld op $timeSec s")
    val png = UIImagePNGRepresentation(ui) ?: error("Beeld niet te coderen")
    return SkiaImage.makeFromEncoded(png.toByteArray()).toComposeImageBitmap()
}

/** JPEG-miniatuur (maximaal 320 px) van het beeld op `timeSec`, of null. */
fun iosThumbnailJpeg(uri: String, timeSec: Double): ByteArray? = try {
    frameAt(uri, timeSec, 320.0)?.let { UIImageJPEGRepresentation(it, 0.8)?.toByteArray() }
} catch (_: Throwable) {
    null
}

/** De pixels van een ImageBitmap als [ArgbImage] (voor de pose-herkenner). */
fun ImageBitmap.toArgbImage(): ArgbImage {
    val px = IntArray(width * height)
    readPixels(px)
    return ArgbImage(width, height, px)
}
