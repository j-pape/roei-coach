package nl.roeicoach.storage

import okio.Buffer
import okio.GzipSink
import okio.Path.Companion.toPath
import okio.buffer
import okio.fakefilesystem.FakeFileSystem
import okio.use
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FileOpsTest {
    private fun members(vararg parts: String): ByteArray {
        val all = Buffer()
        for (p in parts) GzipSink(all).buffer().use { it.writeUtf8(p) } // elk deel is een eigen gzip-lid, aaneengesloten
        return all.readByteArray()
    }

    @Test fun atomicWriteCreatesFoldersAndLeavesNoTemporaryFile() {
        val fs = FakeFileSystem()
        val p = "/root/sessions/abc/data.txt".toPath()
        fs.writeAtomic(p) { it.writeUtf8("hallo") }
        assertEquals("hallo", fs.read(p) { readUtf8() })
        assertEquals(listOf("data.txt"), fs.list(p.parent!!).map { it.name })
        fs.writeAtomic(p) { it.writeUtf8("opnieuw") }
        assertEquals("opnieuw", fs.read(p) { readUtf8() })
    }

    @Test fun gzipRoundTripThroughFiles() {
        val fs = FakeFileSystem()
        val p = "/a/b/c.json.gz".toPath()
        val text = "{\"naam\":\"é\"}".repeat(2000)
        fs.writeGzipAtomic(p) { it.writeUtf8(text) }
        assertTrue(fs.metadata(p).size!! < text.length / 4, "gzip hoort te comprimeren")
        assertEquals(text, fs.readGzip(p) { it.readUtf8() })
        assertFalse(fs.exists("/a/b/c.json.gz.tmp".toPath()))
    }

    @Test fun tolerantGunzipReadsConcatenatedMembers() {
        val r = gunzipTolerant(Buffer().write(members("eerste\n", "tweede\n", "derde\n")))
        assertEquals("eerste\ntweede\nderde\n", r.bytes.decodeToString())
        assertFalse(r.truncated)
    }

    @Test fun tolerantGunzipKeepsWhatItCouldReadFromACutOffFile() {
        val whole = members("a".repeat(5000), "b".repeat(5000), "c".repeat(5000))
        val cut = whole.copyOf(whole.size - 6) // de staart van het laatste lid ontbreekt
        val r = gunzipTolerant(Buffer().write(cut))
        assertTrue(r.truncated)
        val text = r.bytes.decodeToString()
        assertTrue(text.startsWith("a".repeat(5000) + "b".repeat(5000)), "de eerste twee leden moeten er helemaal zijn")
        assertTrue(text.length >= 10_000)
    }

    @Test fun tolerantGunzipOfAnEmptyFileIsEmpty() {
        val r = gunzipTolerant(Buffer())
        assertEquals(0, r.bytes.size)
        assertContentEquals(ByteArray(0), r.bytes)
    }

    // het iOS-pad (Okio's GzipSource per lid, byte voor byte) draait in common en wordt daarom op elk platform getest

    @Test fun okioMemberReaderReadsConcatenatedMembers() {
        val r = gunzipMembersOkio(Buffer().write(members("eerste\n", "tweede\n", "derde\n")))
        assertEquals("eerste\ntweede\nderde\n", r.bytes.decodeToString())
        assertFalse(r.truncated)
    }

    @Test fun okioMemberReaderKeepsWhatItCouldReadFromACutOffFile() {
        val whole = members("a".repeat(5000), "b".repeat(5000), "c".repeat(5000))
        val r = gunzipMembersOkio(Buffer().write(whole.copyOf(whole.size - 6)))
        assertTrue(r.truncated)
        assertTrue(r.bytes.decodeToString().startsWith("a".repeat(5000) + "b".repeat(5000)))
    }

    @Test fun okioMemberReaderHandlesASingleMemberAndAnEmptyFile() {
        assertEquals("alleen", gunzipMembersOkio(Buffer().write(members("alleen"))).bytes.decodeToString())
        assertEquals(0, gunzipMembersOkio(Buffer()).bytes.size)
    }
}
