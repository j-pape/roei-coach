package nl.roeicoach.video

/** Een per thread eigen hergebruikte IntArray van minstens `n` lang (voorkomt een allocatie van ca. 700 kB per crop); de inhoud is niet leeg. */
internal expect fun scratchInts(n: Int): IntArray
