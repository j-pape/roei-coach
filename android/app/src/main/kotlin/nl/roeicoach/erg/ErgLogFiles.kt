package nl.roeicoach.erg

import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File

/** Reads an erg log from a `File` (the log IO has lived in :storage, on Okio, since phase 9b-5). */
fun ErgLog.read(file: File): ErgLogContent = read(FileSystem.SYSTEM, file.toOkioPath())
