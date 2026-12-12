package nl.roeicoach.live

import okio.Path
import java.io.File

/** Hooks for whoever wants to save more besides the video and the sidecar (the Ergometer mode: the erg log under the same name). Android only; the common recorder uses [LiveRecordHooks]. */
interface RecordHooks {
    /** The recording has started (first video frame); `name` is the file name without extension (also of the sidecar). */
    fun onStarted(name: String, sidecarDir: File)

    /** The sidecar is there (or the recording failed: `ok` = false); `sessionId` is the saved session, or null. */
    fun onFinished(name: String, ok: Boolean, sessionId: Long?)
}

fun RecordHooks.asLiveHooks(): LiveRecordHooks = object : LiveRecordHooks {
    override fun onStarted(name: String, sidecarDir: Path) = this@asLiveHooks.onStarted(name, sidecarDir.toFile())
    override fun onFinished(name: String, ok: Boolean, sessionId: Long?) = this@asLiveHooks.onFinished(name, ok, sessionId)
}
