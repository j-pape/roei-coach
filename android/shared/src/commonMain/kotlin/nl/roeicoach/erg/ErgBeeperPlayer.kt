package nl.roeicoach.erg

import androidx.compose.runtime.Composable

/** Plays the sound signals of the Ergometer mode ([ErgSignal]): short tones that do not disturb the recording (which includes audio). Android: `AudioTrack`; iOS: `AVAudioPlayer`. */
interface ErgBeeperPlayer {
    fun play(s: ErgSignal)
    fun release()
}

@Composable
expect fun rememberErgBeeper(): ErgBeeperPlayer
