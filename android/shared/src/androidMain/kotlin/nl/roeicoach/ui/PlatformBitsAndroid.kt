package nl.roeicoach.ui

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.runBlocking
import java.text.DateFormat
import java.util.Date
import java.util.Locale

actual fun elapsedMs(): Long = android.os.SystemClock.elapsedRealtime()
actual fun phoneNanos(): Long = android.os.SystemClock.elapsedRealtimeNanos()
actual fun epochMs(): Long = System.currentTimeMillis()

actual fun logInfo(tag: String, msg: String) { Log.i(tag, msg) }
actual fun logWarn(tag: String, msg: String, t: Throwable?) { if (t == null) Log.w(tag, msg) else Log.w(tag, msg, t) }
actual fun logError(tag: String, msg: String, t: Throwable?) { if (t == null) Log.e(tag, msg) else Log.e(tag, msg, t) }

actual fun formatDateTimeNl(epochMs: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale("nl", "NL")).format(Date(epochMs))

@Composable
actual fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

actual fun <T> runBlockingPlatform(block: suspend () -> T): T = runBlocking { block() }
