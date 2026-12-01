@file:Suppress("ktlint:standard:max-line-length") // long prompt texts, patterns and signed test data

package com.hfatech.artu.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

/** Tests for files: Office writers/readers, PDF text, GIF, zip, tidy, undo and the file tools. */
object FileSuites {
    /** Every XML part of an Office file must be well-formed, and the parts named in [Content_Types] must exist. */
    fun checkPackage(f: File, mustHave: List<String>) {
        ZipFile(f).use { z ->
            val names = z.entries().toList().map { it.name }
            Check.eq(names.first(), "[Content_Types].xml", "[Content_Types].xml comes first")
            for (m in mustHave) Check.that(m in names, "part $m is in ${f.name}: $names")
            val db = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
            for (n in names.filter { it.endsWith(".xml") || it.endsWith(".rels") }) {
                try {
                    z.getInputStream(z.getEntry(n)).use { db.parse(it) }
                } catch (e: Exception) {
                    throw TestFailure("$n in ${f.name} is not well-formed XML: ${e.message}")
                }
            }
            val types = z.getInputStream(z.getEntry("[Content_Types].xml")).readBytes().toString(Charsets.UTF_8)
            Regex("PartName=\"/([^\"]+)\"").findAll(types).forEach { Check.that(it.groupValues[1] in names, "declared part ${it.groupValues[1]} exists") }
            // every relationship target inside the package exists
            for (rel in names.filter { it.endsWith(".rels") }) {
                val base = rel.substringBeforeLast("_rels/").let { it }
                val xml = z.getInputStream(z.getEntry(rel)).readBytes().toString(Charsets.UTF_8)
                Regex("Target=\"([^\"]+)\"").findAll(xml).map { it.groupValues[1] }.filter { !it.startsWith("http") }.forEach { t ->
                    val path = java.net.URI("x:/$base").resolve(t).path.removePrefix("/")
                    Check.that(path in names, "$rel points to $path, which exists")
                }
            }
        }
    }

    private fun part(f: File, name: String) = ZipFile(f).use { z -> z.getInputStream(z.getEntry(name)).readBytes().toString(Charsets.UTF_8) }

