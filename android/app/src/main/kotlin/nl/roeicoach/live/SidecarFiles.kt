package nl.roeicoach.live

import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File

/*
 * Sidecar IO has lived in :storage (Okio, common) since phase 9b-5; these functions keep the old calls with `java.io.File` working on Android.
 */

/** A sidecar writer for a file on the local file system. */
fun SidecarWriter(file: File): SidecarWriter = SidecarWriter(FileSystem.SYSTEM, file.toOkioPath())

/** Only GPS, strokes and header data (the frames are skipped: fast, also for long recordings). */
fun SidecarReader.readGpsOnly(file: File): SidecarData = readGpsOnly(FileSystem.SYSTEM, file.toOkioPath())

fun SidecarReader.read(file: File, skipFrames: Boolean = false): SidecarData = read(FileSystem.SYSTEM, file.toOkioPath(), skipFrames)
