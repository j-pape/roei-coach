package nl.roeicoach.video

private val scratch = ThreadLocal<IntArray>()

internal actual fun scratchInts(n: Int): IntArray {
    var s = scratch.get()
    if (s == null || s.size < n) { s = IntArray(n); scratch.set(s) }
    return s
}
