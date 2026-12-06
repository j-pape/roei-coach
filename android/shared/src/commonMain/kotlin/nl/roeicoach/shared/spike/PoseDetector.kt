package nl.roeicoach.shared.spike

// HAALBAARHEIDSPROEF (fase 9b-1a): wegwerpcode om te bewijzen dat MediaPipe op iOS via een Swift-brug werkt. Niet voor productie.

/** (Naam met voorvoegsel PoseLandmark: MediaPipe heeft in Swift al een type Landmark.) Eén herkend lichaamspunt: x en y genormaliseerd (0..1 over het beeld), z relatief, zichtbaarheid 0..1. */
data class PoseLandmark(val x: Float, val y: Float, val z: Float, val visibility: Float)

/** Pose-herkenner; op iOS door Swift geïmplementeerd (MediaPipeTasksVision) en bij het starten aan Kotlin overhandigd. */
interface PoseDetector {
    /** Herkent één persoon in het beeldbestand; 33 punten, of null als er niets is gevonden of het laden mislukte. */
    fun detect(imagePath: String): List<PoseLandmark>?
}

/** Plek waar de platformkant zijn [PoseDetector] neerzet (Swift: `PoseBridge.shared.detector = ...`). */
object PoseBridge {
    var detector: PoseDetector? = null
}
