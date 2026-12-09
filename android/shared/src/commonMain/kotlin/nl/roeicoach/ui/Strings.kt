package nl.roeicoach.ui


import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/**
 * Een tekst uit de gedeelde Compose Resources (:shared) ophalen buiten een composable (ViewModels, het PDF-rapport, de uitleg-teksten, meldingen).
 * In composables gebruik je `stringResource` met een sleutel uit `Res.string`.
 *
 * Synchroon (`runBlocking`) omdat die aanroepen allemaal gewone functies zijn die direct een String teruggeven (`Texts.s`, `AnalysisInfo`, ...).
 * Dat is veilig en goedkoop: het lezen van één tekst is een kleine leesactie op het asset-bestand dat de bibliotheek daarna in het geheugen bewaart,
 * en de bibliotheek wisselt zelf naar een andere dispatcher, dus er is geen vastloper op de hoofdthread. Argumenten worden met toString() ingevuld;
 * alleen `%1$s` en `%1$d` bestaan (zie StringsFormatTest), een letterlijk procentteken staat in de tekst als %.
 */
fun str(id: StringResource, vararg args: Any): String = runBlockingPlatform { if (args.isEmpty()) getString(id) else getString(id, *args) }

/** `runBlocking` van kotlinx.coroutines bestaat niet in commonMain (alleen jvm en native); beide platformen gebruiken hem. */
expect fun <T> runBlockingPlatform(block: suspend () -> T): T
