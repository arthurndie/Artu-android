package com.hfatech.artu.core

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Where the owner's files are and which places Artu must never touch. On Android, home = shared storage
 * (/storage/emulated/0); privateRoots = Artu's own app folders (keys, settings), which tools may never read.
 */
class FileEnv(
    val home: File,
    val privateRoots: List<File> = emptyList(),
    val artuFolder: File = File(home, "Artu"),
) {
    companion object {
        val SECRET_FILES = Regex("(token\\.json|credentials\\.json|id_rsa|id_ed25519|\\.env$|\\.ssh|\\.aws|key\\.txt|" +
            "default_key|\\.dev\\.vars|keystore|\\.jks$|vault)", RegexOption.IGNORE_CASE)
        /** Spoken names of the usual folders -> the real Android folder. */
        val ALIASES = mapOf(
            "downloads" to "Download", "download" to "Download", "telechargements" to "Download", "téléchargements" to "Download",
            "documents" to "Documents", "docs" to "Documents", "pictures" to "Pictures", "images" to "Pictures",
            "photos" to "DCIM/Camera", "camera" to "DCIM/Camera", "dcim" to "DCIM", "music" to "Music", "musique" to "Music",
            "videos" to "Movies", "vidéos" to "Movies", "movies" to "Movies", "films" to "Movies", "desktop" to "Documents",
            "bureau" to "Documents", "recordings" to "Recordings", "screenshots" to "Pictures/Screenshots",
            "whatsapp" to "Android/media/com.whatsapp/WhatsApp/Media",
        )
    }

    /** "~/Downloads/x.pdf", "Downloads/x.pdf", "/storage/emulated/0/Download/x.pdf" -> a File. */
    fun resolve(path: String?): File {
        var p = (path ?: "").trim().trim('"', '\'')
        if (p.startsWith("file://")) p = p.removePrefix("file://")
        if (p == "~" || p.isEmpty()) return home
        if (p.startsWith("~/")) p = p.substring(2)
        if (p.startsWith("/")) return File(p)
        val first = p.substringBefore('/')
        val rest = if ('/' in p) p.substringAfter('/') else ""
        val mapped = ALIASES[first.lowercase()]
        return if (mapped != null) File(File(home, mapped), rest).let { if (rest.isEmpty()) File(home, mapped) else it } else File(home, p)
    }

    fun isPrivate(f: File): Boolean {
        val c = canon(f)
        return privateRoots.any { r -> canon(r).let { c == it || c.startsWith("$it/") } } || SECRET_FILES.containsMatchIn(c)
    }

    /** Never delete or move: the top of storage, Android's own folders, system folders, Artu's private data. */
    fun isProtected(f: File): Boolean {
        val c = canon(f)
        val h = canon(home)
        if (c == "/" || c == h || isPrivate(f)) return true
        val system = listOf("/system", "/data", "/proc", "/dev", "/vendor", "/sys", "/apex", "/product", "/odm")
        if (system.any { c == it || c.startsWith("$it/") } && !c.startsWith(h)) return true
        val android = listOf("$h/Android", "$h/Android/data", "$h/Android/obb")
        return android.any { c == it } || c.startsWith("$h/Android/data/") || c.startsWith("$h/Android/obb/")
    }

    private fun canon(f: File): String = try {
        f.canonicalPath.trimEnd('/')
    } catch (e: Exception) {
        f.absolutePath.trimEnd('/')
    }.ifEmpty { "/" }
}

/** Put the files of ONE folder in order (port of organize_files from p_system.py). Pure planning, then apply. */
object Tidy {
    val TYPES = linkedMapOf(
        "Images" to "jpg jpeg png gif bmp webp svg heic heif tif tiff ico raw",
        "Videos" to "mp4 mkv avi mov wmv webm flv m4v 3gp mpg mpeg",
        "Audio" to "mp3 wav ogg m4a flac aac opus wma amr",
        "Documents" to "pdf doc docx odt rtf txt md xls xlsx csv ods ppt pptx odp epub",
        "Archives" to "zip rar 7z tar gz bz2 xz iso",
        "Apps" to "apk apks xapk exe msi bat sh deb appimage",
    )
    val EXT_TYPE: Map<String, String> = TYPES.flatMap { (folder, exts) -> exts.split(" ").map { it to folder } }.toMap()
    val GROUPS = listOf("type", "letter", "date", "extension")
    val ORDERS = listOf("a-z", "z-a", "newest", "oldest", "largest", "smallest")
    private val PREFIX = Regex("^\\d{3,4}_")
    private val SKIP = setOf("desktop.ini", "thumbs.db", ".ds_store", ".nomedia")

    data class Item(val name: String, val size: Long, val modified: Long)
    data class Move(val from: String, val to: String)

    fun eligible(name: String): Boolean {
        val low = name.lowercase()
        return low !in SKIP && !name.startsWith(".") && !name.startsWith("~$") &&
            listOf(".lnk", ".url", ".tmp", ".crdownload", ".part", ".pending").none { low.endsWith(it) }
    }

