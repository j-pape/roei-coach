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
    /** Bootsoort van een ploegsessie ("1x", "2x", "4x", en sinds 0.5.1 "2-", "4-", "4+", "8+"); null = een gewone sessie van één roeier. De sessie zelf is dan de slag (plaats 0). Sinds schema 3. */
    val boatType: String? = null,
    /** Kijkhoek van de opname: "zijaanzicht" (standaard) of "bovenaanzicht" (drone, experimenteel). Sinds schema 5. */
    @ColumnInfo(defaultValue = "zijaanzicht") val viewMode: String = VIEW_SIDE,
    /**
     * Ergometer (schema 6, alleen bij een opname in de Ergometer-stand; anders allemaal null/0): soort apparaat (`ErgDeviceKind`, bv. "PM5" of "DEMO_PM5"), naam, firmware, de
     * synchronisatiemethode ("EXACT" of "PER_STROKE"), de berekende synchronisatie als JSON (offset, drift, kwaliteit, klokgegevens van het zijspoor), de handmatige schuif in ms
     * (apart bewaard: de speler wijzigt die), het ruwe log relatief aan de sessiemap (`erg-raw.jsonl.gz`) en de versie van de erg-analyse waarmee de rijen in `erg_strokes` zijn berekend.
     */
    val ergKind: String? = null,
    val ergName: String? = null,
    val ergFirmware: String? = null,
    val ergSyncMode: String? = null,
    val ergSyncJson: String? = null,
    @ColumnInfo(defaultValue = "0") val ergManualMs: Double = 0.0,
    val ergFile: String? = null,
    @ColumnInfo(defaultValue = "0") val ergAnalysisVersion: Int = 0,
    /**
     * Stand van de analyse (schema 7): [ANALYSIS_DONE] (standaard; ook alle sessies van voor 0.8.0) of [ANALYSIS_PENDING] = een opname uit Live of de Ergometer-stand die nog niet met het zware model
     * is geanalyseerd. Het resultaat in de rij en het ruwe bestand is dan alleen het live-resultaat; de lijst en het sessiescherm tonen "nog niet geanalyseerd" met een knop "Analyseer".
     */
    @ColumnInfo(defaultValue = "done") val analysisState: String = ANALYSIS_DONE,
) {
    /** Wacht op de analyse van de opgeslagen video (zie [analysisState]). */
    val needsAnalysis: Boolean get() = analysisState == ANALYSIS_PENDING
}

const val ANALYSIS_DONE = "done"
const val ANALYSIS_PENDING = "pending"

/** Bron van een sessie: een analyse van een video uit de galerij, of een live-opname. */
const val SOURCE_GALLERY = "gallery"
const val SOURCE_LIVE = "live"

const val VIEW_SIDE = "zijaanzicht"
const val VIEW_TOP = "bovenaanzicht"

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

/**
 * Plaats in een ploegsessie (schema 3). Plaats 0 is de slag en deelt het ruwe bestand van de sessie (`rawFile` leeg); de andere plaatsen hebben elk hun eigen
 * `raw.json.gz` in de sessiemap. `direction`, `vetoed` en `missing` zijn de uitkomsten van het ploeg-volgen die de rekenkern bij het heropenen nodig heeft.
 */
@Entity(
    tableName = "seats",
    foreignKeys = [ForeignKey(entity = SessionEntity::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sessionId")],
)
data class SeatEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    /** 0 = slag, daarna richting de boeg. */
    val seat: Int,
    val label: String,
    val rawFile: String,
    val direction: Int,
    val vetoed: Int,
    val missing: Int,
    val detectedFraction: Double,
    /** Kant van de riem (boordroeien, schema 4): "port" (bakboord), "starboard" (stuurboord) of "none" (skullen). */
    @androidx.room.ColumnInfo(defaultValue = "none") val oarSide: String = "none",
)

/**
 * Eén haal van de ergometer (schema 6). Alles wat het apparaat niet leverde is null. `videoStartSec` = begin van de haal in videotijd (PM5: begin van de krachtcurve; FTMS: geschatte inpik),
 * zonder de handmatige schuif; `videoStrokeIdx` = de gekoppelde haal uit de video-analyse (index in `strokes.idx`). De krachtcurve staat als compacte JSON in `curveJson`.
 */
@Entity(
    tableName = "erg_strokes",
    foreignKeys = [ForeignKey(entity = SessionEntity::class, parentColumns = ["id"], childColumns = ["sessionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sessionId")],
)
data class ErgStrokeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val idx: Int,
    val strokeCount: Int?,
    val phoneNanos: Long,
    val pmTimeSec: Double?,
    val driveTimeSec: Double?,
    val recoveryTimeSec: Double?,
    val driveLengthM: Double?,
    val strokeDistanceM: Double?,
    val peakForceN: Double?,
    val avgForceN: Double?,
    val workJ: Double?,
    val powerW: Int?,
    val splitSec500: Double?,
    val spm: Double?,
    val heartRate: Int?,
    val dragFactor: Int?,
    /** Afwijkingen (`ErgAnomaly`), komma-gescheiden. */
    val anomalies: String,
    val videoStartSec: Double?,
    val videoStrokeIdx: Int?,
    val curveJson: String?,
)

/** Standaardwaarden van [SessionEntity] voor tests en migraties. */
object SessionEntityDefaults { const val viewMode = VIEW_SIDE }
