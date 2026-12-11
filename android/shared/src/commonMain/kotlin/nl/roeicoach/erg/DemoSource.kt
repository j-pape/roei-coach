package nl.roeicoach.erg

import nl.roeicoach.ui.phoneNanos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.RawErgPacket

/**
 * A demo ergometer: plays back pre-generated, realistic BYTES (see [DemoPm5Generator] and [DemoWaterRowerGenerator]) that go through the same parsers as real data.
 * The messages arrive at their planned reception time (start + `atNanos`). [step] is synchronous and deterministic (tests pass the time in themselves); [connect] runs the same
 * step in a loop on the real clock. [simulateConnectionLoss] drops the connection for a while (messages in that time are lost), like a real PM5 out of range.
 */
open class DemoErgSource(
    kind: ErgDeviceKind,
    private val deviceName: String,
    private val firmware: String?,
    private val makePackets: () -> List<TimedPacket>,
    private val scope: CoroutineScope? = null,
    private val clockNanos: () -> Long = { phoneNanos() },
) : HubSource(kind) {
    private var packets: List<TimedPacket> = emptyList()
    private var next = 0
    private var startNanos = 0L
    private var running = false
    private var downUntil: Long? = null
    private var downFrom = 0L
    private var job: Job? = null

    /** Connect without waiting and start the clock at `nowNanos` (for tests and the loop in [connect]). */
    fun connectNow(nowNanos: Long) {
        packets = makePackets(); next = 0; startNanos = nowNanos; running = true; downUntil = null
        hub.setState(ErgConnState.Connected(deviceName, firmware))
    }

    override fun connect() {
        val sc = scope ?: error("DemoErgSource without scope: use connectNow and step")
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

    /** Drops the connection for `durationNanos` from `nowNanos`: state Reconnecting, messages are lost, then Connected again and a Gap event. */
    fun simulateConnectionLoss(nowNanos: Long, durationNanos: Long) {
        if (!running || downUntil != null) return
        downFrom = nowNanos; downUntil = nowNanos + durationNanos
        hub.flush(nowNanos)
        hub.setState(ErgConnState.Reconnecting(1, 3))
    }

    /** Delivers all messages that are due at `nowNanos`. */
    fun step(nowNanos: Long) {
        if (!running) return
        val until = downUntil
        if (until != null && nowNanos >= until) {
            // messages of the dropout period are lost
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
    clockNanos: () -> Long = { phoneNanos() },
    generator: DemoPm5Generator = DemoPm5Generator(seed, durationSec),
) : DemoErgSource(ErgDeviceKind.DEMO_PM5, "Demo PM5", "8200-000468-459.037 (demo)", { generator.generate() }, scope, clockNanos)

class DemoWaterRowerSource(
    scope: CoroutineScope? = null, seed: Int = 2, durationSec: Double = 3600.0,
    clockNanos: () -> Long = { phoneNanos() },
    generator: DemoWaterRowerGenerator = DemoWaterRowerGenerator(seed, durationSec),
) : DemoErgSource(ErgDeviceKind.DEMO_WATERROWER, "Demo WaterRower", null, { generator.generate() }, scope, clockNanos)
