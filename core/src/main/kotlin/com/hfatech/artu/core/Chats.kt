package com.hfatech.artu.core

import java.io.File
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Several chats (port of chats.py): each has its own conversation and summary, so a new subject starts clean and you
 * can go back to an older one. History entries are plain maps: {"role": "user"|"assistant", "text": …}.
 */
class Chats(private val dir: File) {
    companion object {
        const val MAIN = "main"
    }

    data class Entry(val id: String, val title: String, val updated: Long)

    private val lock = Any()
    private val index get() = File(dir, "index.json")
    fun path(cid: String) = File(dir, "${cid.replace(Regex("[^A-Za-z0-9_-]"), "_")}.json")

    private fun readIndex(): MutableMap<String, Any?> {
        val data = LinkedHashMap(Json.obj(Files.readOrNull(index)) ?: emptyMap())
        val chats = LinkedHashMap(Json.asMap(data["chats"]) ?: emptyMap())
        if (MAIN !in chats) chats[MAIN] = jobj("title" to "", "updated" to 0)
        data["chats"] = chats
        if (data["current"]?.toString() !in chats) data["current"] = MAIN
        return data
    }

    private fun writeIndex(data: Map<String, Any?>) = Files.writeAtomic(index, Json.stringify(data, 1))

    @Suppress("UNCHECKED_CAST")
    private fun chatsOf(data: Map<String, Any?>) = data["chats"] as MutableMap<String, Any?>

    /** Newest first. An empty title means "the first chat" / "new chat" (the app shows it in the right language). */
    fun listing(): List<Entry> = synchronized(lock) {
        chatsOf(readIndex()).map { (id, v) ->
            val m = Json.asMap(v) ?: emptyMap()
            Entry(id, m["title"]?.toString() ?: "", (m["updated"] as? Number)?.toLong() ?: 0L)
        }.sortedByDescending { it.updated }
    }

    fun current(): String = synchronized(lock) { readIndex()["current"].toString() }

    fun setCurrent(cid: String) = synchronized(lock) {
        val d = readIndex()
        if (cid in chatsOf(d)) {
            d["current"] = cid
            writeIndex(d)
        }
    }

    fun create(): String = synchronized(lock) {
        val d = readIndex()
        val base = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        var cid = base
        var n = 2
        while (cid in chatsOf(d)) cid = "$base-${n++}"
        chatsOf(d)[cid] = jobj("title" to "", "updated" to System.currentTimeMillis())
        d["current"] = cid
        writeIndex(d)
        cid
    }

    fun rename(cid: String, name: String) = synchronized(lock) {
        val n = name.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ").take(60)
        val d = readIndex()
        val c = Json.asMap(chatsOf(d)[cid]) ?: return@synchronized
        if (n.isNotEmpty()) {
            chatsOf(d)[cid] = LinkedHashMap(c).also { it["title"] = n }
            writeIndex(d)
        }
    }

    /** The chat was used: newest first in the list; a new chat takes its first request as its title. */
    fun touch(cid: String, firstRequest: String = "") = synchronized(lock) {
        val d = readIndex()
        val c = LinkedHashMap(Json.asMap(chatsOf(d)[cid]) ?: jobj("title" to "", "updated" to 0))
        c["updated"] = System.currentTimeMillis()
        if ((c["title"]?.toString() ?: "").isEmpty() && firstRequest.isNotBlank()) {
            val t = firstRequest.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
            c["title"] = if (t.length > 40) t.take(40).trimEnd() + "…" else t
        }
        chatsOf(d)[cid] = c
        writeIndex(d)
    }

    /** Delete a chat. The first chat is only emptied. Returns the chat that is current afterwards. */
    fun delete(cid: String): String = synchronized(lock) {
        val d = readIndex()
        path(cid).delete()
        if (cid == MAIN) chatsOf(d)[MAIN] = jobj("title" to "", "updated" to 0) else chatsOf(d).remove(cid)
        if (d["current"] == cid || d["current"].toString() !in chatsOf(d)) {
            d["current"] = chatsOf(d).maxByOrNull { (Json.asMap(it.value)?.get("updated") as? Number)?.toLong() ?: 0L }?.key ?: MAIN
        }
        writeIndex(d)
        d["current"].toString()
    }

