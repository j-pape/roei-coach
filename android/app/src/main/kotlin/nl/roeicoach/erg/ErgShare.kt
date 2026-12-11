package nl.roeicoach.erg

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * "Ruwe data delen": shares a raw data log (gz-JSONL) through the share sheet with a FileProvider URI. Reusable: the Ergometer mode (step C) and the release build use this too.
 * The log lives in the app folder (`files/erg/`, later in the session folder, see file_paths.xml) and goes nowhere except to the app the user picks.
 */
object ErgShare {
    const val MIME = "application/gzip"

    /** Folder for standalone logs (the test build); in the Ergometer mode the path comes from the session folder. */
    fun logDir(context: Context): File = File(context.filesDir, "erg").apply { mkdirs() }

    fun newLogFile(context: Context, prefix: String, stamp: String): File = File(logDir(context), "$prefix-$stamp.erg-raw.jsonl.gz")

    /** Latest log in `logDir` (by modification time), or null. */
    fun latestLog(context: Context): File? = logDir(context).listFiles { f -> f.name.endsWith(".jsonl.gz") }?.maxByOrNull { it.lastModified() }

    fun intentFor(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = MIME
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Ruwe ergometerdata ${file.name}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun share(context: Context, file: File, chooserTitle: String = "Ruwe data delen") {
        val chooser = Intent.createChooser(intentFor(context, file), chooserTitle)
        if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }
}
