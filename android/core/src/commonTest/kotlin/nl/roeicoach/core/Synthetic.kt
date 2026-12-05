package nl.roeicoach.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

// Spiegel van lab/tests/helpers/synthetic.ts en cycle.ts: synthetische roeiers voor de unit-tests van de kern.

/** Deterministische PRNG (mulberry32), bit-voor-bit gelijk aan de TS-versie. */
class Rng(seed: Double) {
    private var a: Int = seed.toLong().toInt()

    fun next(): Double {
        a += 0x6d2b79f5
        var t = a
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        return ((t xor (t ushr 14)).toLong() and 0xffffffffL).toDouble() / 4294967296.0
    }
}

fun rng(seed: Double) = Rng(seed)

fun gauss(r: Rng): Double {
    val u = max(r.next(), 1e-12)
    val v = r.next()
    return sqrt(-2 * ln(u)) * cos(2 * PI * v)
}

const val DRIVE_FRACTION = 1.0 / 3
private const val CORNER_WIDTH = 0.04

private fun sharpShape(u: Double): Double {
    val w = ((u % 1) + 1) % 1
    return if (w < DRIVE_FRACTION) 1 - w / DRIVE_FRACTION else (w - DRIVE_FRACTION) / (1 - DRIVE_FRACTION)
}

/** Genormaliseerde haalfase s(t) in 0..1: 1 = catch (handen vooruit), 0 = finish. Asymmetrisch (drive : recovery = 1 : 2). */
fun strokeShape(t: Double, spm: Double, t0: Double = 0.3): Double {
    val T = 60 / spm
    val u = (t - t0) / T
    val n = 24
    var sum = 0.0
    for (k in 0 until n) sum += sharpShape(u + CORNER_WIDTH * ((k + 0.5) / n - 0.5))
    return sum / n
}

/** Tijdstippen van de top (catch) van de afgeronde vorm: numeriek bepaald, per cyclus. */
fun catchTimes(spm: Double, durationSec: Double, t0: Double = 0.3): List<Double> {
    val T = 60 / spm
    var bestU = 0.0
    var best = Double.NEGATIVE_INFINITY
    for (k in -500..500) {
        val u = k / 10000.0
        val v = strokeShape(t0 + u * T, spm, t0)
        if (v > best + 1e-12) { best = v; bestU = u }
    }
    val out = ArrayList<Double>()
    var t = t0 + bestU * T
    while (t < durationSec) { if (t >= 0) out.add(t); t += T }
    return out
}

class HandSignal(val times: List<Double>, val values: MutableList<Double?>)

/** Handpositie-signaal (torso-lengtes) met ruis en weggevallen frames (null). */
fun makeHandSignal(spm: Double, durationSec: Double = 30.0, fps: Int = 30, noise: Double = 0.01, dropped: Int = 4, seed: Double = 1.0, t0: Double = 0.3): HandSignal {
    val rand = rng(seed + spm)
    val n = floor(durationSec * fps).toInt()
    val times = ArrayList<Double>()
    val values = ArrayList<Double?>()
    for (i in 0 until n) {
        val t = i.toDouble() / fps
        times.add(t)
        values.add(0.1 + 1.1 * strokeShape(t, spm, t0) + noise * gauss(rand))
    }
    for (k in 0 until dropped) {
        val i = 20 + floor(rand.next() * (n - 40)).toInt()
        values[i] = null
        if (k == 0) values[i + 1] = null
    }
    return HandSignal(times, values)
}

fun blankPose(x: Double = 0.5, y: Double = 0.5, v: Double = 0.0): MutableList<Landmark> = MutableList(LANDMARK_COUNT) { Landmark(x, y, 0.0, v) }

fun frameOf(i: Int, t: Double, pose: Pose, boat: BoatSample? = null) = Frame(i, t, listOf(PersonFrame(pose, pose)), null, boat)

/** Een eenvoudige roeier als 33 landmarks (linkerzijde goed zichtbaar, rechterzijde minder). */
fun makeRowerFrames(spm: Double, direction: Int, durationSec: Double = 20.0, fps: Int = 30, noise: Double = 0.0015, seed: Double = 3.0, t0: Double = 0.3, width: Double = 1280.0, height: Double = 720.0): List<RawFrame> {
    val rand = rng(seed + spm)
    val n = floor(durationSec * fps).toInt()
    val frames = ArrayList<RawFrame>()
    val hipX = 0.5
    val hipY = 0.62
    val torsoPx = 0.2 * height
    for (i in 0 until n) {
        val t = i.toDouble() / fps
        val s = strokeShape(t, spm, t0)
        val pose = blankPose(hipX, hipY, 0.1)
        fun set(idx: Int, xPx: Double, yPx: Double, vis: Double = 0.95) {
            val x = hipX + (direction * xPx) / width + noise * gauss(rand)
            val y = hipY + yPx / height + noise * gauss(rand)
            pose[idx] = Landmark(x, y, 0.0, vis)
        }
        val incl = ((-20 + 45 * s) * PI) / 180
        val shoulderX = torsoPx * sin(incl)
        val shoulderY = -torsoPx * cos(incl)
        val handX = (0.1 + 1.1 * s) * torsoPx
        val kneeX = torsoPx * (0.9 + 0.5 * (1 - s))
        val kneeY = -torsoPx * 0.25 * s
        val ankleX = torsoPx * (0.9 + 0.5 * (1 - s) + 0.9 * s)
        val ankleY = torsoPx * 0.45
        val sides = listOf(
            intArrayOf(LM.leftShoulder, LM.leftElbow, LM.leftWrist, LM.leftHip, LM.leftKnee, LM.leftAnkle, LM.leftHeel, LM.leftFootIndex),
            intArrayOf(LM.rightShoulder, LM.rightElbow, LM.rightWrist, LM.rightHip, LM.rightKnee, LM.rightAnkle, LM.rightHeel, LM.rightFootIndex),
        )
        for (ix in sides) {
            val (sh, el, wr, hp, kn, an, he, fi) = ix.toList()
            val vis = if (sh == LM.leftShoulder) 0.95 else 0.6
            set(sh, shoulderX, shoulderY, vis)
            set(wr, handX, shoulderY * 0.55, vis)
            set(el, (shoulderX + handX) / 2, shoulderY * 0.6 + torsoPx * 0.15 * (1 - s), vis)
            set(hp, 0.0, 0.0, vis)
            set(kn, kneeX, kneeY, vis)
            set(an, ankleX, ankleY, vis)
            set(he, ankleX - torsoPx * 0.1, ankleY + torsoPx * 0.05, vis)
            set(fi, ankleX + torsoPx * 0.15, ankleY + torsoPx * 0.05, vis)
        }
        pose[LM.nose] = Landmark(hipX + (direction * (shoulderX * 1.1)) / width, hipY + (shoulderY * 1.3) / height, 0.0, 0.9)
        frames.add(RawFrame(i, t, listOf(pose)))
    }
    return frames
}

