package app.milaffat.ui.viewer

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/** Enkel modell av ett Word-dokument, tillräcklig för att visa det. */
sealed interface DocBlock

data class DocRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
)

data class DocParagraph(
    val runs: List<DocRun>,
    /** 0 = vanlig text, 1–6 = rubriknivå, -1 = titel */
    val heading: Int = 0,
    val listLevel: Int? = null,
    val center: Boolean = false,
) : DocBlock {
    val text: String get() = runs.joinToString("") { it.text }
}

data class DocTable(val rows: List<List<List<DocParagraph>>>) : DocBlock

data class DocImage(val zipPath: String) : DocBlock

data class DocxDocument(val blocks: List<DocBlock>, val file: File)

/** Läser .docx (Office Open XML) med Javas inbyggda XML-läsare. */
object DocxParser {
    private const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val A = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private const val REL = "http://schemas.openxmlformats.org/package/2006/relationships"

    fun parse(file: File): DocxDocument = ZipFile(file).use { zip ->
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            // Skydd mot XML-attacker: inga externa entiteter
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            isExpandEntityReferences = false
        }
        val builder = factory.newDocumentBuilder()
        val rels = HashMap<String, String>()
        zip.getEntry("word/_rels/document.xml.rels")?.let { e ->
            val doc = zip.getInputStream(e).use { builder.parse(it) }
            val list = doc.getElementsByTagNameNS(REL, "Relationship")
            for (i in 0 until list.length) {
                val el = list.item(i) as Element
                val target = el.getAttribute("Target")
                rels[el.getAttribute("Id")] = if (target.startsWith("/")) target.removePrefix("/") else "word/$target"
            }
        }
        val entry = zip.getEntry("word/document.xml") ?: throw IllegalArgumentException("Ingen word/document.xml")
        val doc = zip.getInputStream(entry).use { builder.parse(it) }
        val body = doc.getElementsByTagNameNS(W, "body").item(0) as? Element
            ?: return DocxDocument(emptyList(), file)
        val blocks = ArrayList<DocBlock>()
        for (child in body.children()) {
            when (child.localName) {
                "p" -> blocks += paragraphWithImages(child, rels)
                "tbl" -> blocks += table(child, rels)
            }
        }
        DocxDocument(blocks, file)
    }

    private fun Element.children(): List<Element> {
        val out = ArrayList<Element>()
        var n: Node? = firstChild
        while (n != null) {
            if (n is Element) out += n
            n = n.nextSibling
        }
        return out
    }

    private fun Element.child(name: String): Element? = children().firstOrNull { it.localName == name && it.namespaceURI == W }

    private fun Element.wAttr(name: String): String? =
        getAttributeNS(W, name).takeIf { it.isNotEmpty() }

    private fun isOn(el: Element?): Boolean {
        if (el == null) return false
        val v = el.wAttr("val") ?: return true
        return v != "0" && v != "false" && v != "none"
    }

    private fun paragraphWithImages(p: Element, rels: Map<String, String>): List<DocBlock> {
        val images = ArrayList<DocBlock>()
        val blips = p.getElementsByTagNameNS(A, "blip")
        for (i in 0 until blips.length) {
            val id = (blips.item(i) as Element).getAttributeNS(R, "embed")
            rels[id]?.let { images += DocImage(it) }
        }
        val para = paragraph(p)
        return if (para.runs.isNotEmpty() || images.isEmpty()) listOf(para) + images else images
    }

    fun paragraph(p: Element): DocParagraph {
        val pPr = p.child("pPr")
        val style = pPr?.child("pStyle")?.wAttr("val")?.lowercase().orEmpty()
        val heading = when {
            style == "title" -> -1
            style.startsWith("heading") -> style.removePrefix("heading").toIntOrNull()?.coerceIn(1, 6) ?: 1
            style.startsWith("rubrik") -> style.removePrefix("rubrik").toIntOrNull()?.coerceIn(1, 6) ?: 1
            else -> 0
        }
        val numPr = pPr?.child("numPr")
        val listLevel = numPr?.let { it.child("ilvl")?.wAttr("val")?.toIntOrNull() ?: 0 }
            ?: if (style.contains("list")) 0 else null
        val center = pPr?.child("jc")?.wAttr("val") == "center"
        val runs = ArrayList<DocRun>()
        fun collect(el: Element) {
            for (c in el.children()) {
                when (c.localName) {
                    "r" -> {
                        val rPr = c.child("rPr")
                        val bold = isOn(rPr?.child("b"))
                        val italic = isOn(rPr?.child("i"))
                        val underline = rPr?.child("u")?.let { isOn(it) } ?: false
                        val sb = StringBuilder()
                        for (t in c.children()) {
                            when (t.localName) {
                                "t" -> sb.append(t.textContent)
                                "tab" -> sb.append('\t')
                                "br", "cr" -> sb.append('\n')
                            }
                        }
                        if (sb.isNotEmpty()) runs += DocRun(sb.toString(), bold, italic, underline)
                    }
                    "hyperlink", "ins", "smartTag", "sdt", "sdtContent", "fldSimple" -> collect(c)
                }
            }
        }
        collect(p)
        return DocParagraph(runs, heading, listLevel, center)
    }

    private fun table(tbl: Element, rels: Map<String, String>): DocTable {
        val rows = tbl.children().filter { it.localName == "tr" }.map { tr ->
            tr.children().filter { it.localName == "tc" }.map { tc ->
                tc.children().filter { it.localName == "p" }.map { paragraph(it) }
            }
        }
        return DocTable(rows)
    }

    fun readEntry(file: File, path: String): ByteArray? = runCatching {
        ZipFile(file).use { z -> z.getEntry(path)?.let { e -> z.getInputStream(e).use { it.readBytes() } } }
    }.getOrNull()
}
