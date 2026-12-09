package nl.roeicoach.video

/** Eigenschappen van de video zoals de coach hem ziet (na rotatie). */
class VideoInfo(
    /** Afmetingen van het getoonde beeld (na rotatie). */
    val width: Int,
    val height: Int,
    val rotation: Int,
    val durationSec: Double,
    val mime: String,
    val frameRateHint: Double,
)
