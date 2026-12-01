package com.hfatech.artu.core

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Undo for file changes (port of checkpoints.py). Before Artu changes or replaces a file, a copy is kept; files and
 * folders it creates and files it moves are written down. "Undo that" puts things back as they were, one request at a
 * time. The last 30 requests, at most 300 MB; files above 50 MB are not copied. Undoing a file Artu created sends it
 * to Artu's trash (recoverable), never straight to deletion.
 */
class Checkpoints(private val root: File, private val trash: Trash) {
    companion object {
        const val MAX_GROUPS = 30
        const val MAX_FILE = 50L * 1024 * 1024
        const val MAX_TOTAL = 300L * 1024 * 1024
    }

    /** One request's changes. Created lazily: a request that changes nothing leaves no folder. */
    class Group(val label: String) {
        var dir: File? = null
    }

    private val lock = Any()

    fun begin(label: String) = Group(label.take(120))

    private fun current(g: Group): File = synchronized(lock) {
        g.dir?.let { return it }
        root.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        var d = File(root, stamp)
        var n = 2
        while (d.exists()) d = File(root, "$stamp-${n++}")
        File(d, "files").mkdirs()
        writeLog(d, jobj("label" to g.label, "when" to System.currentTimeMillis(), "changes" to emptyList<Any?>(), "undone" to false))
        g.dir = d
        trim()
        d
    }

    private fun log(d: File): MutableMap<String, Any?> =
        LinkedHashMap(Json.obj(Files.readOrNull(File(d, "log.json"))) ?: jobj("label" to "", "when" to 0, "changes" to emptyList<Any?>(), "undone" to true))

    private fun writeLog(d: File, log: Map<String, Any?>) = Files.writeAtomic(File(d, "log.json"), Json.stringify(log))

    private fun changes(log: Map<String, Any?>): MutableList<Map<String, Any?>> =
        (Json.asList(log["changes"])?.mapNotNull { Json.asMap(it) } ?: emptyList()).toMutableList()

    private fun size(f: File): Long = f.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun groups() = (root.listFiles()?.filter { it.isDirectory } ?: emptyList()).sortedBy { it.name }

    private fun trim() {
        val gs = groups().toMutableList()
        while (gs.size > MAX_GROUPS) gs.removeAt(0).deleteRecursively()
        while (gs.size > 1 && gs.sumOf { size(it) } > MAX_TOTAL) gs.removeAt(0).deleteRecursively()
    }

    private fun add(g: Group?, entry: Map<String, Any?>) {
        if (g == null) return
        synchronized(lock) {
            val d = current(g)
            val l = log(d)
            val c = changes(l)
            c.add(entry)
            l["changes"] = c
            writeLog(d, l)
        }
    }

    /** Call just before a file is written, replaced or created. Returns false when it is too big to keep a copy. */
    fun beforeChange(g: Group?, path: File): Boolean {
        if (g == null) return true
        synchronized(lock) {
            val d = current(g)
            val l = log(d)
            val c = changes(l)
            val key = path.absolutePath
            if (c.any { it["path"] == key }) return true // the state before this request is already kept
            if (path.isFile) {
                if (path.length() > MAX_FILE) {
                    c.add(jobj("kind" to "unsaved", "path" to key))
                    l["changes"] = c
                    writeLog(d, l)
                    return false
                }
                val copy = File(File(d, "files"), "${c.size}${if (path.extension.isNotEmpty()) "." + path.extension else ""}")
                path.copyTo(copy, overwrite = true)
                c.add(jobj("kind" to "changed", "path" to key, "copy" to copy.name))
            } else if (!path.exists()) {
                c.add(jobj("kind" to "created", "path" to key))
            }
            l["changes"] = c
            writeLog(d, l)
            return true
        }
    }

    /** A file that was just made by something Artu cannot watch beforehand (a download). */
    fun created(g: Group?, path: File) {
        if (path.exists()) add(g, jobj("kind" to "created", "path" to path.absolutePath))
    }

    fun createdFolder(g: Group?, path: File) {
        if (!path.exists()) add(g, jobj("kind" to "folder", "path" to path.absolutePath))
    }

    fun moved(g: Group?, src: File, dst: File) = add(g, jobj("kind" to "moved", "from" to src.absolutePath, "to" to dst.absolutePath))

    fun trashed(g: Group?, original: File, entryId: String) =
        add(g, jobj("kind" to "trashed", "path" to original.absolutePath, "trash" to entryId))

    /** The last requests that changed files, newest first. */
    fun recent(n: Int = 10): List<Map<String, Any?>> {
        val fmt = SimpleDateFormat("dd MMM HH:mm", Locale.US)
        return groups().reversed().mapNotNull { d ->
            val l = log(d)
            val c = changes(l)
            if (c.isEmpty()) null else jobj("id" to d.name, "request" to l["label"], "changes" to c.size, "undone" to l["undone"],
                "when" to fmt.format(Date((l["when"] as? Number)?.toLong() ?: 0L)),
                "files" to c.take(6).map { File((it["path"] ?: it["to"]).toString()).name })
        }.take(n)
    }

