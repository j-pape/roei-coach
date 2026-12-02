package nl.roeicoach.erg

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.RawErgPacket

/**
 * Een demo-ergometer: speelt vooraf gegenereerde, realistische BYTES af (zie [DemoPm5Generator] en [DemoWaterRowerGenerator]) die door dezelfde parsers lopen als echte data.
 * De berichten komen op hun geplande ontvangsttijd (start + `atNanos`) binnen. [step] is synchroon en deterministisch (tests geven zelf de tijd mee); [connect] draait dezelfde
 * stap in een lus op de echte klok. [simulateConnectionLoss] laat de verbinding een tijd wegvallen (berichten in die tijd gaan verloren), zoals bij een echte PM5 buiten bereik.
 */
open class DemoErgSource(
    kind: ErgDeviceKind,
    private val deviceName: String,
    private val firmware: String?,
    private val makePackets: () -> List<TimedPacket>,
    private val scope: CoroutineScope? = null,
    private val clockNanos: () -> Long = { SystemClock.elapsedRealtimeNanos() },
) : HubSource(kind) {
    private var packets: List<TimedPacket> = emptyList()
    private var next = 0
    private var startNanos = 0L
    private var running = false
    private var downUntil: Long? = null
    private var downFrom = 0L
    private var job: Job? = null

    /** Zonder wachten verbinden en de klok starten bij `nowNanos` (voor tests en de lus in [connect]). */
    fun connectNow(nowNanos: Long) {
        packets = makePackets(); next = 0; startNanos = nowNanos; running = true; downUntil = null
        hub.setState(ErgConnState.Connected(deviceName, firmware))
    }

    override fun connect() {
        val sc = scope ?: error("DemoErgSource zonder scope: gebruik connectNow en step")
        if (job?.isActive == true) return
        hub.setState(ErgConnState.Connecting)
        job = sc.launch {
            delay(400)
            connectNow(clockNanos())
            while (isActive && running) { step(clockNanos()); delay(20) }
        }
    }

    override fun disconnect() {
        job?.cancel(); job = null
        if (running) hub.flush(clockNanos())
        running = false; downUntil = null
        hub.setState(ErgConnState.Idle)
    }

    /** Laat de verbinding `durationNanos` wegvallen vanaf `nowNanos`: toestand Reconnecting, berichten gaan verloren, daarna weer Connected en een Gap-gebeurtenis. */
    fun simulateConnectionLoss(nowNanos: Long, durationNanos: Long) {
        if (!running || downUntil != null) return
        downFrom = nowNanos; downUntil = nowNanos + durationNanos
        hub.flush(nowNanos)
        hub.setState(ErgConnState.Reconnecting(1, 3))
    }

    /** Levert alle berichten af die op `nowNanos` aan de beurt zijn. */
    fun step(nowNanos: Long) {
        if (!running) return
        val until = downUntil
        if (until != null && nowNanos >= until) {
            // berichten van de wegvalperiode zijn verloren
            while (next < packets.size && startNanos + packets[next].atNanos < until) next++
            downUntil = null
            hub.setState(ErgConnState.Connected(deviceName, firmware))
            hub.emit(ErgEvent.Gap(downFrom, until, "verbinding verbroken (demo)"))
        }
        if (downUntil != null) return
        while (next < packets.size) {
            val p = packets[next]
            val t = startNanos + p.atNanos
            if (t > nowNanos) break
            next++
            hub.onPacket(RawErgPacket(p.characteristic, p.bytes, t))
        }
        if (next >= packets.size) { hub.flush(nowNanos); running = false; job?.cancel(); hub.setState(ErgConnState.Idle) }
    }
}

class DemoPm5Source(
    scope: CoroutineScope? = null, seed: Int = 1, durationSec: Double = 3600.0,
    clockNanos: () -> Long = { SystemClock.elapsedRealtimeNanos() },
    generator: DemoPm5Generator = DemoPm5Generator(seed, durationSec),
) : DemoErgSource(ErgDeviceKind.DEMO_PM5, "Demo PM5", "8200-000468-459.037 (demo)", { generator.generate() }, scope, clockNanos)

class DemoWaterRowerSource(
    scope: CoroutineScope? = null, seed: Int = 2, durationSec: Double = 3600.0,
    clockNanos: () -> Long = { SystemClock.elapsedRealtimeNanos() },
    generator: DemoWaterRowerGenerator = DemoWaterRowerGenerator(seed, durationSec),
) : DemoErgSource(ErgDeviceKind.DEMO_WATERROWER, "Demo WaterRower", null, { generator.generate() }, scope, clockNanos)