    val office = Suite("Office files (OOXML)", listOf(
        "Word: a valid .docx with headings, bullets and the text" to {
            val f = File(Tmp.dir(), "Letter.docx")
            val n = Ooxml.writeDocx(f, "Rent request", "Dear Sir,\n# Request\n- pay one week late\n1. thanks\nI am **grateful** & happy <3", "Times New Roman", 12)
            Check.eq(n, 6, "paragraphs written")
            checkPackage(f, listOf("word/document.xml", "word/styles.xml", "word/numbering.xml", "_rels/.rels"))
            val text = Ooxml.docxText(f)
            Check.contains(text, "Rent request\nDear Sir,", "title then text")
            Check.contains(text, "I am grateful & happy <3", "bold and escaped characters")
            Check.contains(part(f, "word/styles.xml"), "Times New Roman", "font")
            Check.contains(part(f, "word/styles.xml"), "w:val=\"24\"", "size 12 = 24 half-points")
        },
        "Word: append and replace keep the document valid" to {
            val f = File(Tmp.dir(), "notes.docx")
            Ooxml.writeDocx(f, null, "First line\nSecond line")
            Check.eq(Ooxml.appendDocx(f, "More", "- added point"), 1, "appended")
            Check.eq(Ooxml.replaceDocx(f, "Second", "2nd"), 1, "replaced")
            Check.eq(Ooxml.replaceDocx(f, "missing words", "x"), 0, "not found")
            checkPackage(f, listOf("word/document.xml"))
            Check.eq(Ooxml.docxText(f), "First line\n2nd line\nMore\nadded point", "text after edits")
        },
        "Excel: real formulas, a Total row and cached values" to {
            val f = File(Tmp.dir(), "budget.xlsx")
            Ooxml.writeXlsx(f, "Budget", listOf(listOf("Item", "XAF"), listOf("Rent", "50000"), listOf("Food", "40000"), listOf("Transport", "15000")), total = true)
            checkPackage(f, listOf("xl/workbook.xml", "xl/worksheets/sheet1.xml", "xl/styles.xml", "xl/_rels/workbook.xml.rels"))
            val sheet = part(f, "xl/worksheets/sheet1.xml")
            Check.contains(sheet, "<f>SUM(B2:B4)</f><v>105000</v>", "SUM formula with its value")
            Check.contains(sheet, "<c r=\"A5\" s=\"1\" t=\"inlineStr\"><is><t xml:space=\"preserve\">Total</t>", "bold Total label")
            Check.contains(part(f, "xl/workbook.xml"), "fullCalcOnLoad=\"1\"", "recalculated on open")
            val rows = Ooxml.readXlsx(f).first().rows
            Check.eq(rows[1][1], 50000L, "numbers stay numbers")
            Check.eq(rows[4][1], 105000L, "total read back")
        },
        "Excel: write a cell and append rows to an existing file" to {
            val f = File(Tmp.dir(), "data.xlsx")
            Ooxml.writeXlsx(f, "Sheet1", listOf(listOf("Item", "Price"), listOf("rice", "12000")))
            Ooxml.editXlsx(f, null, null, null, listOf(listOf("gas", "6000")))
            Ooxml.editXlsx(f, null, "B4", "=SUM(B2:B3)", null)
            checkPackage(f, listOf("xl/worksheets/sheet1.xml"))
            val rows = Ooxml.readXlsx(f).first().rows
            Check.eq(rows[2], listOf<Any?>("gas", 6000L), "appended row")
            Check.eq(rows[3][1], 18000L, "formula value stored")
            Check.contains(Ooxml.xlsxText(f), "gas\t6000", "text view")
        },
        "PowerPoint: cover + bullet slides, then add a slide" to {
            val f = File(Tmp.dir(), "solar.pptx")
            Ooxml.writePptx(f, "Solar energy", "Why it helps", listOf("Benefits" to listOf("Free sunlight", "Clean"), "Costs" to listOf("Panels", "Batteries")))
            checkPackage(f, listOf("ppt/presentation.xml", "ppt/slides/slide3.xml", "ppt/slideMasters/slideMaster1.xml",
                "ppt/slideLayouts/slideLayout1.xml", "ppt/theme/theme1.xml"))
            Check.eq(Ooxml.readPptx(f), listOf(listOf("Solar energy", "Why it helps"), listOf("Benefits", "Free sunlight", "Clean"),
                listOf("Costs", "Panels", "Batteries")), "slides read back")
            Check.eq(Ooxml.addPptxSlide(f, "Summary", listOf("Go solar")), 4, "4 slides")
            checkPackage(f, listOf("ppt/slides/slide4.xml"))
            Check.eq(Ooxml.readPptx(f).last(), listOf("Summary", "Go solar"), "new slide text")
            Check.contains(part(f, "ppt/presentation.xml"), "<p:sldId id=\"259\"", "slide id added")
        },
        "formula calculator" to {
            val g = mapOf((1 to 1) to 5.0, (1 to 2) to 7.0, (1 to 3) to "=B2*2")
            val cell = { c: Int, r: Int -> g[c to r] }
            Check.eq(Formula.eval("SUM(B2:B4)", cell), 22.0, "sum with a formula cell (5 + 7 + 10)")
            Check.eq(Formula.eval("AVERAGE(B2:B3)+1", cell), 7.0, "average")
            Check.eq(Formula.eval("MAX(B2:B3)-MIN(B2:B3)", cell), 2.0, "max-min")
            Check.eq(Formula.eval("(B2+B3)/2", cell), 6.0, "arithmetic")
            Check.eq(Formula.eval("VLOOKUP(A1)", cell), null, "unknown function")
        },
    ))

