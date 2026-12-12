package nl.roeicoach.erg

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import nl.roeicoach.core.erg.ErgDeviceKind
import nl.roeicoach.core.erg.Ftms
import nl.roeicoach.core.erg.Pm5
import nl.roeicoach.core.erg.RawErgPacket
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Manual time and timers for the logic thread of the sources. */
class FakeLinkClock : LinkClock {
    var upMs = 0L
    val baseNanos = 5_000_000_000L
    private class Timer(val due: Long, val block: () -> Unit) { var cancelled = false }
    private val timers = ArrayList<Timer>()
    override fun nanos() = baseNanos + upMs * 1_000_000L
    override fun uptimeMs() = upMs
    override fun postDelayed(delayMs: Long, block: () -> Unit): () -> Unit { val t = Timer(upMs + delayMs, block); timers += t; return { t.cancelled = true } }
    fun advance(ms: Long) {
        val end = upMs + ms
        while (true) {
            val next = timers.filter { !it.cancelled && it.due <= end }.minByOrNull { it.due } ?: break
            timers.remove(next)
            upMs = maxOf(upMs, next.due)
            next.block()
        }
        upMs = end
    }
}

/** A device that has `chars`, answers operations when [pump] is called (the platform answers asynchronously, never inside `start`) and records what was started. */
class FakeLinkPeripheral(var chars: Set<String>) : LinkPeripheral {
    var listener: LinkListener? = null
    var openCalls = 0
    var closeCalls = 0
    var openOk = true
    var hold = false
    val started = ArrayList<LinkOp>()
    val readValues = HashMap<String, ByteArray>()
    val failing = HashSet<String>()
    private val pending = ArrayDeque<() -> Unit>()

    override fun open(listener: LinkListener): Boolean { openCalls++; this.listener = listener; return openOk }
    override fun close() { closeCalls++; listener = null }
    override fun start(op: LinkOp): Boolean {
        started += op
        val l = listener
        if (!hold) pending.addLast {
            val ok = op.uuid !in failing
            if (op is LinkOp.Read && ok) l?.onValue(op.uuid, readValues[op.uuid] ?: byteArrayOf(0), 0L, true)
            l?.onOpDone(op.kind, op.uuid, ok)
        }
        return true
    }

    fun ready() = listener!!.onReady { it in chars }
    fun pump() { while (pending.isNotEmpty()) pending.removeFirst()() }
    fun notify(uuid: String, bytes: ByteArray, nanos: Long) = listener!!.onValue(uuid, bytes, nanos, false)
    fun down(nanos: Long, why: LinkDown) = listener!!.onDown(nanos, why)
}

private fun pm5Chars(curve3d: Boolean = true, curve43: Boolean = false, mux: Boolean = true, fw: Boolean = true, rate: Boolean = true): Set<String> = buildSet {
    if (mux) add(LinkUuids.pm5(Pm5.MULTIPLEXED))
    if (fw) add(LinkUuids.pm5(Pm5.FIRMWARE_REVISION))
    if (rate) add(LinkUuids.pm5(Pm5.SAMPLE_RATE))
    if (curve3d) add(LinkUuids.pm5(Pm5.FORCE_CURVE))
    if (curve43) add(LinkUuids.pm5(Pm5.FORCE_CURVE_NEW))
}

