package nl.roeicoach.sessions

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlin.math.roundToInt

/**
 * Levert stilstaande beelden uit de video voor het rapport. `ReportPdf` kent geen Context; de tests gebruiken een nep-aanbieder.
 * `available` = false: de video is niet te openen (het rapport zegt dan "beelden niet beschikbaar: video niet gevonden"). `frame` geeft null als één beeld niet te halen is.
 */
interface ErgFrameProvider {
    val available: Boolean
    /** Het beeld op videotijd `videoSec` (dichtstbijzijnd), zo geschaald dat de langste zijde hooguit `maxPx` is; al rechtop gedraaid. */
    fun frame(videoSec: Double, maxPx: Int): Bitmap?
    fun close() {}
}

/** [ErgFrameProvider] met `MediaMetadataRetriever` (OPTION_CLOSEST). Geen internet, alleen de video van de sessie. */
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

