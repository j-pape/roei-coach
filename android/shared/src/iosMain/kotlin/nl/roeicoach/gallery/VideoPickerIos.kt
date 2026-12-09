package nl.roeicoach.gallery

import androidx.compose.runtime.Composable

@Composable
actual fun rememberVideoPicker(onPicked: (String) -> Unit): VideoPicker = VideoPicker(false) {}
