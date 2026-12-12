package nl.roeicoach.live

import android.os.Process
import android.os.SystemClock
import java.util.concurrent.Semaphore

/**
 * The platform parts of the live engine on Android (phase 9c-4): exactly the primitives `LiveEngine`, `FramePool` and `DeviceMonitor` used directly before the move
 * to common code: `SystemClock`, `Thread` (priorities and daemon flags as before), `Semaphore`, `synchronized` and `android.util.Log`.
 */
object AndroidLiveRuntime : LiveRuntime {
    override fun elapsedMs(): Long = SystemClock.elapsedRealtime()
    override fun elapsedNs(): Long = SystemClock.elapsedRealtimeNanos()

    override fun startThread(name: String, kind: LiveThreadKind, daemon: Boolean, body: () -> Unit): LiveThread {
        val t = Thread({
            // the pose is the slowest and critical part: slightly above the normal priority (the snapshots in the background: the stroke detection must never hold up the pose thread)
            when (kind) {
                LiveThreadKind.Pose -> Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
                LiveThreadKind.Snapshot -> Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                LiveThreadKind.Worker -> {}
            }
            body()
        }, name)
        when (kind) {
            LiveThreadKind.Pose -> t.priority = Thread.NORM_PRIORITY + 1
            LiveThreadKind.Snapshot -> t.priority = Thread.MIN_PRIORITY + 1
            LiveThreadKind.Worker -> {}
        }
        t.isDaemon = daemon
        t.start()
        return object : LiveThread {
            override fun interrupt() = t.interrupt()
            override fun join(timeoutMs: Long) = t.join(timeoutMs)
        }
    }

    override fun sleep(ms: Long): Boolean = try { Thread.sleep(ms); true } catch (_: InterruptedException) { false }

    override fun newLock(): LiveLock = object : LiveLock {
        private val monitor = Any()
        override fun <T> withLock(block: () -> T): T = synchronized(monitor, block)
    }

    override fun newSignal(): LiveSignal = object : LiveSignal {
        private val sem = Semaphore(0)
        override fun acquire(): Boolean = try { sem.acquire(); true } catch (_: InterruptedException) { false }
        override fun release() = sem.release()
    }

    override fun logWarn(msg: String, t: Throwable?) { if (t == null) android.util.Log.w("RoeiCoach", msg) else android.util.Log.w("RoeiCoach", msg, t) }
    override fun logError(msg: String, t: Throwable?) { if (t == null) android.util.Log.e("RoeiCoach", msg) else android.util.Log.e("RoeiCoach", msg, t) }
    override fun logInfo(msg: String) { android.util.Log.i("RoeiCoach", msg) }
}
