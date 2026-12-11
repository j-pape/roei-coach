package nl.roeicoach.video

/** A per-thread reused IntArray of at least `n` long (avoids an allocation of approx. 700 kB per crop); the contents are not empty. */
internal expect fun scratchInts(n: Int): IntArray
