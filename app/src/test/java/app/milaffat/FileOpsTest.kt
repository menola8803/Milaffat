package app.milaffat

import app.milaffat.data.AppSettings
import app.milaffat.data.SortBy
import app.milaffat.fs.FileOps
import app.milaffat.fs.Zip
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FileOpsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun make(dir: File, name: String, text: String = name): File =
        File(dir, name).apply { parentFile?.mkdirs(); writeText(text) }

    @Test fun listHidesDotFilesAndSortsFoldersFirst() {
        val d = tmp.newFolder("a")
        make(d, "b.txt"); make(d, ".hidden"); make(d, "A.txt"); File(d, "zmapp").mkdir()
        val names = FileOps.list(d.path, AppSettings()).map { it.name }
        assertEquals(listOf("zmapp", "A.txt", "b.txt"), names)
        val withHidden = FileOps.list(d.path, AppSettings(showHidden = true)).map { it.name }
        assertTrue(".hidden" in withHidden)
    }

    @Test fun sortBySizeReverse() {
        val d = tmp.newFolder("s")
        make(d, "small", "1"); make(d, "big", "1234567890"); make(d, "mid", "12345")
        val names = FileOps.list(d.path, AppSettings(sortBy = SortBy.SIZE, sortReverse = true)).map { it.name }
        assertEquals(listOf("big", "mid", "small"), names)
    }

    @Test fun folderCounts() {
        val d = tmp.newFolder("c")
        val sub = File(d, "sub").apply { mkdir() }
        make(sub, "1.txt"); make(sub, "2.txt"); File(sub, "inner").mkdir()
        val e = FileOps.list(d.path, AppSettings()).single()
        assertEquals(1, e.folderCount)
        assertEquals(2, e.fileCount)
    }

    @Test fun uniqueTargetAddsNumber() {
        val d = tmp.newFolder("u")
        make(d, "bild.jpg")
        assertEquals("bild (1).jpg", FileOps.uniqueTarget(d, "bild.jpg").name)
        make(d, "bild (1).jpg")
        assertEquals("bild (2).jpg", FileOps.uniqueTarget(d, "bild.jpg").name)
        assertEquals("ny.txt", FileOps.uniqueTarget(d, "ny.txt").name)
    }

    @Test fun validNames() {
        assertTrue(FileOps.isValidName("Bilder 2026"))
        assertFalse(FileOps.isValidName(""))
        assertFalse(FileOps.isValidName("a/b"))
        assertFalse(FileOps.isValidName(".."))
    }

    @Test fun copyFolderRecursively() = runBlocking {
        val src = tmp.newFolder("src")
        make(src, "x/y/z.txt", "hej")
        make(src, "top.txt", "topp")
        val dst = tmp.newFolder("dst")
        val n = FileOps.transfer(listOf(src), dst, move = false) { _, _, _ -> }
        assertEquals(1, n)
        assertEquals("hej", File(dst, "src/x/y/z.txt").readText())
        assertEquals("topp", File(dst, "src/top.txt").readText())
        assertTrue(src.exists())
    }

    @Test fun copyTwiceGivesNewName() = runBlocking {
        val src = make(tmp.newFolder("s2"), "doc.txt", "1")
        val dst = tmp.newFolder("d2")
        FileOps.transfer(listOf(src), dst, false) { _, _, _ -> }
        FileOps.transfer(listOf(src), dst, false) { _, _, _ -> }
        assertTrue(File(dst, "doc.txt").exists())
        assertTrue(File(dst, "doc (1).txt").exists())
    }

    @Test fun moveRemovesSource() = runBlocking {
        val src = make(tmp.newFolder("m"), "flytta.txt", "data")
        val dst = tmp.newFolder("md")
        FileOps.transfer(listOf(src), dst, move = true) { _, _, _ -> }
        assertFalse(src.exists())
        assertEquals("data", File(dst, "flytta.txt").readText())
    }

    @Test fun cannotCopyFolderIntoItself() = runBlocking {
        val src = tmp.newFolder("self")
        val inner = File(src, "inner").apply { mkdir() }
        try {
            FileOps.transfer(listOf(src), inner, false) { _, _, _ -> }
            fail("borde ha stoppats")
        } catch (e: java.io.IOException) {
            // förväntat
        }
    }

    @Test fun deleteRecursive() = runBlocking {
        val d = tmp.newFolder("del")
        make(d, "a/b/c.txt")
        FileOps.deleteRecursive(d)
        assertFalse(d.exists())
    }

    @Test fun renameAndCreate() {
        val d = tmp.newFolder("r")
        val f = make(d, "gammal.txt")
        val n = FileOps.rename(f.path, "ny.txt")
        assertEquals("ny.txt", n.name)
        assertFalse(f.exists())
        FileOps.createFolder(d.path, "Mapp")
        assertTrue(File(d, "Mapp").isDirectory)
        try {
            FileOps.createFolder(d.path, "Mapp"); fail()
        } catch (e: FileAlreadyExistsException) { }
    }

    @Test fun searchFindsNested() = runBlocking {
        val d = tmp.newFolder("sok")
        make(d, "a/Semester.jpg"); make(d, "b/c/semester-2.mp4"); make(d, "annat.txt")
        val hits = FileOps.search(d, "semester", showHidden = false).map { it.name }.sorted()
        assertEquals(listOf("Semester.jpg", "semester-2.mp4"), hits)
    }

    @Test fun searchWithWildcards() = runBlocking {
        val d = tmp.newFolder("jokrar")
        make(d, "Rapport.DOCX"); make(d, "a/b/brev.docx"); make(d, "brev.docx.bak"); make(d, "docx-lista.txt")
        make(d, "rapport1.pdf"); make(d, "rapport12.pdf")
        fun names(q: String) = runBlocking { FileOps.search(d, q, showHidden = false).map { it.name }.sorted() }
        assertEquals(listOf("Rapport.DOCX", "brev.docx"), names("*.docx"))
        assertEquals(listOf("Rapport.DOCX", "brev.docx"), names("  *.DocX "))
        assertEquals(listOf("rapport1.pdf"), names("rapport?.pdf"))
        assertEquals(listOf("rapport1.pdf", "rapport12.pdf"), names("rapport*.pdf"))
        // Utan jokertecken: namnet ska innehålla texten
        assertEquals(listOf("Rapport.DOCX", "brev.docx", "brev.docx.bak", "docx-lista.txt"), names("docx"))
        assertEquals(listOf("brev.docx", "brev.docx.bak"), names("brev docx"))
        // Två mönster samtidigt
        assertEquals(listOf("Rapport.DOCX", "brev.docx", "rapport1.pdf", "rapport12.pdf"), names("*.docx *.pdf"))
        // Specialtecken i namn tolkas som vanliga tecken
        make(d, "a+b (1).txt")
        assertEquals(listOf("a+b (1).txt"), names("\"a+b (*).txt\""))
        assertEquals(emptyList<String>(), names(""))
        // Stjärna på båda sidor: texten var som helst i namnet
        make(d, "Trade-2025.pdf"); make(d, "x/mytrade.xlsx"); make(d, "trade"); make(d, "tra-de.txt")
        assertEquals(listOf("Trade-2025.pdf", "mytrade.xlsx", "trade"), names("*trade*"))
        assertEquals(listOf("Trade-2025.pdf", "trade"), names("trade*"))
        assertEquals(listOf("trade"), names("*trade")) // måste sluta på trade
        assertEquals(listOf("Trade-2025.pdf", "mytrade.xlsx"), names("*trade*.*"))
        // Citattecken runt mönstret, även mobilens typografiska “ ”
        assertEquals(listOf("Trade-2025.pdf", "mytrade.xlsx", "trade"), names("\"*trade*\""))
        assertEquals(listOf("Trade-2025.pdf", "mytrade.xlsx", "trade"), names("“*trade*”"))
        assertEquals(listOf("Trade-2025.pdf", "mytrade.xlsx", "trade"), names("'*trade*'"))
        assertEquals(listOf("Trade-2025.pdf", "mytrade.xlsx", "trade"), names("\"*trade*"))
        // Fras med mellanslag inom citattecken
        make(d, "min rapport.docx"); make(d, "rapport min.docx")
        assertEquals(listOf("min rapport.docx"), names("\"min rapport\""))
        assertEquals(listOf("min rapport.docx", "rapport min.docx"), names("min rapport"))
        // Mönster plus ord: Word-filer som innehåller "rapport"
        assertEquals(listOf("Rapport.DOCX", "min rapport.docx", "rapport min.docx"), names("*.docx rapport"))
    }

    @Test fun searchEveryExtension() = runBlocking {
        val d = tmp.newFolder("andelser")
        val exts = listOf("pdf", "docx", "doc", "xlsx", "xls", "pptx", "odt", "txt", "csv", "jpg", "jpeg", "png", "heic", "gif",
            "webp", "mp4", "mkv", "mov", "mp3", "m4a", "wav", "flac", "zip", "7z", "rar", "apk", "html", "json", "epub")
        exts.forEachIndexed { i, e ->
            make(d, "fil$i.$e")                  // direkt i mappen
            make(d, "under/djupt/Stor$i.${e.uppercase()}") // djupt ner, versaler
        }
        for (e in exts) {
            val star = FileOps.search(d, "*.$e", showHidden = false).map { it.name.lowercase() }
            // Exakt de två filerna med just den ändelsen, inget annat (t.ex. inte .doc för *.docx eller tvärtom)
            assertEquals("*.$e", 2, star.size)
            assertTrue("*.$e", star.all { it.endsWith(".$e") })
            val plain = FileOps.search(d, e, showHidden = false).map { it.name.lowercase() }
            assertTrue("$e", plain.count { it.endsWith(".$e") } == 2)
            val dot = FileOps.search(d, ".$e", showHidden = false).map { it.name.lowercase() }
            assertTrue(".$e", dot.count { it.endsWith(".$e") } == 2)
        }
    }

    @Test fun zipRoundTrip() = runBlocking {
        val d = tmp.newFolder("z")
        val folder = File(d, "Bilder").apply { mkdir() }
        make(folder, "1.txt", "ett"); make(folder, "sub/2.txt", "två")
        val zip = File(d, "Bilder.zip")
        Zip.pack(listOf(folder), zip) { _, _, _ -> }
        assertTrue(zip.length() > 0)
        val out = tmp.newFolder("ut")
        val res = Zip.unpack(zip, out) { _, _, _ -> }
        assertEquals("ett", File(res, "Bilder/1.txt").readText())
        assertEquals("två", File(res, "Bilder/sub/2.txt").readText())
    }

    @Test fun zipSlipIsRejected() = runBlocking {
        val d = tmp.newFolder("slip")
        val zip = File(d, "elak.zip")
        ZipOutputStream(zip.outputStream()).use {
            it.putNextEntry(ZipEntry("../../utanfor.txt")); it.write("x".toByteArray()); it.closeEntry()
        }
        try {
            Zip.unpack(zip, tmp.newFolder("mal")) { _, _, _ -> }
            fail("zip slip borde stoppas")
        } catch (e: java.io.IOException) { }
        assertFalse(File(d.parentFile, "utanfor.txt").exists())
    }
}
