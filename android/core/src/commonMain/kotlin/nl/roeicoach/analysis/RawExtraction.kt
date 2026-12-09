package nl.roeicoach.analysis

import nl.roeicoach.core.Pt
import nl.roeicoach.core.RawFrame
import nl.roeicoach.core.Roi
import nl.roeicoach.video.VideoInfo

/** Uitkomst van de beeldverwerking: ruwe landmarks per rasterframe (de invoer van de rekenkern in :core). */
/** Tijdsverdeling van de beeldverwerking (ms totaal) en meetwaarden voor de analyse-info. */
class Timing(
    val decodeMs: Long,
    val cropMs: Long,
    val poseMs: Long,
    val redetectMs: Long,
    val decoderName: String?,
    val decoderHardware: Boolean?,
    val softwareFallback: Boolean,
    val delegate: String,
    /** Romplengte (schouder-heup) in bronpixels over de frames met roeier, en de lange zijde van de uitsnede in bronpixels. */
    val torsoMedianPx: Double,
    val torsoMinPx: Double,
    val cropMedianPx: Double,
    val cropMinPx: Double,
    /** Pixelstap romp- en bootpunt-volgen (zie [HullStep]); null als die niet draaide. */
    val hull: HullTiming? = null,
)

class RawExtraction(
    val video: VideoInfo,
    val fps: Double,
    val frames: List<RawFrame>,
    val initialRoi: Roi,
    /** Tijd die de beeldverwerking duurde (decoderen, knippen, MediaPipe), in ms. */
    val elapsedMs: Long,
    val detectedFrames: Int,
    val startSec: Double,
    /** Afmetingen van het gedecodeerde bronframe (bewijs dat op volle resolutie wordt geknipt) en de kleinste/grootste uitsnede in bronpixels. */
    val decodedWidth: Int,
    val decodedHeight: Int,
    val cropSourceMinPx: Int,
    val cropSourceMaxPx: Int,
    /** Aantal keer dat de roeier 10 of meer beelden achtereen kwijt was en hoe vaak hij met een herdetectie terug is gevonden. */
    val lostEpisodes: Int,
    val refound: Int,
    val timing: Timing,
    /** Tijd waarop de analyse is gestopt omdat de roeier te lang kwijt was (identiteit niet meer te garanderen); null = hele video. */
    val stoppedAtSec: Double?,
    /** Getikt bootpunt (voetenbord of boeg) in pixels van het getoonde beeld op het eerste beeld van de analyse; null = niet aangewezen. */
    val footTapPx: Pt? = null,
    /** Het bootpunt is door de app zelf gezaaid (geen tik van de coach); `footTapPx` is dan de plek van de eerste zaaiing. */
    val footAuto: Boolean = false,
    /** Aantal herzaaiingen van het automatische bootpunt na de eerste. */
    val autoReseeds: Int = 0,
    /** Bronnaam en confidence-schaal van het bootkader van het bootpunt in :core (zie `buildBoatFrame`); bij een echte tik de standaard. */
    val tapLabel: String? = null,
    val tapScale: Double = 1.0,
) {
    val trackedFraction: Double get() = if (frames.isEmpty()) 0.0 else detectedFrames.toDouble() / frames.size
}

/** Ruwe uitkomst van het ploeg-volgen: per plaats (0 = slag) een eigen [RawExtraction] met een gedeeld bootkader (romp-volgen draait één keer per boot). */
class CrewRaw(
    val seats: List<RawExtraction>,
    /** Per plaats: aantal beelden waarin de plaats door de ploegregels (volgorde, dezelfde persoon, buiten de slag) is geweigerd. */
    val vetoed: IntArray,
    /** Per plaats: aantal beelden zonder detectie. */
    val missing: IntArray,
    val direction: Int,
    /** Per plaats: kandidaten die het stijve plaatsmodel (buiten de slag) heeft geweigerd. */
    val rejected: IntArray = IntArray(seats.size),
)
