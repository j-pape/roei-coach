package nl.roeicoach.gallery

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import nl.roeicoach.core.Pt
import nl.roeicoach.core.Roi
import nl.roeicoach.core.StrokeMethod
import java.io.File

/**
 * Alleen in debuggable builds: start een analyse vanuit een intent, voor de vergelijking met het lab (adb, zonder de photo picker).
 *   adb shell am start -n nl.roeicoach/.MainActivity --es debug_video /sdcard/Android/data/nl.roeicoach/files/J07.mp4 \
 *       --es debug_roi 0.57,0.46,0.13,0.2 --es debug_method cycle --es debug_export J07-cycle \
 *       [--es debug_foot 0.6615,0.5704|off]   (getikt bootpunt, genormaliseerd; standaard zaait de app het bootpunt zelf, off = uit)  [--es debug_model full]   (analysemodel; standaard heavy)  [--es debug_hull off]   (romp-volgen uit)
 * Het resultaat staat daarna in /sdcard/Android/data/nl.roeicoach/files/export/<naam>.json.
 */
object DebugAutoRun {
    fun handle(context: Context, intent: Intent, vm: GalleryViewModel): Boolean {
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return false
        val path = intent.getStringExtra("debug_video") ?: return false
        nl.roeicoach.analysis.PoseModel.analysis = if (intent.getStringExtra("debug_model") == "full") nl.roeicoach.analysis.PoseModel.FULL else nl.roeicoach.analysis.PoseModel.HEAVY
        if (intent.getStringExtra("debug_select") == "1") { vm.debugSelect(Uri.fromFile(File(path)).toString(), intent.getStringExtra("debug_top") == "1", intent.getStringExtra("debug_start")?.toDouble() ?: 1.0); return true }
        intent.getStringExtra("debug_crew")?.let { spec ->
            val seeds = spec.split("/").map { q -> q.split(",").map { it.trim().toDouble() }.let { Roi(it[0], it[1], it[2], it[3]) } }
            val oar = intent.getStringExtra("debug_oar")?.let { o -> if (o == "alt") nl.roeicoach.core.defaultOarSides(seeds.size) else o.split(",").map { nl.roeicoach.core.OarSide.of(when (it.trim()) { "p" -> "port"; "s" -> "starboard"; else -> "none" }) } } ?: emptyList()
            // `--es debug_boat 4x`: loopt de echte UI-route (opslaan als ploegsessie en het ploegscherm tonen) in plaats van alleen een JSON te schrijven
            val boat = intent.getStringExtra("debug_boat")
            if (boat != null) { vm.runCrewAnalysis(Uri.fromFile(File(path)).toString(), seeds, intent.getStringExtra("debug_start")?.toDouble() ?: 0.0, boat, oar); return true }
            vm.debugCrew(Uri.fromFile(File(path)).toString(), seeds, intent.getStringExtra("debug_start")?.toDouble() ?: 0.0, intent.getStringExtra("debug_export") ?: "crew", intent.getStringExtra("debug_mode") == "offline", oar)
            return true
        }
        val roi = intent.getStringExtra("debug_roi")?.split(",")?.map { it.trim().toDouble() }?.takeIf { it.size == 4 }
            ?.let { Roi(it[0], it[1], it[2], it[3]) } ?: Roi(0.4, 0.4, 0.15, 0.2)
        val method = when (intent.getStringExtra("debug_method")) {
            "hand" -> StrokeMethod.Hand
            "cycle" -> StrokeMethod.Cycle
            else -> null
        }
        val foot = intent.getStringExtra("debug_foot")?.takeIf { it != "auto" && it != "off" }?.split(",")?.map { it.trim().toDouble() }?.takeIf { it.size == 2 }?.let { Pt(it[0], it[1]) }
        vm.debugAutoFoot = intent.getStringExtra("debug_foot") != "off"
        vm.debugHullStride = when (intent.getStringExtra("debug_stride")) {
            "2" -> nl.roeicoach.analysis.HullStep.Stride.Half
            "adaptive" -> nl.roeicoach.analysis.HullStep.Stride.Adaptive
            else -> nl.roeicoach.analysis.HullStep.Stride.Every
        }
        vm.debugHullTracking = intent.getStringExtra("debug_hull") != "off"
        vm.debugExportVideo = intent.getStringExtra("debug_video_export") == "1"
        vm.debugTrail = when (intent.getStringExtra("debug_trail")) { "hand" -> nl.roeicoach.core.TrailMode.Hand; "back" -> nl.roeicoach.core.TrailMode.Back; else -> nl.roeicoach.core.TrailMode.Normal }
        vm.useGpu = intent.getStringExtra("debug_delegate") == "gpu"
        vm.debugRun(Uri.fromFile(File(path)).toString(), roi, intent.getStringExtra("debug_start")?.toDouble() ?: 0.0, method, intent.getStringExtra("debug_export"), intent.getStringExtra("debug_mode") == "offline", foot)
        return true
    }
}
