package nl.roeicoach.ui

import kotlinx.coroutines.runBlocking
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.allStringResources
import org.jetbrains.compose.resources.getString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Alle teksten staan sinds fase 9b-3 in Compose Resources (:shared). Deze test haalt elke tekst op via de echte bibliotheek (zoals de app dat doet) en
 * vergelijkt met wat Android er van de bron-XML van zou maken: ontsnappen (`\'`, `\"`, `\n`) en `%1$s`/`%1$d` met argumenten. Zo blijft de tekst gelijk
 * aan wat de gebruiker altijd zag, ook als iemand later een tekst wijzigt.
 *
 * Verschil dat bewust blijft: Compose Resources kent geen `%%`. Een letterlijk procentteken staat in de bron als `%` (en dat komt zo uit); `%%` in de bron
 * zou als twee tekens op het scherm komen en wordt hier afgekeurd.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StringsFormatTest {
    private val xml = File("../shared/src/commonMain/composeResources/values/strings.xml")
    private val source: Map<String, String> by lazy {
        Regex("""<string name="([a-zA-Z0-9_]+)"[^>]*>(.*?)</string>""").findAll(xml.readText()).associate { it.groupValues[1] to it.groupValues[2] }
    }

    /** XML-entiteiten en Android-ontsnapping zoals aapt2 ze verwerkt (de bron gebruikt alleen `\'`, `\"`, `&lt;`). */
    private fun expectedRaw(v: String): String =
        v.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").replace("\\'", "'").replace("\\\"", "\"").replace("\\n", "\n")

    private fun sample(n: Int, kind: Char) = if (kind == 'd') (40 + n).toString() else if (n % 2 == 0) "3,5" else "tekst$n"
    private val placeholder = Regex("""%(\d+)\$([sd])""")

    @Test fun everyKeyResolvesToTheTextAndroidWouldShow() {
        val all = Res.allStringResources
        assertEquals("elke tekst in strings.xml heeft een accessor en andersom", source.keys, all.keys)
        for ((key, res) in all) {
            val raw = expectedRaw(source.getValue(key))
            val specs = placeholder.findAll(raw).map { it.groupValues[1].toInt() to it.groupValues[2][0] }.toList()
            val args = (1..(specs.maxOfOrNull { it.first } ?: 0)).map { n -> sample(n, specs.first { it.first == n }.second) }
            val expected = placeholder.replace(raw) { m -> args[m.groupValues[1].toInt() - 1] }
            val actual = runBlocking { if (args.isEmpty()) getString(res) else getString(res, *args.toTypedArray()) }
            assertEquals("tekst '$key'", expected, actual)
        }
    }

    @Test fun noDoublePercentInTheSource() {
        val bad = source.filter { (_, v) -> v.contains("%%") }.keys
        assertTrue("teksten met %% (Compose Resources maakt er geen % van): $bad", bad.isEmpty())
    }

    @Test fun onlyNumberedStringAndIntegerArguments() {
        // alleen %1$s en %1$d bestaan; een andere opmaak (%.1f, %s zonder nummer) zou in Compose Resources niet werken
        val bad = source.filter { (_, v) -> Regex("""%(?!\d+\$[sd])(?:\d+\$)?[-+0#.]*\d*[sdfxXeEgGcb]""").containsMatchIn(v) }
        assertTrue("teksten met een niet-ondersteunde opmaak: ${bad.keys}", bad.isEmpty())
    }

    @Test fun repeatedAndReorderedArgumentsWork() {
        val key = source.entries.firstOrNull { (_, v) -> placeholder.findAll(v).map { it.groupValues[1] }.toList().size > 2 }?.key ?: return
        val res = Res.allStringResources.getValue(key)
        val text = runBlocking { getString(res, *Array(8) { "A${it + 1}" }) }
        assertTrue(text, !placeholder.containsMatchIn(text))
    }

    @Test fun strHelperMatchesGetString() {
        val res = Res.allStringResources.getValue("about_version")
        assertEquals(runBlocking { getString(res, "1.2") }, str(res, "1.2"))
        assertEquals("Versie 1.2", str(res, "1.2"))
    }
}
