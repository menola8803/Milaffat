package app.milaffat

import app.milaffat.fs.Categories
import app.milaffat.fs.Category
import app.milaffat.fs.DupMode
import app.milaffat.fs.Duplicates
import app.milaffat.fs.FileInfo
import app.milaffat.fs.StorageScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AnalysisTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun make(): File {
        val r = tmp.root
        val text = "hej ".repeat(400).toByteArray()
        File(r, "a.txt").apply { writeBytes(text); setLastModified(1_000_000) }
        File(r, "sub").mkdirs()
        File(r, "sub/a.txt").apply { writeBytes(text); setLastModified(2_000_000) }
        File(r, "sub/kopia.txt").apply { writeBytes(text); setLastModified(3_000_000) }
        File(r, "b.txt").apply { writeBytes(text.copyOf().also { it[5] = 'X'.code.toByte() }) }
        File(r, "film.mp4").writeBytes(ByteArray(5000))
        File(r, "bild.jpg").writeBytes(ByteArray(300))
        File(r, "app.apk").writeBytes(ByteArray(700))
        return r
    }

    @Test fun categories() {
        assertEquals(Category.VIDEO, Categories.of("Semester.MP4"))
        assertEquals(Category.IMAGES, Categories.of("IMG_1.heic"))
        assertEquals(Category.APPS, Categories.of("x.apk"))
        assertEquals(Category.DOCUMENTS, Categories.of("brev.docx"))
        assertEquals(Category.OTHER, Categories.of("utan-punkt"))
    }

    @Test fun scanCountsAndLargest() {
        val r = StorageScan.scan(make(), largestCount = 2)
        assertEquals(7, r.files)
        assertEquals(5000L, r.bytes[Category.VIDEO])
        assertEquals(4, r.counts[Category.DOCUMENTS])
        assertEquals(listOf("film.mp4"), r.largest.take(1).map { it.name })
        assertEquals(2, r.largest.size)
        assertEquals(listOf("app.apk"), r.apks.map { it.name })
    }

    @Test fun duplicatesByContentKeepOldest() {
        val groups = Duplicates.find(listOf(make()), DupMode.CONTENT)
        assertEquals(1, groups.size)
        val g = groups[0]
        assertEquals(listOf("a.txt", "a.txt", "kopia.txt"), g.files.map { it.name })
        assertEquals(1_000_000L, g.files.first().modified)
        assertEquals(1600L * 2, g.wasted)
        val del = Duplicates.autoSelect(groups, keepNewest = false)
        assertEquals(2, del.size)
        assertTrue(del.none { it.endsWith("/a.txt") && !it.contains("/sub/") })
        val delNew = Duplicates.autoSelect(groups, keepNewest = true)
        assertTrue(delNew.none { it.endsWith("kopia.txt") })
    }

    @Test fun duplicatesByNameAndSize() {
        val root = make()
        val byName = Duplicates.find(listOf(root), DupMode.NAME)
        assertEquals(listOf(2), byName.map { it.files.size })
        val bySize = Duplicates.find(listOf(root), DupMode.SIZE)
        assertEquals(4, bySize.first().files.size) // tre kopior + b.txt med samma storlek
    }

    @Test fun similarGroupsByHammingDistance() {
        fun f(n: String) = FileInfo("/x/$n", n, 1, 0)
        val items = listOf(
            f("a.jpg") to 0b1111_0000L,
            f("b.jpg") to 0b1111_0011L, // 2 bitar ifrån
            f("c.jpg") to -1L,          // helt annan
        )
        val g = Duplicates.similar(items)
        assertEquals(1, g.size)
        assertEquals(listOf("a.jpg", "b.jpg"), g[0].map { it.name })
    }
}
