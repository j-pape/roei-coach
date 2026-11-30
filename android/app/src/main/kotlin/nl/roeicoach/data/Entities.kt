package nl.roeicoach.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Een bewaarde analyse ("sessie"): een galerij-analyse of een live-opname. De volledige per-frame-uitkomst staat in een bestand naast de database
 * (`rawFile`, zie [RawStore]); hier staat wat nodig is voor de lijst, het overzicht en het vergelijken met andere sessies.
 * Versie 2 van het schema (1 -> 2: `selectionJson`); wijzigingen gaan via een migratie in [Migrations].
 */
@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Tijdstip van de analyse (ms sinds 1970). */
    val createdAt: Long,
    /** "gallery" of "live". */
    val source: String,
    val videoUri: String,
    val videoName: String,
    /** Naam door de coach gegeven (bijv. de roeier); null = toon de videonaam. */
    val name: String? = null,
    /** Lengte van de roeier in cm (optioneel): voor het omrekenen van T (romplengte) naar meters. */
    val riderHeightCm: Int? = null,
    val videoWidth: Int,
    val videoHeight: Int,
    val videoRotation: Int,
    val durationSec: Double,
    val fps: Double,
    /** Startkader van de volgcamera (genormaliseerd) en het tijdstip waarop de analyse begon. */
    val roiX: Double, val roiY: Double, val roiW: Double, val roiH: Double,
    val startSec: Double,
    /** Voetenbord: "auto", "tap" (door de coach getikt) of "none". Met het punt in pixels van het getoonde beeld. */
    val footMode: String,
    val footTapX: Double?, val footTapY: Double?,
    /** Analyse-instellingen als JSON (methode, modus, romp-volgen, delegate, ...). */
    val settingsJson: String,
    val appVersion: String,
    /** Versie van de rekenregels waarmee de samenvatting en de kentallen zijn berekend ([SessionStore.ANALYSIS_VERSION]). */
    val analysisVersion: Int,
    /** Bestand met de ruwe per-frame-analyse, relatief aan de sessiemap van de app. */
    val rawFile: String,
    val thumbFile: String?,
    // samenvatting (lijst)
    val strokeCount: Int,
    val reliableCount: Int,
    val meanSpm: Double?,
    val spmStd: Double?,
    val hasGps: Boolean,
    /** Mediane romplengte in beeldpixels (kwaliteit van het beeld). */
    val torsoPx: Double?,
    /** Gemiddelde kentallen over de betrouwbare halen (id -> waarde), de spreiding en het gemiddelde O-diagram, als JSON; voor het vergelijken van sessies. */
    val kpiMeanJson: String?,
    val kpiSpreadJson: String?,
    val odiagramJson: String?,
    /** Door de coach gekozen halen voor het gemiddelde (JSON-array van indexen); null = automatisch (de 5 meest consistente). Sinds schema 2. */
    val selectionJson: String? = null,
)

@Entity(
    tableName = "strokes",
    foreignKeys = [ForeignKey(entity = SessionEntity::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sessionId")],
)
data class StrokeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    /** Volgnummer in de sessie (0-gebaseerd). */
    val idx: Int,
    val catchSec: Double,
    val finishSec: Double,
    val nextCatchSec: Double,
    val spm: Double,
    val reliable: Boolean,
    /** Redenen van "onzeker" (codes van de haalbeoordeling), komma-gescheiden. */
    val reasons: String,
    /** Bootbron van de haal: "hull", "tap" of "hipMean". */
    val boatSource: String?,
    /** Volgorde-oordeel in de drive en de recover ("ok", "early", "unknown") en de zekerheid ("firm", "tentative", "none"). */
    val driveOrder: String?,
    val recoveryOrder: String?,
    val orderStatement: String?,
    /** Volgorde-timing in ms (piek- en starttijden, afwijkingen) als JSON. */
    val sequenceJson: String?,
    /** Segmentprofiel (benen, rug, armen) op 101 punten van catch tot volgende catch, als JSON `{"legs":[..],"trunk":[..],"arms":[..]}` (null = ontbreekt). */
    val profileJson: String?,
    /** Kentallen van de haal (id -> waarde) als JSON; null als de haal geen geldige handvatbaan heeft. */
    val kpiJson: String?,
    val kneeCatchDeg: Double?,
    val kneeFinishDeg: Double?,
    val trunkCatchDeg: Double?,
    val trunkFinishDeg: Double?,
    /** Sliderlengte (heupverplaatsing in de drive) in T. */
    val slideT: Double?,
    val gpsSpeedMps: Double?,
    val gpsSplitSec: Double?,
)
