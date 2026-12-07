package app.milaffat

import app.milaffat.fs.ArchiveFormat
import app.milaffat.fs.Archives
import app.milaffat.fs.PasswordNeededException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchivesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun sources(): List<File> {
        val d = File(tmp.root, "src").apply { mkdirs() }
        File(d, "brev åäö.txt").writeText("Hej från Milaffat ملفات\n".repeat(50))
        File(d, "mapp/inne").mkdirs()
        File(d, "mapp/inne/data.bin").writeBytes(ByteArray(70_000) { (it % 97).toByte() })
        return listOf(File(d, "brev åäö.txt"), File(d, "mapp"))
    }

    private fun check(out: File) {
        assertEquals("Hej från Milaffat ملفات\n".repeat(50), File(out, "brev åäö.txt").readText())
        assertArrayEquals(ByteArray(70_000) { (it % 97).toByte() }, File(out, "mapp/inne/data.bin").readBytes())
    }

    @Test fun roundTripAllFormats() = runBlocking {
        for (f in ArchiveFormat.entries) {
            val dest = File(tmp.root, "test.${f.ext}")
            Archives.pack(sources(), dest, f, level = 6)
            assertTrue("$f skapades", dest.length() > 0)
            assertEquals(f.ext, Archives.kind(dest.name))
            assertFalse(Archives.isEncrypted(dest))
            val outDir = File(tmp.root, "ut-${f.name}").apply { mkdirs() }
            val out = Archives.unpack(dest, outDir)
            assertEquals("test", out.name)
            check(out)
        }
    }

    @Test fun zipWithPassword() = runBlocking {
        val dest = File(tmp.root, "hemligt.zip")
        Archives.pack(sources(), dest, ArchiveFormat.ZIP, password = "Kanel-7429!".toCharArray())
        assertTrue(Archives.isEncrypted(dest))
        val outDir = File(tmp.root, "ut").apply { mkdirs() }
        try {
            Archives.unpack(dest, outDir); fail("lösenord behövs")
        } catch (e: PasswordNeededException) { assertFalse(e.wrong) }
        try {
            Archives.unpack(dest, outDir, "fel".toCharArray()); fail("fel lösenord")
        } catch (e: PasswordNeededException) { assertTrue(e.wrong) }
        assertEquals("inget halvt uppackat får ligga kvar", 0, outDir.listFiles()!!.size)
        check(Archives.unpack(dest, outDir, "Kanel-7429!".toCharArray()))
    }

    @Test fun blocksZipSlip() = runBlocking {
        val evil = File(tmp.root, "evil.zip")
        ZipOutputStream(evil.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("../../utanfor.txt")); z.write("x".toByteArray()); z.closeEntry()
        }
        val outDir = File(tmp.root, "a/b").apply { mkdirs() }
        try {
            Archives.unpack(evil, outDir); fail("ska stoppas")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("Ogiltig"))
        }
        assertFalse(File(tmp.root, "utanfor.txt").exists())
        assertFalse(File(tmp.root, "a/utanfor.txt").exists())
    }

    @Test fun gzSingleFile() = runBlocking {
        val gz = File(tmp.root, "logg.txt.gz")
        GZIPOutputStream(gz.outputStream()).use { it.write("rad 1\nrad 2\n".toByteArray()) }
        val out = Archives.unpack(gz, tmp.root)
        assertEquals("logg.txt", out.name)
        assertEquals("rad 1\nrad 2\n", out.readText())
    }

    @Test fun namesAndStrength() {
        assertEquals("backup", Archives.baseName("backup.tar.gz"))
        assertEquals("backup", Archives.baseName("backup.tgz"))
        assertEquals("foto", Archives.baseName("foto.7z"))
        assertTrue(Archives.isArchive("x.RAR"))
        assertFalse(Archives.isArchive("x.txt"))
        assertEquals(0, Archives.strength(""))
        assertEquals(1, Archives.strength("abc"))
        assertEquals(4, Archives.strength("Kanel-7429-lång"))
    }
}
