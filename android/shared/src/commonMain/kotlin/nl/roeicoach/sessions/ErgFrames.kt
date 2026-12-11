package nl.roeicoach.sessions

import nl.roeicoach.pdf.PdfImage

/**
 * Provides still frames from the video for the report. `ReportPdf` has no Context or file access; the tests use a fake provider.
 * `available` = false: the video cannot be opened (the report then says "beelden niet beschikbaar: video niet gevonden"). `frame` returns null if a single frame cannot be obtained.
 */
interface ErgFrameProvider {
    val available: Boolean

    /** The frame at video time `videoSec` (nearest), scaled so the longest side is at most `maxPx`; already rotated upright. */
    fun frame(videoSec: Double, maxPx: Int): PdfImage?
    fun close() {}
}
