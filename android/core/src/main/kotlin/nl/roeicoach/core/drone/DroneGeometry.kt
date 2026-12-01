// Correspondeert met lab/src/drone/geometry.ts: beeld <-> bootkader en riemhoek (Kleshnev).
package nl.roeicoach.core.drone

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

object DroneGeometry {
    private const val DEG = 180.0 / PI

    /** Normaliseer een hoek naar (-180, 180]. */
    fun wrap180(d: Double): Double {
        var x = d % 360.0
        if (x > 180.0) x -= 360.0
        if (x <= -180.0) x += 360.0
        return x
    }

    /** Beeldpunt -> bootkader (x = u stuurboord, y = v boeg), pixels t.o.v. het rompmidden. */
    fun toBoat(p: Vec2, cx: Double, cy: Double, axisRad: Double): Vec2 {
        val dx = p.x - cx
        val dy = p.y - cy
        val c = cos(axisRad)
        val s = sin(axisRad)
        return Vec2(-s * dx + c * dy, c * dx + s * dy)
    }

    fun fromBoat(q: Vec2, cx: Double, cy: Double, axisRad: Double): Vec2 {
        val c = cos(axisRad)
        val s = sin(axisRad)
        return Vec2(cx - s * q.x + c * q.y, cy + c * q.x + s * q.y)
    }

    fun fromBoat(q: Vec2, pose: BoatPose): Vec2 = fromBoat(q, pose.cx, pose.cy, pose.axisRad)

    /** Eenheidsvector in beeld van de riem bij hoek `deg` (Kleshnev) voor de kant `side`. */
    fun oarDirectionImage(deg: Double, side: OarSide, axisRad: Double): Vec2 {
        val a = deg / DEG
        val du = side.sign * cos(a)
        val dv = -sin(a)
        val c = cos(axisRad)
        val s = sin(axisRad)
        return Vec2(-s * du + c * dv, c * du + s * dv)
    }

    /** Riemhoek (graden, Kleshnev) uit een richtingsvector in beeld (van dol naar bladpunt). */
    fun oarAngleDeg(dir: Vec2, side: OarSide, axisRad: Double): Double {
        val c = cos(axisRad)
        val s = sin(axisRad)
        val du = -s * dir.x + c * dir.y
        val dv = c * dir.x + s * dir.y
        return atan2(-dv, side.sign * du) * DEG
    }

    fun oarAngleFromPoints(pivot: Vec2, tip: Vec2, side: OarSide, axisRad: Double): Double =
        oarAngleDeg(Vec2(tip.x - pivot.x, tip.y - pivot.y), side, axisRad)

    /** Oriënteer een ongetekende as (mod pi) naar de boeg: kies de variant het dichtst bij `bowHintRad`. */
    fun orientAxis(axisMod: Double, bowHintRad: Double): Double {
        val d = abs(wrap180((axisMod - bowHintRad) * DEG))
        return if (d <= 90.0) axisMod else axisMod + PI
    }

    /** Koers in graden (0 = beeld omhoog, positief = met de klok mee). */
    fun headingDeg(axisRad: Double): Double = wrap180(axisRad * DEG + 90.0)
}