    // ---------------------------------------------------------------------------------------------------- PDF
    private fun pdf(objects: List<Pair<String, ByteArray?>>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("%PDF-1.4\n".toByteArray())
        objects.forEachIndexed { i, (dict, stream) ->
            out.write("${i + 1} 0 obj\n$dict\n".toByteArray(Charsets.ISO_8859_1))
            if (stream != null) {
                out.write("stream\n".toByteArray())
                out.write(stream)
                out.write("\nendstream\n".toByteArray())
            }
            out.write("endobj\n".toByteArray())
        }
        out.write("trailer << /Root 1 0 R >>\n%%EOF\n".toByteArray())
        return out.toByteArray()
    }

    private fun deflate(b: ByteArray): ByteArray {
        val d = Deflater()
        d.setInput(b)
        d.finish()
        val buf = ByteArray(65536)
        val n = d.deflate(buf)
        return buf.copyOf(n)
    }

    val pdfText = Suite("PDF text", listOf(
        "plain and compressed pages, in page order" to {
            val c1 = "BT /F1 12 Tf 72 712 Td (Hello Artu) Tj 0 -14 Td (Second \\(line\\)) Tj ET".toByteArray()
            val c2 = deflate("BT /F1 12 Tf 72 712 Td [(Page) -250 (two)] TJ ET".toByteArray())
            val bytes = pdf(listOf(
                "<< /Type /Catalog /Pages 2 0 R >>" to null,
                "<< /Type /Pages /Kids [4 0 R 3 0 R] /Count 2 >>" to null,
                "<< /Type /Page /Parent 2 0 R /Contents 6 0 R /Resources << /Font << /F1 7 0 R >> >> >>" to null,
                "<< /Type /Page /Parent 2 0 R /Contents 5 0 R /Resources << /Font << /F1 7 0 R >> >> >>" to null,
                "<< /Length ${c1.size} >>" to c1,
                "<< /Length ${c2.size} /Filter /FlateDecode >>" to c2,
                "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>" to null,
            ))
            Check.eq(PdfText.extract(bytes), "Hello Artu\nSecond (line)\n\nPage two", "text of both pages")
        },
        "fonts with a ToUnicode map (hex codes)" to {
            val cmap = ("/CIDInit /ProcSet findresource begin begincmap 1 begincodespacerange <0000> <FFFF> endcodespacerange " +
                "2 beginbfchar <0001> <0042> <0002> <006F> endbfchar 1 beginbfrange <0003> <0004> <006E> endbfrange endcmap").toByteArray()
            val content = "BT /F2 11 Tf <0001000200030004000200030004> Tj ET".toByteArray()
            val bytes = pdf(listOf(
                "<< /Type /Catalog /Pages 2 0 R >>" to null,
                "<< /Type /Pages /Kids [3 0 R] /Count 1 >>" to null,
                "<< /Type /Page /Parent 2 0 R /Contents 4 0 R /Resources << /Font << /F2 5 0 R >> >> >>" to null,
                "<< /Length ${content.size} >>" to content,
                "<< /Type /Font /Subtype /Type0 /ToUnicode 6 0 R >>" to null,
                "<< /Length ${cmap.size} >>" to cmap,
            ))
            Check.eq(PdfText.extract(bytes), "Bonoono", "mapped text")
        },
    ))

