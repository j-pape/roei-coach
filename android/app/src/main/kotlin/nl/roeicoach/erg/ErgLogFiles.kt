package nl.roeicoach.erg

import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File

/** Leest een erg-log van een `File` (de log-IO staat sinds fase 9b-5 in :storage, op Okio). */
fun ErgLog.read(file: File): ErgLogContent = read(FileSystem.SYSTEM, file.toOkioPath())
