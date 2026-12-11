package nl.roeicoach.erg

import java.util.UUID

/** One GATT operation. Android allows only one at a time (the next only after the callback of the previous one), otherwise some are silently lost. */
sealed class GattOp {
    abstract val uuid: UUID
    abstract val label: String

    data class Read(override val uuid: UUID) : GattOp() { override val label get() = "lezen $uuid" }
    class Write(override val uuid: UUID, val value: ByteArray) : GattOp() { override val label get() = "schrijven $uuid" }

    /** `setCharacteristicNotification` + writing the CCCD (0x2902); done at `onDescriptorWrite`. */
    data class Notify(override val uuid: UUID) : GattOp() { override val label get() = "meldingen $uuid" }
}

/**
 * Queue for GATT operations, without Android: `start` carries out the operation (false = could not start), the callback comes via [complete]. If there is no callback within
 * `timeoutMs` ([tick] with the clock), the operation counts as failed and the queue moves on. Call everything on one thread.
 */
class GattQueue(
    private val start: (GattOp) -> Boolean,
    private val timeoutMs: Long = 5000,
    private val onFailed: (GattOp, String) -> Unit = { _, _ -> },
    private val onDrained: () -> Unit = {},
) {
    private val queue = ArrayDeque<GattOp>()
    private var current: GattOp? = null
    private var startedAt = 0L
    private var busyEver = false

    val isIdle: Boolean get() = current == null && queue.isEmpty()
    val inFlight: GattOp? get() = current
    val waiting: Int get() = queue.size

    fun enqueue(op: GattOp, nowMs: Long) { queue.addLast(op); busyEver = true; pump(nowMs) }
    fun enqueueAll(ops: List<GattOp>, nowMs: Long) { ops.forEach { queue.addLast(it) }; if (ops.isNotEmpty()) busyEver = true; pump(nowMs) }

    /** Callback from Android. `kind` must match the running operation (otherwise it is a late or foreign callback and is ignored). */
    fun complete(kind: Class<out GattOp>, uuid: UUID?, success: Boolean, nowMs: Long): Boolean {
        val cur = current ?: return false
        if (!kind.isInstance(cur) || (uuid != null && uuid != cur.uuid)) return false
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