    // ---------------------------------------------------------------------------------------------------- GIF
    /** A small GIF reader for the tests: returns (width, height, frames as ARGB). */
    fun decodeGif(b: ByteArray): Triple<Int, Int, List<IntArray>> {
        Check.eq(String(b, 0, 6, Charsets.US_ASCII), "GIF89a", "header")
        fun u16(i: Int) = (b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8)
        val w = u16(6)
        val h = u16(8)
        var i = 13 + if ((b[10].toInt() and 0x80) != 0) 3 * (1 shl ((b[10].toInt() and 7) + 1)) else 0
        val frames = ArrayList<IntArray>()
        while (i < b.size) {
            when (b[i].toInt() and 0xff) {
                0x21 -> {
                    i += 2
                    while (b[i].toInt() != 0) i += (b[i].toInt() and 0xff) + 1
                    i++
                }
                0x2c -> {
                    val flags = b[i + 9].toInt() and 0xff
                    i += 10
                    val pal = IntArray(1 shl ((flags and 7) + 1)) { k ->
                        ((b[i + 3 * k].toInt() and 0xff) shl 16) or ((b[i + 3 * k + 1].toInt() and 0xff) shl 8) or (b[i + 3 * k + 2].toInt() and 0xff)
                    }
                    i += 3 * pal.size
                    val minCode = b[i++].toInt()
                    val data = ByteArrayOutputStream()
                    while (b[i].toInt() != 0) {
                        val n = b[i].toInt() and 0xff
                        data.write(b, i + 1, n)
                        i += n + 1
                    }
                    i++
                    frames.add(lzwDecode(data.toByteArray(), minCode, w * h).map { 0xff000000.toInt() or pal[it] }.toIntArray())
                }
                0x3b -> break
                else -> throw TestFailure("unknown GIF block ${b[i]}")
            }
        }
        return Triple(w, h, frames)
    }

    private fun lzwDecode(data: ByteArray, minCode: Int, count: Int): List<Int> {
        val clear = 1 shl minCode
        val eoi = clear + 1
        var size = minCode + 1
        var dict = ArrayList<List<Int>>()
        fun reset() {
            dict = ArrayList((0 until clear).map { listOf(it) } + listOf(emptyList(), emptyList()))
            size = minCode + 1
        }
        reset()
        val out = ArrayList<Int>()
        var bits = 0L
        var nbits = 0
        var pos = 0
        var prev: List<Int>? = null
        while (true) {
            while (nbits < size && pos < data.size) {
                bits = bits or ((data[pos++].toLong() and 0xff) shl nbits)
                nbits += 8
            }
            if (nbits < size) break
            val code = (bits and ((1L shl size) - 1)).toInt()
            bits = bits ushr size
            nbits -= size
            if (code == clear) {
                reset()
                prev = null
                continue
            }
            if (code == eoi) break
            val entry = when {
                code < dict.size -> dict[code]
                prev != null -> prev + prev[0]
                else -> throw TestFailure("bad LZW code $code")
            }
            out.addAll(entry)
            if (prev != null && dict.size < 4096) dict.add(prev + entry[0])
            if (dict.size == (1 shl size) && size < 12) size++
            prev = entry
        }
        Check.eq(out.size, count, "decoded pixel count")
        return out
    }

    val gif = Suite("GIF encoder", listOf(
        "header, loop, frames and exact colours round trip" to {
            val w = 40
            val h = 30
            val colours = intArrayOf(0xffe11d48.toInt(), 0xff2563eb.toInt(), 0xff10b981.toInt(), 0xfff97316.toInt())
            val frames = (0 until 3).map { f -> IntArray(w * h) { p -> colours[((p % w) / 10 + f) % 4] } }
            val out = ByteArrayOutputStream()
            val g = GifEncoder(out, w, h)
            frames.forEach { g.addFrame(it, 100) }
            g.finish()
            val bytes = out.toByteArray()
            Check.contains(String(bytes, Charsets.ISO_8859_1), "NETSCAPE2.0", "loops")
            val (dw, dh, decoded) = decodeGif(bytes)
            Check.eq(dw to dh, w to h, "size")
            Check.eq(decoded.size, 3, "3 frames")
            for (k in 0 until 3) Check.that(decoded[k].contentEquals(frames[k]), "frame $k pixels are exact")
            Check.eq(bytes.last().toInt(), 0x3b, "trailer")
        },
        "long LZW streams (dictionary reset at 4096 codes)" to {
            val w = 300
            val h = 200
            val rnd = java.util.Random(7)
            val px = IntArray(w * h) { 0xff000000.toInt() or (rnd.nextInt(16) * 0x111111) }
            val out = ByteArrayOutputStream()
            GifEncoder(out, w, h).apply { addFrame(px, 50); finish() }
            val (_, _, decoded) = decodeGif(out.toByteArray())
            Check.that(decoded[0].contentEquals(px), "noisy frame survives")
        },
    ))

