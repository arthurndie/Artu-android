package com.hfatech.artu.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Word (.docx), Excel (.xlsx) and PowerPoint (.pptx) files written and read directly (they are zip files of XML),
 * so Artu needs no Office library and no Office app (port of p_office.py's create/read/append/replace).
 */
object Ooxml {
    private const val XML_HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
    private const val NS_W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val NS_R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val NS_S = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val NS_A = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private const val NS_P = "http://schemas.openxmlformats.org/presentationml/2006/main"
    private const val NS_PKG_REL = "http://schemas.openxmlformats.org/package/2006/relationships"
    private const val REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    // ----------------------------------------------------------------------------------------------- XML helpers
    private val BAD_XML = Regex("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\uFFFE\\uFFFF]")

    fun esc(s: String): String = BAD_XML.replace(s, "").replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;")

    fun unesc(s: String): String = s.replace(Regex("&#x([0-9a-fA-F]+);")) { String(Character.toChars(it.groupValues[1].toInt(16))) }
        .replace(Regex("&#(\\d+);")) { String(Character.toChars(it.groupValues[1].toInt())) }
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    private fun now(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())

    private fun coreProps(title: String) = XML_HEAD +
        "<cp:coreProperties xmlns:cp=\"http://schemas.openxmlformats.org/package/2006/metadata/core-properties\" " +
        "xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:dcterms=\"http://purl.org/dc/terms/\" " +
        "xmlns:dcmitype=\"http://purl.org/dc/dcmitype/\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">" +
        "<dc:title>${esc(title)}</dc:title><dc:creator>Artu</dc:creator><cp:lastModifiedBy>Artu</cp:lastModifiedBy>" +
        "<dcterms:created xsi:type=\"dcterms:W3CDTF\">${now()}</dcterms:created>" +
        "<dcterms:modified xsi:type=\"dcterms:W3CDTF\">${now()}</dcterms:modified></cp:coreProperties>"

    private val APP_PROPS = XML_HEAD + "<Properties xmlns=\"http://schemas.openxmlformats.org/officeDocument/2006/extended-properties\" " +
        "xmlns:vt=\"http://schemas.openxmlformats.org/officeDocument/2006/docPropsVTypes\"><Application>Artu</Application></Properties>"

    private fun rootRels() = XML_HEAD + "<Relationships xmlns=\"$NS_PKG_REL\">" +
        "<Relationship Id=\"rId1\" Type=\"$REL/officeDocument\" Target=\"%s\"/>" +
        "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties\" Target=\"docProps/core.xml\"/>" +
        "<Relationship Id=\"rId3\" Type=\"$REL/extended-properties\" Target=\"docProps/app.xml\"/></Relationships>"

    private fun contentTypes(overrides: List<Pair<String, String>>) = XML_HEAD +
        "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        overrides.joinToString("") { "<Override PartName=\"${it.first}\" ContentType=\"${it.second}\"/>" } +
        "<Override PartName=\"/docProps/core.xml\" ContentType=\"application/vnd.openxmlformats-package.core-properties+xml\"/>" +
        "<Override PartName=\"/docProps/app.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.extended-properties+xml\"/>" +
        "</Types>"

    /** Write a zip with [Content_Types].xml first (some readers need it). */
    fun writeZip(out: File, parts: Map<String, ByteArray>) {
        out.parentFile?.mkdirs()
        val tmp = File(out.parentFile, ".${out.name}.part")
        ZipOutputStream(FileOutputStream(tmp)).use { z ->
            val order = parts.keys.sortedBy { if (it == "[Content_Types].xml") 0 else if (it.startsWith("_rels/")) 1 else 2 }
            for (name in order) {
                z.putNextEntry(ZipEntry(name))
                z.write(parts[name]!!)
                z.closeEntry()
            }
        }
        if (out.exists()) out.delete()
        if (!tmp.renameTo(out)) {
            tmp.copyTo(out, overwrite = true)
            tmp.delete()
        }
    }

    fun readZip(f: File): LinkedHashMap<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        ZipFile(f).use { z ->
            for (e in z.entries()) {
                if (e.isDirectory) continue
                if (e.size > 50_000_000) throw IllegalStateException("part ${e.name} is too big")
                z.getInputStream(e).use { s ->
                    val bos = ByteArrayOutputStream()
                    s.copyTo(bos)
                    out[e.name] = bos.toByteArray()
                }
            }
        }
        return out
    }

    private fun String.bytes() = toByteArray(Charsets.UTF_8)
    private fun ByteArray.text() = String(this, Charsets.UTF_8)

    // ----------------------------------------------------------------------------------------------- Word
    private fun runs(text: String, extra: String = ""): String {
        // **bold** pieces become bold runs
        val out = StringBuilder()
        val parts = text.split("**")
        parts.forEachIndexed { i, piece ->
            if (piece.isEmpty()) return@forEachIndexed
            val bold = i % 2 == 1 && parts.size > 2
            val rpr = (if (bold) "<w:b/>" else "") + extra
            out.append("<w:r>").append(if (rpr.isNotEmpty()) "<w:rPr>$rpr</w:rPr>" else "")
                .append("<w:t xml:space=\"preserve\">").append(esc(piece)).append("</w:t></w:r>")
        }
        return out.toString()
    }

    private fun para(text: String, style: String? = null, num: Int? = null): String {
        val ppr = StringBuilder()
        if (style != null) ppr.append("<w:pStyle w:val=\"$style\"/>")
        if (num != null) ppr.append("<w:numPr><w:ilvl w:val=\"0\"/><w:numId w:val=\"$num\"/></w:numPr>")
        return "<w:p>" + (if (ppr.isNotEmpty()) "<w:pPr>$ppr</w:pPr>" else "") + runs(text) + "</w:p>"
    }

    /** Markdown-light: "# " headings, "- " bullets, "1. " numbers, everything else paragraphs. */
    fun docxParagraphs(text: String, withNumbering: Boolean = true): Pair<String, Int> {
        val sb = StringBuilder()
        var n = 0
        for (line in text.replace("\r\n", "\n").split("\n")) {
            val s = line.trim()
            if (s.isEmpty()) continue
            n++
            val h = Regex("^(#{1,3})\\s+(.*)").find(s)
            when {
                h != null -> sb.append(para(h.groupValues[2], "Heading${h.groupValues[1].length}"))
                Regex("^[-*•]\\s+").containsMatchIn(s) -> {
                    val t = s.replace(Regex("^[-*•]\\s+"), "")
                    sb.append(if (withNumbering) para(t, "ListParagraph", 1) else para("• $t"))
                }
                Regex("^\\d+[.)]\\s+").containsMatchIn(s) -> {
                    val t = s.replace(Regex("^\\d+[.)]\\s+"), "")
                    sb.append(if (withNumbering) para(t, "ListParagraph", 2) else para(s))
                }
                else -> sb.append(para(s))
            }
        }
        return sb.toString() to n
    }

    private fun docxStyles(font: String, sizePt: Int): String {
        val f = esc(font)
        fun heading(id: Int, sz: Int, color: String) =
            "<w:style w:type=\"paragraph\" w:styleId=\"Heading$id\"><w:name w:val=\"heading $id\"/><w:basedOn w:val=\"Normal\"/>" +
                "<w:next w:val=\"Normal\"/><w:uiPriority w:val=\"9\"/><w:qFormat/><w:pPr><w:keepNext/><w:spacing w:before=\"240\" w:after=\"80\"/>" +
                "<w:outlineLvl w:val=\"${id - 1}\"/></w:pPr><w:rPr><w:b/><w:color w:val=\"$color\"/><w:sz w:val=\"$sz\"/></w:rPr></w:style>"
        return XML_HEAD + "<w:styles xmlns:w=\"$NS_W\"><w:docDefaults><w:rPrDefault><w:rPr>" +
            "<w:rFonts w:ascii=\"$f\" w:hAnsi=\"$f\" w:eastAsia=\"$f\" w:cs=\"$f\"/><w:sz w:val=\"${sizePt * 2}\"/><w:szCs w:val=\"${sizePt * 2}\"/>" +
            "<w:lang w:val=\"en-GB\"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after=\"160\" w:line=\"264\" w:lineRule=\"auto\"/>" +
            "</w:pPr></w:pPrDefault></w:docDefaults>" +
            "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/><w:qFormat/></w:style>" +
            "<w:style w:type=\"paragraph\" w:styleId=\"Title\"><w:name w:val=\"Title\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/>" +
            "<w:uiPriority w:val=\"10\"/><w:qFormat/><w:pPr><w:spacing w:after=\"240\"/></w:pPr><w:rPr><w:b/><w:color w:val=\"2E2958\"/>" +
            "<w:sz w:val=\"48\"/></w:rPr></w:style>" +
            heading(1, 32, "3A3470") + heading(2, 28, "3A3470") + heading(3, 24, "473F88") +
            "<w:style w:type=\"paragraph\" w:styleId=\"ListParagraph\"><w:name w:val=\"List Paragraph\"/><w:basedOn w:val=\"Normal\"/>" +
            "<w:uiPriority w:val=\"34\"/><w:qFormat/><w:pPr><w:spacing w:after=\"60\"/><w:ind w:left=\"720\"/></w:pPr></w:style>" +
            "<w:style w:type=\"character\" w:default=\"1\" w:styleId=\"DefaultParagraphFont\"><w:name w:val=\"Default Paragraph Font\"/>" +
            "<w:uiPriority w:val=\"1\"/><w:semiHidden/><w:unhideWhenUsed/></w:style></w:styles>"
    }

    private val DOCX_NUMBERING = XML_HEAD + "<w:numbering xmlns:w=\"$NS_W\">" +
        "<w:abstractNum w:abstractNumId=\"0\"><w:multiLevelType w:val=\"singleLevel\"/><w:lvl w:ilvl=\"0\"><w:start w:val=\"1\"/>" +
        "<w:numFmt w:val=\"bullet\"/><w:lvlText w:val=\"•\"/><w:lvlJc w:val=\"left\"/><w:pPr><w:ind w:left=\"720\" w:hanging=\"360\"/></w:pPr></w:lvl></w:abstractNum>" +
        "<w:abstractNum w:abstractNumId=\"1\"><w:multiLevelType w:val=\"singleLevel\"/><w:lvl w:ilvl=\"0\"><w:start w:val=\"1\"/>" +
        "<w:numFmt w:val=\"decimal\"/><w:lvlText w:val=\"%1.\"/><w:lvlJc w:val=\"left\"/><w:pPr><w:ind w:left=\"720\" w:hanging=\"360\"/></w:pPr></w:lvl></w:abstractNum>" +
        "<w:num w:numId=\"1\"><w:abstractNumId w:val=\"0\"/></w:num><w:num w:numId=\"2\"><w:abstractNumId w:val=\"1\"/></w:num></w:numbering>"

    /** Create a Word document. Returns the number of paragraphs written. */
    fun writeDocx(out: File, title: String?, text: String, font: String = "Calibri", sizePt: Int = 11): Int {
        val (body, n) = docxParagraphs(text)
        val head = if (!title.isNullOrBlank()) para(title, "Title") else ""
        val doc = XML_HEAD + "<w:document xmlns:w=\"$NS_W\" xmlns:r=\"$NS_R\"><w:body>" + head + body +
            "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\" " +
            "w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>"
        val docRels = XML_HEAD + "<Relationships xmlns=\"$NS_PKG_REL\">" +
            "<Relationship Id=\"rId1\" Type=\"$REL/styles\" Target=\"styles.xml\"/>" +
            "<Relationship Id=\"rId2\" Type=\"$REL/numbering\" Target=\"numbering.xml\"/></Relationships>"
        val types = contentTypes(listOf(
            "/word/document.xml" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml",
            "/word/styles.xml" to "application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml",
            "/word/numbering.xml" to "application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml",
        ))
        writeZip(out, linkedMapOf(
            "[Content_Types].xml" to types.bytes(),
            "_rels/.rels" to rootRels().format("word/document.xml").bytes(),
            "word/document.xml" to doc.bytes(),
            "word/_rels/document.xml.rels" to docRels.bytes(),
            "word/styles.xml" to docxStyles(font, sizePt).bytes(),
            "word/numbering.xml" to DOCX_NUMBERING.bytes(),
            "docProps/core.xml" to coreProps(title ?: out.nameWithoutExtension).bytes(),
            "docProps/app.xml" to APP_PROPS.bytes(),
        ))
        return n + if (head.isNotEmpty()) 1 else 0
    }

    private val W_P = Regex("<w:p[ >].*?</w:p>|<w:p/>", RegexOption.DOT_MATCHES_ALL)
    private val W_T = Regex("<w:t(?: [^>]*)?>(.*?)</w:t>|<w:tab/>|<w:br/>|<w:cr/>", RegexOption.DOT_MATCHES_ALL)

    private fun paragraphText(p: String): String = W_T.findAll(p).joinToString("") {
        when {
            it.value.startsWith("<w:tab") -> "\t"
            it.value.startsWith("<w:br") || it.value.startsWith("<w:cr") -> "\n"
            else -> unesc(it.groupValues[1])
        }
    }

    fun docxText(f: File): String {
        val doc = readZip(f)["word/document.xml"]?.text() ?: throw IllegalArgumentException("not a Word document")
        return W_P.findAll(doc).map { paragraphText(it.value) }.filter { it.isNotBlank() }.joinToString("\n")
    }

    /** Add paragraphs at the end of an existing Word document. */
    fun appendDocx(f: File, title: String?, text: String): Int {
        val parts = readZip(f)
        val doc = parts["word/document.xml"]?.text() ?: throw IllegalArgumentException("not a Word document")
        val hasNumbering = "word/numbering.xml" in parts && Regex("w:numId=\"1\"").containsMatchIn(parts["word/numbering.xml"]!!.text())
        val (body, n) = docxParagraphs(text, withNumbering = hasNumbering && "word/numbering.xml" in parts && writtenByArtu(parts))
        val add = (if (!title.isNullOrBlank()) para(title, "Heading1") else "") + body
        if (add.isEmpty()) return 0
        val at = doc.lastIndexOf("<w:sectPr").takeIf { it > doc.lastIndexOf("</w:p>") } ?: doc.lastIndexOf("</w:body>")
        if (at < 0) throw IllegalArgumentException("this Word document has an unusual layout")
        parts["word/document.xml"] = (doc.substring(0, at) + add + doc.substring(at)).bytes()
        writeZip(f, parts)
        return n
    }

    private fun writtenByArtu(parts: Map<String, ByteArray>) = parts["docProps/app.xml"]?.text()?.contains("<Application>Artu</Application>") == true

    /** Replace words everywhere in a Word document. Returns how many times they were replaced. */
    fun replaceDocx(f: File, find: String, replaceWith: String): Int {
        if (find.isEmpty()) return 0
        val parts = readZip(f)
        var count = 0
        for (name in parts.keys.toList()) {
            if (!(name == "word/document.xml" || Regex("word/(header|footer)\\d*\\.xml").matches(name))) continue
            val xml = parts[name]!!.text()
            val newXml = W_P.replace(xml) { m ->
                val p = m.value
                val full = paragraphText(p)
                if (find !in full) return@replace p
                count += full.split(find).size - 1
                // words inside one piece of text: replace there, keeping the formatting
                var changed = Regex("(<w:t(?: [^>]*)?>)(.*?)(</w:t>)", RegexOption.DOT_MATCHES_ALL).replace(p) { t ->
                    val inner = unesc(t.groupValues[2])
                    if (find in inner) t.groupValues[1] + esc(inner.replace(find, replaceWith)) + t.groupValues[3] else t.value
                }
                if (find in paragraphText(changed)) { // split across pieces: write the whole paragraph in its first piece
                    val newText = paragraphText(changed).replace(find, replaceWith)
                    var first = true
                    changed = Regex("(<w:t(?: [^>]*)?>)(.*?)(</w:t>)", RegexOption.DOT_MATCHES_ALL).replace(changed) { t ->
                        if (first) {
                            first = false
                            "<w:t xml:space=\"preserve\">" + esc(newText) + "</w:t>"
                        } else {
                            "<w:t></w:t>"
                        }
                    }
                }
                changed
            }
            parts[name] = newXml.bytes()
        }
        if (count > 0) writeZip(f, parts)
        return count
    }

    // ----------------------------------------------------------------------------------------------- Excel
    fun colName(i: Int): String {
        var n = i + 1
        val sb = StringBuilder()
        while (n > 0) {
            val r = (n - 1) % 26
            sb.insert(0, ('A' + r))
            n = (n - 1) / 26
        }
        return sb.toString()
    }

    fun colIndex(letters: String): Int = letters.uppercase().fold(0) { acc, c -> acc * 26 + (c - 'A' + 1) } - 1

    /** "B12" -> (col 1, row 11), zero-based. */
    fun cellRef(ref: String): Pair<Int, Int>? {
        val m = Regex("^\\$?([A-Za-z]{1,3})\\$?(\\d{1,7})$").find(ref.trim()) ?: return null
        return colIndex(m.groupValues[1]) to (m.groupValues[2].toInt() - 1)
    }

    /** Typed value from text the AI sent: numbers become numbers, "=SUM(…)" stays a formula. */
    fun value(v: Any?): Any? {
        if (v == null || v is Number || v is Boolean) return v
        val s = v.toString().trim()
        if (s.startsWith("=")) return s
        if (Regex("-?\\d+").matches(s) && !(s.length > 1 && s.trimStart('-').startsWith("0"))) return s.toLongOrNull() ?: s
        if (Regex("-?\\d+[.,]\\d+").matches(s)) return s.replace(",", ".").toDouble()
        return v.toString()
    }

    class Sheet(val name: String, val rows: MutableList<MutableList<Any?>>)

    private fun safeSheetName(s: String) = s.replace(Regex("[\\[\\]:*?/\\\\]"), " ").trim().take(31).ifEmpty { "Sheet1" }

    private fun numText(d: Double): String = if (d == Math.floor(d) && Math.abs(d) < 1e15) d.toLong().toString() else d.toString()

    private fun cellXml(ref: String, v: Any?, style: Int, grid: (Int, Int) -> Any?): String {
        val s = if (style > 0) " s=\"$style\"" else ""
        return when (v) {
            null -> ""
            is Number -> "<c r=\"$ref\"$s><v>${numText(v.toDouble())}</v></c>"
            is Boolean -> "<c r=\"$ref\"$s t=\"b\"><v>${if (v) 1 else 0}</v></c>"
            is String -> if (v.startsWith("=") && v.length > 1) {
                val cached = Formula.eval(v.substring(1), grid)
                "<c r=\"$ref\"$s><f>${esc(v.substring(1))}</f>" + (if (cached != null) "<v>${numText(cached)}</v>" else "") + "</c>"
            } else {
                "<c r=\"$ref\"$s t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(v)}</t></is></c>"
            }
            else -> "<c r=\"$ref\"$s t=\"inlineStr\"><is><t>${esc(v.toString())}</t></is></c>"
        }
    }

    /** Add a "Total" row under a table: =SUM over every numeric column (the first row is the header). */
    fun withTotal(rows: List<List<Any?>>, label: String = "Total"): List<List<Any?>> {
        if (rows.size < 2) return rows
        val width = rows.maxOf { it.size }
        val last = rows.size // 1-based number of the last data row
        val total = ArrayList<Any?>()
        for (c in 0 until width) {
            val numeric = rows.drop(1).any { r -> r.getOrNull(c) is Number }
            total.add(
                when {
                    c == 0 && !numeric -> label
                    numeric -> "=SUM(${colName(c)}2:${colName(c)}$last)"
                    else -> null
                },
            )
        }
        if (total[0] == null) total[0] = label
        return rows + listOf(total)
    }

    /** Create an Excel workbook with one sheet. The first row is the header (bold). */
    fun writeXlsx(out: File, sheetName: String, rows0: List<List<Any?>>, total: Boolean = false) {
        val rows = (if (total) withTotal(rows0.map { r -> r.map { value(it) } }) else rows0.map { r -> r.map { value(it) } })
        val grid = { c: Int, r: Int -> rows.getOrNull(r)?.getOrNull(c) }
        val width = rows.maxOfOrNull { it.size } ?: 0
        val cols = (0 until width).joinToString("") { c ->
            val w = rows.maxOf { r -> (r.getOrNull(c)?.toString() ?: "").let { if (it.startsWith("=")) 10 else it.length } }.coerceIn(8, 60) + 2
            "<col min=\"${c + 1}\" max=\"${c + 1}\" width=\"$w\" customWidth=\"1\"/>"
        }
        val data = StringBuilder()
        rows.forEachIndexed { r, row ->
            data.append("<row r=\"${r + 1}\">")
            row.forEachIndexed { c, v ->
                val bold = r == 0 || (total && r == rows.size - 1)
                data.append(cellXml(colName(c) + (r + 1), v, if (bold && v != null) 1 else 0, grid))
            }
            data.append("</row>")
        }
        val sheet = XML_HEAD + "<worksheet xmlns=\"$NS_S\" xmlns:r=\"$NS_R\">" +
            (if (width > 0) "<cols>$cols</cols>" else "") + "<sheetData>$data</sheetData></worksheet>"
        val workbook = XML_HEAD + "<workbook xmlns=\"$NS_S\" xmlns:r=\"$NS_R\"><sheets><sheet name=\"${esc(safeSheetName(sheetName))}\" " +
            "sheetId=\"1\" r:id=\"rId1\"/></sheets><calcPr calcId=\"191029\" fullCalcOnLoad=\"1\"/></workbook>"
        val wbRels = XML_HEAD + "<Relationships xmlns=\"$NS_PKG_REL\">" +
            "<Relationship Id=\"rId1\" Type=\"$REL/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
            "<Relationship Id=\"rId2\" Type=\"$REL/styles\" Target=\"styles.xml\"/></Relationships>"
        val styles = XML_HEAD + "<styleSheet xmlns=\"$NS_S\"><fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font>" +
            "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts><fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill>" +
            "<fill><patternFill patternType=\"gray125\"/></fill></fills><borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>" +
            "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
            "<cellXfs count=\"2\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>" +
            "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/></cellXfs>" +
            "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>"
        val types = contentTypes(listOf(
            "/xl/workbook.xml" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml",
            "/xl/worksheets/sheet1.xml" to "application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml",
            "/xl/styles.xml" to "application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml",
        ))
        writeZip(out, linkedMapOf(
            "[Content_Types].xml" to types.bytes(),
            "_rels/.rels" to rootRels().format("xl/workbook.xml").bytes(),
            "xl/workbook.xml" to workbook.bytes(),
            "xl/_rels/workbook.xml.rels" to wbRels.bytes(),
            "xl/worksheets/sheet1.xml" to sheet.bytes(),
            "xl/styles.xml" to styles.bytes(),
            "docProps/core.xml" to coreProps(out.nameWithoutExtension).bytes(),
            "docProps/app.xml" to APP_PROPS.bytes(),
        ))
    }

    private val C_TAG = Regex("<c ([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL)
    private fun attr(attrs: String, name: String) = Regex("(?:^|\\s)$name=\"([^\"]*)\"").find(attrs)?.groupValues?.get(1)

    private fun sheetPaths(parts: Map<String, ByteArray>): List<Pair<String, String>> {
        val wb = parts["xl/workbook.xml"]?.text() ?: throw IllegalArgumentException("not an Excel workbook")
        val rels = parts["xl/_rels/workbook.xml.rels"]?.text() ?: ""
        val targets = Regex("<Relationship ([^>]*)/?>").findAll(rels).associate { m ->
            (attr(m.groupValues[1], "Id") ?: "") to (attr(m.groupValues[1], "Target") ?: "")
        }
        return Regex("<sheet ([^>]*)/?>").findAll(wb).map { m ->
            val a = m.groupValues[1]
            val t = targets[attr(a, "r:id") ?: ""] ?: ""
            unesc(attr(a, "name") ?: "Sheet") to (if (t.startsWith("/")) t.removePrefix("/") else "xl/" + t.removePrefix("./"))
        }.toList()
    }

    private fun sharedStrings(parts: Map<String, ByteArray>): List<String> {
        val xml = parts["xl/sharedStrings.xml"]?.text() ?: return emptyList()
        return Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(xml).map { si ->
            Regex("<t(?: [^>]*)?>(.*?)</t>", RegexOption.DOT_MATCHES_ALL).findAll(si.groupValues[1]).joinToString("") { unesc(it.groupValues[1]) }
        }.toList()
    }

    /** All sheets as grids of values ("=…" for formulas without a stored value). */
    fun readXlsx(f: File): List<Sheet> {
        val parts = readZip(f)
        val shared = sharedStrings(parts)
        return sheetPaths(parts).map { (name, path) ->
            val xml = parts[path]?.text() ?: ""
            val rows = ArrayList<MutableList<Any?>>()
            for (m in C_TAG.findAll(xml)) {
                val a = m.groupValues[1]
                val inner = m.groupValues.getOrNull(2) ?: ""
                val (c, r) = cellRef(attr(a, "r") ?: continue) ?: continue
                val t = attr(a, "t")
                val v = Regex("<v>(.*?)</v>", RegexOption.DOT_MATCHES_ALL).find(inner)?.groupValues?.get(1)?.let { unesc(it) }
                val fml = Regex("<f(?: [^>]*)?>(.*?)</f>", RegexOption.DOT_MATCHES_ALL).find(inner)?.groupValues?.get(1)?.let { unesc(it) }
                val value: Any? = when {
                    t == "s" -> v?.toIntOrNull()?.let { shared.getOrNull(it) }
                    t == "inlineStr" -> Regex("<t(?: [^>]*)?>(.*?)</t>", RegexOption.DOT_MATCHES_ALL).findAll(inner).joinToString("") { unesc(it.groupValues[1]) }
                    t == "b" -> v == "1"
                    t == "str" || t == "e" -> v
                    v != null -> v.toLongOrNull() ?: v.toDoubleOrNull() ?: v
                    fml != null -> "=$fml"
                    else -> null
                }
                while (rows.size <= r) rows.add(ArrayList())
                val row = rows[r]
                while (row.size <= c) row.add(null)
                row[c] = value
            }
            Sheet(name, rows)
        }
    }

    fun xlsxText(f: File): String = readXlsx(f).joinToString("\n\n") { s ->
        "[${s.name}]\n" + s.rows.joinToString("\n") { r -> r.joinToString("\t") { it?.toString() ?: "" } }.trim()
    }

    /**
     * Change an existing workbook: write one cell or append rows to a sheet (created if missing in Artu's own files).
     * Every other part of the file is kept as it was.
     */
    fun editXlsx(f: File, sheet: String?, cell: String?, cellValue: Any?, appendRows: List<List<Any?>>?): Map<String, Any?> {
        val parts = readZip(f)
        val sheets = sheetPaths(parts)
        val target = (if (sheet.isNullOrBlank()) sheets.firstOrNull() else sheets.firstOrNull { it.first.equals(sheet, true) })
            ?: return jobj("done" to false, "reason" to "no sheet called “$sheet”", "sheets" to sheets.map { it.first })
        val path = target.second
        val xml = parts[path]?.text() ?: return jobj("done" to false, "reason" to "the sheet could not be read")
        val shared = sharedStrings(parts)
        // read the existing cells (raw XML kept for cells we do not change)
        val raw = java.util.TreeMap<Int, java.util.TreeMap<Int, String>>()
        val values = HashMap<Pair<Int, Int>, Any?>()
        for (m in C_TAG.findAll(xml.substringAfter("<sheetData", "").substringBefore("</sheetData>"))) {
            val (c, r) = cellRef(attr(m.groupValues[1], "r") ?: continue) ?: continue
            raw.getOrPut(r) { java.util.TreeMap() }[c] = m.value
            val inner = m.groupValues.getOrNull(2) ?: ""
            val t = attr(m.groupValues[1], "t")
            val v = Regex("<v>(.*?)</v>").find(inner)?.groupValues?.get(1)
            values[c to r] = if (t == "s") v?.toIntOrNull()?.let { shared.getOrNull(it) } else v?.toDoubleOrNull() ?: v
        }
        val grid = { c: Int, r: Int -> values[c to r] }
        fun put(c: Int, r: Int, v: Any?) {
            values[c to r] = if (v is String && v.startsWith("=")) Formula.eval(v.substring(1), grid) else v
            val x = cellXml(colName(c) + (r + 1), v, 0, grid)
            if (x.isEmpty()) raw[r]?.remove(c) else raw.getOrPut(r) { java.util.TreeMap() }[c] = x
        }
        var added = 0
        if (!cell.isNullOrBlank()) {
            val (c, r) = cellRef(cell) ?: return jobj("done" to false, "reason" to "give one cell, like B2")
            put(c, r, value(cellValue))
        }
        if (!appendRows.isNullOrEmpty()) {
            var r = (raw.keys.maxOrNull() ?: -1) + 1
            for (row in appendRows) {
                row.forEachIndexed { c, v -> put(c, r, value(v)) }
                r++
                added++
            }
        }
        val sd = StringBuilder("<sheetData>")
        for ((r, cells) in raw) {
            if (cells.isEmpty()) continue
            sd.append("<row r=\"${r + 1}\">")
            cells.values.forEach { sd.append(it) }
            sd.append("</row>")
        }
        sd.append("</sheetData>")
        val newXml = Regex("<sheetData\\s*/>|<sheetData>.*?</sheetData>", RegexOption.DOT_MATCHES_ALL).replace(xml, Regex.escapeReplacement(sd.toString()))
            .replace(Regex("<dimension [^>]*/>"), "")
        parts[path] = newXml.bytes()
        // make Excel recalculate formulas when the file opens
        parts["xl/workbook.xml"]?.text()?.let { wb ->
            val updated = when {
                "fullCalcOnLoad" in wb -> wb
                "<calcPr" in wb -> wb.replaceFirst("<calcPr", "<calcPr fullCalcOnLoad=\"1\"")
                "</definedNames>" in wb -> wb.replaceFirst("</definedNames>", "</definedNames><calcPr fullCalcOnLoad=\"1\"/>")
                else -> wb.replaceFirst("</sheets>", "</sheets><calcPr fullCalcOnLoad=\"1\"/>")
            }
            parts["xl/workbook.xml"] = updated.bytes()
        }
        parts.remove("xl/calcChain.xml")?.let {
            parts["[Content_Types].xml"] = parts["[Content_Types].xml"]!!.text().replace(Regex("<Override PartName=\"/xl/calcChain.xml\"[^>]*/>"), "").bytes()
            parts["xl/_rels/workbook.xml.rels"]?.let { r ->
                parts["xl/_rels/workbook.xml.rels"] = r.text().replace(Regex("<Relationship [^>]*calcChain[^>]*/>"), "").bytes()
            }
        }
        writeZip(f, parts)
        return jobj("done" to true, "saved" to f.absolutePath, "sheet" to target.first, "added_rows" to added,
            "total_rows" to (raw.keys.maxOrNull()?.plus(1) ?: 0))
    }

    // ----------------------------------------------------------------------------------------------- PowerPoint
    private const val PNS = "xmlns:a=\"$NS_A\" xmlns:r=\"$NS_R\" xmlns:p=\"$NS_P\""
    private const val GRP = "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr><a:xfrm>" +
        "<a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>"

    private fun textBox(id: Int, name: String, x: Long, y: Long, cx: Long, cy: Long, paragraphs: String, anchor: String = "t") =
        "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"${esc(name)}\"/><p:cNvSpPr txBox=\"1\"/><p:nvPr/></p:nvSpPr>" +
            "<p:spPr><a:xfrm><a:off x=\"$x\" y=\"$y\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>" +
            "<a:noFill/></p:spPr><p:txBody><a:bodyPr wrap=\"square\" lIns=\"91440\" tIns=\"45720\" rIns=\"91440\" bIns=\"45720\" anchor=\"$anchor\">" +
            "<a:normAutofit/></a:bodyPr><a:lstStyle/>$paragraphs</p:txBody></p:sp>"

    private fun aPara(text: String, size: Int, color: String, bold: Boolean = false, bullet: Boolean = false, center: Boolean = false): String {
        val ppr = when {
            bullet -> "<a:pPr marL=\"342900\" indent=\"-342900\"><a:spcBef><a:spcPts val=\"600\"/></a:spcBef><a:buFont typeface=\"Arial\"/><a:buChar char=\"•\"/></a:pPr>"
            center -> "<a:pPr algn=\"ctr\"/>"
            else -> ""
        }
        return "<a:p>$ppr<a:r><a:rPr lang=\"en-US\" sz=\"$size\"${if (bold) " b=\"1\"" else ""} dirty=\"0\"><a:solidFill><a:srgbClr val=\"$color\"/></a:solidFill>" +
            "</a:rPr><a:t>${esc(text)}</a:t></a:r></a:p>"
    }

    /** One slide: a title slide (bullets empty, subtitle optional) or a title + bullets slide. */
    fun slideXml(title: String, bullets: List<String>, subtitle: String? = null, cover: Boolean = false): String {
        val shapes = if (cover) {
            textBox(2, "Title", 838200, 2130000, 10515600, 1470000, aPara(title, 4800, "FFFFFF", bold = true, center = true), "b") +
                (if (!subtitle.isNullOrBlank()) textBox(3, "Subtitle", 838200, 3720000, 10515600, 1000000, aPara(subtitle, 2400, "CFC9F5", center = true)) else "")
        } else {
            textBox(2, "Title", 609600, 365125, 10972800, 1000000, aPara(title, 3600, "2E2958", bold = true), "b") +
                textBox(3, "Content", 609600, 1500000, 10972800, 4700000,
                    bullets.ifEmpty { listOf(" ") }.joinToString("") { aPara(it, 2200, "262248", bullet = it.isNotBlank()) })
        }
        val bg = if (cover) "<p:bg><p:bgPr><a:solidFill><a:srgbClr val=\"1B1833\"/></a:solidFill><a:effectLst/></p:bgPr></p:bg>" else ""
        return XML_HEAD + "<p:sld $PNS><p:cSld>$bg<p:spTree>$GRP$shapes</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>"
    }

    private val THEME = XML_HEAD + "<a:theme xmlns:a=\"$NS_A\" name=\"Artu\"><a:themeElements><a:clrScheme name=\"Artu\">" +
        "<a:dk1><a:srgbClr val=\"1B1833\"/></a:dk1><a:lt1><a:srgbClr val=\"FFFFFF\"/></a:lt1><a:dk2><a:srgbClr val=\"2E2958\"/></a:dk2>" +
        "<a:lt2><a:srgbClr val=\"F3F0FF\"/></a:lt2><a:accent1><a:srgbClr val=\"8B7DFF\"/></a:accent1><a:accent2><a:srgbClr val=\"F97316\"/></a:accent2>" +
        "<a:accent3><a:srgbClr val=\"6FE3C1\"/></a:accent3><a:accent4><a:srgbClr val=\"FF9ECB\"/></a:accent4><a:accent5><a:srgbClr val=\"2563EB\"/></a:accent5>" +
        "<a:accent6><a:srgbClr val=\"10B981\"/></a:accent6><a:hlink><a:srgbClr val=\"6A57F0\"/></a:hlink><a:folHlink><a:srgbClr val=\"954F72\"/></a:folHlink>" +
        "</a:clrScheme><a:fontScheme name=\"Artu\"><a:majorFont><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:majorFont>" +
        "<a:minorFont><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:minorFont></a:fontScheme>" +
        "<a:fmtScheme name=\"Artu\"><a:fillStyleLst><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>" +
        "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:fillStyleLst><a:lnStyleLst><a:ln w=\"6350\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln>" +
        "<a:ln w=\"12700\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln><a:ln w=\"19050\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:ln>" +
        "</a:lnStyleLst><a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle><a:effectStyle><a:effectLst/></a:effectStyle>" +
        "<a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst><a:bgFillStyleLst><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>" +
        "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill></a:bgFillStyleLst>" +
        "</a:fmtScheme></a:themeElements><a:objectDefaults/><a:extraClrSchemeLst/></a:theme>"

    private val MASTER = XML_HEAD + "<p:sldMaster $PNS><p:cSld><p:bg><p:bgRef idx=\"1001\"><a:schemeClr val=\"bg1\"/></p:bgRef></p:bg>" +
        "<p:spTree>$GRP</p:spTree></p:cSld><p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" accent1=\"accent1\" accent2=\"accent2\" " +
        "accent3=\"accent3\" accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/>" +
        "<p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/></p:sldLayoutIdLst><p:txStyles>" +
        "<p:titleStyle><a:lvl1pPr><a:defRPr sz=\"4400\"><a:solidFill><a:schemeClr val=\"tx1\"/></a:solidFill><a:latin typeface=\"+mj-lt\"/></a:defRPr></a:lvl1pPr></p:titleStyle>" +
        "<p:bodyStyle><a:lvl1pPr><a:defRPr sz=\"2800\"><a:solidFill><a:schemeClr val=\"tx1\"/></a:solidFill><a:latin typeface=\"+mn-lt\"/></a:defRPr></a:lvl1pPr></p:bodyStyle>" +
        "<p:otherStyle><a:lvl1pPr><a:defRPr sz=\"1800\"><a:solidFill><a:schemeClr val=\"tx1\"/></a:solidFill><a:latin typeface=\"+mn-lt\"/></a:defRPr></a:lvl1pPr></p:otherStyle>" +
        "</p:txStyles></p:sldMaster>"

    private val LAYOUT = XML_HEAD + "<p:sldLayout $PNS type=\"blank\" preserve=\"1\"><p:cSld name=\"Blank\"><p:spTree>$GRP</p:spTree></p:cSld>" +
        "<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>"

    private fun rels(vararg items: Triple<String, String, String>) = XML_HEAD + "<Relationships xmlns=\"$NS_PKG_REL\">" +
        items.joinToString("") { "<Relationship Id=\"${it.first}\" Type=\"$REL/${it.second}\" Target=\"${it.third}\"/>" } + "</Relationships>"

    private const val PPT_SLIDE_TYPE = "application/vnd.openxmlformats-officedocument.presentationml.slide+xml"

    /** Create a presentation: a cover slide (title, subtitle), then one slide per (title, bullets). */
    fun writePptx(out: File, title: String, subtitle: String?, slides: List<Pair<String, List<String>>>) {
        val all = listOf(slideXml(title, emptyList(), subtitle, cover = true)) + slides.map { slideXml(it.first, it.second) }
        val parts = LinkedHashMap<String, ByteArray>()
        val overrides = arrayListOf(
            "/ppt/presentation.xml" to "application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml",
            "/ppt/slideMasters/slideMaster1.xml" to "application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml",
            "/ppt/slideLayouts/slideLayout1.xml" to "application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml",
            "/ppt/theme/theme1.xml" to "application/vnd.openxmlformats-officedocument.theme+xml",
            "/ppt/presProps.xml" to "application/vnd.openxmlformats-officedocument.presentationml.presProps+xml",
            "/ppt/viewProps.xml" to "application/vnd.openxmlformats-officedocument.presentationml.viewProps+xml",
            "/ppt/tableStyles.xml" to "application/vnd.openxmlformats-officedocument.presentationml.tableStyles+xml",
        )
        val presRels = arrayListOf(Triple("rId1", "slideMaster", "slideMasters/slideMaster1.xml"))
        val sldIds = StringBuilder()
        all.forEachIndexed { i, xml ->
            val n = i + 1
            parts["ppt/slides/slide$n.xml"] = xml.bytes()
            parts["ppt/slides/_rels/slide$n.xml.rels"] = rels(Triple("rId1", "slideLayout", "../slideLayouts/slideLayout1.xml")).bytes()
            overrides.add("/ppt/slides/slide$n.xml" to PPT_SLIDE_TYPE)
            presRels.add(Triple("rId${n + 1}", "slide", "slides/slide$n.xml"))
            sldIds.append("<p:sldId id=\"${255 + n}\" r:id=\"rId${n + 1}\"/>")
        }
        val k = all.size + 2
        presRels.add(Triple("rId$k", "presProps", "presProps.xml"))
        presRels.add(Triple("rId${k + 1}", "viewProps", "viewProps.xml"))
        presRels.add(Triple("rId${k + 2}", "theme", "theme/theme1.xml"))
        presRels.add(Triple("rId${k + 3}", "tableStyles", "tableStyles.xml"))
        val pres = XML_HEAD + "<p:presentation $PNS saveSubsetFonts=\"1\"><p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/>" +
            "</p:sldMasterIdLst><p:sldIdLst>$sldIds</p:sldIdLst><p:sldSz cx=\"12192000\" cy=\"6858000\"/><p:notesSz cx=\"6858000\" cy=\"9144000\"/></p:presentation>"
        parts["[Content_Types].xml"] = contentTypes(overrides).bytes()
        parts["_rels/.rels"] = rootRels().format("ppt/presentation.xml").bytes()
        parts["ppt/presentation.xml"] = pres.bytes()
        parts["ppt/_rels/presentation.xml.rels"] = rels(*presRels.toTypedArray()).bytes()
        parts["ppt/slideMasters/slideMaster1.xml"] = MASTER.bytes()
        parts["ppt/slideMasters/_rels/slideMaster1.xml.rels"] = rels(
            Triple("rId1", "slideLayout", "../slideLayouts/slideLayout1.xml"), Triple("rId2", "theme", "../theme/theme1.xml")).bytes()
        parts["ppt/slideLayouts/slideLayout1.xml"] = LAYOUT.bytes()
        parts["ppt/slideLayouts/_rels/slideLayout1.xml.rels"] = rels(Triple("rId1", "slideMaster", "../slideMasters/slideMaster1.xml")).bytes()
        parts["ppt/theme/theme1.xml"] = THEME.bytes()
        parts["ppt/presProps.xml"] = (XML_HEAD + "<p:presentationPr $PNS/>").bytes()
        parts["ppt/viewProps.xml"] = (XML_HEAD + "<p:viewPr $PNS/>").bytes()
        parts["ppt/tableStyles.xml"] = (XML_HEAD + "<a:tblStyleLst xmlns:a=\"$NS_A\" def=\"{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}\"/>").bytes()
        parts["docProps/core.xml"] = coreProps(title).bytes()
        parts["docProps/app.xml"] = APP_PROPS.bytes()
        writeZip(out, parts)
    }

    private fun slideNames(parts: Map<String, ByteArray>): List<String> {
        val pres = parts["ppt/presentation.xml"]?.text() ?: throw IllegalArgumentException("not a PowerPoint file")
        val rels = parts["ppt/_rels/presentation.xml.rels"]?.text() ?: ""
        val targets = Regex("<Relationship ([^>]*)/?>").findAll(rels).associate { (attr(it.groupValues[1], "Id") ?: "") to (attr(it.groupValues[1], "Target") ?: "") }
        return Regex("<p:sldId ([^>]*)/?>").findAll(pres).mapNotNull { m -> targets[attr(m.groupValues[1], "r:id")] }
            .map { if (it.startsWith("/")) it.removePrefix("/") else "ppt/" + it }.toList()
    }

    /** The text of every slide, in order. */
    fun readPptx(f: File): List<List<String>> {
        val parts = readZip(f)
        return slideNames(parts).map { name ->
            val xml = parts[name]?.text() ?: ""
            Regex("<a:p>(.*?)</a:p>|<a:p [^>]*>(.*?)</a:p>", RegexOption.DOT_MATCHES_ALL).findAll(xml).map { p ->
                Regex("<a:t>(.*?)</a:t>", RegexOption.DOT_MATCHES_ALL).findAll(p.value).joinToString("") { unesc(it.groupValues[1]) }
            }.filter { it.isNotBlank() }.toList()
        }
    }

    fun pptxText(f: File): String = readPptx(f).mapIndexed { i, s -> "Slide ${i + 1}: " + s.joinToString(" · ") }.joinToString("\n")

    /** Add a title + bullets slide at the end of an existing presentation. Returns the new slide count. */
    fun addPptxSlide(f: File, title: String, bullets: List<String>): Int {
        val parts = readZip(f)
        val existing = slideNames(parts)
        var n = existing.size + 1
        while ("ppt/slides/slide$n.xml" in parts) n++
        val layout = existing.firstOrNull()?.let { first ->
            val relName = first.substringBeforeLast('/') + "/_rels/" + first.substringAfterLast('/') + ".rels"
            parts[relName]?.text()?.let { Regex("Target=\"([^\"]*slideLayout[^\"]*)\"").find(it)?.groupValues?.get(1) }
        } ?: "../slideLayouts/slideLayout1.xml"
        parts["ppt/slides/slide$n.xml"] = slideXml(title, bullets).bytes()
        parts["ppt/slides/_rels/slide$n.xml.rels"] = rels(Triple("rId1", "slideLayout", layout)).bytes()
        val relsXml = parts["ppt/_rels/presentation.xml.rels"]!!.text()
        val maxRid = Regex("Id=\"rId(\\d+)\"").findAll(relsXml).maxOfOrNull { it.groupValues[1].toInt() } ?: 0
        val rid = "rId${maxRid + 1}"
        parts["ppt/_rels/presentation.xml.rels"] = relsXml.replace("</Relationships>",
            "<Relationship Id=\"$rid\" Type=\"$REL/slide\" Target=\"slides/slide$n.xml\"/></Relationships>").bytes()
        var pres = parts["ppt/presentation.xml"]!!.text()
        val maxId = Regex("<p:sldId [^>]*id=\"(\\d+)\"").findAll(pres).maxOfOrNull { it.groupValues[1].toLong() } ?: 255L
        val entry = "<p:sldId id=\"${maxOf(256L, maxId + 1)}\" r:id=\"$rid\"/>"
        pres = when {
            "</p:sldIdLst>" in pres -> pres.replace("</p:sldIdLst>", "$entry</p:sldIdLst>")
            else -> pres.replace("</p:sldMasterIdLst>", "</p:sldMasterIdLst><p:sldIdLst>$entry</p:sldIdLst>")
        }
        parts["ppt/presentation.xml"] = pres.bytes()
        val ct = parts["[Content_Types].xml"]!!.text()
        parts["[Content_Types].xml"] = ct.replace("</Types>", "<Override PartName=\"/ppt/slides/slide$n.xml\" ContentType=\"$PPT_SLIDE_TYPE\"/></Types>").bytes()
        writeZip(f, parts)
        return existing.size + 1
    }
}

