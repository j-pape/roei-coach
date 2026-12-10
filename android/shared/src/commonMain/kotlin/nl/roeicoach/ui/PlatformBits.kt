package nl.roeicoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import nl.roeicoach.core.formatFixed

// Kleine platformlaag voor de gedeelde schermen en ViewModels (fase 9b-6): opmaak en klok in common, logboek, datum, scherm-aan en acties per platform.

/** Zoals `String.format(Locale.US, "%.<d>f", x)`: punt als decimaalteken, half omhoog afgerond (gelijk op JVM en iOS). */
fun fmt(x: Double, d: Int): String = formatFixed(x, d)

/** Zoals [fmt] maar met een komma (de teksten van de app zijn Nederlands). */
fun fmtComma(x: Double, d: Int): String = formatFixed(x, d).replace('.', ',')

/** Zoals `java.lang.Math.round(double)`. */
fun roundL(x: Double): Long = nl.roeicoach.core.roundHalfUp(x)

/** Monotone klok in milliseconden (Android: `SystemClock.elapsedRealtime`, dus ook in de tests met Robolectric te sturen); alleen voor verschillen. */
expect fun elapsedMs(): Long

/** De klok waarmee ergometerberichten en het zijspoor van de video getimed worden (Android: `SystemClock.elapsedRealtimeNanos`, dezelfde als de camera); iOS: monotoon. */
expect fun phoneNanos(): Long

/** Kloktijd in milliseconden sinds 1970 (vervangt `System.currentTimeMillis`). */
expect fun epochMs(): Long

/** Logboek: Android `Log` (de tests op de emulator lezen de regels), iOS `println` (de CI toont de console van de app). */
expect fun logInfo(tag: String, msg: String)
expect fun logWarn(tag: String, msg: String, t: Throwable? = null)
expect fun logError(tag: String, msg: String, t: Throwable? = null)

/** Datum en tijd in het Nederlands, middellang en kort ("9 dec 2026 14:05"), zoals `DateFormat.MEDIUM/SHORT` met `nl-NL`. */
expect fun formatDateTimeNl(epochMs: Long): String

/** Houdt het scherm aan zolang deze composable in beeld is (analyse achteraf). */
@Composable
expect fun KeepScreenOn()

/** Handelingen die een scherm nodig heeft en die per platform verschillen. Op iOS volgen de echte versies in 9c; tot dan doen ze niets. */
interface PlatformActions {
    fun toast(text: String)
    fun copyText(label: String, text: String)
    /** Deelt een bestand via het deelmenu van het systeem. */
    fun shareFile(path: String, mimeType: String, chooserTitle: String)
}

object NoPlatformActions : PlatformActions {
    override fun toast(text: String) {}
    override fun copyText(label: String, text: String) {}
    override fun shareFile(path: String, mimeType: String, chooserTitle: String) {}
}

val LocalPlatformActions = staticCompositionLocalOf<PlatformActions> { NoPlatformActions }

/**
 * De plek waar de video getekend wordt. Android levert hier de Media3-`PlayerView`; zonder invulling (iOS tot 9c-1) is het een egale achtergrond waar de overlay op staat.
 */
val LocalVideoSurface = staticCompositionLocalOf<@Composable (nl.roeicoach.gallery.VideoPlayer, Modifier) -> Unit> {
    { _, modifier -> Box(modifier.background(Color(0xFF1B2026))) }
}
