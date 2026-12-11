package nl.roeicoach.storage

/** A reentrant lock for writers called from multiple threads (sidecar): `synchronized` on the JVM and Android, `NSRecursiveLock` on iOS. */
expect class Lock() {
    fun <T> withLock(block: () -> T): T
}
