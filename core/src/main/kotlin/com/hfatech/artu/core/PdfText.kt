package com.hfatech.artu.core

import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

/**
 * Best-effort text from a PDF, with no library: finds the pages, unpacks their content streams (Flate), follows the
 * fonts' ToUnicode maps and collects the text operators. Works for most PDFs made by Word, browsers and phones;
 * scanned PDFs (pictures of text) have no text inside — the app then shows the pages as pictures instead.
 */
object PdfText {
    private class Obj(val dict: String, val stream: ByteArray?)

    private val CP1252 = charset("windows-1252")

    fun extract(pdf: ByteArray, maxPages: Int = 60): String {
        val src = String(pdf, Charsets.ISO_8859_1)
        val objs = HashMap<Int, Obj>()
        val head = Regex("(\\d+)\\s+(\\d+)\\s+obj\\b")
        for (m in head.findAll(src)) {
            val num = m.groupValues[1].toIntOrNull() ?: continue
            val start = m.range.last + 1
            val end = src.indexOf("endobj", start).let { if (it < 0) src.length else it }
            val body = src.substring(start, end)
            val si = Regex("stream\\r?\\n").find(body)
            if (si != null && body.indexOf("stream") == si.range.first) {
                val dict = body.substring(0, si.range.first)
                val dataStart = start + si.range.last + 1
                val len = Regex("/Length\\s+(\\d+)(?!\\s+\\d+\\s+R)").find(dict)?.groupValues?.get(1)?.toIntOrNull()
                val dataEnd = if (len != null && dataStart + len <= pdf.size && src.startsWith("endstream", skipWs(src, dataStart + len))) {
                    dataStart + len
                } else {
                    src.indexOf("endstream", dataStart).let { if (it < 0) end else it }
                }
                objs[num] = Obj(dict, decode(dict, pdf.copyOfRange(dataStart, maxOf(dataStart, dataEnd))))
            } else {
                objs[num] = Obj(body, null)
            }
        }
        // objects packed inside object streams (PDF 1.5+)
        for (o in objs.values.toList()) {
            if (o.stream == null || !Regex("/Type\\s*/ObjStm").containsMatchIn(o.dict)) continue
            val n = Regex("/N\\s+(\\d+)").find(o.dict)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            val first = Regex("/First\\s+(\\d+)").find(o.dict)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            val s = String(o.stream, Charsets.ISO_8859_1)
            val nums = Regex("\\d+").findAll(s.substring(0, minOf(first, s.length))).map { it.value.toInt() }.toList()
            for (k in 0 until minOf(n, nums.size / 2)) {
                val id = nums[2 * k]
                val off = first + nums[2 * k + 1]
                val nextOff = if (k + 1 < nums.size / 2) first + nums[2 * k + 3] else s.length
                if (off in 0..s.length && id !in objs) objs[id] = Obj(s.substring(off, minOf(maxOf(off, nextOff), s.length)), null)
            }
        }
        fun ref(text: String?, key: String): Int? =
            text?.let { Regex("/$key\\s+(\\d+)\\s+\\d+\\s+R").find(it)?.groupValues?.get(1)?.toIntOrNull() }

        // pages in reading order
        val pages = ArrayList<Int>()
        fun walk(id: Int, depth: Int) {
            if (depth > 30 || pages.size > maxPages) return
            val d = objs[id]?.dict ?: return
            if (Regex("/Type\\s*/Page(?!s)").containsMatchIn(d)) {
                pages.add(id)
                return
            }
            val kids = Regex("/Kids\\s*\\[([^\\]]*)]").find(d)?.groupValues?.get(1) ?: return
            Regex("(\\d+)\\s+\\d+\\s+R").findAll(kids).forEach { walk(it.groupValues[1].toInt(), depth + 1) }
        }
        val catalog = objs.entries.firstOrNull { Regex("/Type\\s*/Catalog").containsMatchIn(it.value.dict) }
        ref(catalog?.value?.dict, "Pages")?.let { walk(it, 0) }
        if (pages.isEmpty()) {
            objs.entries.filter { Regex("/Type\\s*/Page(?!s)").containsMatchIn(it.value.dict) }.sortedBy { it.key }.forEach { pages.add(it.key) }
        }
        val cmaps = HashMap<Int, Map<Int, String>?>()
        val out = StringBuilder()
        for (pid in pages.take(maxPages)) {
            val pd = objs[pid]?.dict ?: continue
            val content = ByteArrayOutputStream()
            val c = Regex("/Contents\\s*(\\[[^\\]]*]|\\d+\\s+\\d+\\s+R)").find(pd)?.groupValues?.get(1) ?: continue
            Regex("(\\d+)\\s+\\d+\\s+R").findAll(c).forEach { m ->
                objs[m.groupValues[1].toInt()]?.stream?.let { content.write(it); content.write('\n'.code) }
            }
            // the page's fonts (resources may sit on the page, on a parent, or in another object)
            var res = Regex("/Resources\\s*(<<.*>>)", RegexOption.DOT_MATCHES_ALL).find(pd)?.groupValues?.get(1)
                ?: ref(pd, "Resources")?.let { objs[it]?.dict }
            if (res == null) {
                var parent = ref(pd, "Parent")
                var guard = 0
                while (res == null && parent != null && guard++ < 10) {
                    val pp = objs[parent]?.dict
                    res = pp?.let { Regex("/Resources\\s*(<<.*>>)", RegexOption.DOT_MATCHES_ALL).find(it)?.groupValues?.get(1) ?: ref(it, "Resources")?.let { r -> objs[r]?.dict } }
                    parent = ref(pp, "Parent")
                }
            }
            val fontDict = res?.let { r -> Regex("/Font\\s*(<<[^>]*>>)").find(r)?.groupValues?.get(1) ?: ref(r, "Font")?.let { objs[it]?.dict } } ?: ""
            val fonts = Regex("/([^\\s/<>\\[\\]()]+)\\s+(\\d+)\\s+\\d+\\s+R").findAll(fontDict).associate { it.groupValues[1] to it.groupValues[2].toInt() }
            val maps = fonts.mapValues { (_, fid) ->
                cmaps.getOrPut(fid) { ref(objs[fid]?.dict, "ToUnicode")?.let { objs[it]?.stream }?.let { parseCMap(String(it, Charsets.ISO_8859_1)) } }
            }
            val text = pageText(String(content.toByteArray(), Charsets.ISO_8859_1), maps)
            if (text.isNotBlank()) out.append(text.trim()).append("\n\n")
        }
        return out.toString().replace(Regex("[ \\t]+\\n"), "\n").replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    private fun skipWs(s: String, i: Int): Int {
        var j = i
        while (j < s.length && s[j].isWhitespace()) j++
        return j
    }

    private fun decode(dict: String, data: ByteArray): ByteArray? {
        if (!dict.contains("/Filter")) return data
        if (!Regex("/FlateDecode|/Fl\\b").containsMatchIn(dict)) return null // pictures and other encodings: no text there
        return inflate(data, false) ?: inflate(data, true)
    }

    private fun inflate(data: ByteArray, raw: Boolean): ByteArray? = try {
        val inf = Inflater(raw)
        inf.setInput(data)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(65536)
        var guard = 0
        while (!inf.finished() && guard++ < 100_000) {
            val n = inf.inflate(buf)
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
            out.write(buf, 0, n)
            if (out.size() > 50_000_000) break
        }
        inf.end()
        if (out.size() == 0) null else out.toByteArray()
    } catch (e: Exception) {
        null
    }

    /** ToUnicode CMap: code -> text (bfchar and bfrange). The key packs the byte count: (len shl 24) or code. */
    fun parseCMap(s: String): Map<Int, String> {
        val map = HashMap<Int, String>()
        fun hexText(h: String): String {
            val sb = StringBuilder()
            var i = 0
            while (i + 4 <= h.length) {
                sb.append(h.substring(i, i + 4).toInt(16).toChar())
                i += 4
            }
            if (sb.isEmpty() && h.isNotEmpty()) sb.append(h.toInt(16).toChar())
            return sb.toString()
        }
        for (block in Regex("beginbfchar(.*?)endbfchar", RegexOption.DOT_MATCHES_ALL).findAll(s)) {
            Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]*)>").findAll(block.groupValues[1]).forEach {
                val code = it.groupValues[1]
                map[((code.length / 2) shl 24) or code.toInt(16)] = hexText(it.groupValues[2])
            }
        }
        for (block in Regex("beginbfrange(.*?)endbfrange", RegexOption.DOT_MATCHES_ALL).findAll(s)) {
            Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*(<[0-9A-Fa-f]*>|\\[[^\\]]*])").findAll(block.groupValues[1]).forEach { m ->
                val lo = m.groupValues[1].toInt(16)
                val hi = m.groupValues[2].toInt(16)
                val len = m.groupValues[1].length / 2
                val dst = m.groupValues[3]
                if (hi - lo > 65535) return@forEach
                if (dst.startsWith("[")) {
                    Regex("<([0-9A-Fa-f]*)>").findAll(dst).forEachIndexed { k, d -> map[(len shl 24) or (lo + k)] = hexText(d.groupValues[1]) }
                } else {
                    val base = dst.trim('<', '>')
                    if (base.isEmpty()) return@forEach
                    val start = base.takeLast(4).toInt(16)
                    val prefix = hexText(base.dropLast(4))
                    for (code in lo..hi) map[(len shl 24) or code] = prefix + (start + code - lo).toChar()
                }
            }
        }
        return map
    }

    private fun bytesToText(raw: String, cmap: Map<Int, String>?): String {
        if (cmap.isNullOrEmpty()) return String(raw.toByteArray(Charsets.ISO_8859_1), CP1252)
        val two = cmap.keys.any { (it ushr 24) == 2 }
        val one = cmap.keys.any { (it ushr 24) == 1 }
        val sb = StringBuilder()
        var i = 0
        while (i < raw.length) {
            if (two && i + 1 < raw.length) {
                val code = (raw[i].code shl 8) or raw[i + 1].code
                val t = cmap[(2 shl 24) or code]
                if (t != null || !one) {
                    sb.append(t ?: "")
                    i += 2
                    continue
                }
            }
            sb.append(cmap[(1 shl 24) or raw[i].code] ?: raw[i].toString())
            i++
        }
        return sb.toString()
    }

    /** Walk a content stream and collect the text, with line breaks where the text moves down. */
    private fun pageText(c: String, fonts: Map<String, Map<Int, String>?>): String {
        val out = StringBuilder()
        val operands = ArrayList<Any>()
        var font: Map<Int, String>? = null
        var i = 0
        fun nl() {
            if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
        }
        while (i < c.length) {
            val ch = c[i]
            when {
                ch.isWhitespace() -> i++
                ch == '%' -> while (i < c.length && c[i] != '\n' && c[i] != '\r') i++
                ch == '(' -> {
                    val (s, end) = literal(c, i)
                    operands.add(s)
                    i = end
                }
                ch == '<' && i + 1 < c.length && c[i + 1] == '<' -> { // inline dictionary: skip
                    val end = c.indexOf(">>", i)
                    i = if (end < 0) c.length else end + 2
                }
                ch == '<' -> {
                    val end = c.indexOf('>', i).let { if (it < 0) c.length else it }
                    val hex = c.substring(i + 1, end).filter { !it.isWhitespace() }.let { if (it.length % 2 == 1) it + "0" else it }
                    val sb = StringBuilder()
                    var k = 0
                    while (k + 2 <= hex.length) {
                        sb.append((hex.substring(k, k + 2).toIntOrNull(16) ?: 32).toChar())
                        k += 2
                    }
                    operands.add(sb.toString())
                    i = end + 1
                }
                ch == '[' -> {
                    operands.add("[")
                    i++
                }
                ch == ']' -> {
                    val arr = ArrayList<Any>()
                    while (operands.isNotEmpty() && operands.last() != "[") arr.add(0, operands.removeAt(operands.size - 1))
                    if (operands.isNotEmpty()) operands.removeAt(operands.size - 1)
                    operands.add(arr)
                    i++
                }
                ch == '/' -> {
                    var j = i + 1
                    while (j < c.length && !c[j].isWhitespace() && c[j] !in "/[]()<>{}%") j++
                    operands.add(Name(c.substring(i + 1, j)))
                    i = j
                }
                ch.isDigit() || ch == '-' || ch == '+' || ch == '.' -> {
                    var j = i + 1
                    while (j < c.length && (c[j].isDigit() || c[j] == '.')) j++
                    operands.add(c.substring(i, j).toDoubleOrNull() ?: 0.0)
                    i = j
                }
                else -> {
                    var j = i
                    while (j < c.length && !c[j].isWhitespace() && c[j] !in "/[]()<>{}%") j++
                    if (j == i) j++
                    val op = c.substring(i, j)
                    i = j
                    when (op) {
                        "Tf" -> font = (operands.firstOrNull { it is Name } as? Name)?.let { fonts[it.n] }
                        "Tj" -> (operands.lastOrNull() as? String)?.let { out.append(bytesToText(it, font)) }
                        "'", "\"" -> {
                            nl()
                            (operands.lastOrNull() as? String)?.let { out.append(bytesToText(it, font)) }
                        }
                        "TJ" -> (operands.lastOrNull() as? List<*>)?.forEach { part ->
                            when (part) {
                                is String -> out.append(bytesToText(part, font))
                                is Double -> if (part < -180 && out.isNotEmpty() && out.last() != ' ') out.append(' ')
                            }
                        }
                        "T*" -> nl()
                        "Td", "TD" -> {
                            val ty = operands.getOrNull(1) as? Double ?: 0.0
                            val tx = operands.getOrNull(0) as? Double ?: 0.0
                            if (Math.abs(ty) > 0.5) nl() else if (tx > 1 && out.isNotEmpty() && out.last() != ' ' && out.last() != '\n') out.append(' ')
                        }
                        "Tm" -> nl()
                        "ET" -> if (out.isNotEmpty() && out.last() != '\n' && out.last() != ' ') out.append(' ')
                        "BI" -> { // inline picture: skip its data
                            val e = Regex("\\sEI\\s").find(c, i)
                            i = e?.range?.last ?: c.length
                        }
                    }
                    operands.clear()
                }
            }
        }
        return out.toString()
    }

    private class Name(val n: String)

    /** A "(…)" string with escapes and nested brackets. Returns (bytes as chars, index after it). */
    private fun literal(c: String, start: Int): Pair<String, Int> {
        val sb = StringBuilder()
        var depth = 0
        var i = start
        while (i < c.length) {
            val ch = c[i]
            when {
                ch == '\\' && i + 1 < c.length -> {
                    val e = c[i + 1]
                    i += 2
                    when (e) {
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        '\r' -> if (i < c.length && c[i] == '\n') i++
                        '\n' -> {}
                        in '0'..'7' -> {
                            var j = i - 1
                            var v = 0
                            var k = 0
                            while (j < c.length && k < 3 && c[j] in '0'..'7') {
                                v = v * 8 + (c[j] - '0')
                                j++
                                k++
                            }
                            sb.append((v and 0xff).toChar())
                            i = j
                        }
                        else -> sb.append(e)
                    }
                    continue
                }
                ch == '(' -> {
                    if (depth > 0) sb.append(ch)
                    depth++
                }
                ch == ')' -> {
                    depth--
                    if (depth == 0) return sb.toString() to i + 1
                    sb.append(ch)
                }
                else -> sb.append(ch)
            }
            i++
        }
        return sb.toString() to i
    }
}
