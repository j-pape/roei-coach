// Corresponds to lab/src/drone/geometry.ts: image <-> boat frame and oar angle (Kleshnev).
package nl.roeicoach.core.drone

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

object DroneGeometry {
    private const val DEG = 180.0 / PI

    /** Normalise an angle to (-180, 180]. */
    fun wrap180(d: Double): Double {
        var x = d % 360.0
        if (x > 180.0) x -= 360.0
        if (x <= -180.0) x += 360.0
        return x
    }

    /** Image point -> boat frame (x = u starboard, y = v bow), pixels relative to the hull centre. */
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

    /** Unit vector in the image of the oar at angle `deg` (Kleshnev) for side `side`. */
    fun oarDirectionImage(deg: Double, side: OarSide, axisRad: Double): Vec2 {
        val a = deg / DEG
        val du = side.sign * cos(a)
        val dv = -sin(a)
        val c = cos(axisRad)
        val s = sin(axisRad)
        return Vec2(-s * du + c * dv, c * du + s * dv)
    }

    /** Oar angle (degrees, Kleshnev) from a direction vector in the image (from oarlock to blade tip). */
    fun oarAngleDeg(dir: Vec2, side: OarSide, axisRad: Double): Double {
        val c = cos(axisRad)
        val s = sin(axisRad)
        val du = -s * dir.x + c * dir.y
        val dv = c * dir.x + s * dir.y
        return atan2(-dv, side.sign * du) * DEG
    }

    fun oarAngleFromPoints(pivot: Vec2, tip: Vec2, side: OarSide, axisRad: Double): Double =
        oarAngleDeg(Vec2(tip.x - pivot.x, tip.y - pivot.y), side, axisRad)

    /** Orient an unsigned axis (mod pi) towards the bow: choose the variant closest to `bowHintRad`. */
    fun orientAxis(axisMod: Double, bowHintRad: Double): Double {
        val d = abs(wrap180((axisMod - bowHintRad) * DEG))
        return if (d <= 90.0) axisMod else axisMod + PI
    }

    /** Heading in degrees (0 = image up, positive = clockwise). */
    fun headingDeg(axisRad: Double): Double = wrap180(axisRad * DEG + 90.0)
}
