package nl.roeicoach.core

internal actual fun testEnv(name: String): String? = System.getenv(name)
