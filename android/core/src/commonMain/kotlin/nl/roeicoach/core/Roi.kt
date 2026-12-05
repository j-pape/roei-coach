// Correspondeert met lab/src/analysis/roi.ts
// Volgcamera: kader om de roeier (ROI), gladgestreken met een alfa-bèta-filter; brede weergave-uitsnede.
package nl.roeicoach.core

import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Rechthoek in genormaliseerde beeldcoördinaten van het volledige frame (0..1, y omlaag). */
data class Roi(val x: Double, val y: Double, val w: Double, val h: Double)

data class RoiTrackerParams(
    /** Minimale zichtbaarheid van schouder/heup om mee te tellen. */
    val minVisibility: Double = 0.4,
    /** Minimale breedte en hoogte van het kader als fractie van het frame. */
    val minSize: Double = 0.04,
    /** Kaderbreedte en -hoogte in torso-lengtes (afstand schouder-heup, in pixels). */
    val roiWidthTorsos: Double = 6.0,
    val roiHeightTorsos: Double = 4.0,
    /** Venster (s) voor de mediaan van de torso-lengte: minstens een haal. */
    val scaleWindowSec: Double = 2.5,
    /** Tijdconstante (s) waarmee de kadergrootte de mediaan volgt. */
    val sizeTimeConstantSec: Double = 2.0,
    /** Alfa-bèta-filter op het midden van de torso (per frame): positiecorrectie en snelheidscorrectie. */
    val alpha: Double = 0.3,
    val beta: Double = 0.04,
    /** Metingen verder dan dit aantal torso-lengtes van de voorspelling worden genegeerd (uitschieter)... */
    val gateTorsos: Double = 2.5,
    /** ...maar na zoveel opeenvolgende genegeerde metingen vertrouwen we de nieuwe positie weer. */
    val relockAfter: Int = 5,
    /** Na zoveel opeenvolgende frames zonder bruikbare meting keert het kader terug naar het startkader. */
    val resetAfterMisses: Int = 90,
    /** Zonder meting groeit het kader per frame met deze fractie (zoeken), tot `maxGrow` keer de normale grootte. */
    val growthPerMiss: Double = 0.04,
    val maxGrow: Double = 2.5,
)

val DEFAULT_ROI_PARAMS = RoiTrackerParams()

/** Beeldafmetingen en analyse-framerate: nodig om torso-lengtes in pixels en tijdconstanten in frames te rekenen. */
data class RoiTrackerContext(val width: Double = 1.0, val height: Double = 1.0, val fps: Double = 30.0)

/** Lichaamspunten voor de omlijning: neus, schouders t/m polsen, heupen t/m voeten (geen gezicht/vingers). */
private val BODY_POINTS = intArrayOf(
    LM.nose,
    LM.leftShoulder, LM.rightShoulder, LM.leftElbow, LM.rightElbow, LM.leftWrist, LM.rightWrist,
    LM.leftHip, LM.rightHip, LM.leftKnee, LM.rightKnee, LM.leftAnkle, LM.rightAnkle,
    LM.leftHeel, LM.rightHeel, LM.leftFootIndex, LM.rightFootIndex,
)

fun clampRoi(r: Roi, minSize: Double = 0.01): Roi {
    val w = min(1.0, max(minSize, r.w))
    val h = min(1.0, max(minSize, r.h))
    val x = min(1 - w, max(0.0, r.x))
    val y = min(1 - h, max(0.0, r.y))
    return Roi(x, y, w, h)
}

/** Zet een landmark in kadercoördinaten (0..1 binnen de uitsnede) om naar volledig-frame-coördinaten. */
fun mapLandmarkFromRoi(lm: Landmark, roi: Roi): Landmark =
    // z heeft bij MediaPipe dezelfde schaal als x (breedte van het invoerbeeld): schaal mee met de kaderbreedte.
    Landmark(roi.x + lm.x * roi.w, roi.y + lm.y * roi.h, lm.z * roi.w, lm.v)

fun mapPoseFromRoi(pose: Pose, roi: Roi): Pose = pose.map { mapLandmarkFromRoi(it, roi) }

/** Omgekeerde afbeelding (volledig frame naar kader), vooral voor tests. */
fun mapLandmarkToRoi(lm: Landmark, roi: Roi): Landmark = Landmark((lm.x - roi.x) / roi.w, (lm.y - roi.y) / roi.h, lm.z / roi.w, lm.v)

