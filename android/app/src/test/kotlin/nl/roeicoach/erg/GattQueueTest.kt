package nl.roeicoach.erg

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

class GattQueueTest {
    private val a = UUID(1, 0)
    private val b = UUID(2, 0)
    private val c = UUID(3, 0)

    private class Rig {
        val started = ArrayList<GattOp>()
        val failed = ArrayList<Pair<GattOp, String>>()
        var drained = 0
        var refuse: (GattOp) -> Boolean = { false }
        val q = GattQueue({ op -> if (refuse(op)) false else { started += op; true } }, timeoutMs = 5000, onFailed = { o, w -> failed += o to w }, onDrained = { drained++ })
    }

    @Test
    fun eenTegelijkEnInVolgorde() {
        val r = Rig()
        r.q.enqueueAll(listOf(GattOp.Read(UUID(1, 0)), GattOp.Write(UUID(2, 0), byteArrayOf(2)), GattOp.Notify(UUID(3, 0))), 0)
        assertEquals(1, r.started.size) // de rest wacht
        assertEquals(2, r.q.waiting)
        assertTrue(r.q.complete(GattOp.Read::class.java, a, true, 10))
        assertEquals(2, r.started.size)
        assertTrue(r.started[1] is GattOp.Write)
        assertEquals(0, r.drained)
        r.q.complete(GattOp.Write::class.java, b, true, 20)
        assertTrue(r.started[2] is GattOp.Notify)
        r.q.complete(GattOp.Notify::class.java, c, true, 30)
        assertEquals(1, r.drained)
        assertTrue(r.q.isIdle)
        assertTrue(r.failed.isEmpty())
    }

    @Test
    fun terugmeldingVanHetVerkeerdeSoortOfEenAndereKarakteristiekWordtGenegeerd() {
        val r = Rig()
        r.q.enqueueAll(listOf(GattOp.Notify(a), GattOp.Read(b)), 0)
        assertFalse(r.q.complete(GattOp.Read::class.java, a, true, 5)) // verkeerd soort
        assertFalse(r.q.complete(GattOp.Notify::class.java, b, true, 5)) // verkeerde karakteristiek
        assertEquals(1, r.started.size)
        assertFalse(r.q.complete(GattOp.Notify::class.java, null, true, 5).not())
        assertEquals(2, r.started.size)
        // niets lopend: een verlate terugmelding doet niets
        r.q.complete(GattOp.Read::class.java, b, true, 6)
        assertFalse(r.q.complete(GattOp.Read::class.java, b, true, 7))
    }

    @Test
    fun mislukteHandelingWordtGemeldEnDeRijGaatDoor() {
        val r = Rig()
        r.q.enqueueAll(listOf(GattOp.Read(a), GattOp.Read(b)), 0)
        r.q.complete(GattOp.Read::class.java, a, false, 5)
        assertEquals(1, r.failed.size)
        assertEquals(2, r.started.size)
        r.q.complete(GattOp.Read::class.java, b, true, 6)
        assertEquals(1, r.drained)
    }

    @Test
    fun handelingDieNietStartKomtDirectInDeFoutmelding() {
        val r = Rig()
        r.refuse = { it.uuid == a }
        r.q.enqueueAll(listOf(GattOp.Read(a), GattOp.Read(b)), 0)
        assertEquals("kon niet starten", r.failed.single().second)
        assertEquals(listOf(b), r.started.map { it.uuid })
    }

    @Test
    fun zonderAntwoordVerlooptEenHandeling() {
        val r = Rig()
        r.q.enqueueAll(listOf(GattOp.Notify(a), GattOp.Notify(b)), 1000)
        r.q.tick(5999)
        assertEquals(1, r.started.size)
        r.q.tick(6000)
        assertEquals("geen antwoord", r.failed.single().second)
        assertEquals(2, r.started.size) // de volgende is gestart
        // en de verlate terugmelding van de eerste telt niet voor de tweede
        assertFalse(r.q.complete(GattOp.Notify::class.java, a, true, 6001))
        assertTrue(r.q.complete(GattOp.Notify::class.java, b, true, 6002))
    }

    @Test
    fun clearGooitAllesWegZonderUit() {
        val r = Rig()
        r.q.enqueueAll(listOf(GattOp.Read(a), GattOp.Read(b)), 0)
        r.q.clear()
        assertTrue(r.q.isIdle)
        assertNull(r.q.inFlight)
        assertFalse(r.q.complete(GattOp.Read::class.java, a, true, 1))
        assertEquals(0, r.drained)
    }

    @Test
    fun hetPm5PlanGeeftDeJuisteHandelingenInDeJuisteVolgorde() {
        val all = setOf(0x14, 0x34, 0x80, 0x3D, 0x43).map { ErgUuids.pm5(it) }.toSet()
        val plan = ErgSetup.pm5 { it in all }
        assertTrue(plan.forceCurve)
        assertEquals(
            listOf("R14", "W34=2", "R34", "N80", "N3D", "N43"),
            plan.ops.map {
                val id = ErgUuids.shortId(it.uuid).toString(16).uppercase()
                when (it) { is GattOp.Read -> "R$id"; is GattOp.Write -> "W$id=${it.value[0]}"; is GattOp.Notify -> "N$id" }
            },
        )
        // geen krachtcurve-karakteristiek: geen forceCurve en een melding
        val old = ErgSetup.pm5 { it in all - ErgUuids.pm5(0x3D) - ErgUuids.pm5(0x43) }
        assertFalse(old.forceCurve)
        assertTrue(old.noCurve)
        assertEquals(4, old.ops.size)
        // alleen 0x0043 aanwezig
        assertTrue(ErgSetup.pm5 { it in all - ErgUuids.pm5(0x3D) }.forceCurve)
        // geen multiplexed karakteristiek = geen PM5
        assertTrue(ErgSetup.pm5 { false }.error != null)
    }

    @Test
    fun ftmsSchrijftNooit() {
        val rower = ErgUuids.shortToUuid(0x2AD1)
        val plan = ErgSetup.ftms { true }
        assertEquals(listOf<GattOp>(GattOp.Notify(rower)), plan.ops)
        assertTrue(plan.ops.none { it is GattOp.Write })
        assertTrue(ErgSetup.ftms { false }.error != null)
    }

    @Test
    fun heleSetupVanEenPm5LooptHeelEnKomtKlaar() {
        val all = setOf(0x14, 0x34, 0x80, 0x3D, 0x43).map { ErgUuids.pm5(it) }.toSet()
        val plan = ErgSetup.pm5 { it in all }
        var inFlight = 0
        var maxInFlight = 0
        var drained = false
        lateinit var q: GattQueue
        val done = ArrayList<GattOp>()
        q = GattQueue({ inFlight++; maxInFlight = maxOf(maxInFlight, inFlight); true }, onDrained = { drained = true })
        q.enqueueAll(plan.ops, 0)
        var t = 0L
        while (!q.isIdle) {
            val op = q.inFlight!!
            inFlight--; done += op
            q.complete(op::class.java, op.uuid, true, ++t)
        }
        assertEquals(1, maxInFlight)
        assertEquals(plan.ops, done)
        assertTrue(drained)
    }
}
