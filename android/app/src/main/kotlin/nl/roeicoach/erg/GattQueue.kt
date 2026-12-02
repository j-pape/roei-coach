package nl.roeicoach.erg

import java.util.UUID

/** Eén GATT-handeling. Android staat er maar één tegelijk toe (de volgende pas na de terugmelding van de vorige), anders gaat een deel stilzwijgend verloren. */
sealed class GattOp {
    abstract val uuid: UUID
    abstract val label: String

    data class Read(override val uuid: UUID) : GattOp() { override val label get() = "lezen $uuid" }
    class Write(override val uuid: UUID, val value: ByteArray) : GattOp() { override val label get() = "schrijven $uuid" }

    /** `setCharacteristicNotification` + schrijven van de CCCD (0x2902); klaar bij `onDescriptorWrite`. */
    data class Notify(override val uuid: UUID) : GattOp() { override val label get() = "meldingen $uuid" }
}

/**
 * Wachtrij voor GATT-handelingen, zonder Android: `start` voert de handeling uit (false = kon niet starten), de terugmelding komt via [complete]. Is er geen terugmelding binnen
 * `timeoutMs` ([tick] met de klok), dan geldt de handeling als mislukt en gaat de rij door. Alles op één thread aanroepen.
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

    /** Terugmelding van Android. `kind` moet bij de lopende handeling passen (anders is het een verlate of vreemde terugmelding en wordt hij genegeerd). */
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

    /** Gooit alles weg (verbinding weg): niets blijft hangen voor de volgende verbinding. */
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
