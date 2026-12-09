package nl.roeicoach.data

import kotlinx.coroutines.test.runTest
import nl.roeicoach.analysis.AnalysisResult
import nl.roeicoach.core.AnalysisMode
import nl.roeicoach.core.DEFAULT_PARAMS
import okio.FileSystem
import okio.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Fase 9b-5, de test die op de iOS-simulator draait (en op de JVM): een echte database (bestand, gebundelde SQLite) en echte bestanden (Okio, `FileSystem.SYSTEM`):
 * een sessie wordt opgeslagen, na het sluiten en opnieuw openen van de database teruggelezen, heropend (rekenkern op het bewaarde ruwe bestand) en verwijderd.
 */
class SessionStoreRoundTripTest {
    private val fs = FileSystem.SYSTEM
    private val settings = SessionSettings(DEFAULT_PARAMS.strokes.method, AnalysisMode.Offline, "CPU", true)

    private fun analyse(): AnalysisResult = AnalysisResult.compute("synthetisch.mp4", SyntheticRaw.raw(seconds = 12), DEFAULT_PARAMS, AnalysisMode.Offline).withGps(SyntheticRaw.gps())

    private fun store(db: AppDatabase, dir: Path) = FileSessionStore(db, dir / "sessions", dir / "sidecars", fs, appVersion = "test-1")

    @Test fun savedSessionSurvivesReopeningDatabaseAndFiles() = runTest {
        val dir = freshTempDir("roundtrip")
        try {
            val result = analyse()
            var db = openTestDatabase(dir)
            var s = store(db, dir)
            val id = s.save(result, "content://video/1", SOURCE_GALLERY, settings, thumbJpeg = byteArrayOf(1, 2, 3, 4), name = "Jos", riderHeightCm = 182)
            val saved = assertNotNull(s.session(id))
            assertEquals("Jos", saved.name)
            assertEquals(182, saved.riderHeightCm)
            assertEquals("test-1", saved.appVersion)
            assertEquals("synthetisch.mp4", saved.videoName)
            assertEquals(1920, saved.videoWidth)
            assertTrue(saved.rawFile.endsWith("/raw.json.gz"), saved.rawFile)
            assertTrue(fs.exists(s.fileOf(saved)), "ruw bestand ontbreekt")
            assertEquals(listOf<Byte>(1, 2, 3, 4), fs.read(assertNotNull(s.thumbOf(saved))) { readByteArray().toList() })
            assertTrue(saved.hasGps)
            val strokeCount = s.strokes(id).size
            assertEquals(saved.strokeCount, strokeCount)
            assertTrue(strokeCount > 0, "de synthetische roeier moet halen opleveren")
            db.close()

            // opnieuw openen: de rij staat in het databasebestand, het ruwe bestand op schijf
            db = openTestDatabase(dir)
            s = store(db, dir)
            assertEquals(1, s.count())
            assertEquals(listOf(id), s.list().map { it.id })
            val opened = assertNotNull(s.open(id))
            assertEquals(result.raw.frames.size, opened.result.raw.frames.size)
            assertEquals(result.strokeList.size, opened.result.strokeList.size)
            assertEquals(strokeCount, opened.derived.strokes.size)
            assertEquals(3, opened.result.gps.size)
            assertNull(opened.entity.boatType)

            s.rename(id, "  Anna ")
            assertEquals("Anna", s.session(id)?.name)
            s.setRiderHeight(id, 175)
            assertEquals(175, s.session(id)?.riderHeightCm)

            val folder = assertNotNull(s.fileOf(saved).parent)
            s.delete(id)
            assertEquals(0, s.count())
            assertTrue(!fs.exists(folder), "sessiemap moet weg zijn")
            assertTrue(fs.exists(dir / "sessions"), "de hoofdmap blijft staan")
            db.close()
        } finally {
            fs.deleteRecursively(dir)
        }
    }

    @Test fun crewSessionKeepsAFilePerSeat() = runTest {
        val dir = freshTempDir("crew")
        try {
            val db = openTestDatabase(dir)
            val s = store(db, dir)
            val result = analyse()
            val crew = nl.roeicoach.analysis.CrewRaw(listOf(result.raw, result.raw), IntArray(2), IntArray(2), 1)
            val id = s.save(result, "content://video/2", SOURCE_GALLERY, settings, boatType = "2x", crewRaw = crew)
            val e = assertNotNull(s.session(id))
            val seats = s.seats(id)
            assertEquals(listOf("slag", "boeg"), seats.map { it.label })
            assertEquals("", seats[0].rawFile) // de slag deelt het bestand van de sessie
            assertTrue(fs.exists(dir / "sessions" / seats[1].rawFile))
            val opened = assertNotNull(s.openCrew(id))
            assertEquals(2, opened.seats.size)
            assertEquals(e.id, opened.entity.id)
            s.delete(id)
            assertTrue(s.seats(id).isEmpty())
            db.close()
        } finally {
            fs.deleteRecursively(dir)
        }
    }

    @Test fun replacingTheResultOverwritesTheRawFileAndKeepsTheName() = runTest {
        val dir = freshTempDir("replace")
        try {
            val db = openTestDatabase(dir)
            val s = store(db, dir)
            val id = s.save(analyse(), "content://video/3", SOURCE_LIVE, settings, name = "Live", analysisState = ANALYSIS_PENDING)
            assertTrue(assertNotNull(s.session(id)).needsAnalysis)
            assertTrue(s.replaceResult(id, analyse(), settings))
            val e = assertNotNull(s.session(id))
            assertEquals("Live", e.name)
            assertEquals(ANALYSIS_DONE, e.analysisState)
            assertEquals(false, s.replaceResult(9999, analyse(), settings))
            db.close()
        } finally {
            fs.deleteRecursively(dir)
        }
    }

    @Test fun deletingALiveSessionAlsoRemovesItsSidecarFiles() = runTest {
        val dir = freshTempDir("sidecar")
        try {
            val db = openTestDatabase(dir)
            val s = store(db, dir)
            val id = s.save(analyse(), "content://video/4", SOURCE_LIVE, settings)
            val e = assertNotNull(s.session(id))
            val base = e.videoName.removeSuffix(".mp4")
            fs.createDirectories(dir / "sidecars")
            fs.write(dir / "sidecars" / "$base.roei.json") { writeUtf8("{}") }
            fs.write(dir / "sidecars" / "$base.erg-raw.jsonl.gz") { writeUtf8("x") }
            fs.write(dir / "sidecars" / "ander.roei.json") { writeUtf8("{}") }
            s.delete(id)
            assertTrue(!fs.exists(dir / "sidecars" / "$base.roei.json"))
            assertTrue(!fs.exists(dir / "sidecars" / "$base.erg-raw.jsonl.gz"))
            assertTrue(fs.exists(dir / "sidecars" / "ander.roei.json"), "andere zijsporen blijven staan")
            db.close()
        } finally {
            fs.deleteRecursively(dir)
        }
    }
}