/**
 * The iOS source logic (`LinkErgSource`) on a fake peripheral: the setup steps in the order of Android, recorded PM5 and FTMS bytes through the parsers of :core, reconnecting, gaps,
 * timeouts and stale callbacks. Runs on the JVM (Robolectric only for the Dutch texts).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LinkErgSourceTest {
    private class Collected(val events: ArrayList<ErgEvent> = ArrayList(), val raw: ArrayList<RawErgPacket> = ArrayList(), val states: ArrayList<ErgConnState> = ArrayList())

    private fun <T> collecting(src: ErgometerSource, body: (Collected) -> T): T = runBlocking {
        val c = Collected()
        val j1 = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { src.events.collect { c.events += it } }
        val j2 = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { src.rawPackets.collect { c.raw += it } }
        val j3 = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) { src.state.collect { c.states += it } }
        try { body(c) } finally { j1.cancel(); j2.cancel(); j3.cancel() }
    }

    private fun pm5(p: FakeLinkPeripheral, clock: FakeLinkClock, precheck: () -> ErgConnState? = { null }) = Pm5LinkSource(p, clock, "PM5 430000000", precheck)

    @Test
    fun pm5SetupDoesTheStepsOfAndroidInOrderAndConnects() {
        val p = FakeLinkPeripheral(pm5Chars(curve3d = true, curve43 = true))
        p.readValues[LinkUuids.pm5(Pm5.FIRMWARE_REVISION)] = "8200-000468-459.037".encodeToByteArray().copyOf(20)
        p.readValues[LinkUuids.pm5(Pm5.SAMPLE_RATE)] = byteArrayOf(2)
        val clock = FakeLinkClock()
        val src = pm5(p, clock)
        collecting(src) { c ->
            src.connect()
            assertEquals(ErgConnState.Connecting, src.state.value)
            assertEquals(1, p.openCalls)
            p.ready()
            p.pump()
            assertEquals(
                listOf("read 0014", "write 0034=02", "read 0034", "notify 0080", "notify 003d", "notify 0043"),
                p.started.map { op -> val id = LinkUuids.shortId(op.uuid).toString(16).padStart(4, '0'); when (op) { is LinkOp.Read -> "read $id"; is LinkOp.Write -> "write $id=" + ErgLogLines.hex(op.value); is LinkOp.Notify -> "notify $id" } },
            )
            val s = src.state.value as ErgConnState.Connected
            assertEquals("PM5 430000000", s.deviceName)
            assertTrue(src.capabilities.value.forceCurve)
            // firmware and the read-back of the rate are recorded as raw messages like on Android
            assertEquals(listOf(0x14, 0x34), c.raw.map { it.characteristic })
            assertTrue(c.events.filterIsInstance<ErgEvent.Note>().any { it.text.contains("teruggelezen: 2") })
            assertEquals("8200-000468-459.037", s.firmware ?: (src.state.value as ErgConnState.Connected).firmware)
        }
    }

    @Test
    fun theFirstWriteIsWaitedForBeforeTheReadBack() {
        val p = FakeLinkPeripheral(pm5Chars()); p.hold = true
        val clock = FakeLinkClock()
        val src = pm5(p, clock)
        src.connect(); p.ready()
        // only the first operation is in flight until it is answered
        assertEquals(1, p.started.size)
        p.hold = false
        clock.advance(5000) // no answer for the first one: after 5 s it counts as failed and the queue moves on
        p.pump()
        assertTrue(p.started.size >= 2)
    }

    @Test
    fun ftmsNeverWritesAnythingAndOnlyTurnsNotificationsOn() {
        val p = FakeLinkPeripheral(setOf(LinkUuids.short(Ftms.ROWER_DATA), LinkUuids.short(0x2ACC), LinkUuids.short(0x2AD9)))
        val src = FtmsLinkSource(p, FakeLinkClock(), "WaterRower")
        src.connect(); p.ready(); p.pump()
        assertEquals(listOf<LinkOp>(LinkOp.Notify(LinkUuids.short(Ftms.ROWER_DATA))), p.started)
        assertTrue(src.state.value is ErgConnState.Connected)
        assertTrue(p.started.none { it is LinkOp.Write })
    }

    @Test
    fun recordedPm5BytesGiveExactlyWhatTheProcessorGivesForThoseBytes() {
        val p = FakeLinkPeripheral(pm5Chars())
        val clock = FakeLinkClock()
        val src = pm5(p, clock)
        val packets = DemoPm5Generator(seed = 3, durationSec = 40.0).generate().filter { it.characteristic == Pm5.MULTIPLEXED || it.characteristic == Pm5.FORCE_CURVE }
        assertTrue(packets.size > 100)
        val fed = packets.map { RawErgPacket(it.characteristic, it.bytes, 10_000_000_000L + it.atNanos) }
        collecting(src) { c ->
            src.connect(); p.ready(); p.pump()
            c.raw.clear(); c.events.clear()
            for (r in fed) p.notify(LinkUuids.pm5(r.characteristic), r.bytes, r.phoneNanos)
            // every message arrives as a raw message with the time the transport gave and the same bytes
            assertEquals(fed.size, c.raw.size)
            for (i in fed.indices) { assertEquals(fed[i].characteristic, c.raw[i].characteristic); assertEquals(fed[i].phoneNanos, c.raw[i].phoneNanos); assertArrayEquals(fed[i].bytes, c.raw[i].bytes) }
            // and the events are those of the parsers of :core on the same bytes
            val ref = nl.roeicoach.erg.ErgProcessor(ErgDeviceKind.PM5)
            val expected = ArrayList<ErgEvent>(); for (r in fed) expected += ref.feed(r)
            assertEquals(expected.map { it::class }, c.events.map { it::class })
            val strokes = c.events.filterIsInstance<ErgEvent.Stroke>().map { it.stroke }
            assertTrue("strokes ${strokes.size}", strokes.size >= 8)
            assertTrue(strokes.drop(1).all { it.forceCurve != null })
            assertEquals(expected.filterIsInstance<ErgEvent.Stroke>().map { it.stroke.phoneNanos }, strokes.map { it.phoneNanos })
        }
    }

    @Test
    fun recordedWaterRowerBytesGiveSamplesAndStrokeCounts() {
        val p = FakeLinkPeripheral(setOf(LinkUuids.short(Ftms.ROWER_DATA)))
        val src = FtmsLinkSource(p, FakeLinkClock(), "WaterRower")
        val packets = DemoWaterRowerGenerator(seed = 2, durationSec = 60.0).generate()
        collecting(src) { c ->
            src.connect(); p.ready(); p.pump()
            for (t in packets) p.notify(LinkUuids.short(Ftms.ROWER_DATA), t.bytes, 20_000_000_000L + t.atNanos)
            assertEquals(packets.size, c.raw.size)
            assertTrue(c.raw.all { it.characteristic == Ftms.ROWER_DATA })
            assertTrue(c.events.filterIsInstance<ErgEvent.Sample>().size >= packets.size - 2)
            assertTrue(c.events.filterIsInstance<ErgEvent.Stroke>().size >= 10)
        }
    }

    @Test
    fun aDeviceWithoutTheMultiplexedCharacteristicIsNotAPm5() {
        val p = FakeLinkPeripheral(pm5Chars(mux = false))
        val src = pm5(p, FakeLinkClock())
        src.connect(); p.ready()
        val s = src.state.value
        assertTrue(s.toString(), s is ErgConnState.Failed)
        assertTrue(p.started.isEmpty())
        assertEquals(1, p.closeCalls)
    }

    @Test
    fun withoutAForceCurveCharacteristicThereIsNoCurveAndANote() {
        val p = FakeLinkPeripheral(pm5Chars(curve3d = false))
        val src = pm5(p, FakeLinkClock())
        collecting(src) { c ->
            src.connect(); p.ready(); p.pump()
            assertFalse(src.capabilities.value.forceCurve)
            assertTrue(c.events.any { it is ErgEvent.Note && it.text.contains("krachtcurve") })
            assertTrue(src.state.value is ErgConnState.Connected)
        }
    }

    @Test
    fun failingToTurnOnTheMainNotificationFailsThePm5ButNotTheCurve() {
        val p = FakeLinkPeripheral(pm5Chars()); p.failing += LinkUuids.pm5(Pm5.MULTIPLEXED)
        val src = pm5(p, FakeLinkClock())
        src.connect(); p.ready(); p.pump()
        assertTrue(src.state.value.toString(), src.state.value is ErgConnState.Failed)
    }

    @Test
    fun aLostLinkReconnectsMarksAGapAndKeepsTheLogContinuous() {
        val p = FakeLinkPeripheral(pm5Chars())
        val clock = FakeLinkClock()
        val src = pm5(p, clock)
        collecting(src) { c ->
            src.connect(); p.ready(); p.pump()
            assertTrue(src.state.value is ErgConnState.Connected)
            clock.advance(10_000)
            val lostAt = clock.nanos()
            p.down(lostAt, LinkDown.Lost(0))
            assertEquals(ErgConnState.Reconnecting(1, 6), src.state.value)
            assertEquals(1, p.closeCalls)
            assertEquals(1, p.openCalls)
            clock.advance(999); assertEquals(1, p.openCalls)
            clock.advance(2); assertEquals(2, p.openCalls) // first retry after 1 s, like Android
            p.started.clear(); p.ready(); p.pump()
            assertTrue(src.state.value is ErgConnState.Connected)
            assertEquals(5, p.started.size) // the whole setup runs again
            val gap = c.events.filterIsInstance<ErgEvent.Gap>().single()
            assertEquals(lostAt, gap.fromNanos)
        }
    }

    @Test
    fun theDelayBetweenRetriesDoublesUpToTheMaximumLikeAndroid() {
        assertEquals(listOf(1000L, 2000, 4000, 8000, 8000, 8000), (1..6).map { LinkReconnectPolicy.PM5.delayMs(it) })
        assertEquals(listOf(2000L, 4000, 8000, 10_000, 10_000), (1..5).map { LinkReconnectPolicy.FTMS.delayMs(it) })
        val a = ReconnectPolicy(6, 1000, 8000); val b = LinkReconnectPolicy.PM5
        for (i in 1..12) assertEquals(a.delayMs(i), b.delayMs(i))
        val a2 = ReconnectPolicy(12, 2000, 10_000); val b2 = LinkReconnectPolicy.FTMS
        assertEquals(a2.maxAttempts, b2.maxAttempts)
        for (i in 1..12) assertEquals(a2.delayMs(i), b2.delayMs(i))
    }

    @Test
    fun givesUpAfterTheMaximumNumberOfAttemptsAndReportsLostOrFailed() {
        // never connected: Failed
        val p = FakeLinkPeripheral(pm5Chars())
        val clock = FakeLinkClock()
        val src = pm5(p, clock)
        src.connect()
        repeat(6) { p.down(clock.nanos(), LinkDown.CannotConnect(133)); clock.advance(20_000) }
        assertEquals(ErgConnState.Reconnecting(6, 6), src.state.value)
        p.down(clock.nanos(), LinkDown.CannotConnect(133))
        assertTrue(src.state.value.toString(), src.state.value is ErgConnState.Failed)
        assertEquals(7, p.openCalls)
        // after being connected once: Lost
        val p2 = FakeLinkPeripheral(pm5Chars()); val clock2 = FakeLinkClock()
        val s2 = pm5(p2, clock2)
        s2.connect(); p2.ready(); p2.pump()
        repeat(6) { p2.down(clock2.nanos(), LinkDown.Lost(0)); clock2.advance(20_000) }
        p2.down(clock2.nanos(), LinkDown.Lost(0))
        assertTrue(s2.state.value.toString(), s2.state.value is ErgConnState.Lost)
    }

    @Test
    fun anAttemptThatNeverProducesServicesIsEndedByTheTimeout() {
        val p = FakeLinkPeripheral(pm5Chars())
        val clock = FakeLinkClock()
        val src = Pm5LinkSource(p, clock, "PM5", connectTimeoutMs = 20_000)
        src.connect()
        clock.advance(19_999); assertEquals(ErgConnState.Connecting, src.state.value)
        clock.advance(2)
        assertEquals(ErgConnState.Reconnecting(1, 6), src.state.value)
        assertEquals(1, p.closeCalls)
    }

    @Test
    fun aSetupOperationWithoutAnswerTimesOutAfterFiveSecondsAndTheQueueGoesOn() {
        val p = FakeLinkPeripheral(pm5Chars(curve3d = false)); p.hold = true
        val clock = FakeLinkClock()
        val src = pm5(p, clock)
        collecting(src) { c ->
            src.connect(); p.ready()
            for (i in 1..8) clock.advance(5000)
            assertTrue(c.events.filterIsInstance<ErgEvent.Note>().any { it.text.startsWith("GATT ") && it.text.endsWith("geen antwoord") })
            // the notification on 0x0080 never answered: the PM5 fails like on Android
            assertTrue(src.state.value.toString(), src.state.value is ErgConnState.Failed)
        }
    }

    @Test
    fun callbacksOfAnOldConnectionAreIgnored() {
        val p = FakeLinkPeripheral(pm5Chars())
        val clock = FakeLinkClock()
        val src = pm5(p, clock)
        collecting(src) { c ->
            src.connect(); p.ready(); p.pump()
            val old = p.listener!!
            p.down(clock.nanos(), LinkDown.Lost(0))
            clock.advance(1001)
            c.raw.clear()
            old.onValue(LinkUuids.pm5(Pm5.MULTIPLEXED), byteArrayOf(1, 2, 3), 1L, false)
            old.onReady { true }
            assertTrue(c.raw.isEmpty())
        }
    }

    @Test
    fun aBlockedStateIsReportedWithoutConnecting() {
        val p = FakeLinkPeripheral(pm5Chars())
        val src = pm5(p, FakeLinkClock()) { ErgConnState.BluetoothOff }
        src.connect()
        assertEquals(ErgConnState.BluetoothOff, src.state.value)
        assertEquals(0, p.openCalls)
    }

    @Test
    fun aPeripheralThatCannotStartCountsAsALinkDown() {
        val p = FakeLinkPeripheral(pm5Chars()); p.openOk = false
        val clock = FakeLinkClock()
        val src = pm5(p, clock)
        src.connect()
        assertEquals(ErgConnState.Reconnecting(1, 6), src.state.value)
        clock.advance(1001)
        assertEquals(2, p.openCalls)
    }

    @Test
    fun disconnectClosesTheLinkGoesIdleAndStopsTheTimers() {
        val p = FakeLinkPeripheral(pm5Chars())
        val clock = FakeLinkClock()
        val src = pm5(p, clock)
        src.connect(); p.ready(); p.pump()
        src.disconnect()
        assertEquals(ErgConnState.Idle, src.state.value)
        assertEquals(1, p.closeCalls)
        clock.advance(60_000)
        assertEquals(1, p.openCalls)
    }

    // ---- scanner ----

    private class FakeCentral : LinkCentral {
        var service: String? = null; var listener: LinkScanListener? = null; var stops = 0
        override fun startScan(serviceUuid: String, listener: LinkScanListener) { service = serviceUuid; this.listener = listener }
        override fun stopScan() { stops++ }
    }

    @Test
    fun theScannerFiltersOnTheSameServicesAsAndroidAndKeepsOneRowPerDevice() {
        val central = FakeCentral(); val clock = FakeLinkClock()
        val sc = LinkErgScanner(central, clock) { "x" }
        sc.start(ErgScanTarget.PM5)
        assertEquals(ErgUuids.PM5_BASE.toString(), central.service)
        assertEquals(ErgConnState.Scanning, sc.state.value)
        central.listener!!.onResult("A", "PM5 430000001", -80)
        central.listener!!.onResult("B", null, -60)
        central.listener!!.onResult("A", null, -50)
        assertEquals(listOf("A", "B"), sc.devices.value.map { it.address })
        assertEquals("PM5 430000001", sc.devices.value[0].name)
        sc.start(ErgScanTarget.FTMS)
        assertEquals(ErgUuids.FTMS_SERVICE.toString(), central.service)
        assertTrue(sc.devices.value.isEmpty())
        clock.advance(15_001) // the default timeout of Android
        assertEquals(ErgConnState.Idle, sc.state.value)
        assertTrue(central.stops >= 2)
    }

    @Test
    fun theScannerReportsBluetoothOffAndMissingPermission() {
        val central = FakeCentral()
        val sc = LinkErgScanner(central, FakeLinkClock()) { b -> "msg $b" }
        sc.start(ErgScanTarget.PM5); central.listener!!.onBlocked(ErgBlock.BLUETOOTH_OFF)
        assertEquals(ErgConnState.BluetoothOff, sc.state.value)
        sc.start(ErgScanTarget.PM5); central.listener!!.onBlocked(ErgBlock.NO_PERMISSION)
        assertEquals(ErgConnState.NoPermission, sc.state.value)
        sc.start(ErgScanTarget.PM5); central.listener!!.onBlocked(ErgBlock.NO_BLE)
        assertEquals(ErgConnState.Failed("msg NO_BLE"), sc.state.value)
    }

    @Test
    fun theLinkUuidsAreTheAndroidUuidsAsText() {
        assertEquals(ErgUuids.pm5(0x80).toString(), LinkUuids.pm5(0x80))
        assertEquals(ErgUuids.shortToUuid(0x2AD1).toString(), LinkUuids.short(0x2AD1))
        assertEquals(LinkUuids.short(0x2AD1), LinkUuids.normalize("2AD1"))
        assertEquals(LinkUuids.pm5(0x3D), LinkUuids.normalize("CE06003D-43E5-11E4-916C-0800200C9A66"))
        for (id in listOf(0x14, 0x34, 0x3D, 0x43, 0x80)) assertEquals(ErgUuids.shortId(ErgUuids.pm5(id)), LinkUuids.shortId(LinkUuids.pm5(id)))
        assertEquals(0x2AD1, LinkUuids.shortId(LinkUuids.short(0x2AD1)))
    }

    @Test
    fun theSetupPlanIsTheSameAsTheAndroidPlanForEveryCombinationOfCharacteristics() {
        val ids = listOf(Pm5.MULTIPLEXED, Pm5.FIRMWARE_REVISION, Pm5.SAMPLE_RATE, Pm5.FORCE_CURVE, Pm5.FORCE_CURVE_NEW)
        for (mask in 0 until (1 shl ids.size)) {
            val have = ids.filterIndexed { i, _ -> mask and (1 shl i) != 0 }
            val a = ErgSetup.pm5 { u -> have.any { ErgUuids.pm5(it) == u } }
            val b = LinkSetup.pm5 { u -> have.any { LinkUuids.pm5(it) == u } }
            assertEquals("mask $mask", a.ops.map { describe(it) }, b.ops.map { describe(it) })
            assertEquals(a.forceCurve, b.forceCurve); assertEquals(a.noCurve, b.noCurve); assertEquals(a.error?.name, b.error?.name)
        }
        for (has in listOf(true, false)) {
            val a = ErgSetup.ftms { has }; val b = LinkSetup.ftms { has }
            assertEquals(a.ops.map { describe(it) }, b.ops.map { describe(it) }); assertEquals(a.error?.name, b.error?.name)
        }
    }

    private fun describe(op: GattOp): String = when (op) { is GattOp.Read -> "read ${op.uuid}"; is GattOp.Write -> "write ${op.uuid} ${op.value.toList()}"; is GattOp.Notify -> "notify ${op.uuid}" }
    private fun describe(op: LinkOp): String = when (op) { is LinkOp.Read -> "read ${op.uuid}"; is LinkOp.Write -> "write ${op.uuid} ${op.value.toList()}"; is LinkOp.Notify -> "notify ${op.uuid}" }

    @Test
    fun theQueueFollowsTheSameRulesAsTheAndroidQueue() {
        val started = ArrayList<String>(); val failed = ArrayList<String>(); var drained = 0
        val q = LinkQueue({ started += it.label; true }, 5000, { op, why -> failed += op.label + ":" + why }, { drained++ })
        val a = LinkOp.Read("a"); val b = LinkOp.Notify("b")
        q.enqueueAll(listOf(a, b), 0)
        assertEquals(listOf("lezen a"), started)
        assertFalse(q.complete(LinkOpKind.WRITE, "a", true, 1)) // wrong kind: ignored
        assertFalse(q.complete(LinkOpKind.READ, "x", true, 1)) // wrong uuid: ignored
        assertTrue(q.complete(LinkOpKind.READ, "a", true, 2))
        assertEquals(listOf("lezen a", "meldingen b"), started)
        q.tick(5001) // 5 s after the start of the second one
        assertEquals(0, drained)
        q.tick(7002)
        assertEquals(listOf("meldingen b:geen antwoord"), failed)
        assertEquals(1, drained)
        assertNotNull(q)
    }
}
