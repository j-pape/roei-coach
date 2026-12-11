package nl.roeicoach.storage

/** linuxX64 exists only to check Kotlin/Native without a Mac (tests, single thread): no real lock. */
actual class Lock actual constructor() {
    actual fun <T> withLock(block: () -> T): T = block()
}
