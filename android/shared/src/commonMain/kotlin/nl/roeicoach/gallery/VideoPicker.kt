package nl.roeicoach.gallery

import androidx.compose.runtime.Composable

/** De videokiezer van het platform: `launch` opent hem, `available` is false als dit platform hem (nog) niet heeft. Het resultaat is een URI als tekst. */
class VideoPicker(val available: Boolean, val launch: () -> Unit)

/** Android: de fotokiezer (`PickVisualMedia`, alleen video). iOS: `PHPickerViewController` (alleen video, één tegelijk); de gekozen video wordt naar de app-opslag gekopieerd en het resultaat is het pad. */
@Composable
expect fun rememberVideoPicker(onPicked: (String) -> Unit): VideoPicker
