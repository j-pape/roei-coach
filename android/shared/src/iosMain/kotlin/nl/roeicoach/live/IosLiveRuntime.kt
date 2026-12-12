package nl.roeicoach.live

import kotlinx.cinterop.ExperimentalForeignApi
import nl.roeicoach.ui.logError
import nl.roeicoach.ui.logInfo
import nl.roeicoach.ui.logWarn
import platform.Foundation.NSCondition
import platform.Foundation.NSDate
import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSThread
import platform.Foundation.NSLock
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.QuartzCore.CACurrentMediaTime
import kotlin.concurrent.Volatile
import kotlin.math.min

/**
 * The platform parts of the live engine on iOS (phase 9c-4): `NSThread` for the pose and snapshot thread, `NSCondition` for the hand-over between camera and pose thread and `NSRecursiveLock`.
 * The clock is `CACurrentMediaTime`, the same clock as the presentation timestamps of the camera frames (host time), like `SystemClock.elapsedRealtimeNanos` on Android.
 * Interrupting works with a flag per thread that [sleep] and [LiveSignal.acquire] check at least every 50 ms.
 */
@OptIn(ExperimentalForeignApi::class)
object IosLiveRuntime : LiveRuntime {
    private class State { @Volatile var interrupted = false; @Volatile var done = false }

    private val registryLock = NSLock()
    private val registry = HashMap<NSThread, State>()

    private fun current(): State? {
        registryLock.lock()
        try { return registry[NSThread.currentThread] } finally { registryLock.unlock() }
    }

    override fun elapsedNs(): Long = (CACurrentMediaTime() * 1e9).toLong()
    override fun elapsedMs(): Long = (CACurrentMediaTime() * 1e3).toLong()

    override fun startThread(name: String, kind: LiveThreadKind, daemon: Boolean, body: () -> Unit): LiveThread {
        val state = State()
        val thread = NSThread(block = {
            val me = NSThread.currentThread
            registryLock.lock(); registry[me] = state; registryLock.unlock()
            try { body() } catch (t: Throwable) { logError("RoeiCoach", "thread $name stopped by an exception", t) } finally {
                registryLock.lock(); registry.remove(me); registryLock.unlock()
                state.done = true
            }
        })
        thread.name = name
        thread.stackSize = 8uL * 1024uL * 1024uL
        // pose slightly above normal (Android: THREAD_PRIORITY_DISPLAY), snapshots in the background so they never hold up the pose thread
        thread.qualityOfService = when (kind) {
            LiveThreadKind.Pose -> platform.Foundation.NSQualityOfServiceUserInteractive
            LiveThreadKind.Snapshot -> platform.Foundation.NSQualityOfServiceBackground
            LiveThreadKind.Worker -> platform.Foundation.NSQualityOfServiceDefault
        }
        thread.start()
        return object : LiveThread {
            override fun interrupt() { state.interrupted = true }
            override fun join(timeoutMs: Long) {
                val end = CACurrentMediaTime() + timeoutMs / 1000.0
                while (!state.done && CACurrentMediaTime() < end) NSThread.sleepForTimeInterval(0.005)
            }
        }
    }

    override fun sleep(ms: Long): Boolean {
        val st = current()
        var left = ms
        while (left > 0) {
            if (st?.interrupted == true) return false
            val step = min(left, 50L)
            NSThread.sleepForTimeInterval(step / 1000.0)
            left -= step
        }
        return st?.interrupted != true
    }

    override fun newLock(): LiveLock = object : LiveLock {
        private val lock = NSRecursiveLock()
        override fun <T> withLock(block: () -> T): T {
            lock.lock()
            try { return block() } finally { lock.unlock() }
        }
    }

    override fun newSignal(): LiveSignal = object : LiveSignal {
        private val cond = NSCondition()
        private var permits = 0
        override fun acquire(): Boolean {
            val st = current()
            cond.lock()
            try {
                while (permits == 0) {
                    if (st?.interrupted == true) return false
                    cond.waitUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.05))
                }
                permits--
                return true
            } finally { cond.unlock() }
        }
        override fun release() {
            cond.lock()
            permits++
            cond.signal()
            cond.unlock()
        }
    }

    override fun logWarn(msg: String, t: Throwable?) = logWarn("RoeiCoach", msg, t)
    override fun logError(msg: String, t: Throwable?) = logError("RoeiCoach", msg, t)
    override fun logInfo(msg: String) = logInfo("RoeiCoach", msg)
}
