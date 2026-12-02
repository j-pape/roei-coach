package nl.roeicoach.erg

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * "Ruwe data delen": deelt een ruwe-datalog (gz-JSONL) via het deelmenu met een FileProvider-URI. Herbruikbaar: ook de Ergometer-stand (stap C) en de release-build gebruiken dit.
 * De log staat in de app-map (`files/erg/`, later in de sessiemap, zie file_paths.xml) en gaat nergens heen behalve naar de app die de gebruiker kiest.
 */
object ErgShare {
    const val MIME = "application/gzip"

    /** Map voor losse logs (de testbouw); in de Ergometer-stand komt het pad uit de sessiemap. */
    fun logDir(context: Context): File = File(context.filesDir, "erg").apply { mkdirs() }

    fun newLogFile(context: Context, prefix: String, stamp: String): File = File(logDir(context), "$prefix-$stamp.erg-raw.jsonl.gz")

    /** Laatste log in `logDir` (op wijzigingstijd), of null. */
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
