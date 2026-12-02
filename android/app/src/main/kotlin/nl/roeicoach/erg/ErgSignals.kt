package nl.roeicoach.erg

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import kotlin.math.sin

/**
 * Geluidssignalen in de Ergometer-stand: de roeier kijkt niet naar het scherm (de achtercamera wijst naar hem). Korte piep = roeier gevonden, dubbele piep = opname loopt (eerste haal),
 * lange piep = opname gestopt (vanzelf of met de hand), drie lage tonen = verbinding met de ergometer weg.
 */
enum class ErgSignal { ROWER_FOUND, RECORDING_ACTIVE, RECORDING_STOPPED, ERG_LOST }

/** Een toon (`freqHz`, `ms`) gevolgd door `gapMs` stilte. */
class Beep(val freqHz: Double, val ms: Int, val gapMs: Int = 0)

object ErgSignalPatterns {
    fun of(s: ErgSignal): List<Beep> = when (s) {
        ErgSignal.ROWER_FOUND -> listOf(Beep(1000.0, 160))
        ErgSignal.RECORDING_ACTIVE -> listOf(Beep(1300.0, 120, 110), Beep(1300.0, 120))
        ErgSignal.RECORDING_STOPPED -> listOf(Beep(800.0, 800))
        ErgSignal.ERG_LOST -> listOf(Beep(380.0, 170, 130), Beep(380.0, 170, 130), Beep(380.0, 170))
    }

    fun durationMs(p: List<Beep>): Int = p.sumOf { it.ms + it.gapMs }
}

/** Genereert de tonen zelf (sinus met korte in- en uitfade tegen klikken): geen geluidsbestanden, geen bibliotheek. */
object ToneSynth {
    fun render(pattern: List<Beep>, sampleRate: Int = 22050, amplitude: Double = 0.6): ShortArray {
        val total = pattern.sumOf { (it.ms + it.gapMs) * sampleRate / 1000 }
        val out = ShortArray(total)
        var pos = 0
        for (b in pattern) {
            val n = b.ms * sampleRate / 1000
            val fade = minOf(n / 4, sampleRate / 100) // 10 ms
            for (i in 0 until n) {
                val env = when { i < fade -> i.toDouble() / fade; i >= n - fade -> (n - 1 - i).toDouble() / fade; else -> 1.0 }
                out[pos + i] = (sin(2 * PI * b.freqHz * i / sampleRate) * env * amplitude * Short.MAX_VALUE).toInt().toShort()
            }
            pos += n + b.gapMs * sampleRate / 1000
        }
        return out
    }
}

/**
 * Wanneer welk signaal klinkt (puur, zonder Android): het kijkt naar drie ingangen per aanroep (roeier gekozen, fase van het opnemen, ergometer verbonden) en geeft de signalen die nu horen te
 * klinken. Een signaal klinkt alleen bij een verandering, en [debounceMs] voorkomt herhalen bij een flapperende toestand (roeier die steeds even wegvalt, een verbinding die heen en weer slaat).
 */
class ErgSignalLogic(private val debounceMs: Long = 4000, private val lostDebounceMs: Long = 10_000) {
    private var chosen = false
    private var phase = ErgRecordFlow.Phase.IDLE
    private var connected: Boolean? = null
    private val last = HashMap<ErgSignal, Long>()

    private fun due(s: ErgSignal, now: Long, gap: Long): Boolean = (last[s]?.let { now - it >= gap } ?: true).also { if (it) last[s] = now }

    fun update(nowMs: Long, rowerChosen: Boolean, phaseNow: ErgRecordFlow.Phase, ergConnected: Boolean): List<ErgSignal> {
        val out = ArrayList<ErgSignal>()
        if (rowerChosen && !chosen && due(ErgSignal.ROWER_FOUND, nowMs, debounceMs)) out += ErgSignal.ROWER_FOUND
        chosen = rowerChosen
        if (phaseNow != phase) {
            if (phaseNow == ErgRecordFlow.Phase.ACTIVE && phase == ErgRecordFlow.Phase.WAITING && due(ErgSignal.RECORDING_ACTIVE, nowMs, debounceMs)) out += ErgSignal.RECORDING_ACTIVE
            // stoppen: alleen als er echt opgenomen werd (een afgebroken aftelling is stil)
            if (phaseNow == ErgRecordFlow.Phase.STOPPING && (phase == ErgRecordFlow.Phase.ACTIVE || phase == ErgRecordFlow.Phase.WAITING) && due(ErgSignal.RECORDING_STOPPED, nowMs, debounceMs)) out += ErgSignal.RECORDING_STOPPED
            phase = phaseNow
        }
        val was = connected
        if (was == true && !ergConnected && due(ErgSignal.ERG_LOST, nowMs, lostDebounceMs)) out += ErgSignal.ERG_LOST
        connected = ergConnected
        return out
    }
}

/** Speelt de patronen af via een AudioTrack (media-volume); korte tonen, zodat ze in de opname (die audio meeneemt) niet storen. */
class ErgBeeper(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var track: AudioTrack? = null
    private val sampleRate = 22050

    fun play(s: ErgSignal) {
        val pattern = ErgSignalPatterns.of(s)
        val pcm = ToneSynth.render(pattern, sampleRate)
        runCatching {
            release()
            val bytes = pcm.size * 2
            val t = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(bytes).setTransferMode(AudioTrack.MODE_STATIC).build()
            t.write(pcm, 0, pcm.size)
            t.play()
            track = t
            handler.postDelayed({ if (track === t) release() }, ErgSignalPatterns.durationMs(pattern) + 300L)
        }.onFailure { android.util.Log.w("RoeiCoach", "geluidssignaal mislukt", it) }
    }

    fun release() { track?.let { runCatching { it.stop() }; runCatching { it.release() } }; track = null }
}
