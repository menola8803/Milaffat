package app.milaffat

import app.milaffat.fs.FolderStats
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FolderStatsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file(f: File, bytes: Int) { f.parentFile?.mkdirs(); f.writeBytes(ByteArray(bytes)) }

    @Test fun countsDirectTotalAndPerFolder() = runBlocking {
        val root = tmp.newFolder("Dokument")
        file(File(root, "a.txt"), 10)
        file(File(root, "b.txt"), 20)
        file(File(root, "Kvitton/2025/jan.pdf"), 100)
        file(File(root, "Kvitton/2025/feb.pdf"), 200)
        file(File(root, "Kvitton/x.pdf"), 5)
        file(File(root, "Bilder/1.jpg"), 1000)
        File(root, "Tom").mkdirs()

        val s = FolderStats.of(root)
        assertEquals(2, s.directFiles)
        assertEquals(3, s.directFolders)
        assertEquals(6, s.files)
        assertEquals(4, s.folders) // Kvitton, Kvitton/2025, Bilder, Tom
        assertEquals(1335L, s.bytes)
        // Störst först
        assertEquals(listOf("Bilder", "Kvitton", "Tom"), s.perFolder.map { it.first })
        val kvitton = s.perFolder.first { it.first == "Kvitton" }.second
        assertEquals(3, kvitton.files)
        assertEquals(1, kvitton.folders)
        assertEquals(305L, kvitton.bytes)
        assertEquals(0, s.perFolder.first { it.first == "Tom" }.second.files)
    }

    @Test fun selectionSumsFilesAndFolders() = runBlocking {
        val root = tmp.newFolder("Val")
        file(File(root, "en.txt"), 7)
        file(File(root, "Mapp/två.txt"), 3)
        file(File(root, "Mapp/Under/tre.txt"), 4)
        val s = FolderStats.ofSelection(listOf(File(root, "en.txt"), File(root, "Mapp")))
        assertEquals(3, s.files)
        assertEquals(2, s.folders) // Mapp och Mapp/Under
        assertEquals(14L, s.bytes)
    }
}
