package app.milaffat

import app.milaffat.ui.viewer.DocParagraph
import app.milaffat.ui.viewer.DocTable
import app.milaffat.ui.viewer.DocxParser
import app.milaffat.update.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DocxAndUpdateTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun parsesHeadingBoldListAndTable() {
        val f = File(tmp.root, "test.docx")
        TestDocs.docx(f)
        val doc = DocxParser.parse(f)
        val paras = doc.blocks.filterIsInstance<DocParagraph>()
        assertEquals("Rubrik ett", paras[0].text)
        assertEquals(1, paras[0].heading)
        assertEquals("Vanlig text och fet text", paras[1].text)
        assertTrue(paras[1].runs.last().bold)
        assertEquals(0, paras[2].listLevel)
        val table = doc.blocks.filterIsInstance<DocTable>().single()
        assertEquals(2, table.rows.size)
        assertEquals("B2", table.rows[1][1][0].text)
    }

    @Test fun versionCompare() {
        assertTrue(Updater.compareVersions("1.0.10", "1.0.9") > 0)
        assertEquals("v1.0.46", Updater.tagFromLocation("https://github.com/menola8803/Milaffat/releases/tag/v1.0.46"))
        assertEquals(null, Updater.tagFromLocation("https://github.com/menola8803/Milaffat/releases"))
        assertEquals("v1.0.46", Updater.tagFromLocation("https://github.com/menola8803/Milaffat/releases/download/v1.0.46/Milaffat.apk"))
        assertTrue(Updater.compareVersions("v1.1", "1.0.99") > 0)
        assertEquals(0, Updater.compareVersions("1.0.9", "v1.0.9"))
        assertTrue(Updater.compareVersions("1.0.9", "1.0.12") < 0)
        assertEquals(0, Updater.compareVersions("1.0.9", "1.0.9-debug"))
    }
}
