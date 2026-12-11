package nl.roeicoach.analysis

import nl.roeicoach.video.ScrubController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScrubControllerTest {
    private class Sent(val ms: Long, val exact: Boolean)

    /** Fake player: records seeks; a seek finishes only when [finish] is called (or at once if [instant]). */
    private class Fake(var now: Long = 0L, val instant: Boolean = false) {
        val sent = mutableListOf<Sent>()
        private var done: (() -> Unit)? = null
        fun seek(ms: Long, exact: Boolean, onDone: () -> Unit) {
            sent += Sent(ms, exact)
            if (instant) onDone() else done = onDone
        }
        fun finish() { val d = done; done = null; d?.invoke() }
        val ctl = ScrubController(::seek, { now }, 66L)
    }

    @Test
    fun `first drag seeks at once and inexact`() {
        val f = Fake()
        f.ctl.begin(1000)
        assertEquals(1, f.sent.size)
        assertEquals(1000L, f.sent[0].ms)
        assertTrue(!f.sent[0].exact)
    }

    @Test
    fun `drags within the interval are held back until pump`() {
        val f = Fake(instant = true)
        f.ctl.begin(0)
        f.now = 20; f.ctl.drag(100)
        f.now = 40; f.ctl.drag(200)
        assertEquals(1, f.sent.size)
        f.now = 70; f.ctl.pump()
        assertEquals(2, f.sent.size)
        assertEquals(200L, f.sent[1].ms)
    }

    @Test
    fun `at most about 15 seeks per second`() {
        val f = Fake(instant = true)
        f.ctl.begin(0)
        for (t in 1..1000 step 5) { f.now = t.toLong(); f.ctl.drag(t.toLong()) }
        assertTrue(f.sent.size in 14..16, "sent ${f.sent.size}")
    }

    @Test
    fun `seeks are not queued while one runs and only the latest target is sent afterwards`() {
        val f = Fake()
        f.ctl.begin(0)
        f.now = 100; f.ctl.drag(10)
        f.now = 200; f.ctl.drag(20)
        f.now = 300; f.ctl.drag(30)
        assertEquals(1, f.sent.size)
        f.finish()
        assertEquals(2, f.sent.size)
        assertEquals(30L, f.sent[1].ms)
        assertTrue(!f.sent[1].exact)
    }

    @Test
    fun `release makes one exact seek to the release position and keeps the target until it finishes`() {
        val f = Fake()
        f.ctl.begin(0)
        f.now = 100; f.ctl.drag(500)
        f.ctl.end(777)
        assertEquals(2, f.sent.size)
        assertEquals(777L, f.sent[1].ms)
        assertTrue(f.sent[1].exact)
        assertEquals(777L, f.ctl.displayMs(123))
        f.finish()
        assertNull(f.ctl.targetMs)
        assertEquals(123L, f.ctl.displayMs(123))
    }

    @Test
    fun `nothing is sent after release even if pumped or an old seek finishes late`() {
        val f = Fake()
        f.ctl.begin(0)
        f.now = 100; f.ctl.drag(50)
        f.ctl.end(60)
        f.now = 500
        f.ctl.pump()
        assertEquals(2, f.sent.size)
    }

    @Test
    fun `tap is one exact seek`() {
        val f = Fake(instant = true)
        f.ctl.end(4200)
        assertEquals(1, f.sent.size)
        assertTrue(f.sent[0].exact)
        assertEquals(4200L, f.sent[0].ms)
        assertTrue(!f.ctl.active)
    }
}
