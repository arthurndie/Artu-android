package com.hfatech.artu.core

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Talking with the publisher's website (port of community.py), the same protocol as the desktop app:
 *  - /api/activate registers this install (random id, app, version, "Android NN") and, with a passkey, activates it;
 *    the answer carries the signed token that the built-in brain (the AI relay) accepts.
 *  - /api/feedback sends a message the owner wrote (and an email only if they typed one).
 *  - an update file says when a newer Android version is published.
 *  - anonymous usage counts: OFF unless the owner ticks the box AND the publisher set an address (none today).
 * Nothing else is ever sent. No requests, files, contacts or keys.
 */
class Community(
    private val http: Transport,
    private val settings: Settings,
    private val dataDir: File,
    private val system: String,
    private val saveRelayToken: (String?) -> Unit,
) {
    val installId: String
        get() {
            val f = File(dataDir, "install_id")
            Files.readOrNull(f)?.trim()?.takeIf { Regex("^[a-f0-9]{16,64}$").matches(it) }?.let { return it }
            val v = UUID.randomUUID().toString().replace("-", "")
            Files.writeAtomic(f, v)
            return v
        }

    private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    /** What registration sends (shown to the owner before the first check-in). */
    fun registrationPreview(): Map<String, Any?> =
        jobj("install_id" to installId, "app" to Distribution.APP, "version" to Distribution.VERSION, "system" to system)

    /** Register and, with a passkey, activate. Returns (activated, message for the owner). */
    fun activate(key: String? = null, contact: String? = null): Pair<Boolean, String> {
        val body = LinkedHashMap(registrationPreview())
        val k = (key ?: "").uppercase().filter { it.isLetterOrDigit() || it == '-' }.take(20)
        if (k.isNotEmpty()) body["key"] = k
        val c = (contact ?: "").trim().take(120)
        if (c.isNotEmpty()) body["contact"] = c
        val r = try {
            http.postJson(Distribution.activateUrl, body, timeoutMs = 15_000)
        } catch (e: Exception) {
            return settings.bool("ACTIVATED") to "I could not reach the activation service. Check the internet and try again."
        }
        val d = if (r.status < 500) r.json() ?: emptyMap() else emptyMap()
        val activated = d["activated"] == true
        val changes = linkedMapOf<String, Any?>("CHECKIN" to today())
        if (activated) {
            changes["ACTIVATED"] = true
            if (k.isNotEmpty()) changes["PASSKEY"] = k
            val token = d["token"]?.toString() ?: ""
            if (token.startsWith("HFA1.")) saveRelayToken(token) // lets this install use the website's built-in brain
        } else if (k.isNotEmpty()) {
            changes["ACTIVATED"] = false
        }
        if (!activated && r.status < 400 && "activated" in d) {
            saveRelayToken(null) // the website says this install is no longer activated: the built-in brain stops too
            changes["ACTIVATED"] = false
        }
        if (c.isNotEmpty()) changes["CONTACT"] = c
        settings.save(changes)
        if (activated) return true to if (k.isNotEmpty()) "Activated. Thank you!" else ""
        if (k.isNotEmpty()) return false to (d["reason"] ?: d["error"] ?: "That passkey did not work.").toString().take(200)
        return false to ""
    }

    fun checkinDue() = settings.str("CHECKIN") != today()

    /** Returns (ok, message). kind: advice, complaint or feedback. */
    fun sendFeedback(rating: Int?, text: String, kind: String = "feedback", contact: String = ""): Pair<Boolean, String> {
        val body = jobj("type" to "feedback", "id" to installId, "install" to installId, "app" to Distribution.APP,
            "version" to Distribution.VERSION, "system" to system, "rating" to rating?.takeIf { it in 1..5 },
            "text" to text.trim().take(4000), "kind" to if (kind in setOf("advice", "complaint", "feedback")) kind else "feedback")
        if (contact.isNotBlank()) body["contact"] = contact.trim().take(120)
        return try {
            val r = http.postJson(Distribution.feedbackUrl, body, timeoutMs = 15_000)
            if (r.status < 400) true to (if (contact.isNotBlank()) "Thank you! We'll answer you by email." else "Thank you! Your message was sent.")
            else false to "The feedback service answered with an error (${r.status}). Please try again later."
        } catch (e: Exception) {
            false to "I could not reach the feedback service. Check the internet connection and try again."
        }
    }

    /** {"version", "notes", "url"} when a newer Android version is published, else null. */
    fun checkUpdate(): Map<String, Any?>? {
        val d = try {
            val r = http.get(Distribution.updateUrl, timeoutMs = 10_000)
            if (r.status < 400) r.json() else null
        } catch (e: Exception) {
            null
        } ?: return null
        val v = d["version"]?.toString() ?: return null
        if (compareVersions(v, Distribution.VERSION) <= 0) return null
        val url = d["url"]?.toString()?.takeIf { it.startsWith("https://") } ?: ""
        return jobj("version" to v.take(20), "notes" to (d["notes"]?.toString() ?: "").take(300), "url" to url)
    }

    // -------------------------------------------------------------------------------------------- usage counts
    private val statsFile get() = File(dataDir, "stats.json")

    /** Turn an activity event into plain counts for today. Content is never kept. */
    fun record(event: Map<String, Any?>) {
        val kind = event["kind"]?.toString() ?: return
        if (kind !in setOf("command", "reply", "tool", "brain_error")) return
        synchronized(this) {
            val data = LinkedHashMap(Json.obj(Files.readOrNull(statsFile)) ?: emptyMap())
            val days = LinkedHashMap(Json.asMap(data["days"]) ?: emptyMap())
            val day = LinkedHashMap(Json.asMap(days[today()]) ?: emptyMap())
            fun add(k: String) {
                day[k] = ((day[k] as? Number)?.toLong() ?: 0L) + 1
            }
            when (kind) {
                "command" -> add("requests")
                "reply" -> {
                    add(if (event["ok"] == true) "succeeded" else "failed")
                    event["brain"]?.toString()?.takeIf { it.isNotEmpty() }?.let { add("brain_$it") }
                }
                "tool" -> add("tool_${event["name"]}")
                "brain_error" -> add("brain_error_${event["brain"]}")
            }
            days[today()] = day
            val keep = days.keys.sorted().takeLast(30).toSet()
            days.keys.retainAll(keep)
            data["days"] = days
            if (data["sent"] == null) data["sent"] = emptyList<String>()
            Files.writeAtomic(statsFile, Json.stringify(data))
        }
    }

    /** Exactly what would be sent for a day (shown in Settings → Privacy). */
    fun statsPreview(): String = Files.readOrNull(statsFile) ?: "{}"

    /** Send finished days once each — only if the owner opted in AND the publisher set an https address. */
    fun sendStats(): Int {
        val url = Distribution.STATS_URL
        if (!settings.bool("SHARE_STATS") || !url.startsWith("https://")) return 0
        var sent = 0
        synchronized(this) {
            val data = LinkedHashMap(Json.obj(Files.readOrNull(statsFile)) ?: return 0)
            val done = (Json.asList(data["sent"])?.map { it.toString() } ?: emptyList()).toMutableList()
            for ((day, counts) in (Json.asMap(data["days"]) ?: emptyMap()).toSortedMap()) {
                if (day >= today() || day in done) continue
                try {
                    val r = http.postJson(url, jobj("type" to "stats", "id" to installId, "version" to Distribution.VERSION,
                        "system" to system, "day" to day, "counts" to counts), timeoutMs = 10_000)
                    if (r.status < 400) {
                        done.add(day)
                        sent++
                    }
                } catch (e: Exception) {
                    break
                }
            }
            data["sent"] = done.takeLast(60)
            Files.writeAtomic(statsFile, Json.stringify(data))
        }
        return sent
    }

    companion object {
        fun compareVersions(a: String, b: String): Int {
            fun nums(v: String) = Regex("\\d+").findAll(v).map { it.value.toInt() }.toList()
            val x = nums(a)
            val y = nums(b)
            for (i in 0 until maxOf(x.size, y.size)) {
                val d = (x.getOrNull(i) ?: 0) - (y.getOrNull(i) ?: 0)
                if (d != 0) return d
            }
            return 0
        }
    }
}
