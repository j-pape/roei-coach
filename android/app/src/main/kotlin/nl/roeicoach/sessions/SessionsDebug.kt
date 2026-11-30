package nl.roeicoach.sessions

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo

/**
 * Alleen in debuggable builds: opent de analyse-stand vanuit een intent (adb, zonder tikken), voor de tests op de emulator.
 *   adb shell am start -n nl.roeicoach/.MainActivity --es debug_sessions list|<id> [--es debug_session_stroke 4] [--es debug_session_od mean|selected|all]
 *       [--es debug_session_ref <id>] [--es debug_session_extra 2,3] [--es debug_session_report 1]
 */
object SessionsDebug {
    /** Zet de pagina's van een PDF om naar PNG (2x) in `<files>/pages/<naam>-<n>.png`, om het rapport op de emulator te bekijken (`--es debug_render_pdf <pad>`). */
    fun renderPdf(context: Context, pdf: java.io.File) {
        Thread {
            try {
                val dir = java.io.File(context.getExternalFilesDir(null), "pages").apply { mkdirs() }
                android.os.ParcelFileDescriptor.open(pdf, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    android.graphics.pdf.PdfRenderer(fd).use { r ->
                        for (i in 0 until r.pageCount) r.openPage(i).use { page ->
                            val bmp = android.graphics.Bitmap.createBitmap(page.width * 2, page.height * 2, android.graphics.Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            java.io.File(dir, pdf.nameWithoutExtension + "-" + (i + 1) + ".png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                        }
                        android.util.Log.i("RoeiCoach", "PDF_RENDERED pages=" + r.pageCount + " dir=" + dir)
                    }
                }
            } catch (e: Throwable) { android.util.Log.e("RoeiCoach", "PDF renderen mislukt", e) }
        }.start()
    }

    fun handle(context: Context, intent: Intent, vm: SessionsViewModel): Boolean {
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return false
        intent.getStringExtra("debug_render_pdf")?.let { path -> renderPdf(context, java.io.File(path)); return true }
        val what = intent.getStringExtra("debug_sessions") ?: return false
        vm.open = true
        if (what == "list") { vm.closeSession(); return true }
        val id = what.toLongOrNull() ?: return true
        val stroke = intent.getStringExtra("debug_session_stroke")?.toIntOrNull()
        vm.openSession(id, stroke)
        intent.getStringExtra("debug_session_ref")?.toLongOrNull()?.let { vm.refId = it; vm.odShowRef = true }
        intent.getStringExtra("debug_session_extra")?.let { s -> vm.extraIds = s.split(",").mapNotNull { it.trim().toLongOrNull() }.toSet() }
        intent.getStringExtra("debug_session_od")?.let { vm.odMode = when (it) { "all" -> OdMode.All; "selected" -> OdMode.Selected; else -> OdMode.Mean } }
        vm.debugReport = intent.getStringExtra("debug_session_report") == "1"
        return true
    }
}