    // ---------------------------------------------------------------------------------------------------- zip + tidy
    val zipTidy = Suite("Zip and tidy", listOf(
        "zip a folder and unzip it again" to {
            val d = Tmp.dir()
            val src = File(d, "old_project").apply { mkdirs() }
            File(src, "a.txt").writeText("A")
            File(src, "sub").mkdirs()
            File(src, "sub/b.txt").writeText("B")
            val z = File(d, "old_project.zip")
            Check.eq(Zips.zip(src, z), 2, "2 files zipped")
            val back = File(d, "back")
            Check.eq(Zips.unzip(z, back), 2, "2 files unzipped")
            Check.eq(File(back, "old_project/sub/b.txt").readText(), "B", "content")
        },
        "an archive that escapes its folder is refused" to {
            val d = Tmp.dir()
            val z = File(d, "evil.zip")
            ZipOutputStream(z.outputStream()).use { o -> o.putNextEntry(ZipEntry("../../escape.txt")); o.write(1); o.closeEntry() }
            Check.throws<SecurityException>("zip slip") { Zips.unzip(z, File(d, "out")) }
            Check.that(!File(d.parentFile, "escape.txt").exists(), "nothing written outside")
        },
        "tidy by type, letter, date and numbered order" to {
            val items = listOf(Tidy.Item("photo1.jpg", 10, 0), Tidy.Item("song.mp3", 30, 0), Tidy.Item("cv.docx", 20, 0),
                Tidy.Item("app.apk", 5, 0), Tidy.Item("notes", 1, 0), Tidy.Item(".hidden", 1, 0), Tidy.Item("video.mp4.part", 1, 0))
            val byType = Tidy.plan(items, "type", "", false).associate { it.from to it.to }
            Check.eq(byType, mapOf("app.apk" to "Apps/app.apk", "cv.docx" to "Documents/cv.docx", "notes" to "Other/notes",
                "photo1.jpg" to "Images/photo1.jpg", "song.mp3" to "Audio/song.mp3"), "by type (hidden and partial files skipped)")
            val clash = Tidy.plan(listOf(Tidy.Item("a.jpg", 1, 0)), "type", "", false) { it == "Images/a.jpg" }
            Check.eq(clash.single().to, "Images/a (2).jpg", "never overwrites")
            Check.eq(Tidy.plan(listOf(Tidy.Item("zebra.txt", 1, 0), Tidy.Item("1st.txt", 1, 0)), "letter", "", false).map { it.to },
                listOf("0-9/1st.txt", "Z/zebra.txt"), "by letter")
            val num = Tidy.plan(listOf(Tidy.Item("b.txt", 1, 2), Tidy.Item("a.txt", 9, 1)), "", "largest", true)
            Check.eq(num.map { it.from to it.to }, listOf("a.txt" to "001_a.txt", "b.txt" to "002_b.txt"), "numbered by size")
        },
    ))

    // ---------------------------------------------------------------------------------------------------- undo + trash + file tools
    class World(val root: File = Tmp.dir()) {
        val home = File(root, "storage").apply { mkdirs() }
        val data = File(root, "data").apply { mkdirs() }
        val settings = Settings(File(data, "settings.json"))
        val env = FileEnv(home, listOf(data))
        val trash = Trash(File(home, "Artu/.trash"))
        val checkpoints = Checkpoints(File(data, "checkpoints"), trash)
        val box = Toolbox(settings)
        val usage = Usage(File(data, "usage.json"))
        val lessons = Lessons(File(data, "lessons.json"))
        val tasks = Tasks(File(data, "tasks.json"))
        val skills = Skills(File(data, "skills"), mapOf("organize_files" to ("Tidy a folder" to "Use organize_files.")))
        val tools = CoreTools(box, settings, env, checkpoints, trash, Notes(File(data, "notes.json")), Plans(File(data, "plans.json")),
            tasks, lessons, skills, null, { kind -> File(home, mapOf("documents" to "Documents/Artu", "pictures" to "Pictures/Artu")[kind] ?: "Download/Artu") })
        val answers = ArrayList<Boolean>()
        val asked = ArrayList<String>()
        val owner = object : Owner {
            override fun confirm(prompt: String, always: Boolean): Boolean {
                asked.add(prompt)
                return answers.removeFirstOrNull() ?: true
            }
            override fun ask(question: String, options: List<String>?): String? = "the first one"
        }