/**
 * A tiny spreadsheet formula calculator, so Artu can store the value next to the formula (viewers that do not
 * recalculate still show the right total) and read totals back. Supports numbers, cell references, + - * / ( ),
 * and SUM / AVERAGE / MIN / MAX / COUNT over ranges like B2:B9.
 */
object Formula {
    fun eval(expr: String, cell: (Int, Int) -> Any?): Double? = try {
        val p = P(expr.replace(" ", ""), cell)
        val v = p.sum()
        if (p.i != p.s.length) null else v
    } catch (e: Exception) {
        null
    }

    private class P(val s: String, val cell: (Int, Int) -> Any?) {
        var i = 0

        fun sum(): Double {
            var v = prod()
            while (i < s.length && (s[i] == '+' || s[i] == '-')) {
                val op = s[i++]
                val r = prod()
                v = if (op == '+') v + r else v - r
            }
            return v
        }

        fun prod(): Double {
            var v = unary()
            while (i < s.length && (s[i] == '*' || s[i] == '/')) {
                val op = s[i++]
                val r = unary()
                v = if (op == '*') v * r else v / r
            }
            return v
        }

        fun unary(): Double {
            if (i < s.length && s[i] == '-') {
                i++
                return -unary()
            }
            if (i < s.length && s[i] == '+') {
                i++
                return unary()
            }
            return atom()
        }

