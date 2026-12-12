package nl.roeicoach.erg

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper

/** Plays the patterns through an AudioTrack (media volume); short tones, so they do not disturb the recording (which includes audio). */
class ErgBeeper(private val context: Context) : ErgBeeperPlayer {
    private val handler = Handler(Looper.getMainLooper())
    private var track: AudioTrack? = null
    private val sampleRate = 22050

    override fun play(s: ErgSignal) {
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
        }.onFailure { android.util.Log.w("RoeiCoach", "beep failed", it) }
    }

    override fun release() { track?.let { runCatching { it.stop() }; runCatching { it.release() } }; track = null }
}

@androidx.compose.runtime.Composable
actual fun rememberErgBeeper(): ErgBeeperPlayer {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    return androidx.compose.runtime.remember { ErgBeeper(ctx) }
}
