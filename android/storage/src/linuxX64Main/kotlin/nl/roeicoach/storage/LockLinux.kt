package nl.roeicoach.storage

/** linuxX64 bestaat alleen om Kotlin/Native zonder Mac te controleren (tests, enkele thread): geen echt slot. */
actual class Lock actual constructor() {
    actual fun <T> withLock(block: () -> T): T = block()
}
