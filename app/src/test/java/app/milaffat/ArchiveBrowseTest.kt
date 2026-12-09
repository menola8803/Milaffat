package app.milaffat

import app.milaffat.fs.ArchiveFormat
import app.milaffat.fs.ArchiveItem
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

/** Visa innehåll: lista arkiv som mappar och packa upp en enda fil. */
class ArchiveBrowseTest {
    @get:Rule val tmp = TemporaryFolder()

    private val bin = ByteArray(70_000) { (it % 97).toByte() }

    private fun sources(): List<File> {
        val d = File(tmp.root, "src").apply { mkdirs() }
        File(d, "brev åäö.txt").writeText("Hej\n")
        File(d, "mapp/inne").mkdirs()
        File(d, "mapp/inne/data.bin").writeBytes(bin)
        File(d, "mapp/bild.png").writeBytes(byteArrayOf(1, 2, 3))
        return listOf(File(d, "brev åäö.txt"), File(d, "mapp"))
    }

    @Test fun listAndExtractEveryFormat() = runBlocking {
        for (f in ArchiveFormat.entries) {
            val a = File(tmp.root, "t.${f.ext}")
            Archives.pack(sources(), a, f, level = 6)
            val items = Archives.list(a)
            val root = Archives.children(items, "")
            assertEquals("$f rot", listOf("mapp", "brev åäö.txt"), root.map { it.name })
            assertTrue(root[0].isDir)
            assertEquals("$f mapp", listOf("inne", "bild.png"), Archives.children(items, "mapp").map { it.name })
            assertEquals(listOf("data.bin"), Archives.children(items, "mapp/inne").map { it.name })
            assertEquals(2, Archives.fileCount(items, "mapp"))
            val out = Archives.extractOne(a, "mapp/inne/data.bin", File(tmp.root, "ut-${f.name}/data.bin"))
            assertArrayEquals("$f innehåll", bin, out.readBytes())
        }
    }

    @Test fun protectedZipAsksForPassword() = runBlocking {
        val a = File(tmp.root, "hemligt.zip")
        Archives.pack(sources(), a, ArchiveFormat.ZIP, password = "Kanel-7429!".toCharArray())
        // Namnen syns utan lösenord, men filen kräver lösenord
        assertEquals(2, Archives.children(Archives.list(a), "").size)
        val t = File(tmp.root, "x/data.bin")
        try { Archives.extractOne(a, "mapp/inne/data.bin", t); fail() } catch (e: PasswordNeededException) { assertFalse(e.wrong) }
        try { Archives.extractOne(a, "mapp/inne/data.bin", t, "fel".toCharArray()); fail() } catch (e: PasswordNeededException) { assertTrue(e.wrong) }
        assertFalse("ingen halv fil kvar", t.exists())
        assertArrayEquals(bin, Archives.extractOne(a, "mapp/inne/data.bin", t, "Kanel-7429!".toCharArray()).readBytes())
    }

    @Test fun missingParentFoldersAreAdded() {
        val items = Archives.withParents(listOf(ArchiveItem("a/b/c.txt", false, 1, 0)))
        assertEquals(listOf("a/b/c.txt", "a/b", "a"), items.map { it.path })
        assertTrue(items.filter { it.path != "a/b/c.txt" }.all { it.isDir })
    }

    @Test fun zipSlipIsBlockedForSingleFile() {
        try {
            Archives.safeTarget(File(tmp.root, "cache"), "../../etc/passwd"); fail()
        } catch (e: java.io.IOException) { /* bra */ }
    }
}
