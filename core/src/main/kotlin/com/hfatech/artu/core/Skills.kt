package com.hfatech.artu.core

import java.io.File
import java.net.URLEncoder

/**
 * Skills: pages of instructions (text, never a program). Built-in ones ship with the app; more come from the HFA
 * Skills Store, and Artu adds one only when BOTH are true (port of store.py):
 *   1. the owner asked for it (and confirmed), and
 *   2. it carries a valid Ed25519 signature from the publisher (the public key in Distribution).
 * A pack looks like  HFAS1.<payload>.<signature>  (Ed25519 over "HFAS1.<payload>").
 */
class Skills(
    private val folder: File,
    private val builtIn: Map<String, Pair<String, String>> = emptyMap(),
    private val http: Transport? = null,
    private val publicKey: ByteArray? = runCatching { B64u.decode(Distribution.SKILLS_KEY) }.getOrNull(),
    private val server: String = Distribution.SERVER,
    private val licence: () -> String = { "" },
) {
    class StoreError(message: String) : Exception(message)

    data class Skill(val id: String, val name: String, val summary: String, val body: String, val version: Int, val author: String)

    companion object {
        const val PREFIX = "store-"
        const val MAX_BODY = 20000
        private val SLUG = Regex("^[a-z0-9][a-z0-9-]{1,48}[a-z0-9]$")
        fun oneLine(v: Any?, n: Int) = (v?.toString() ?: "").split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ").take(n)

        /** Check a pack's signature and contents. Returns the skill, or throws StoreError. */
        fun readPack(pack: String?, key: ByteArray?): Skill {
            if (key == null || key.size != 32) throw StoreError("The Skills Store is not set up in this copy of Artu.")
            val parts = (pack ?: "").trim().split(".")
            if (parts.size != 3 || parts[0] != "HFAS1") throw StoreError("This is not a skill from the Store.")
            val sig = try {
                B64u.decode(parts[2])
            } catch (e: Exception) {
                ByteArray(0)
            }
            if (!Ed25519.verify(key, ("HFAS1." + parts[1]).toByteArray(Charsets.US_ASCII), sig)) {
                throw StoreError("This skill's signature is wrong, so I did not add it. It may have been changed on the way.")
            }
            val skill = try {
                Json.obj(String(B64u.decode(parts[1]), Charsets.UTF_8))
            } catch (e: Exception) {
                null
            } ?: throw StoreError("This skill could not be read.")
            if (skill["t"] != "skill" || skill["app"] != "artu") throw StoreError("This pack is not a skill for Artu.")
            val id = skill["id"]?.toString() ?: ""
            if (!SLUG.matches(id)) throw StoreError("This skill has a bad name.")
            val body = skill["body"] as? String
            if (body == null || body.isBlank() || body.length > MAX_BODY) throw StoreError("This skill is empty or too long.")
            return Skill(id, oneLine(skill["name"], 60).ifEmpty { id }, oneLine(skill["summary"], 200), body.trim(),
                (skill["v"] as? Number)?.toInt() ?: 1, oneLine(skill["author"], 40).ifEmpty { "HFA" })
        }

        /** "---\nname: x\ndescription: y\n---\nbody" -> (name, description, body, platform) */
        fun parseFile(text: String, fallbackName: String): List<String> {
            var name = fallbackName
            var desc = ""
            var body = text
            var platform = ""
            if (text.startsWith("---")) {
                val parts = text.split("---", limit = 3)
                if (parts.size == 3) {
                    body = parts[2]
                    for (line in parts[1].lines()) {
                        when {
                            line.startsWith("name:") -> name = line.substring(5).trim()
                            line.startsWith("description:") -> desc = line.substring(12).trim()
                            line.startsWith("platform:") -> platform = line.substring(9).trim().lowercase()
                        }
                    }
                }
            }
            return listOf(name, desc, body.trim(), platform)
        }
    }

    val available get() = publicKey != null && server.startsWith("https://") && http != null

    /** Every skill Artu can load: built-in ones, then Store ones (same name = the Store's wins). */
    fun all(): Map<String, Pair<String, String>> {
        val out = LinkedHashMap(builtIn)
        folder.listFiles { f -> f.isFile && f.name.endsWith(".md") }?.sortedBy { it.name }?.forEach { f ->
            val (name, desc, body, platform) = parseFile(f.readText(), f.nameWithoutExtension)
            if (platform.isEmpty() || platform == "android") out[name] = desc to body
        }
        return out
    }

    fun use(name: String): Map<String, Any?> {
        val s = all()
        val hit = s[name] ?: s.entries.firstOrNull { it.key.equals(name, true) }?.value
            ?: return jobj("error" to "unknown skill", "available" to s.keys.toList())
        return jobj("skill" to name, "instructions" to hit.second)
    }

    fun prompt(): String {
        val s = all()
        return if (s.isEmpty()) "" else "Skills you can load with use_skill:\n" + s.entries.joinToString("\n") { "- ${it.key}: ${it.value.first}" }
    }

    fun installed(): List<Map<String, Any?>> = folder.listFiles { f -> f.name.startsWith(PREFIX) && f.name.endsWith(".md") }
        ?.sortedBy { it.name }?.map { f ->
            val meta = HashMap<String, String>()
            val text = f.readText()
            if (text.startsWith("---")) text.split("---", limit = 3).getOrNull(1)?.lines()?.forEach { line ->
                val k = line.substringBefore(':').trim()
                if (':' in line) meta[k] = line.substringAfter(':').trim()
            }
            val id = f.nameWithoutExtension.removePrefix(PREFIX)
            jobj("id" to id, "name" to (meta["name"] ?: id), "author" to (meta["author"] ?: "HFA"),
                "version" to (meta["version"]?.toIntOrNull() ?: 1))
        } ?: emptyList()

    /** The skills in the Store (names and summaries only). */
    fun browse(query: String = ""): List<Map<String, Any?>> {
        if (!available) throw StoreError("The Skills Store is not set up in this copy of Artu.")
        val url = "$server/api/skills?kind=skill&app=artu&q=" + URLEncoder.encode(query.take(60), "UTF-8")
        val rows = try {
            val r = http!!.get(url, timeoutMs = 15_000)
            if (r.status < 400) r.json()?.list("skills") else null
        } catch (e: Exception) {
            null
        } ?: throw StoreError("I could not reach the Skills Store. Check the internet and try again.")
        val have = installed().associate { it["id"].toString() to ((it["version"] as? Number)?.toInt() ?: 1) }
        return rows.take(100).mapNotNull { Json.asMap(it) }.filter { SLUG.matches(it["id"]?.toString() ?: "") }.map { s ->
            val id = s["id"].toString()
            val v = (s["version"] as? Number)?.toInt() ?: 1
            jobj("id" to id, "name" to (s["name"]?.toString() ?: id).take(60), "summary" to (s["summary"]?.toString() ?: "").take(200),
                "category" to (s["category"]?.toString() ?: "").take(30), "author" to (s["author"]?.toString() ?: "HFA").take(40),
                "min_plan" to (s["min_plan"]?.toString() ?: "free"), "version" to v, "added" to (id in have),
                "update" to (id in have && v > (have[id] ?: 1)))
        }
    }

    fun find(name: String): Map<String, Any?>? {
        fun key(s: String) = s.lowercase().replace("-", " ").split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
        val want = key(name)
        if (want.isEmpty()) return null
        val rows = browse("")
        rows.firstOrNull { want == key(it["id"].toString()) || want == key(it["name"].toString()) }?.let { return it }
        val close = rows.filter { want in key(it["name"].toString()) || key(it["name"].toString()) in want || want in key(it["id"].toString()) }
        return close.singleOrNull()
    }

    /** Download one skill and check its signature. */
    fun fetch(id: String): Skill {
        if (!available) throw StoreError("The Skills Store is not set up in this copy of Artu.")
        if (!SLUG.matches(id)) throw StoreError("I do not know that skill.")
        val lic = licence()
        val headers = if (lic.startsWith("HFA1.")) mapOf("Authorization" to "Licence $lic") else emptyMap()
        val r = try {
            http!!.get("$server/api/skill/$id", headers, 20_000)
        } catch (e: Exception) {
            throw StoreError("I could not reach the Skills Store. Check the internet and try again.")
        }
        val d = r.json()
        if (r.status == 402) throw StoreError("This skill is for Pro users. Enter your licence key in Settings to add it.")
        val pack = d?.get("pack")?.toString()
        if (r.status >= 400 || pack.isNullOrEmpty()) throw StoreError((d?.get("error")?.toString() ?: "The Store does not have that skill.").take(200))
        val skill = readPack(pack, publicKey)
        if (skill.id != id) throw StoreError("The Store sent a different skill than the one asked for, so I did not add it.")
        return skill
    }

    /** Save a VERIFIED skill where use_skill finds it. */
    fun install(s: Skill): File {
        folder.mkdirs()
        val f = File(folder, "$PREFIX${s.id}.md")
        f.writeText("---\nname: ${s.name}\ndescription: ${s.summary}\nstore: ${s.id}\nversion: ${s.version}\nauthor: ${s.author}\n---\n${s.body}\n")
        return f
    }

    fun remove(id: String): Boolean {
        if (!SLUG.matches(id)) return false
        return File(folder, "$PREFIX$id.md").delete()
    }
}
