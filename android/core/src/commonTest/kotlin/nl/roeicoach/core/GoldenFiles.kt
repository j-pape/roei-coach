package nl.roeicoach.core

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** Leest een omgevingsvariabele van het testproces (JVM: System.getenv; Native: getenv). */
internal expect fun testEnv(name: String): String?

/**
 * Leest de golden-bestanden van schijf, op alle platforms hetzelfde (JVM, linuxX64, iOS-simulator): de map komt uit de omgevingsvariabele
 * `ROEI_GOLDEN_DIR` die Gradle op de testtaken zet (taak `prepareGoldenNative`: kopie van `core/src/test/resources` met de `.gz`-bestanden uitgepakt).
 * Een naam die op `.gz` eindigt wordt gelezen als het uitgepakte bestand zonder `.gz`.
 */
object GoldenFiles {
    private val dir: String by lazy {
        testEnv("ROEI_GOLDEN_DIR") ?: error("omgevingsvariabele ROEI_GOLDEN_DIR ontbreekt (Gradle zet die; zie core/build.gradle.kts, taak prepareGoldenNative)")
    }

    fun bytes(relative: String): ByteArray {
        val path = Path(dir, relative.removeSuffix(".gz"))
        check(SystemFileSystem.exists(path)) { "golden-bestand ontbreekt: $path" }
        return SystemFileSystem.source(path).buffered().use { it.readByteArray() }
    }

    fun text(relative: String): String = bytes(relative).decodeToString()
}

/** Wetenschappelijke notatie `d.ddde-x` voor meldingen en rapporten (alleen diagnostiek, geen Locale/String.format in common). */
fun sci(x: Double, decimals: Int): String {
    if (x.isNaN() || x.isInfinite()) return x.toString()
    if (x == 0.0) return formatFixed(0.0, decimals) + "e+00"
    var e = floor(log10(abs(x))).toInt()
    var m = x / 10.0.pow(e)
    if (abs(m) >= 10.0 - 0.5 * 10.0.pow(-decimals)) { e++; m = x / 10.0.pow(e) }
    val ee = abs(e).toString().padStart(2, '0')
    return formatFixed(m, decimals) + "e" + (if (e < 0) "-" else "+") + ee
}