        fun num(v: Any?): Double? = when (v) {
            is Number -> v.toDouble()
            is String -> if (v.startsWith("=")) eval(v.substring(1), cell) else v.toDoubleOrNull()
            else -> null
        }

        fun atom(): Double {
            if (i < s.length && s[i] == '(') {
                i++
                val v = sum()
                if (i >= s.length || s[i] != ')') throw IllegalArgumentException("missing )")
                i++
                return v
            }
            val m = Regex("^([A-Za-z]+)\\(").find(s.substring(i))
            if (m != null) { // a name followed by "(" is a function (a cell reference never is)
                val fn = m.groupValues[1].uppercase()
                i += m.value.length
                val values = ArrayList<Double>()
                while (true) {
                    val range = Regex("^\\$?([A-Za-z]{1,3})\\$?(\\d+):\\$?([A-Za-z]{1,3})\\$?(\\d+)").find(s.substring(i))
                    if (range != null) {
                        i += range.value.length
                        val c1 = Ooxml.colIndex(range.groupValues[1])
                        val c2 = Ooxml.colIndex(range.groupValues[3])
                        val r1 = range.groupValues[2].toInt() - 1
                        val r2 = range.groupValues[4].toInt() - 1
                        for (r in minOf(r1, r2)..maxOf(r1, r2)) for (c in minOf(c1, c2)..maxOf(c1, c2)) num(cell(c, r))?.let { values.add(it) }
                    } else {
                        values.add(sum())
                    }
                    if (i < s.length && (s[i] == ',' || s[i] == ';')) {
                        i++
                        continue
                    }
                    break
                }
                if (i >= s.length || s[i] != ')') throw IllegalArgumentException("missing )")
                i++
                return when (fn) {
                    "SUM" -> values.sum()
                    "AVERAGE" -> if (values.isEmpty()) throw ArithmeticException() else values.average()
                    "MIN" -> values.minOrNull() ?: 0.0
                    "MAX" -> values.maxOrNull() ?: 0.0
                    "COUNT" -> values.size.toDouble()
                    else -> throw IllegalArgumentException("unknown function $fn")
                }
            }
            val ref = Regex("^\\$?([A-Za-z]{1,3})\\$?(\\d+)").find(s.substring(i))
            if (ref != null) {
                i += ref.value.length
                return num(cell(Ooxml.colIndex(ref.groupValues[1]), ref.groupValues[2].toInt() - 1)) ?: 0.0
            }
            val n = Regex("^\\d+(\\.\\d+)?").find(s.substring(i)) ?: throw IllegalArgumentException("bad formula")
            i += n.value.length
            return n.value.toDouble()
        }
    }
}