    /** (history, summary) of a chat. */
    fun load(cid: String): Pair<List<Map<String, Any?>>, String> {
        val saved = Json.obj(Files.readOrNull(path(cid))) ?: return emptyList<Map<String, Any?>>() to ""
        val hist = Json.asList(saved["history"])?.mapNotNull { Json.asMap(it) } ?: emptyList()
        return hist to (saved["summary"]?.toString() ?: "")
    }

    fun save(cid: String, history: List<Map<String, Any?>>, summary: String) = synchronized(lock) {
        Files.writeAtomic(path(cid), Json.stringify(jobj("summary" to summary, "history" to history)))
    }
}

/**
 * Shortcuts (port of routines.py): when the same request has been done successfully twice in exactly the same way,
 * Artu saves the steps and replays them next time: no AI, no waiting. Only safe, repeatable steps can become shortcuts.
 */
class Routines(private val file: File, private val enabled: () -> Boolean = { true }) {
    companion object {
        val REPLAYABLE = setOf("open_app", "open_url", "set_volume", "set_brightness", "set_radio", "flashlight",
            "do_not_disturb", "media_control", "open_settings", "press_button", "wait")
        val CHECKS = mapOf("open_app" to "launched", "open_url" to "opened", "set_radio" to "done", "open_settings" to "opened",
            "flashlight" to "done", "do_not_disturb" to "done")
        val SKIP_IN_SIGNATURE = setOf("wait")
        const val NEEDED = 2
        private val POLITE = Regex("^(please|can you|could you|would you|hey|ok|okay|s'il te plait|stp|peux[- ]tu|tu peux)\\s+|" +
            "\\s+(please|for me|now|thanks|thank you|stp|svp|merci|maintenant)$")

        fun norm(text: String?): String {
            var t = Normalizer.normalize((text ?: "").lowercase(), Normalizer.Form.NFKD).replace(Regex("\\p{Mn}+"), "")
            t = t.replace(Regex("[^\\p{L}\\p{N}_\\s']"), " ").replace(Regex("\\s+"), " ").trim()
            repeat(3) { t = POLITE.replace(t, "").trim() }
            return t
        }

        private val COMMANDS = listOf(
            Regex("^(?:save|make|keep) (?:that|this|it) (?:as )?(?:a |my )?shortcut(?: (?:called|named) (.+))?$|" +
                "^(?:enregistre|garde|fais)(?: [çc]a| cela)? (?:comme |en )?(?:un )?raccourci(?: (?:appel[ée]|nomm[ée]) (.+))?$") to "save",
            Regex("^(?:list|show|what are) (?:my |the )?shortcuts$|^(?:liste|montre)(?:[- ]moi)? (?:mes )?raccourcis$") to "list",
            Regex("^(?:forget|delete|remove) (?:the |my )?shortcuts? (.+)$|^(?:forget|delete|remove) (all) (?:my |the )?shortcuts$|" +
                "^(?:oublie|supprime) (?:le |les |mes )?raccourcis? (.+)$") to "forget",
        )

        /** Shortcut management sentences -> (action, argument) or (null, null). */
        fun command(text: String?): Pair<String?, String?> {
            val t = norm(text)
            for ((rx, action) in COMMANDS) {
                val m = rx.find(t) ?: continue
                if (m.range.first != 0) continue
                return action to m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }
            }
            return null to null
        }

        fun stepOk(name: String, result: Map<String, Any?>?): Boolean {
            if (result == null || truthy(result["error"])) return false
            if ("declined" in (result["reason"]?.toString() ?: "")) return false
            val need = CHECKS[name] ?: return true
            return truthy(result[need])
        }

