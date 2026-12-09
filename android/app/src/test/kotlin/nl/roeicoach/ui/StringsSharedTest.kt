package nl.roeicoach.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Bewaakt de verdeling van de teksten sinds fase 9b-3:
 * - alle teksten staan in :shared (Compose Resources); in `res/values/strings.xml` van :app staat alleen wat Android zelf nodig heeft ([ANDROID_ONLY]);
 * - die ene tekst (app_name, voor het manifest) staat ook in :shared (Home-titel) en is gelijk;
 * - in :app staat geen `R.string`-verwijzing meer, behalve in [ALLOWED_R_STRING];
 * - elke `Res.string.x` bestaat (de compiler dwingt dat al af). Teksten die nergens gebruikt worden bestonden al vóór 9b-3 (weesteksten uit eerdere
 *   versies, bijvoorbeeld `home_settings`); die zijn bewust niet verwijderd (geen functionele wijziging) en worden hier niet afgekeurd.
 */
class StringsSharedTest {
    private val appFile = File("src/main/res/values/strings.xml")
    private val sharedFile = File("../shared/src/commonMain/composeResources/values/strings.xml")

    private fun parse(f: File): Map<String, String> =
        Regex("""<string name="([a-zA-Z0-9_]+)"[^>]*>(.*?)</string>""").findAll(f.readText()).associate { it.groupValues[1] to it.groupValues[2] }

    private fun kotlin(dir: String) = File(dir).walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test fun androidResOnlyHoldsWhatAndroidNeeds() {
        val app = parse(appFile); val shared = parse(sharedFile)
        assertTrue("strings.xml van :shared niet gevonden: ${sharedFile.absolutePath}", shared.size > 700)
        assertEquals(ANDROID_ONLY, app.keys)
        for (k in app.keys) assertEquals("tekst '$k' verschilt tussen :app en :shared", app[k], shared[k])
        // de manifest-verwijzing moet kloppen
        val manifest = File("src/main/AndroidManifest.xml").readText()
        for (k in ANDROID_ONLY) assertTrue("manifest verwijst niet naar @string/$k", manifest.contains("@string/$k"))
    }

    @Test fun noRStringReferencesLeftInApp() {
        val offenders = (kotlin("src/main/kotlin") + kotlin("src/test/kotlin")).filter { it.name != "StringsSharedTest.kt" }
            .flatMap { f -> Regex("""\bR\.string\.([a-zA-Z0-9_]+)""").findAll(f.readText()).map { it.groupValues[1] }.filter { it !in ALLOWED_R_STRING }.map { "${f.name}: $it" }.toList() }
        assertTrue("R.string-verwijzingen die er niet meer mogen zijn: $offenders", offenders.isEmpty())
    }

    @Test fun everyReferenceResolves() {
        val shared = parse(sharedFile)
        val code = (kotlin("../shared/src") + kotlin("src/main/kotlin")).joinToString("\n") { it.readText() }
        val used = Regex("""Res\.string\.([a-zA-Z0-9_]+)""").findAll(code).map { it.groupValues[1] }.toSet()
        assertEquals("Res.string-verwijzingen zonder tekst", emptySet<String>(), used - shared.keys)
    }

    private companion object {
        /** Wat Android zelf uit res/ nodig heeft: de naam van de app in het manifest (android:label). */
        val ANDROID_ONLY = setOf("app_name")
        val ALLOWED_R_STRING = emptySet<String>()
    }
}