private operator fun <T> List<T>.component6() = this[5]
private operator fun <T> List<T>.component7() = this[6]
private operator fun <T> List<T>.component8() = this[7]

class CycleOpts(
    val spm: Double,
    val direction: Int,
    val durationSec: Double = 30.0,
    val fps: Int = 30,
    val noise: Double = 0.002,
    val seed: Double = 5.0,
    val width: Double = 1280.0,
    val height: Double = 720.0,
    val t0: Double = 0.4,
    /** heupminimum loopt zoveel s achter op het kniemininimum */
    val hipLagSec: Double = 0.0,
    val ankleHidden: List<Pair<Double, Double>> = emptyList(),
    val gaps: List<Pair<Double, Double>> = emptyList(),
    val wristOnKnee: List<Pair<Double, Double>> = emptyList(),
    val armsHidden: List<Pair<Double, Double>> = emptyList(),
    val dropFraction: Double = 0.0,
)

private fun deg(d: Double) = (d * PI) / 180

/** Roeier met voorwaartse kinematica uit hoekcurves: kniehoek en heuphoek minimaal bij de catch, ellebooghoek minimaal bij de finish. */
fun makeCycleFrames(o: CycleOpts): List<RawFrame> {
    val rand = rng(o.seed + o.spm)
    val n = floor(o.durationSec * o.fps).toInt()
    val L = 70.0
    val frames = ArrayList<RawFrame>()
    fun inRange(t: Double, rs: List<Pair<Double, Double>>) = rs.any { t >= it.first && t < it.second }
    for (i in 0 until n) {
        val t = i.toDouble() / o.fps
        if (inRange(t, o.gaps) || (o.dropFraction > 0 && rand.next() < o.dropFraction)) {
            frames.add(RawFrame(i, t, emptyList()))
            continue
        }
        val s = strokeShape(t, o.spm, o.t0)
        val sh = strokeShape(t - o.hipLagSec, o.spm, o.t0)
        val K = 55 + 115 * (1 - s)
        val Hh = 35 + 80 * (1 - sh)
        val E = 55 + 115 * s
        val alpha = deg(10.0)
        val cx = 300 + i * 1.2
        val hip = Pt(cx, 400.0)
        fun px(ang: Double, len: Double) = Pt(cos(ang) * len, -sin(ang) * len)
        val thigh = px(alpha, L)
        val knee = Pt(hip.x + thigh.x, hip.y + thigh.y)
        val shank = px(alpha + PI + deg(K), L)
        val ankle = Pt(knee.x + shank.x, knee.y + shank.y)
        val trunk = px(alpha + deg(Hh), 1.1 * L)
        val shoulder = Pt(hip.x + trunk.x, hip.y + trunk.y)
        val upper = px(deg(-60.0), 0.8 * L)
        val elbow = Pt(shoulder.x + upper.x, shoulder.y + upper.y)
        val fore = px(deg(120.0) - deg(E), 0.8 * L)
        val wrist = Pt(elbow.x + fore.x, elbow.y + fore.y)
        val pose = blankPose(0.5, 0.5, 0.1)
        fun put(idx: Int, pt: Pt, vis: Double = 0.95) {
            val x = if (o.direction == 1) pt.x else o.width - pt.x
            pose[idx] = Landmark(x / o.width + o.noise * gauss(rand), pt.y / o.height + o.noise * gauss(rand), 0.0, vis)
        }
        val ankleVis = if (inRange(t, o.ankleHidden)) 0.2 else 0.9
        val armsVis = if (inRange(t, o.armsHidden)) 0.2 else 0.9
        val onKnee = inRange(t, o.wristOnKnee)
        val wr = if (onKnee) Pt(knee.x, knee.y + 60) else wrist
        for (left in listOf(true, false)) {
            put(if (left) LM.leftShoulder else LM.rightShoulder, shoulder)
            put(if (left) LM.leftHip else LM.rightHip, hip)
            put(if (left) LM.leftKnee else LM.rightKnee, knee)
            put(if (left) LM.leftAnkle else LM.rightAnkle, ankle, ankleVis)
            put(if (left) LM.leftElbow else LM.rightElbow, elbow, armsVis)
            put(if (left) LM.leftWrist else LM.rightWrist, wr, if (onKnee) 0.99 else armsVis)
        }
        frames.add(RawFrame(i, t, listOf(pose)))
    }
    return frames
}

fun nearest(t: Double, xs: List<Double>): Double = xs.fold(Double.POSITIVE_INFINITY) { b, x -> if (abs(x - t) < abs(b - t)) x else b }
