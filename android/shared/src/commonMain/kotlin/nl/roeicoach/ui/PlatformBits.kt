package nl.roeicoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import nl.roeicoach.core.formatFixed

// Small platform layer for the shared screens and ViewModels (phase 9b-6): formatting and clock in common, log, date, screen-on and actions per platform.

/** Like `String.format(Locale.US, "%.<d>f", x)`: dot as decimal separator, rounded half up (identical on JVM and iOS). */
fun fmt(x: Double, d: Int): String = formatFixed(x, d)

/** Like [fmt] but with a comma (the app texts are Dutch). */
fun fmtComma(x: Double, d: Int): String = formatFixed(x, d).replace('.', ',')

/** Like `java.lang.Math.round(double)`. */
fun roundL(x: Double): Long = nl.roeicoach.core.roundHalfUp(x)

/** Monotonic clock in milliseconds (Android: `SystemClock.elapsedRealtime`, so it can also be controlled in the tests with Robolectric); only for differences. */
expect fun elapsedMs(): Long

/** The clock used to time erg messages and the video sidecar (Android: `SystemClock.elapsedRealtimeNanos`, the same as the camera); iOS: `CACurrentMediaTime`, also the camera clock. */
expect fun phoneNanos(): Long

/** Wall-clock time in milliseconds since 1970 (replaces `System.currentTimeMillis`). */
expect fun epochMs(): Long

/** Log: Android `Log` (the tests on the emulator read the lines), iOS `println` (the CI shows the console of the app). */
expect fun logInfo(tag: String, msg: String)
expect fun logWarn(tag: String, msg: String, t: Throwable? = null)
expect fun logError(tag: String, msg: String, t: Throwable? = null)

/** Date and time in Dutch, medium and short ("9 dec 2026 14:05"), like `DateFormat.MEDIUM/SHORT` with `nl-NL`. */
expect fun formatDateTimeNl(epochMs: Long): String

/** Keeps the screen on as long as this composable is in view (after-the-fact analysis). */
@Composable
expect fun KeepScreenOn()

/** Actions a screen needs that differ per platform. On iOS the real versions follow in 9c; until then they do nothing. */
interface PlatformActions {
    fun toast(text: String)
    fun copyText(label: String, text: String)
    /** Shares a file via the system share menu. */
    fun shareFile(path: String, mimeType: String, chooserTitle: String)
}

object NoPlatformActions : PlatformActions {
    override fun toast(text: String) {}
    override fun copyText(label: String, text: String) {}
    override fun shareFile(path: String, mimeType: String, chooserTitle: String) {}
}

val LocalPlatformActions = staticCompositionLocalOf<PlatformActions> { NoPlatformActions }

/**
 * The place where the video is drawn. Android supplies the Media3 `PlayerView` here; without an implementation (iOS until 9c-1) it is a plain background with the overlay on top.
 */
val LocalVideoSurface = staticCompositionLocalOf<@Composable (nl.roeicoach.gallery.VideoPlayer, Modifier) -> Unit> {
    { _, modifier -> Box(modifier.background(Color(0xFF1B2026))) }
}
