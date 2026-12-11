package nl.roeicoach.core

import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** Reads an environment variable of the test process (JVM: System.getenv; Native: getenv). */
internal expect fun testEnv(name: String): String?

/**
 * Reads the golden files from disk, the same on all platforms (JVM, linuxX64, iOS simulator): the directory comes from the environment variable
 * `ROEI_GOLDEN_DIR` that Gradle sets on the test tasks (task `prepareGoldenNative`: copy of `core/src/test/resources` with the `.gz` files unpacked).
 * A name ending in `.gz` is read as the unpacked file without `.gz`.
 */
object GoldenFiles {
    private val dir: String by lazy {
        testEnv("ROEI_GOLDEN_DIR") ?: error("environment variable ROEI_GOLDEN_DIR missing (Gradle sets it; see core/build.gradle.kts, task prepareGoldenNative)")
    }

    fun bytes(relative: String): ByteArray {
        val path = Path(dir, relative.removeSuffix(".gz"))
        check(SystemFileSystem.exists(path)) { "golden file missing: $path" }
        return SystemFileSystem.source(path).buffered().use { it.readByteArray() }
    }

    fun text(relative: String): String = bytes(relative).decodeToString()
}

/** Scientific notation `d.ddde-x` for messages and reports (diagnostics only, no Locale/String.format in common). */
fun sci(x: Double, decimals: Int): String {
    if (x.isNaN() || x.isInfinite()) return x.toString()
    if (x == 0.0) return formatFixed(0.0, decimals) + "e+00"
    var e = floor(log10(abs(x))).toInt()
    var m = x / 10.0.pow(e)
    if (abs(m) >= 10.0 - 0.5 * 10.0.pow(-decimals)) { e++; m = x / 10.0.pow(e) }
    val ee = abs(e).toString().padStart(2, '0')
    return formatFixed(m, decimals) + "e" + (if (e < 0) "-" else "+") + ee
}
