package nl.roeicoach.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.interop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import nl.roeicoach.video.VideoInfo
import platform.AVFoundation.AVAssetTrack
import platform.AVFoundation.AVLayerVideoGravityResize
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerLayer
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.naturalSize
import platform.AVFoundation.nominalFrameRate
import platform.AVFoundation.preferredTransform
import platform.AVFoundation.tracksWithMediaType
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.rate
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVFoundation.volume
import platform.CoreGraphics.CGRectMake
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.Foundation.NSFileManager
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.QuartzCore.CATransaction
import platform.UIKit.UIColor
import platform.UIKit.UIView
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.roundToLong

// De iOS-invulling van de speler (fase 9c-1): AVPlayer achter de gedeelde `VideoPlayer`-interface, het beeld in een `UIKitView` en het lezen van de videogegevens.
// Het gedrag is gelijk aan `ExoVideoPlayer` op Android: zoeken is exact (nultolerantie), behalve tijdens het slepen van de zoekbalk (zie `seekToMs`), herhalen loopt naar het begin terug, het tempo blijft bij pauzeren behouden.

/** Een video-URI op iOS is het pad van een bestand (of een `file://`-URL). Het pad van de app-container kan na een herinstallatie anders zijn: dan zoeken we hetzelfde bestand onder de huidige map. */
@OptIn(ExperimentalForeignApi::class)
fun resolveIosVideoPath(uri: String): String {
    val path = if (uri.startsWith("file://")) (NSURL.URLWithString(uri)?.path ?: uri.removePrefix("file://")) else uri
    val fm = NSFileManager.defaultManager
    if (fm.fileExistsAtPath(path)) return path
    val marker = "/Library/Application Support/"
    val i = path.indexOf(marker)
    if (i >= 0) {
        val home = platform.Foundation.NSHomeDirectory()
        val moved = home + path.substring(i)
        if (fm.fileExistsAtPath(moved)) return moved
    }
    return path
}

fun iosVideoExists(uri: String): Boolean = NSFileManager.defaultManager.fileExistsAtPath(resolveIosVideoPath(uri))

fun iosVideoUrl(uri: String): NSURL = NSURL.fileURLWithPath(resolveIosVideoPath(uri))

/** Tolerance of a scrub seek on both sides: about one keyframe interval, so the preview lands on the nearest keyframe instead of decoding up to the exact frame. */
private const val SCRUB_TOLERANCE_MS = 2000L

/** AVPlayer achter de gedeelde [VideoPlayer]-interface. `durationMs` is de duur volgens de analyse of de probe; `muted` voor de inset-speler. */
@OptIn(ExperimentalForeignApi::class)
class IosVideoPlayer(url: NSURL, muted: Boolean) : VideoPlayer {
    val avPlayer: AVPlayer = AVPlayer.playerWithURL(url)
    private var wantPlay = false
    private var speedValue = 1f
    private var repeat = false
    private var ended = false
    private var released = false
    private val endObserver: Any

    init {
        if (muted) avPlayer.volume = 0f
        endObserver = NSNotificationCenter.defaultCenter.addObserverForName(AVPlayerItemDidPlayToEndTimeNotification, avPlayer.currentItem, NSOperationQueue.mainQueue) { _ ->
            if (!released) {
                if (repeat) { seekToMs(0); applyRate() } else ended = true
            }
        }
    }

    private fun applyRate() { if (wantPlay && !ended) avPlayer.rate = speedValue }

    override val positionMs: Long get() {
        val s = CMTimeGetSeconds(avPlayer.currentTime())
        return if (s.isNaN() || s < 0.0) 0L else (s * 1000.0).roundToLong()
    }
    override val isPlaying: Boolean get() = wantPlay && !ended
    override var playWhenReady: Boolean
        get() = wantPlay
        set(v) { if (v) play() else pause() }
    override val speed: Float get() = speedValue
    override fun setSpeed(speed: Float) { speedValue = speed; applyRate() }
    override var repeatAll: Boolean
        get() = repeat
        set(v) { repeat = v }
    override val isEnded: Boolean get() = ended

    /**
     * Exact (zero tolerance) for programmatic seeks and on release of the seek bar; while scrubbing, a generous tolerance ([SCRUB_TOLERANCE_MS]) so AVPlayer may take the nearest keyframe (fast on 4K 60 fps).
     * AVPlayer calls the completion handler also when the seek was superseded; [onDone] runs on the main queue.
     */
    override fun seekToMs(ms: Long, exact: Boolean, onDone: () -> Unit) {
        ended = false
        val tol = if (exact) CMTimeMake(0, 1000) else CMTimeMake(SCRUB_TOLERANCE_MS, 1000)
        avPlayer.seekToTime(CMTimeMake(ms.coerceAtLeast(0L), 1000), toleranceBefore = tol, toleranceAfter = tol) { _ ->
            dispatch_async(dispatch_get_main_queue()) { onDone() }
        }
        applyRate()
    }

