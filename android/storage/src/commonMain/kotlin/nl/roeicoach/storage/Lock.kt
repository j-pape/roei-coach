package nl.roeicoach.storage

/** Een herbetreedbare slot voor schrijvers die vanaf meerdere threads worden aangeroepen (zijspoor): `synchronized` op de JVM en Android, `NSRecursiveLock` op iOS. */
expect class Lock() {
    fun <T> withLock(block: () -> T): T
}
