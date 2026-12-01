package com.hfatech.artu.core

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Token meter (port of usage.py): how many tokens each request and each day used, per brain. Tokens are what AI
 * services count (and bill): about 4 characters of English each. Brains report their real count; when one does not,
 * Artu estimates it from the text length and says so. Daily totals are kept in usage.json (last 60 days).
 */
class Usage(private val file: File?, private val today: () -> String = { day() }) {
    /** One request's counter. Sub-agents working for a request add to the same counter. */
    class Acc {
        var tokensIn = 0L
        var tokensOut = 0L
        var cached = 0L
        var calls = 0
        var estimated = false
        val brains = LinkedHashMap<String, Long>()
        val total get() = (tokensIn + tokensOut).toInt()
    }

    private val lock = Any()
    private var days: MutableMap<String, MutableMap<String, Any?>>? = null

    companion object {
        fun day(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        fun estimate(text: String?): Long = maxOf(1L, ((text ?: "").length / 4).toLong())

        /** 12345 -> "12.3k" */
        fun short(n: Number): String {
            val v = n.toDouble()
            return if (v >= 1000) String.format(Locale.US, "%.1fk", v / 1000) else v.toLong().toString()
        }

        /** "12.3k tokens (9.1k from cache)" */
        fun line(tokens: Int, cached: Int = 0): String =
            "${short(tokens)} tokens" + if (cached > 0) " (${short(cached)} from cache)" else ""
    }

    @Suppress("UNCHECKED_CAST")
    private fun load(): MutableMap<String, MutableMap<String, Any?>> {
        days?.let { return it }
        val parsed = file?.let { Json.obj(Files.readOrNull(it)) } ?: emptyMap()
        val out = LinkedHashMap<String, MutableMap<String, Any?>>()
        for ((d, v) in parsed) {
            val m = Json.asMap(v) ?: continue
            out[d] = LinkedHashMap(m.mapValues { (_, x) -> Json.asMap(x)?.let { LinkedHashMap(it) } ?: x })
        }
        days = out
        return out
    }

    /** A brain answered: count it for the running request and for today. */
    fun add(acc: Acc?, brain: String, tokensIn: Long, tokensOut: Long, cached: Long = 0, estimated: Boolean = false) {
        if (acc != null) {
            synchronized(acc) {
                acc.tokensIn += tokensIn
                acc.tokensOut += tokensOut
                acc.cached += cached
                acc.calls += 1
                acc.estimated = acc.estimated || estimated
                acc.brains[brain] = (acc.brains[brain] ?: 0L) + tokensIn + tokensOut
            }
        }
        synchronized(lock) {
            val d = load().getOrPut(today()) { LinkedHashMap() }
            @Suppress("UNCHECKED_CAST")
            val b = (d[brain] as? MutableMap<String, Any?>) ?: LinkedHashMap<String, Any?>().also { d[brain] = it }
            b["in"] = num(b["in"]) + tokensIn
            b["out"] = num(b["out"]) + tokensOut
            b["cached"] = num(b["cached"]) + cached
            b["calls"] = num(b["calls"]) + 1
        }
    }

    private fun num(v: Any?): Long = (v as? Number)?.toLong() ?: 0L

    /** Count one request for today and save (called when a request ends). */
    fun finishedRequest() {
        synchronized(lock) {
            val d = load().getOrPut(today()) { LinkedHashMap() }
            d["_requests"] = num(d["_requests"]) + 1
        }
        flush()
    }

    fun flush() {
        synchronized(lock) {
            val all = days ?: return
            val keep = all.keys.sorted().takeLast(60).toSet()
            all.keys.retainAll(keep)
            file?.let { Files.writeAtomic(it, Json.stringify(all, 1)) }
        }
    }

    /** One line for Settings: today's requests and tokens, per brain. */
    fun todaySummary(lang: String = "en"): String {
        val d: Map<String, Any?> = synchronized(lock) { LinkedHashMap(load()[today()] ?: emptyMap()) }
        val reqs = num(d["_requests"])
        val per = d.filterKeys { it != "_requests" }.mapNotNull { (b, v) ->
            val m = Json.asMap(v) ?: return@mapNotNull null
            Triple(b, num(m["in"]) + num(m["out"]), num(m["cached"]))
        }.sortedByDescending { it.second }
        if (per.isEmpty()) return if (lang == "fr") "Aucune utilisation de l'IA aujourd'hui." else "No AI use today yet."
        val all = per.sumOf { it.second }
        val cached = per.sumOf { it.third }
        val fr = lang == "fr"
        val avg = if (reqs > 0) (if (fr) ", environ ${short(all / reqs)} par demande" else ", about ${short(all / reqs)} per request") else ""
        val share = if (all > 0 && cached > 0) {
            val pct = Math.round(100.0 * cached / all)
            if (fr) ", $pct % depuis le cache" else ", $pct% from cache"
        } else {
            ""
        }
        val brains = per.take(4).joinToString(", ") { "${it.first} ${short(it.second)}" }
        return if (fr) {
            "Aujourd'hui : $reqs demande${if (reqs != 1L) "s" else ""}, ${short(all)} tokens$avg$share ($brains)."
        } else {
            "Today: $reqs request${if (reqs != 1L) "s" else ""}, ${short(all)} tokens$avg$share ($brains)."
        }
    }
}
