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
 * Demo-erg-log dat op de inpikken van een bestaande video-analyse past (debug en end-to-end tests): de halen van het log beginnen `offsetSec` vóór de inpikken, zodat de synchronisatie
 * die verschuiving (en bij FTMS de gewone meldvertraging erbovenop) moet terugvinden. `lateModulo` en `doubleEvery` (standaard 3: late piek bij k % 3 == 1, dubbele piek bij k % 3 == 0) zorgen dat de bevindingen van de gecombineerde analyse zichtbaar zijn. Het log gebruikt dezelfde bytes en parsers als de demo-bronnen; de telefoonklok volgt uit `clock` (REALTIME).
 */
object DemoErgLog {
    /** Een synthetische klok: de telefoontijd van videotijd 0 is `frame0CameraNs` (bron REALTIME). */
    val SYNTHETIC_CLOCK = SidecarClock(1_000_000_000_000L, "REALTIME", 0L, 0L)

    fun packets(kind: ErgDeviceKind, catches: List<Double>, offsetSec: Double, clock: SidecarClock = SYNTHETIC_CLOCK, seed: Int = 7, lateModulo: Int = 3, doubleEvery: Int = 3): List<RawErgPacket> {
        val starts = catches.map { it - offsetSec }.filter { it >= 0.5 }
        val timed = when (kind) {
            ErgDeviceKind.PM5, ErgDeviceKind.DEMO_PM5 -> DemoPm5Generator(seed, strokeStarts = starts, lateModulo = lateModulo, doublePeakEvery = doubleEvery).generate()
            else -> DemoWaterRowerGenerator(seed, strokeTimes = starts).generate()
        }
        return timed.map { RawErgPacket(it.characteristic, it.bytes, clock.frame0CameraNs + it.atNanos) }
    }

    /** Schrijft het log als gz-JSONL zoals de recorder dat doet (met kopregel) en geeft het bestand. */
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
 * Alleen debug-builds: `--es debug_erg_attach <sessie-id> [--es debug_erg_kind pm5|ftms] [--es debug_erg_offset 0.25]` maakt een demo-erg-log dat op de video-inpikken van die (reeds bewaarde)
 * sessie past en koppelt het eraan (zoals na een echte opname), zodat de speler en de synchronisatie op een echte clip te zien zijn. Logcat: `ERG_ATTACHED`.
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
            } catch (e: Throwable) { android.util.Log.e("RoeiCoach", "debug_erg_attach mislukt", e) }
        }, "erg-attach").start()
    }
}
