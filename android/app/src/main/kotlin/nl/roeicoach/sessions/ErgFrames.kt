package nl.roeicoach.sessions

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlin.math.roundToInt

/**
 * Provides still frames from the video for the report. `ReportPdf` has no Context; the tests use a fake provider.
 * `available` = false: the video cannot be opened (the report then says "beelden niet beschikbaar: video niet gevonden"). `frame` returns null if a single frame cannot be obtained.
 */
interface ErgFrameProvider {
    val available: Boolean
    /** The frame at video time `videoSec` (nearest), scaled so the longest side is at most `maxPx`; already rotated upright. */
    fun frame(videoSec: Double, maxPx: Int): Bitmap?
    fun close() {}
}

/** [ErgFrameProvider] with `MediaMetadataRetriever` (OPTION_CLOSEST). No internet, only the video of the session. */
class MediaFrameProvider(context: android.content.Context, uri: String) : ErgFrameProvider {
    private val mmr: MediaMetadataRetriever? = try {
        MediaMetadataRetriever().also { r -> try { r.setDataSource(context, Uri.parse(uri)); if (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION) == null) throw IllegalStateException("geen video") } catch (e: Throwable) { r.release(); throw e } }
    } catch (_: Throwable) { null }
    override val available: Boolean get() = mmr != null
    override fun frame(videoSec: Double, maxPx: Int): Bitmap? = try {
        val r = mmr ?: return null
        val b = r.getFrameAtTime((videoSec.coerceAtLeast(0.0) * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST) ?: return null
        val s = maxPx.toFloat() / maxOf(b.width, b.height)
        if (s >= 1f) b else Bitmap.createScaledBitmap(b, (b.width * s).roundToInt().coerceAtLeast(1), (b.height * s).roundToInt().coerceAtLeast(1), true).also { if (it !== b) b.recycle() }
    } catch (_: Throwable) { null }
    override fun close() { try { mmr?.release() } catch (_: Throwable) {} }
}

