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
        for (p in parts) GzipSink(all).buffer().use { it.writeUtf8(p) } // each part is its own gzip member, contiguous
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
        assertTrue(fs.metadata(p).size!! < text.length / 4, "gzip should compress")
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
        val cut = whole.copyOf(whole.size - 6) // the tail of the last member is missing
        val r = gunzipTolerant(Buffer().write(cut))
        assertTrue(r.truncated)
        val text = r.bytes.decodeToString()
        assertTrue(text.startsWith("a".repeat(5000) + "b".repeat(5000)), "the first two members must be fully present")
        assertTrue(text.length >= 10_000)
    }

    @Test fun tolerantGunzipOfAnEmptyFileIsEmpty() {
        val r = gunzipTolerant(Buffer())
        assertEquals(0, r.bytes.size)
        assertContentEquals(ByteArray(0), r.bytes)
    }

    // the iOS path (Okio's GzipSource per member, byte by byte) runs in common and is therefore tested on every platform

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
