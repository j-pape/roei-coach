package nl.roeicoach.sessions

import kotlinx.cinterop.ExperimentalForeignApi
import nl.roeicoach.analysis.CrewReference
import nl.roeicoach.analysis.CrewResult
import nl.roeicoach.data.OpenedSession
import nl.roeicoach.gallery.iosFrameBitmap
import nl.roeicoach.gallery.iosVideoExists
import nl.roeicoach.pdf.ComposePdfImage
import nl.roeicoach.pdf.IosPdfWriter
import nl.roeicoach.pdf.PdfImage
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterLongStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSFileManager
import platform.Foundation.NSLocale
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.dateWithTimeIntervalSince1970

/** Still frames of the session video for the report: `AVAssetImageGenerator` with zero tolerance (the frame at exactly that time) and the rotation of the video applied, like `MediaFrameProvider` on Android. */
class IosFrameProvider(private val uri: String) : ErgFrameProvider {
    override val available: Boolean get() = iosVideoExists(uri)

    override fun frame(videoSec: Double, maxPx: Int): PdfImage? = try {
        iosFrameBitmap(uri, videoSec.coerceAtLeast(0.0), maxPx.toDouble())?.let { ComposePdfImage(it) }
    } catch (_: Throwable) {
        null
    }
}

/** The PDF report in a file on iOS: the layout of [ReportPdf] on [IosPdfWriter]. */
object IosReportPdf {
    /** The folder for files that are shared (in the temporary folder of the app, which iOS may clean up). */
    @OptIn(ExperimentalForeignApi::class)
    fun sharedDir(): String {
        val dir = NSTemporaryDirectory() + "shared"
        NSFileManager.defaultManager.createDirectoryAtPath(dir, true, null, null)
        return dir
    }

    /** A file name part without special characters, like the Android version. */
    fun safeName(name: String): String = name.replace(Regex("[^A-Za-z0-9_-]"), "_")

    fun write(
        path: String, o: OpenedSession, selected: Int?, ref: Reference?, extras: List<Reference>, texts: Texts, crew: CrewResult? = null,
        crewHighlight: Int? = null, crewReferences: List<CrewReference> = emptyList(), ergFrames: ErgFrameProvider? = null,
    ) {
        val writer = IosPdfWriter(path)
        try {
            ReportPdf.write(writer, o, selected, ref, extras, texts, texts.appVersion, longDateNl(o.entity.createdAt), crew, crewHighlight, crewReferences, ergFrames)
        } finally {
            writer.close()
        }
    }

    /** The long date and short time in Dutch ("11 december 2026 om 14:05" or as iOS writes it), for the report header. */
    fun longDateNl(epochMs: Long): String {
        val f = NSDateFormatter()
        f.locale = NSLocale("nl_NL")
        f.dateStyle = NSDateFormatterLongStyle
        f.timeStyle = NSDateFormatterShortStyle
        return f.stringFromDate(NSDate.dateWithTimeIntervalSince1970(epochMs / 1000.0))
    }
}