    /**
     * files: the files directly in the folder. exists(relativePath): is something already there?
     * Returns the moves as paths relative to the folder ("photo.jpg" -> "Images/photo.jpg").
     */
    fun plan(files: List<Item>, group: String, order: String, numbered: Boolean, exists: (String) -> Boolean = { false }): List<Move> {
        val items = files.filter { eligible(it.name) }
        val moves = ArrayList<Move>()
        val taken = HashSet<String>()
        fun free(rel: String): String {
            var out = rel
            var n = 2
            val dir = rel.substringBeforeLast('/', "")
            val name = rel.substringAfterLast('/')
            val stem = name.substringBeforeLast('.', name)
            val ext = if ('.' in name) "." + name.substringAfterLast('.') else ""
            while (exists(out) || out.lowercase() in taken) {
                out = (if (dir.isEmpty()) "" else "$dir/") + "$stem ($n)$ext"
                n++
            }
            taken.add(out.lowercase())
            return out
        }
        if (group.isNotEmpty()) {
            for (it in items.sortedBy { f -> f.name.lowercase() }) {
                val ext = it.name.substringAfterLast('.', "").lowercase()
                val sub = when (group) {
                    "type" -> EXT_TYPE[ext] ?: "Other"
                    "letter" -> {
                        val first = PREFIX.replace(it.name, "").take(1).uppercase()
                        when {
                            first.isNotEmpty() && first[0].isLetter() -> first
                            first.isNotEmpty() && first[0].isDigit() -> "0-9"
                            else -> "#"
                        }
                    }
                    "date" -> SimpleDateFormat("yyyy-MM", Locale.US).format(Date(it.modified))
                    else -> ext.uppercase().ifEmpty { "No extension" }
                }
                moves.add(Move(it.name, free("$sub/${it.name}")))
            }
        } else if (numbered) {
            val sorted = when (order) {
                "z-a" -> items.sortedByDescending { PREFIX.replace(it.name, "").lowercase() }
                "newest" -> items.sortedByDescending { it.modified }
                "oldest" -> items.sortedBy { it.modified }
                "largest" -> items.sortedByDescending { it.size }
                "smallest" -> items.sortedBy { it.size }
                else -> items.sortedBy { PREFIX.replace(it.name, "").lowercase() }
            }
            val width = if (items.size > 999) 4 else 3
            sorted.forEachIndexed { i, f ->
                val new = String.format("%0${width}d_%s", i + 1, PREFIX.replace(f.name, ""))
                if (new != f.name) moves.add(Move(f.name, new))
            }
        }
        return moves
    }
}

/** Zip and unzip with the usual safety rules (no file may land outside the target folder). */
object Zips {
    fun zip(src: File, out: File): Int {
        var n = 0
        ZipOutputStream(FileOutputStream(out)).use { z ->
            val base = src.parentFile ?: src
            val all = if (src.isDirectory) src.walkTopDown().toList() else listOf(src)
            for (f in all) {
                if (f == out) continue
                val name = f.relativeTo(base).invariantSeparatorsPath + if (f.isDirectory) "/" else ""
                z.putNextEntry(ZipEntry(name))
                if (f.isFile) {
                    FileInputStream(f).use { it.copyTo(z) }
                    n++
                }
                z.closeEntry()
            }
        }
        return n
    }

    /** Extract into dest. Refuses entries that try to escape the folder ("zip slip"). Max 2 GB in total. */
    fun unzip(zip: File, dest: File, maxBytes: Long = 2L * 1024 * 1024 * 1024): Int {
        var n = 0
        var total = 0L
        val root = dest.canonicalFile
        ZipInputStream(FileInputStream(zip)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val target = File(root, e.name).canonicalFile
                if (target.path != root.path && !target.path.startsWith(root.path + File.separator)) {
                    throw SecurityException("the archive tries to write outside its folder (${e.name})")
                }
                if (e.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { out ->
                        val buf = ByteArray(65536)
                        while (true) {
                            val r = z.read(buf)
                            if (r < 0) break
                            total += r
                            if (total > maxBytes) throw IllegalStateException("the archive is bigger than 2 GB once unpacked")
                            out.write(buf, 0, r)
                        }
                    }
                    n++
                }
            }
        }
        return n
    }
}

/** Reading the text of any common document (txt, docx, xlsx, pptx, pdf…). */
object DocText {
    val TEXT_EXT = setOf("txt", "md", "csv", "log", "ini", "cfg", "conf", "json", "xml", "yaml", "yml", "html", "htm", "css",
        "js", "ts", "py", "java", "c", "cpp", "h", "cs", "php", "rb", "go", "rs", "sql", "sh", "bat", "ps1", "tex", "srt",
        "vtt", "toml", "kt", "dart", "swift", "vue", "jsx", "tsx", "rtf")

    fun read(f: File, maxChars: Int = 8000): String {
        val ext = f.extension.lowercase()
        val text = when (ext) {
            "docx" -> Ooxml.docxText(f)
            "xlsx" -> Ooxml.xlsxText(f)
            "pptx" -> Ooxml.pptxText(f)
            "pdf" -> PdfText.extract(f.readBytes())
            else -> decode(f.readBytes())
        }
        return text.take(maxChars)
    }

    fun decode(raw: ByteArray): String {
        val s = String(raw, Charsets.UTF_8)
        return if ('�' in s) String(raw, Charsets.ISO_8859_1) else s
    }

    fun isText(f: File) = f.extension.lowercase() in TEXT_EXT
}
