package nl.roeicoach.ui


import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/**
 * Retrieve a text from the shared Compose Resources (:shared) outside a composable (ViewModels, the PDF report, the explanation texts, notifications).
 * In composables use `stringResource` with a key from `Res.string`.
 *
 * Synchronous (`runBlocking`) because those calls are all plain functions that directly return a String (`Texts.s`, `AnalysisInfo`, ...).
 * This is safe and cheap: reading one text is a small read of the asset file that the library then keeps in memory,
 * and the library switches to another dispatcher itself, so there is no deadlock on the main thread. Arguments are filled in with toString();
 * only `%1$s` and `%1$d` exist (see StringsFormatTest), a literal percent sign appears in the text as %.
 */
fun str(id: StringResource, vararg args: Any): String = runBlockingPlatform { if (args.isEmpty()) getString(id) else getString(id, *args) }

/** `runBlocking` from kotlinx.coroutines does not exist in commonMain (only jvm and native); both platforms use it. */
expect fun <T> runBlockingPlatform(block: suspend () -> T): T
