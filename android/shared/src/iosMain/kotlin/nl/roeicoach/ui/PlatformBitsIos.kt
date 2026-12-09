package nl.roeicoach.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSLocale
import platform.posix.fflush
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIApplication

private val clockOrigin = kotlin.time.TimeSource.Monotonic.markNow()
actual fun elapsedMs(): Long = clockOrigin.elapsedNow().inWholeMilliseconds
actual fun phoneNanos(): Long = elapsedMs() * 1_000_000L
actual fun epochMs(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

/** Naar de console van de app, direct weggeschreven (de CI leest die regel voor regel). */
@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
private fun emit(line: String) { println(line); fflush(null) }

actual fun logInfo(tag: String, msg: String) { emit("I/$tag: $msg") }
actual fun logWarn(tag: String, msg: String, t: Throwable?) { emit("W/$tag: $msg" + (t?.let { " ($it)" } ?: "")) }
actual fun logError(tag: String, msg: String, t: Throwable?) { emit("E/$tag: $msg" + (t?.let { " ($it)" } ?: "")) }

actual fun formatDateTimeNl(epochMs: Long): String {
    val f = NSDateFormatter()
    f.locale = NSLocale("nl_NL")
    f.dateStyle = NSDateFormatterMediumStyle
    f.timeStyle = NSDateFormatterShortStyle
    return f.stringFromDate(NSDate.dateWithTimeIntervalSince1970(epochMs / 1000.0))
}

@Composable
actual fun KeepScreenOn() {
    DisposableEffect(Unit) {
        UIApplication.sharedApplication.idleTimerDisabled = true
        onDispose { UIApplication.sharedApplication.idleTimerDisabled = false }
    }
}

actual fun <T> runBlockingPlatform(block: suspend () -> T): T = runBlocking { block() }