class PixelSize(val width: Int, val height: Int)

/** Pixelafmetingen van de uitsnede waarvan de lange zijde `longSidePx` is (beeldverhouding van het kader behouden). */
fun cropSizePx(roi: Roi, videoWidth: Double, videoHeight: Double, longSidePx: Double): PixelSize {
    val pw = roi.w * videoWidth
    val ph = roi.h * videoHeight
    val s = longSidePx / max(pw, ph)
    return PixelSize(max(1, jsRound(pw * s)), max(1, jsRound(ph * s)))
}

/** Omlijning (volledig frame, genormaliseerd) van de zichtbare lichaamspunten, of null. */
fun poseBounds(pose: Pose, minVisibility: Double): Roi? {
    var x0 = Double.POSITIVE_INFINITY
    var y0 = Double.POSITIVE_INFINITY
    var x1 = Double.NEGATIVE_INFINITY
    var y1 = Double.NEGATIVE_INFINITY
    var n = 0
    for (i in BODY_POINTS) {
        val l = pose.getOrNull(i) ?: continue
        if (l.v < minVisibility) continue
        x0 = min(x0, l.x); x1 = max(x1, l.x)
        y0 = min(y0, l.y); y1 = max(y1, l.y)
        n++
    }
    return if (n < 4) null else Roi(x0, y0, x1 - x0, y1 - y0)
}

class TorsoMeasure(val x: Double, val y: Double, val torsoPx: Double)

/** Midden en lengte van de torso (schouders naar heupen) uit een pose, of null. */
fun torsoMeasure(pose: Pose, minVisibility: Double, width: Double, height: Double): TorsoMeasure? {
    fun mean(ids: IntArray): Pt? {
        val pts = ids.toList().mapNotNull { pose.getOrNull(it) }.filter { it.v >= minVisibility }
        if (pts.isEmpty()) return null
        return Pt(pts.fold(0.0) { a, l -> a + l.x } / pts.size, pts.fold(0.0) { a, l -> a + l.y } / pts.size)
    }
    val sh = mean(intArrayOf(LM.leftShoulder, LM.rightShoulder)) ?: return null
    val hp = mean(intArrayOf(LM.leftHip, LM.rightHip)) ?: return null
    val torsoPx = hypot((sh.x - hp.x) * width, (sh.y - hp.y) * height)
    if (torsoPx < 1e-6) return null
    return TorsoMeasure((sh.x + hp.x) / 2, (sh.y + hp.y) / 2, torsoPx)
}

/**
 * Volgcamera voor de roeier. Positie en grootte van het kader zijn ontkoppeld:
 * - grootte = vast aantal torso-lengtes (schouder-heup, stroke-invariant; polsen, voeten en knieën doen niet mee),
 *   mediaan over `scaleWindowSec` en traag bijgesteld met tijdconstante `sizeTimeConstantSec`;
 * - positie = midden van de torso (schouders en heupen), gladgestreken met een alfa-bèta-filter (constante snelheid).
 *   Gemiste detecties worden overbrugd door extrapolatie, uitschieters genegeerd.
 * Zonder meting groeit het kader langzaam (zoeken); na `resetAfterMisses` terug naar het startkader.
 * Tot er voldoende torso-metingen zijn (5) geldt de grootte van het startkader; daarna wordt de grootte eenmalig overgenomen en
 * volgt ze de mediaan.
 */
