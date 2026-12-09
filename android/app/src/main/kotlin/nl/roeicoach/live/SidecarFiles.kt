package nl.roeicoach.live

import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File

/*
 * Zijspoor-IO staat sinds fase 9b-5 in :storage (Okio, common); deze functies houden de oude aanroepen met `java.io.File` op Android werkend.
 */

/** Een zijspoor-schrijver voor een bestand op het lokale bestandssysteem. */
fun SidecarWriter(file: File): SidecarWriter = SidecarWriter(FileSystem.SYSTEM, file.toOkioPath())

/** Alleen GPS, halen en kopgegevens (de beelden worden overgeslagen: snel, ook voor lange opnames). */
fun SidecarReader.readGpsOnly(file: File): SidecarData = readGpsOnly(FileSystem.SYSTEM, file.toOkioPath())

fun SidecarReader.read(file: File, skipFrames: Boolean = false): SidecarData = read(FileSystem.SYSTEM, file.toOkioPath(), skipFrames)
