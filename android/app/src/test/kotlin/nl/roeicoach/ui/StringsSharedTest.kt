package nl.roeicoach.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Bewaakt de verdeling van de teksten tussen :app (res/values/strings.xml) en :shared (Compose Resources) sinds fase 9b-2:
 * - een tekst staat in één van beide, behalve de bewuste uitzonderingen [BOTH], en die moeten letterlijk gelijk zijn;
 * - elke tekst in :shared wordt in :shared gebruikt (geen weesteksten) en elke `Res.string.x` in :shared bestaat.
 * De `R.string.x`-verwijzingen in :app (en de `Res.string.x` in :shared) worden al door de compiler gecontroleerd: een ontbrekende sleutel is een bouwfout.
 */
class StringsSharedTest {
    private val appFile = File("src/main/res/values/strings.xml")
    private val sharedFile = File("../shared/src/commonMain/composeResources/values/strings.xml")
    private val sharedSrc = File("../shared/src")

    private fun parse(f: File): Map<String, String> =
        Regex("""<string name="([a-zA-Z0-9_]+)"[^>]*>(.*?)</string>""").findAll(f.readText()).associate { it.groupValues[1] to it.groupValues[2] }

    @Test fun duplicatesAreIntentionalAndEqual() {
        val app = parse(appFile); val shared = parse(sharedFile)
        assertTrue("strings.xml van :app niet gevonden: ${appFile.absolutePath}", app.size > 100)
        assertTrue("strings.xml van :shared niet gevonden: ${sharedFile.absolutePath}", shared.size > 50)
        val dup = app.keys.intersect(shared.keys)
        assertEquals("teksten in beide bestanden", BOTH, dup)
        for (k in dup) assertEquals("tekst '$k' verschilt tussen :app en :shared", app[k], shared[k])
    }

    @Test fun everySharedStringIsUsedAndEveryReferenceResolves() {
        val shared = parse(sharedFile)
        val code = sharedSrc.walkTopDown().filter { it.isFile && it.extension == "kt" }.joinToString("\n") { it.readText() }
        val used = Regex("""Res\.string\.([a-zA-Z0-9_]+)""").findAll(code).map { it.groupValues[1] }.toSet()
        assertEquals("teksten in :shared die niet gebruikt worden", emptySet<String>(), shared.keys - used)
        assertEquals("Res.string-verwijzingen zonder tekst", emptySet<String>(), used - shared.keys)
    }

    @Test fun formatArgumentsAreNumbered() {
        // %1$s-notatie: een kale %s of %d kan op Android en in Compose Resources verschillend werken
        val bad = parse(sharedFile).filter { (_, v) -> Regex("""%(?!\d+\$|%)[a-z]""").containsMatchIn(v) }
        assertTrue("teksten met kale formaatargumenten: $bad", bad.isEmpty())
    }

    private companion object {
        val BOTH = setOf("app_name", "back", "erg_title", "erg_disclaimer")
    }
}
