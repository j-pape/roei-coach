package nl.roeicoach.sessions

import android.app.Application
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.data.OpenedSession
import nl.roeicoach.data.SessionEntity
import nl.roeicoach.data.SessionReanalysis
import nl.roeicoach.data.SessionSettings
import nl.roeicoach.data.SessionStore
import nl.roeicoach.data.openDrone
import nl.roeicoach.gallery.GalleryViewModel
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.ov_share_chooser
import nl.roeicoach.ui.appVersion
import java.io.File

/** The Android implementation of [SessionsHost]: the existing recording, analysis, PDF and sharing code (MediaPipe, `PdfDocument`, `FileProvider`) unchanged. */
class AndroidSessionsHost(private val app: Application) : SessionsHost {
    override fun videoAvailable(videoUri: String): Boolean = try {
        app.contentResolver.openFileDescriptor(Uri.parse(videoUri), "r")?.use { true } ?: false
    } catch (_: Exception) {
        false
    }

    override val canReanalyse: Boolean = true

    override suspend fun reanalyse(store: SessionStore, e: SessionEntity, onProgress: (done: Int, total: Int) -> Unit): Pair<AnalysisResult, SessionSettings> =
        SessionReanalysis.run(app, store, e, onProgress)

    override val canShareReport: Boolean = true

    override suspend fun shareReport(o: OpenedSession, selected: Int?, ref: Reference?, extras: List<Reference>, texts: Texts) {
        val file = withContext(Dispatchers.Default) {
            val dir = File(app.cacheDir, "shared").apply { mkdirs() }
            val base = o.entity.displayName().replace(Regex("[^A-Za-z0-9_-]"), "_")
            val f = File(dir, "$base-rapport.pdf")
            // erg section: still frames from the video of the session (only for a session with an ergometer)
            val frames = if (o.result.erg != null) MediaFrameProvider(app, o.entity.videoUri) else null
            try { AndroidReportPdf.write(f, o, selected, ref, extras, texts, ergFrames = frames) } finally { frames?.close() }
            if (app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) f.copyTo(File(app.getExternalFilesDir(null), "$base-rapport.pdf"), true)
            f
        }
        sharePdf(app, file, texts.s(Res.string.ov_share_chooser))
    }

    override suspend fun openDrone(store: SessionStore, gallery: GalleryViewModel, id: Long): Boolean {
        val (e, o) = store.openDrone(id) ?: return false
        gallery.showDrone(e.videoUri, o, id)
        gallery.galleryOpen = true
        return true
    }
}

/** Opens the share sheet for a PDF (ACTION_SEND with a FileProvider URI), as the report always did. */
fun sharePdf(app: Application, file: File, chooserTitle: String) {
    val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply { type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri); clipData = ClipData.newRawUri("", uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    app.startActivity(Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** The sessions ViewModel for Android, as before with only the `Application`. */
fun SessionsViewModel(app: Application): SessionsViewModel = SessionsViewModel(SessionStore(app), AndroidSessionsHost(app), appVersion(app))
