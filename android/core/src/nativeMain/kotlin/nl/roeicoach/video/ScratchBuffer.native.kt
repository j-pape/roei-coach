package nl.roeicoach.video

import kotlin.native.concurrent.ThreadLocal

@ThreadLocal
private object ScratchHolder { var buf: IntArray? = null }

internal actual fun scratchInts(n: Int): IntArray {
    var s = ScratchHolder.buf
    if (s == null || s.size < n) { s = IntArray(n); ScratchHolder.buf = s }
    return s
}
