package nl.roeicoach.erg

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.runBlocking
import nl.roeicoach.core.erg.ErgCapabilities
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.RawErgPacket
import nl.roeicoach.data.SessionStore
import nl.roeicoach.live.SidecarClock
import java.io.File
import nl.roeicoach.data.attachErg

/**
 * Demo erg log that fits the catches of an existing video analysis (debug and end-to-end tests): the strokes of the log start `offsetSec` before the catches, so the synchronisation
 * has to find that shift (and, for FTMS, the usual notification delay on top). `lateModulo` and `doubleEvery` (default 3: late peak at k % 3 == 1, double peak at k % 3 == 0) make the findings of the combined analysis visible. The log uses the same bytes and parsers as the demo sources; the phone clock follows from `clock` (REALTIME).
 */
object DemoErgLog {
    /** A synthetic clock: the phone time of video time 0 is `frame0CameraNs` (source REALTIME). */
    val SYNTHETIC_CLOCK = SidecarClock(1_000_000_000_000L, "REALTIME", 0L, 0L)

    fun packets(kind: ErgDeviceKind, catches: List<Double>, offsetSec: Double, clock: SidecarClock = SYNTHETIC_CLOCK, seed: Int = 7, lateModulo: Int = 3, doubleEvery: Int = 3): List<RawErgPacket> {
        val starts = catches.map { it - offsetSec }.filter { it >= 0.5 }
        val timed = when (kind) {
            ErgDeviceKind.PM5, ErgDeviceKind.DEMO_PM5 -> DemoPm5Generator(seed, strokeStarts = starts, lateModulo = lateModulo, doublePeakEvery = doubleEvery).generate()
            else -> DemoWaterRowerGenerator(seed, strokeTimes = starts).generate()
        }
        return timed.map { RawErgPacket(it.characteristic, it.bytes, clock.frame0CameraNs + it.atNanos) }
    }

    /** Writes the log as gz-JSONL the way the recorder does (with header line) and returns the file. */
    fun write(file: File, kind: ErgDeviceKind, catches: List<Double>, offsetSec: Double, clock: SidecarClock = SYNTHETIC_CLOCK, seed: Int = 7, lateModulo: Int = 3, doubleEvery: Int = 3): File {
        val pk = packets(kind, catches, offsetSec, clock, seed, lateModulo, doubleEvery)
        val name = if (kind == ErgDeviceKind.DEMO_WATERROWER || kind == ErgDeviceKind.FTMS_ROWER) "Demo WaterRower" else "Demo PM5"
        ErgRecorder(file, ErgLogHeader(name, kind.name, null, ErgCapabilities.of(kind), clock.frame0CameraNs, 0L, "demo")).use { r ->
            if (kind == ErgDeviceKind.DEMO_PM5 || kind == ErgDeviceKind.PM5) r.info(clock.frame0CameraNs, "firmware", "8200-000468-459.037 (demo)")
            for (p in pk) r.write(p)
        }
        return file
    }

}

/**
 * Debug builds only: `--es debug_erg_attach <session-id> [--es debug_erg_kind pm5|ftms] [--es debug_erg_offset 0.25]` creates a demo erg log that fits the video catches of that (already saved)
 * session and attaches it (as after a real recording), so the player and the synchronisation can be seen on a real clip. Logcat: `ERG_ATTACHED`.
 */
object ErgDebugAttach {
    fun handle(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra("debug_erg_attach")?.toLongOrNull() ?: return
        val kind = if (intent.getStringExtra("debug_erg_kind") == "ftms") ErgDeviceKind.DEMO_WATERROWER else ErgDeviceKind.DEMO_PM5
        val offset = intent.getStringExtra("debug_erg_offset")?.toDoubleOrNull() ?: 0.25
        Thread({
            try {
                runBlocking {
                    val store = SessionStore(ctx)
                    val catches = store.strokes(id).map { it.catchSec }
                    val f = DemoErgLog.write(File(ctx.cacheDir, "debug-erg-$id.jsonl.gz"), kind, catches, offset)
                    store.attachErg(id, f, DemoErgLog.SYNTHETIC_CLOCK, kind, if (kind == ErgDeviceKind.DEMO_PM5) "Demo PM5" else "Demo WaterRower", if (kind == ErgDeviceKind.DEMO_PM5) "demo" else null)
                    val e = store.session(id)!!
                    val sync = ErgJson.syncFromJson(e.ergSyncJson!!)
                    android.util.Log.i("RoeiCoach", "ERG_ATTACHED id=$id kind=$kind strokes=${catches.size} quality=${sync.quality} offsetMs=${"%.1f".format(sync.offsetSec * 1000)} driftPpm=${"%.1f".format(sync.driftPpm)} matched=${sync.matched} spreadMs=${sync.spreadMs}")
                }
            } catch (e: Throwable) { android.util.Log.e("RoeiCoach", "debug_erg_attach failed", e) }
        }, "erg-attach").start()
    }
}