class RoiTracker(
    private val initial: Roi,
    private val params: RoiTrackerParams = DEFAULT_ROI_PARAMS,
    private val ctx: RoiTrackerContext = RoiTrackerContext(),
) {
    private var current: Roi = clampRoi(initial, params.minSize)
    private var pos: Pt? = null
    private var vx = 0.0
    private var vy = 0.0
    private var scalePx: Double? = null
    private val samples = ArrayList<Double>()
    private var misses = 0
    private var rejects = 0
    private var searchScale = 1.0
    private val w0: Double = current.w
    private val h0: Double = current.h

    val roi: Roi get() = current

    /** Geef de landmarks (volledig-frame-coördinaten) van het zojuist verwerkte frame, of null als er geen persoon was. */
    fun update(pose: Pose?) {
        val p = params
        val m = if (pose != null) torsoMeasure(pose, p.minVisibility, ctx.width, ctx.height) else null
        if (m == null) return miss()
        val cur = pos
        if (cur != null) {
            val px = cur.x + vx
            val py = cur.y + vy
            val innovPx = hypot((m.x - px) * ctx.width, (m.y - py) * ctx.height)
            val ref = scalePx ?: m.torsoPx
            if (innovPx > p.gateTorsos * ref && rejects < p.relockAfter) {
                rejects++
                return miss(false)
            }
        }
        rejects = 0
        misses = 0
        // grootte: mediaan over het venster, eenmalig overnemen en daarna traag volgen
        samples.add(m.torsoPx)
        val n = max(5, jsRound(p.scaleWindowSec * ctx.fps))
        if (samples.size > n) samples.removeAt(0)
        if (samples.size >= 5) {
            val med = median(samples)
            val sp = scalePx
            scalePx = if (sp == null) med else sp + (1 - exp(-1 / (ctx.fps * p.sizeTimeConstantSec))) * (med - sp)
        }
        // positie: alfa-bèta-filter
        val c2 = pos
        if (c2 == null) {
            pos = Pt(m.x, m.y)
        } else {
            val px = c2.x + vx
            val py = c2.y + vy
            val rx = m.x - px
            val ry = m.y - py
            pos = Pt(px + p.alpha * rx, py + p.alpha * ry)
            vx += p.beta * rx
            vy += p.beta * ry
        }
        searchScale += (1 - searchScale) * 0.2
        layout()
    }

    /** Geen bruikbare meting: extrapoleer. `search` = ook het kader laten groeien (niet bij een genegeerde uitschieter). */
    private fun miss(search: Boolean = true) {
        val p = params
        misses++
        if (misses >= p.resetAfterMisses) {
            pos = null
            vx = 0.0
            vy = 0.0
            scalePx = null
            samples.clear()
            searchScale = 1.0
            misses = 0
            rejects = 0
            current = clampRoi(initial, p.minSize)
            return
        }
        pos?.let { pos = Pt(it.x + vx, it.y + vy) }
        if (search) searchScale = min(searchScale * (1 + p.growthPerMiss), p.maxGrow)
        layout()
    }

    private fun layout() {
        val p = params
        var w = w0
        var h = h0
        val sp = scalePx
        if (sp != null) {
            w = (p.roiWidthTorsos * sp) / ctx.width
            h = (p.roiHeightTorsos * sp) / ctx.height
        }
        w *= searchScale
        h *= searchScale
        val ps = pos
        val cx = if (ps != null) ps.x else initial.x + initial.w / 2
        val cy = if (ps != null) ps.y else initial.y + initial.h / 2
        current = clampRoi(Roi(cx - w / 2, cy - h / 2, w, h), p.minSize)
    }
}

/** Instelbare breedte, hoogte en verschuiving (in torso-lengtes T) van de brede weergave-uitsnede "roeier + blad". */
data class WideFrameParams(
    val widthT: Double = 16.0,
    val heightT: Double = 9.0,
    /** Verschuiving van het midden t.o.v. het midden van de torso: langs de bootas in de richting van de voeten (+), en omlaag (+). */
    val shiftAlongT: Double = 0.5,
    val shiftDownT: Double = 2.0,
)

val DEFAULT_WIDE_FRAME = WideFrameParams()

/**
 * Brede weergave-uitsnede (alleen voor tonen, niet voor de pose-analyse): volgt het midden en de schaal van het volgkader, maar dekt
 * de hele riem tot aan het water. `direction` = +1/-1 uit de richtingsdetectie. Het venster wordt in het beeld geschoven (niet
 * verkleind) zodat de zoom constant blijft.
 */
fun wideWindow(
    trackRoi: Roi, trackWidthTorsos: Double, direction: Direction, videoWidth: Double, videoHeight: Double, p: WideFrameParams = DEFAULT_WIDE_FRAME,
): Roi {
    val torsoPx = (trackRoi.w * videoWidth) / trackWidthTorsos
    val cx = (trackRoi.x + trackRoi.w / 2) * videoWidth + direction * p.shiftAlongT * torsoPx
    val cy = (trackRoi.y + trackRoi.h / 2) * videoHeight + p.shiftDownT * torsoPx
    val w = min(videoWidth, p.widthT * torsoPx)
    val h = min(videoHeight, p.heightT * torsoPx)
    val x = min(videoWidth - w, max(0.0, cx - w / 2))
    val y = min(videoHeight - h, max(0.0, cy - h / 2))
    return Roi(x / videoWidth, y / videoHeight, w / videoWidth, h / videoHeight)
}