        fun replayable(calls: List<CallRecord>) = calls.isNotEmpty() && calls.all { it.name in REPLAYABLE && it.ok } &&
            calls.any { it.name !in SKIP_IN_SIGNATURE } && calls.size <= 12
    }

    private val lock = Any()

    private fun load(): MutableMap<String, Any?> {
        val d = LinkedHashMap(Json.obj(Files.readOrNull(file)) ?: emptyMap())
        d["seen"] = LinkedHashMap(Json.asMap(d["seen"]) ?: emptyMap())
        d["shortcuts"] = LinkedHashMap(Json.asMap(d["shortcuts"]) ?: emptyMap())
        return d
    }

    @Suppress("UNCHECKED_CAST")
    private fun MutableMap<String, Any?>.sub(k: String) = this[k] as MutableMap<String, Any?>

    private fun save(d: MutableMap<String, Any?>) {
        val seen = d.sub("seen")
        if (seen.size > 300) {
            val keep = seen.entries.sortedBy { (Json.asMap(it.value)?.get("last") as? Number)?.toLong() ?: 0L }.takeLast(200)
            d["seen"] = LinkedHashMap(keep.associate { it.key to it.value })
        }
        Files.writeAtomic(file, Json.stringify(d, 1))
    }

    private fun signature(calls: List<CallRecord>) =
        Json.stringify(calls.filter { it.name !in SKIP_IN_SIGNATURE }.map { listOf(it.name, it.args.toSortedMap()) })

    /** After a successful AI-handled request. Returns the shortcut name if it just became a shortcut. */
    fun learn(text: String, calls: List<CallRecord>, reply: String): String? {
        if (!enabled()) return null
        val key = norm(text)
        if (key.isEmpty() || key.length > 120 || !replayable(calls)) return null
        val sig = signature(calls)
        synchronized(lock) {
            val d = load()
            if (key in d.sub("shortcuts")) return null
            val s = Json.asMap(d.sub("seen")[key])
            val count = if (s != null && s["sig"] == sig) ((s["count"] as? Number)?.toInt() ?: 0) + 1 else 1
            d.sub("seen")[key] = jobj("sig" to sig, "count" to count, "last" to System.currentTimeMillis())
            var made: String? = null
            if (count >= NEEDED) {
                d.sub("shortcuts")[key] = jobj("steps" to calls.map { jobj("name" to it.name, "args" to it.args) },
                    "reply" to reply.take(300), "made" to System.currentTimeMillis(), "uses" to 0, "alias" to emptyList<String>())
                d.sub("seen").remove(key)
                made = key
            }
            save(d)
            return made
        }
    }

    fun saveLast(text: String, calls: List<CallRecord>, reply: String, name: String?): Pair<Boolean, String> {
        if (!replayable(calls)) {
            return false to "That last request can't become a shortcut: it used steps I won't replay without thinking " +
                "(like reading the screen, deleting or sending)."
        }
        val key = norm(text)
        synchronized(lock) {
            val d = load()
            d.sub("shortcuts")[key] = jobj("steps" to calls.map { jobj("name" to it.name, "args" to it.args) },
                "reply" to reply.take(300), "made" to System.currentTimeMillis(), "uses" to 0,
                "alias" to if (!name.isNullOrBlank() && norm(name) != key) listOf(norm(name)) else emptyList())
            save(d)
        }
        return true to "Saved. Say “${name ?: text}” and I'll do it instantly."
    }

    /** (key, shortcut) for this request, or null. */
    fun find(text: String): Pair<String, Map<String, Any?>>? {
        if (!enabled()) return null
        val key = norm(text)
        if (key.isEmpty()) return null
        val shortcuts = synchronized(lock) { load().sub("shortcuts") }
        Json.asMap(shortcuts[key])?.let { return key to it }
        for ((k, v) in shortcuts) {
            val s = Json.asMap(v) ?: continue
            if (key in (Json.asList(s["alias"])?.map { it.toString() } ?: emptyList())) return k to s
        }
        return null
    }

    fun used(key: String) = synchronized(lock) {
        val d = load()
        val s = Json.asMap(d.sub("shortcuts")[key]) ?: return@synchronized
        d.sub("shortcuts")[key] = LinkedHashMap(s).also { it["uses"] = ((s["uses"] as? Number)?.toInt() ?: 0) + 1 }
        save(d)
    }

    fun listing(): List<String> = synchronized(lock) {
        load().sub("shortcuts").map { (k, v) -> Json.asList(Json.asMap(v)?.get("alias"))?.firstOrNull()?.toString() ?: k }
    }

    /** "all" forgets every shortcut. Returns how many were removed. */
    fun forget(name: String): Int = synchronized(lock) {
        val key = norm(name)
        val d = load()
        val n: Int
        if (key in setOf("all", "everything", "all of them", "tout", "tous")) {
            n = d.sub("shortcuts").size
            d["shortcuts"] = LinkedHashMap<String, Any?>()
            d["seen"] = LinkedHashMap<String, Any?>()
        } else {
            val gone = d.sub("shortcuts").filter { (k, v) ->
                k == key || key in (Json.asList(Json.asMap(v)?.get("alias"))?.map { it.toString() } ?: emptyList())
            }.keys.toList()
            gone.forEach { d.sub("shortcuts").remove(it) }
            n = gone.size
        }
        save(d)
        n
    }
}