        init {
            tools.registerAll()
        }

        fun ctx(label: String = "test") = RequestContext("main", owner).also { it.checkpoint = checkpoints.begin(label) }
        fun run(tool: String, vararg args: Pair<String, Any?>, ctx: RequestContext = ctx()) = Json.obj(box.execute(tool, mapOf(*args), "phone", ctx))!!
    }

    val undo = Suite("Undo, trash and file tools", listOf(
        "a changed file is restored, a created one goes to the trash" to {
            val w = World()
            val f = File(w.home, "Documents/todo.txt").apply { parentFile.mkdirs(); writeText("call mum") }
            val ctx = w.ctx("edit todo")
            w.run("edit_text", "path" to "Documents/todo.txt", "find" to "mum", "replace" to "dad", ctx = ctx)
            w.run("write_file", "path" to "Documents/new.txt", "content" to "hello", ctx = ctx)
            Check.eq(f.readText(), "call dad", "edited")
            val r = w.checkpoints.undo()
            Check.eq(r["undone"], true, "undone")
            Check.eq(f.readText(), "call mum", "restored")
            Check.that(!File(w.home, "Documents/new.txt").exists(), "created file removed")
            Check.eq(w.trash.list().single()["name"], "new.txt", "…into Artu's trash")
        },
        "delete asks first, goes to the trash and comes back" to {
            val w = World()
            val f = File(w.home, "Download/setup.apk").apply { parentFile.mkdirs(); writeText("x") }
            w.answers.add(false)
            Check.eq(w.run("delete_path", "path" to "Downloads/setup.apk")["reason"], "owner declined", "a no keeps the file")
            Check.that(f.exists(), "still there")
            Check.eq(w.run("delete_path", "path" to "~/Download/setup.apk")["deleted"], true, "deleted after a yes")
            Check.that(!f.exists() && w.asked.size == 2, "gone, asked twice")
            Check.eq(w.run("restore_trash", "name" to "setup.apk")["restored"], true, "restored")
            Check.that(f.exists(), "back in place")
            Check.eq(w.run("delete_path", "path" to w.home.path)["deleted"], false, "the top of storage is protected")
            Check.contains(w.box.execute("read_file", mapOf("path" to File(w.data, "settings.json").path), "phone", w.ctx()), "blocked", "private data is blocked")
        },
        "tidy Downloads by type, then one-step undo" to {
            val w = World()
            val dl = File(w.home, "Download").apply { mkdirs() }
            listOf("photo1.jpg", "photo2.png", "cv.docx", "song.mp3", "setup.apk").forEach { File(dl, it).writeText(it) }
            val preview = w.run("organize_files", "folder" to "Downloads", "group" to "type")
            Check.eq(preview["would_change"], 5L, "preview first")
            Check.that(File(dl, "photo1.jpg").exists(), "nothing moved by the preview")
            val ctx = w.ctx("tidy my downloads")
            val done = w.run("organize_files", "folder" to "Downloads", "group" to "type", "apply" to true, ctx = ctx)
            Check.eq(done["changed"], 5L, "moved")
            Check.that(File(dl, "Images/photo1.jpg").exists() && File(dl, "Apps/setup.apk").exists(), "in folders")
            val undone = w.run("organize_files", "folder" to "undo")
            Check.eq(undone["undone"], true, "undo")
            Check.that(File(dl, "photo1.jpg").exists() && !File(dl, "Images").exists(), "back, and the empty folders are gone")
        },
        "copy, move, rename, zip, folders and search" to {
            val w = World()
            File(w.home, "Download").mkdirs()
            File(w.home, "Download/notes.txt").writeText("Paul owes 5000 XAF")
            Check.eq(w.run("copy_path", "src" to "Downloads/notes.txt", "dst" to "Documents")["copied"], true, "copied into a new folder")
            Check.that(File(w.home, "Documents/notes.txt").isFile, "the folder was made for it")
            Check.eq(w.run("make_folder", "path" to "Documents/Old")["created"], true, "folder")
            Check.eq(w.run("rename_path", "path" to "Documents/notes.txt", "new_name" to "paul")["renamed"], true, "renamed (extension kept)")
            Check.that(File(w.home, "Documents/paul.txt").exists(), "paul.txt")
            Check.eq(w.run("move_path", "src" to "Documents/paul.txt", "dst" to "Download")["moved"], true, "moved")
            val found = w.run("search_in_files", "text" to "paul owes", "folder" to "Download")
            Check.eq(found["found"], 2L, "found inside both files")
            Check.eq(w.run("find_files", "query" to "PAUL")["found"], 1L, "found by name")
            Check.eq(w.run("zip_path", "path" to "Download")["done"], true, "zipped")
            Check.eq((w.run("list_folder", "path" to "Download")["files"]), 2L, "list folder")
        },
        "Office tools save in Documents/Artu and read back" to {
            val w = World()
            Check.eq(w.run("word_doc", "action" to "create", "path" to "Letter", "title" to "Hello", "text" to "Dear Sir,")["done"], true, "docx")
            Check.contains(w.run("word_doc", "action" to "read", "path" to "Letter.docx")["text"].toString(), "Dear Sir", "read docx")
            Check.eq(w.run("excel", "action" to "create", "path" to "budget.xlsx", "rows" to listOf(listOf("Item", "XAF"), listOf("rent", "50000"), listOf("food", "40000")), "total" to true)["rows"], 4L, "xlsx")
            Check.eq(w.run("excel", "action" to "read", "path" to "budget", "cell" to "B4")["value"], 90000L, "total cell")
            Check.eq(w.run("powerpoint", "action" to "create", "path" to "solar", "title" to "Solar", "slides" to listOf(mapOf("title" to "Why", "bullets" to listOf("cheap"))))["slides"], 2L, "pptx")
            Check.that(File(w.home, "Documents/Artu/solar.pptx").isFile, "saved in Documents/Artu")
            w.answers.add(false)
            Check.eq(w.run("word_doc", "action" to "create", "path" to "Letter", "text" to "x")["reason"], "owner declined", "replacing asks first")
        },
        "notes, plans with reminders, skills" to {
            val w = World()
            w.run("remember", "note" to "My favourite artist is Niska")
            Check.contains(w.box.promptExtra("phone"), "Niska", "notes reach the brain")
            val p = w.run("plan_add", "title" to "Driving test", "when" to "2099-03-15")
            Check.eq(p["saved"], true, "plan saved")
            Check.contains(p["reminder"].toString(), "2099-03-15 09:00", "reminder at 9:00")
            Check.eq(w.tasks.all().size, 1, "reminder scheduled")
            Check.eq((w.run("list_plans")["count"]), 1L, "listed")
            Check.eq(w.run("plan_done", "plan" to "driving")["done"], true, "done")
            Check.eq(w.run("use_skill", "name" to "organize_files")["instructions"], "Use organize_files.", "skill")
            Check.contains(w.run("schedule_task", "command" to "Remind me to call mum", "in_minutes" to 10)["first_run"].toString(), "20", "task")
        },
    ))

    val all = listOf(office, pdfText, gif, zipTidy, undo)
}
