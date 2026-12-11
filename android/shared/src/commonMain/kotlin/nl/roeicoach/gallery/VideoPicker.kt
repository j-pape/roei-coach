package nl.roeicoach.gallery

import androidx.compose.runtime.Composable

/** The platform's video picker: `launch` opens it, `available` is false if this platform does not (yet) have one. The result is a URI as text. */
class VideoPicker(val available: Boolean, val launch: () -> Unit)

/** Android: the photo picker (`PickVisualMedia`, video only). iOS: `PHPickerViewController` (video only, one at a time); the chosen video is copied to the app storage and the result is the path. */
@Composable
expect fun rememberVideoPicker(onPicked: (String) -> Unit): VideoPicker