    override fun play() {
        if (ended) seekToMs(0)
        wantPlay = true
        avPlayer.rate = speedValue
    }

    override fun pause() {
        wantPlay = false
        avPlayer.pause()
    }

    override fun release() {
        if (released) return
        released = true
        wantPlay = false
        avPlayer.pause()
        NSNotificationCenter.defaultCenter.removeObserver(endObserver)
        avPlayer.replaceCurrentItemWithPlayerItem(null)
    }
}

/** UIView met een AVPlayerLayer die bij elke layout de hele view vult (de UIKitView-`onResize` werd in Compose 1.13 niet aangeroepen: zie docs/fase-9b-plan.md). */
@OptIn(ExperimentalForeignApi::class)
private class PlayerContainerView(player: AVPlayer) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    val playerLayer: AVPlayerLayer = AVPlayerLayer.playerLayerWithPlayer(player)

    init {
        backgroundColor = UIColor.blackColor
        // aanraking gaat naar Compose (bediening en overlay), niet naar deze view
        userInteractionEnabled = false
        // De container heeft in Compose de beeldverhouding van de video (na rotatie): het beeld vult de laag precies, zodat het skelet in genormaliseerde
        // coördinaten (0..1 over de laag) op dezelfde plek ligt als op Android. AVPlayerLayer past `preferredTransform` (portret) zelf toe.
        playerLayer.videoGravity = AVLayerVideoGravityResize
        layer.addSublayer(playerLayer)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        playerLayer.setFrame(bounds)
        CATransaction.commit()
    }
}

/** De videolaag voor `LocalVideoSurface`: een AVPlayerLayer in een `UIKitView` (Compose tekent de overlay erboven). Een speler zonder beeld (de klok van de nepdata) krijgt een egale achtergrond. */
@OptIn(ExperimentalForeignApi::class)
val iosVideoSurface: @Composable (VideoPlayer, Modifier) -> Unit = { player, modifier ->
    val ios = player as? IosVideoPlayer
    if (ios != null) {
        key(ios) {
            UIKitView(
                factory = { PlayerContainerView(ios.avPlayer) },
                modifier = modifier,
            )
        }
    } else {
        Box(modifier.background(Color(0xFF1B2026)))
    }
}

/**
 * Leest de gegevens van een video: afmetingen na rotatie (`preferredTransform`), rotatie in graden, duur en beeldsnelheid. Een video die iOS niet kan lezen geeft een fout.
 * Een staande iPhone-opname heeft een ruwe grootte van 1920x1080 met een rotatie van 90 graden: `VideoInfo.width/height` zijn dan 1080x1920, zoals op Android.
 */
@OptIn(ExperimentalForeignApi::class)
fun probeIosVideo(uri: String): VideoInfo {
    val path = resolveIosVideoPath(uri)
    require(NSFileManager.defaultManager.fileExistsAtPath(path)) { "bestand ontbreekt: $path" }
    val asset = AVURLAsset.URLAssetWithURL(NSURL.fileURLWithPath(path), null)
    val dur = CMTimeGetSeconds(asset.duration)
    val track = asset.tracksWithMediaType(AVMediaTypeVideo).firstOrNull() as? AVAssetTrack ?: throw IllegalStateException("geen videospoor in $path")
    var w = 0.0
    var h = 0.0
    track.naturalSize.useContents { w = width; h = height }
    var a = 1.0; var b = 0.0; var c = 0.0; var d = 1.0
    track.preferredTransform.useContents { a = this.a; b = this.b; c = this.c; d = this.d }
    val shownW = abs(w * a + h * c).roundToInt()
    val shownH = abs(w * b + h * d).roundToInt()
    val deg = ((atan2(b, a) * 180.0 / kotlin.math.PI).roundToInt() % 360 + 360) % 360
    require(shownW > 0 && shownH > 0 && !dur.isNaN() && dur > 0.0) { "geen bruikbare video: ${shownW}x$shownH, duur $dur" }
    val mime = if (path.lowercase().endsWith(".mov")) "video/quicktime" else "video/mp4"
    return VideoInfo(shownW, shownH, deg, dur, mime, track.nominalFrameRate.toDouble())
}
