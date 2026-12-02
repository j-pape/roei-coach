package nl.roeicoach.erg

/** Bytes bouwen volgens de tabellen van de PM5-spec (rev 1.30) en de FTMS Rower Data-definitie: voor de demo-bronnen. Little-endian. Hoort bij `:core` Pm5Parser/FtmsRowerParser (die decoderen hetzelfde terug). */
internal object ErgEncode {
    fun le(v: Int, n: Int): ByteArray = ByteArray(n) { ((v ushr (8 * it)) and 0xFF).toByte() }
    fun cat(vararg parts: ByteArray): ByteArray = parts.fold(ByteArray(0)) { a, b -> a + b }

    /** 0x0031 (19 bytes). */
    fun pm5General(elapsedCs: Int, distDm: Int, strokeState: Int, drag: Int): ByteArray =
        cat(le(elapsedCs, 3), le(distDm, 3), le(2, 1), le(0, 1), le(1, 1), le(1, 1), le(strokeState, 1), le(distDm / 10, 3), le(0, 3), le(0, 1), le(drag, 1))

    /** 0x0032 gemultiplexed (19 bytes: met gemiddeld vermogen); direct 17 bytes. */
    fun pm5Add1(elapsedCs: Int, speedMmps: Int, spm: Int, hr: Int, paceCs: Int, avgPaceCs: Int, avgPower: Int, mux: Boolean): ByteArray =
        cat(le(elapsedCs, 3), le(speedMmps, 2), le(spm, 1), le(hr, 1), le(paceCs, 2), le(avgPaceCs, 2), le(0, 2), le(0, 3), if (mux) le(avgPower, 2) else ByteArray(0), le(0, 1))

    /** 0x0033 gemultiplexed (18 bytes: zonder gemiddeld vermogen); direct 20 bytes. */
    fun pm5Add2(elapsedCs: Int, avgPower: Int, totalCal: Int, splitPaceCs: Int, splitPower: Int, mux: Boolean): ByteArray =
        cat(le(elapsedCs, 3), le(0, 1), if (mux) ByteArray(0) else le(avgPower, 2), le(totalCal, 2), le(splitPaceCs, 2), le(splitPower, 2), le(900, 2), le(0, 3), le(0, 3))

    /** 0x0035 gemultiplexed (18 bytes: zonder arbeid); direct 20 bytes. Kracht in 0,1 lbf. */
    fun pm5Stroke(
        elapsedCs: Int, distDm: Int, driveLenCm: Int, driveTimeCs: Int, recoveryCs: Int, strokeDistCm: Int, peakRaw: Int, avgRaw: Int, workDj: Int, count: Int, mux: Boolean,
    ): ByteArray = cat(
        le(elapsedCs, 3), le(distDm, 3), le(driveLenCm, 1), le(driveTimeCs, 1), le(recoveryCs, 2), le(strokeDistCm, 2), le(peakRaw, 2), le(avgRaw, 2),
        if (mux) ByteArray(0) else le(workDj, 2), le(count, 2),
    )

    /** 0x0036 gemultiplexed (17 bytes: met arbeid achteraan); direct 15 bytes. */
    fun pm5AddStroke(elapsedCs: Int, power: Int, calPerHour: Int, count: Int, workDj: Int, mux: Boolean): ByteArray =
        cat(le(elapsedCs, 3), le(power, 2), le(calPerHour, 2), le(count, 2), le(0, 3), le(0, 3), if (mux) le(workDj, 2) else ByteArray(0))

    fun pm5Muxed(id: Int, payload: ByteArray): ByteArray = cat(le(id, 1), payload)

    /** Krachtcurve als berichten van maximaal 9 punten: byte 0 = totaal (hoog nibble) + aantal (laag), byte 1 = volgnummer (vanaf 0), daarna u16 LE. */
    fun pm5CurvePackets(points: List<Int>, perPacket: Int = 9): List<ByteArray> {
        val chunks = points.chunked(perPacket)
        return chunks.mapIndexed { i, c -> cat(le((chunks.size shl 4) or c.size, 1), le(i, 1), *c.map { le(it, 2) }.toTypedArray()) }
    }

    /** FTMS Rower Data zoals de ComModule (flags 0x0B2C, 20 bytes): haaltempo, teller, afstand, pace, vermogen, energie, hartslag, verstreken tijd. */
    fun ftmsComModule(spm: Double, count: Int, distM: Int, paceSec: Int, power: Int, kcal: Int, kcalPerHour: Int, kcalPerMin: Int, hr: Int, elapsedSec: Int): ByteArray =
        cat(le(0x0B2C, 2), le((spm * 2).toInt(), 1), le(count and 0xFFFF, 2), le(distM, 3), le(paceSec, 2), le(power and 0xFFFF, 2), le(kcal, 2), le(kcalPerHour, 2), le(kcalPerMin, 1), le(hr, 1), le(elapsedSec and 0xFFFF, 2))
}
