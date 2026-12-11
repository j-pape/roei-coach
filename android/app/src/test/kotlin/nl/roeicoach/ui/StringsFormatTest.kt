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
 * All texts have been in Compose Resources (:shared) since phase 9b-3. This test fetches every text via the real library (as the app does) and
 * compares with what Android would make of the source XML: escaping (`\'`, `\"`, `\n`) and `%1$s`/`%1$d` with arguments. This keeps the text equal
 * to what the user always saw, even if someone later changes a text.
 *
 * Difference that deliberately remains: Compose Resources has no `%%`. A literal percent sign is in the source as `%` (and comes out as such); `%%` in the source
 * would appear as two characters on the screen and is rejected here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StringsFormatTest {
    private val xml = File("../shared/src/commonMain/composeResources/values/strings.xml")
    private val source: Map<String, String> by lazy {
        Regex("""<string name="([a-zA-Z0-9_]+)"[^>]*>(.*?)</string>""").findAll(xml.readText()).associate { it.groupValues[1] to it.groupValues[2] }
    }

    /** XML entities and Android escaping as aapt2 processes them (the source only uses `\'`, `\"`, `&lt;`). */
    private fun expectedRaw(v: String): String =
        v.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").replace("\\'", "'").replace("\\\"", "\"").replace("\\n", "\n")

    private fun sample(n: Int, kind: Char) = if (kind == 'd') (40 + n).toString() else if (n % 2 == 0) "3,5" else "tekst$n"
    private val placeholder = Regex("""%(\d+)\$([sd])""")

    @Test fun everyKeyResolvesToTheTextAndroidWouldShow() {
        val all = Res.allStringResources
        assertEquals("every text in strings.xml has an accessor and vice versa", source.keys, all.keys)
        for ((key, res) in all) {
            val raw = expectedRaw(source.getValue(key))
            val specs = placeholder.findAll(raw).map { it.groupValues[1].toInt() to it.groupValues[2][0] }.toList()
            val args = (1..(specs.maxOfOrNull { it.first } ?: 0)).map { n -> sample(n, specs.first { it.first == n }.second) }
            val expected = placeholder.replace(raw) { m -> args[m.groupValues[1].toInt() - 1] }
            val actual = runBlocking { if (args.isEmpty()) getString(res) else getString(res, *args.toTypedArray()) }
            assertEquals("text '$key'", expected, actual)
        }
    }

    @Test fun noDoublePercentInTheSource() {
        val bad = source.filter { (_, v) -> v.contains("%%") }.keys
        assertTrue("texts with %% (Compose Resources does not turn it into %): $bad", bad.isEmpty())
    }

    @Test fun onlyNumberedStringAndIntegerArguments() {
        // only %1$s and %1$d exist; another format (%.1f, %s without number) would not work in Compose Resources
        val bad = source.filter { (_, v) -> Regex("""%(?!\d+\$[sd])(?:\d+\$)?[-+0#.]*\d*[sdfxXeEgGcb]""").containsMatchIn(v) }
        assertTrue("texts with an unsupported format: ${bad.keys}", bad.isEmpty())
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
