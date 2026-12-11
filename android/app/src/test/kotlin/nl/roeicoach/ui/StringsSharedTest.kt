package nl.roeicoach.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards the distribution of the texts since phase 9b-3:
 * - all texts are in :shared (Compose Resources); `res/values/strings.xml` of :app holds only what Android itself needs ([ANDROID_ONLY]);
 * - that one text (app_name, for the manifest) is also in :shared (Home title) and is equal;
 * - in :app there is no `R.string` reference any more, except in [ALLOWED_R_STRING];
 * - every `Res.string.x` exists (the compiler already enforces that). Texts that are not used anywhere already existed before 9b-3 (orphan texts from earlier
 *   versions, for example `home_settings`); they were deliberately not removed (no functional change) and are not rejected here.
 */
class StringsSharedTest {
    private val appFile = File("src/main/res/values/strings.xml")
    private val sharedFile = File("../shared/src/commonMain/composeResources/values/strings.xml")

    private fun parse(f: File): Map<String, String> =
        Regex("""<string name="([a-zA-Z0-9_]+)"[^>]*>(.*?)</string>""").findAll(f.readText()).associate { it.groupValues[1] to it.groupValues[2] }

    private fun kotlin(dir: String) = File(dir).walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    @Test fun androidResOnlyHoldsWhatAndroidNeeds() {
        val app = parse(appFile); val shared = parse(sharedFile)
        assertTrue("strings.xml of :shared not found: ${sharedFile.absolutePath}", shared.size > 700)
        assertEquals(ANDROID_ONLY, app.keys)
        for (k in app.keys) assertEquals("text '$k' differs between :app and :shared", app[k], shared[k])
        // the manifest reference must be correct
        val manifest = File("src/main/AndroidManifest.xml").readText()
        for (k in ANDROID_ONLY) assertTrue("manifest does not refer to @string/$k", manifest.contains("@string/$k"))
    }

    @Test fun noRStringReferencesLeftInApp() {
        val offenders = (kotlin("src/main/kotlin") + kotlin("src/test/kotlin")).filter { it.name != "StringsSharedTest.kt" }
            .flatMap { f -> Regex("""\bR\.string\.([a-zA-Z0-9_]+)""").findAll(f.readText()).map { it.groupValues[1] }.filter { it !in ALLOWED_R_STRING }.map { "${f.name}: $it" }.toList() }
        assertTrue("R.string references that are no longer allowed: $offenders", offenders.isEmpty())
    }

    @Test fun everyReferenceResolves() {
        val shared = parse(sharedFile)
        val code = (kotlin("../shared/src") + kotlin("src/main/kotlin")).joinToString("\n") { it.readText() }
        val used = Regex("""Res\.string\.([a-zA-Z0-9_]+)""").findAll(code).map { it.groupValues[1] }.toSet()
        assertEquals("Res.string references without text", emptySet<String>(), used - shared.keys)
    }

    private companion object {
        /** What Android itself needs from res/: the name of the app in the manifest (android:label). */
        val ANDROID_ONLY = setOf("app_name")
        val ALLOWED_R_STRING = emptySet<String>()
    }
}
