package nl.roeicoach.erg

/**
 * Queue for device operations, the common twin of the Android `GattQueue` (same rules): `start` carries out the operation (false = could not start), the result comes via [complete].
 * If there is no result within `timeoutMs` ([tick] with the clock), the operation counts as failed and the queue moves on. Call everything on one thread.
 * CoreBluetooth queues by itself, but not in a way that lets us wait for the result of the previous operation (the rate write must be done before the read-back), so we keep the same discipline as on Android.
 */
class LinkQueue(
    private val start: (LinkOp) -> Boolean,
    private val timeoutMs: Long = 5000,
    private val onFailed: (LinkOp, String) -> Unit = { _, _ -> },
    private val onDrained: () -> Unit = {},
) {
    private val queue = ArrayDeque<LinkOp>()
    private var current: LinkOp? = null
    private var startedAt = 0L
    private var busyEver = false

    val isIdle: Boolean get() = current == null && queue.isEmpty()
    val inFlight: LinkOp? get() = current
    val waiting: Int get() = queue.size

    fun enqueueAll(ops: List<LinkOp>, nowMs: Long) { ops.forEach { queue.addLast(it) }; if (ops.isNotEmpty()) busyEver = true; pump(nowMs) }

    /** Result from the platform. `kind` and `uuid` must match the running operation (otherwise it is a late or foreign result and is ignored). */
    fun complete(kind: LinkOpKind, uuid: String?, success: Boolean, nowMs: Long): Boolean {
        val cur = current ?: return false
        if (cur.kind != kind || (uuid != null && uuid != cur.uuid)) return false
        current = null
        if (!success) onFailed(cur, "mislukt")
        pump(nowMs)
        return true
    }

    fun tick(nowMs: Long) {
        val cur = current ?: return
        if (nowMs - startedAt >= timeoutMs) { current = null; onFailed(cur, "geen antwoord"); pump(nowMs) }
    }

    /** Throws everything away (connection lost): nothing lingers for the next connection. */
    fun clear() { queue.clear(); current = null; busyEver = false }

    private fun pump(nowMs: Long) {
        while (current == null && queue.isNotEmpty()) {
            val op = queue.removeFirst()
            if (start(op)) { current = op; startedAt = nowMs; return }
            onFailed(op, "kon niet starten")
        }
        if (current == null && queue.isEmpty() && busyEver) { busyEver = false; onDrained() }
    }
}