    /** Put back everything the last (or the given) request changed. Returns a summary. */
    fun undo(groupId: String? = null): Map<String, Any?> = synchronized(lock) {
        if (!root.exists()) return jobj("undone" to false, "reason" to "there is nothing to undo")
        val target = groups().reversed().firstOrNull { d ->
            val l = log(d)
            if (groupId != null) d.name == groupId else changes(l).isNotEmpty() && l["undone"] != true
        } ?: return jobj("undone" to false, "reason" to "there is nothing to undo")
        val l = log(target)
        if (l["undone"] == true) return jobj("undone" to false, "reason" to "that was already undone")
        val done = ArrayList<String>()
        val problems = ArrayList<String>()
        for (c in changes(l).reversed()) {
            try {
                when (c["kind"]) {
                    "changed" -> {
                        val p = File(c["path"].toString())
                        p.parentFile?.mkdirs()
                        File(File(target, "files"), c["copy"].toString()).copyTo(p, overwrite = true)
                        done.add("restored ${p.name}")
                    }
                    "created" -> {
                        val p = File(c["path"].toString())
                        if (p.exists()) {
                            trash.put(p, "undo")
                            done.add("removed ${p.name} (it is in Artu's trash)")
                        }
                    }
                    "folder" -> {
                        val p = File(c["path"].toString())
                        if (p.isDirectory && (p.list()?.isEmpty() == true)) {
                            p.delete()
                            done.add("removed the empty folder ${p.name}")
                        }
                    }
                    "moved" -> {
                        val a = File(c["to"].toString())
                        val b = File(c["from"].toString())
                        if (a.exists() && !b.exists()) {
                            b.parentFile?.mkdirs()
                            if (!a.renameTo(b)) {
                                a.copyRecursively(b)
                                a.deleteRecursively()
                            }
                            done.add("moved ${b.name} back")
                        } else {
                            problems.add("${b.name}: it was changed again since, so I left it")
                        }
                    }
                    "trashed" -> {
                        val r = trash.restore(c["trash"].toString())
                        if (r["restored"] == true) done.add("put ${File(c["path"].toString()).name} back") else problems.add(r["reason"].toString())
                    }
                    "unsaved" -> problems.add("${File(c["path"].toString()).name}: too big to keep a copy, so it cannot be undone")
                }
            } catch (e: Exception) {
                problems.add("${File((c["path"] ?: c["to"]).toString()).name}: ${e.javaClass.simpleName}")
            }
        }
        l["undone"] = true
        writeLog(target, l)
        val out = jobj("undone" to done.isNotEmpty(), "request" to l["label"], "done" to done.take(20))
        if (problems.isNotEmpty()) out["could_not"] = problems.take(10)
        out
    }
}

/**
 * Artu's trash: deleted files are moved here (on the same storage, so it is instant) and can be put back. Android has
 * no recycle bin for ordinary files, so Artu keeps its own. Entries older than 30 days are emptied.
 */
class Trash(private val root: File, private val clock: () -> Long = { System.currentTimeMillis() }) {
    private val lock = Any()
    private val index get() = File(root, "index.json")

    private fun entries(): MutableList<MutableMap<String, Any?>> =
        (Json.asList(Json.parseOrNull(Files.readOrNull(index)))?.mapNotNull { Json.asMap(it)?.let { m -> LinkedHashMap(m) } }
            ?: emptyList()).toMutableList()

    private fun save(items: List<Map<String, Any?>>) = Files.writeAtomic(index, Json.stringify(items, 1))

    /** Move a file or folder to the trash. Returns the entry id. */
    fun put(f: File, why: String = "delete"): String = synchronized(lock) {
        root.mkdirs()
        val id = "${clock()}-${(Math.random() * 1e6).toLong()}"
        val dest = File(File(root, id), f.name)
        dest.parentFile.mkdirs()
        if (!f.renameTo(dest)) { // another storage: copy, then remove the original
            if (f.isDirectory) f.copyRecursively(dest, overwrite = true) else f.copyTo(dest, overwrite = true)
            if (!f.deleteRecursively()) throw IllegalStateException("could not remove ${f.name} after copying it to the trash")
        }
        val items = entries()
        items.add(jobj("id" to id, "name" to f.name, "from" to f.absolutePath, "when" to clock(), "why" to why))
        save(items)
        id
    }

    fun list(): List<Map<String, Any?>> = synchronized(lock) { entries().sortedByDescending { (it["when"] as? Number)?.toLong() ?: 0L } }

    /** Put a trashed file back where it was (or next to it, if that name is taken again). */
    fun restore(idOrName: String): Map<String, Any?> = synchronized(lock) {
        val items = entries()
        val e = items.firstOrNull { it["id"] == idOrName }
            ?: items.filter { it["name"].toString().equals(idOrName, ignoreCase = true) }.maxByOrNull { (it["when"] as? Number)?.toLong() ?: 0L }
            ?: return jobj("restored" to false, "reason" to "nothing called “$idOrName” is in the trash")
        val src = File(File(root, e["id"].toString()), e["name"].toString())
        if (!src.exists()) {
            items.remove(e)
            save(items)
            return jobj("restored" to false, "reason" to "${e["name"]} is no longer in the trash")
        }
        val back = Files.freeName(File(e["from"].toString()))
        back.parentFile?.mkdirs()
        if (!src.renameTo(back)) {
            if (src.isDirectory) src.copyRecursively(back) else src.copyTo(back)
            src.deleteRecursively()
        }
        File(root, e["id"].toString()).deleteRecursively()
        items.remove(e)
        save(items)
        jobj("restored" to true, "path" to back.absolutePath)
    }

    /** Remove entries older than the given number of days. Returns how many were removed. */
    fun purge(days: Int = 30): Int = synchronized(lock) {
        val limit = clock() - days * 86_400_000L
        val items = entries()
        val old = items.filter { ((it["when"] as? Number)?.toLong() ?: 0L) < limit }
        old.forEach { File(root, it["id"].toString()).deleteRecursively() }
        items.removeAll(old)
        save(items)
        old.size
    }
}
