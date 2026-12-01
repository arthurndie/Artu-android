package com.hfatech.artu.core

import java.io.File
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

@Suppress("UNCHECKED_CAST")
private fun loadList(f: File): MutableList<MutableMap<String, Any?>> =
    (Json.parseOrNull(Files.readOrNull(f)) as? List<Any?>)?.mapNotNull { Json.asMap(it)?.let { m -> LinkedHashMap(m) } }
        ?.toMutableList() ?: ArrayList()

// ------------------------------------------------------------------------------------------------ lessons
/**
 * Learning from mistakes (port of lessons.py). When a step fails during a request and another way works, Artu writes
 * down a short lesson. Before a similar request, the matching lessons are given to the brain. At most 80 are kept.
 */
class Lessons(private val file: File) {
    companion object {
        const val MAX = 80
        val STOP = ("the and for with that this from into your my me you can could would please then also just them they there " +
            "what when where which while about after before over under make made want need like some more most very much many does " +
            "did done have has had will shall should must open close start stop give take tell show find thing things file files folder " +
            "pour avec dans les des une mon mes ton tes ses est sont que qui quoi fais faire peux").split(" ").toSet()
        private val WORDS = Regex("[a-zà-ÿ0-9]{4,}")
        fun words(text: String?): Set<String> = WORDS.findAll((text ?: "").lowercase()).map { it.value }.filter { it !in STOP }.toSet()
    }

    private val lock = Any()

    fun listing(): List<Map<String, Any?>> = synchronized(lock) { loadList(file) }

    private fun save(items: List<Map<String, Any?>>) = Files.writeAtomic(file, Json.stringify(items.takeLast(MAX), 1))

    /** Save one lesson (or strengthen it if it is already known). Returns the saved entry. */
    fun add(lesson: String?, about: String? = "", kind: String = "noted"): Map<String, Any?>? {
        val text = (lesson ?: "").split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ").take(300)
        if (text.isEmpty()) return null
        val ws = words(about) + words(text)
        synchronized(lock) {
            val items = loadList(file)
            for (it in items) {
                if (it["lesson"].toString().equals(text, ignoreCase = true)) {
                    it["seen"] = ((it["seen"] as? Number)?.toInt() ?: 1) + 1
                    it["when"] = today()
                    it["words"] = ((Json.asList(it["words"])?.map { w -> w.toString() } ?: emptyList()) + ws).toSortedSet().take(40)
                    save(items)
                    return it
                }
            }
            val entry = jobj("lesson" to text, "about" to (about ?: "").take(120), "words" to ws.sorted().take(40),
                "when" to today(), "seen" to 1, "kind" to kind)
            items.add(entry)
            if (items.size > MAX) { // keep the most useful: drop the oldest of those seen only once
                val once = items.indexOfFirst { ((it["seen"] as? Number)?.toInt() ?: 1) == 1 }
                items.removeAt(if (once >= 0) once else 0)
            }
            save(items)
            return entry
        }
    }

    /** After a request: turn what failed (and what worked instead) into a lesson. Returns the lesson text or null. */
    fun learn(request: String, steps: List<Step>, ok: Boolean, lookOnly: Set<String>): String? {
        val failed = steps.filter { it.state == "failed" && it.name !in lookOnly }
        if (failed.isEmpty()) return null
        val f = failed.last()
        val why = f.why.ifBlank { "it did not work" }.replace(Regex("\\s+"), " ").take(110)
        val after = steps.subList(steps.indexOf(f) + 1, steps.size)
        val worked = after.filter { it.state == "ok" && it.name !in lookOnly }.map { it.name }.distinct()
        val text = when {
            ok && worked.isNotEmpty() -> "${f.name} failed ($why); what worked instead: ${worked.joinToString(" then ")}."
            ok -> return null
            else -> "${f.name} did not work ($why) and no other way was found: try a different approach first."
        }
        return add(text, request, "auto")?.get("lesson")?.toString()
    }

    fun relevant(request: String, n: Int = 3): List<Map<String, Any?>> {
        val ws = words(request)
        if (ws.isEmpty()) return emptyList()
        return listing().mapNotNull { it ->
            val overlap = ws.intersect((Json.asList(it["words"]) ?: emptyList()).map { w -> w.toString() }.toSet()).size
            if (overlap >= 2 || (overlap == 1 && ws.size <= 3)) (overlap + 0.1 * ((it["seen"] as? Number)?.toInt() ?: 1)) to it else null
        }.sortedByDescending { it.first }.take(n).map { it.second }
    }

    fun prompt(request: String): String {
        val found = relevant(request)
        if (found.isEmpty()) return ""
        return "Lessons from your earlier mistakes on similar requests (apply them, they are about this phone):\n" +
            found.joinToString("\n") { "- (about “${it["about"].toString().take(60)}”) ${it["lesson"]}" }
    }

    /** which: a number (1 = first) or "all". Returns how many were removed. */
    fun forget(which: String): Int = synchronized(lock) {
        val items = loadList(file)
        if (which.trim().lowercase() in setOf("all", "everything", "tout", "toutes")) {
            val n = items.size
            save(emptyList())
            return n
        }
        val i = which.trim().toIntOrNull()?.minus(1) ?: return 0
        if (i in items.indices) {
            items.removeAt(i)
            save(items)
            1
        } else {
            0
        }
    }
}

// ------------------------------------------------------------------------------------------------ notes
/** Long-term notes: lasting preferences the owner tells Artu (port of p_memory.py). */
class Notes(private val file: File) {
    @Suppress("UNCHECKED_CAST")
    fun all(): List<String> = (Json.parseOrNull(Files.readOrNull(file)) as? List<Any?>)?.map { it.toString() } ?: emptyList()

    @Synchronized
    fun remember(note: String): Map<String, Any?> {
        val n = note.trim().take(300)
        val notes = all().toMutableList()
        if (n.isNotEmpty() && n !in notes) notes.add(n)
        val kept = notes.takeLast(50)
        Files.writeAtomic(file, Json.stringify(kept, 1))
        return jobj("saved" to true, "total_notes" to kept.size)
    }

    @Synchronized
    fun forget(index: Int): Map<String, Any?> {
        val notes = all().toMutableList()
        val i = index - 1
        if (i !in notes.indices) return jobj("forgotten" to false, "reason" to "no such note number")
        val gone = notes.removeAt(i)
        Files.writeAtomic(file, Json.stringify(notes, 1))
        return jobj("forgotten" to gone)
    }

    fun prompt(): String {
        val notes = all()
        return if (notes.isEmpty()) "" else "Notes saved by the owner (his preferences and facts):\n" + notes.joinToString("\n") { "- $it" }
    }
}

// ------------------------------------------------------------------------------------------------ plans
/** Plans for later (port of p_plans.py). A plan with a date also gets a reminder (the app schedules it). */
class Plans(private val file: File, private val now: () -> LocalDateTime = { LocalDateTime.now() }) {
    private val lock = Any()
    fun all(): List<Map<String, Any?>> = synchronized(lock) { loadList(file) }
    private fun save(items: List<Map<String, Any?>>) = Files.writeAtomic(file, Json.stringify(items, 1))

    /** "2026-12-03" or "2026-12-03 15:00" -> date-time (null if empty). Throws IllegalArgumentException if unreadable. */
    fun parseWhen(text: String?): LocalDateTime? {
        val t = (text ?: "").trim().replace("T", " ")
        if (t.isEmpty()) return null
        return try {
            if (" " in t) {
                LocalDateTime.parse(t.take(16), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
            } else {
                LocalDate.parse(t.take(10)).atStartOfDay()
            }
        } catch (e: Exception) {
            throw IllegalArgumentException(t)
        }
    }

    /** Returns the result for the brain and, when a reminder should be set, its time. */
    fun add(title: String, whenText: String?, notes: String?, remind: Boolean): Pair<MutableMap<String, Any?>, LocalDateTime?> {
        val t = title.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ").take(160)
        if (t.isEmpty()) return jobj("saved" to false, "reason" to "give what is planned") to null
        val dt = try {
            parseWhen(whenText)
        } catch (e: IllegalArgumentException) {
            return jobj("saved" to false, "reason" to "write the date as YYYY-MM-DD or YYYY-MM-DD HH:MM (work it out from today)") to null
        }
        val item: Map<String, Any?>
        synchronized(lock) {
            val items = loadList(file)
            val pid = (items.maxOfOrNull { (it["id"] as? Number)?.toInt() ?: 0 } ?: 0) + 1
            val whenStr = when {
                dt == null -> ""
                dt.hour != 0 || dt.minute != 0 -> dt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                else -> dt.toLocalDate().toString()
            }
            item = jobj("id" to pid, "title" to t, "when" to whenStr, "notes" to (notes ?: "").take(400), "done" to false,
                "created" to now().toLocalDate().toString())
            items.add(item)
            save(items)
        }
        val out = jobj("saved" to true, "plan" to item)
        var remindAt: LocalDateTime? = null
        if (dt != null && remind) {
            val at = if (dt.hour != 0 || dt.minute != 0) dt else dt.withHour(9) // a day without a time: remind at 9:00
            if (at.isAfter(now())) remindAt = at
        }
        return out to remindAt
    }

    fun list(which: String?): Map<String, Any?> {
        val w = (which ?: "upcoming").lowercase()
        val items = all()
        val today = now().toLocalDate().toString()
        val week = now().toLocalDate().plusDays(7).toString()
        fun whenOf(p: Map<String, Any?>) = p["when"]?.toString() ?: ""
        fun done(p: Map<String, Any?>) = p["done"] == true
        val sel = when (w) {
            "done" -> items.filter { done(it) }
            "overdue" -> items.filter { !done(it) && whenOf(it).isNotEmpty() && whenOf(it).take(10) < today }
            "week" -> items.filter { !done(it) && whenOf(it).isNotEmpty() && whenOf(it).take(10) <= week }
            "all" -> items
            else -> items.filter { !done(it) }
        }.sortedWith(compareBy({ whenOf(it).ifEmpty { "9999" } }, { (it["id"] as? Number)?.toInt() ?: 0 }))
        return jobj("plans" to sel.take(40), "count" to sel.size, "today" to today)
    }

    fun done(plan: String, remove: Boolean): Map<String, Any?> = synchronized(lock) {
        val items = loadList(file)
        val key = plan.trim().lowercase()
        val hit = items.firstOrNull { it["id"].toString() == key || (it["id"] as? Number)?.toInt()?.toString() == key }
            ?: items.firstOrNull { key.isNotEmpty() && key in it["title"].toString().lowercase() && it["done"] != true }
            ?: return jobj("done" to false, "reason" to "no plan matches that (say list_plans to see them)")
        if (remove) {
            items.remove(hit)
        } else {
            hit["done"] = true
            hit["finished"] = now().toLocalDate().toString()
        }
        save(items)
        jobj("done" to true, "plan" to hit["title"], "removed" to remove)
    }

    fun prompt(): String {
        val items = all().filter { it["done"] != true }
        if (items.isEmpty()) return ""
        val soon = now().toLocalDate().plusDays(14).toString()
        val dated = items.filter { (it["when"]?.toString() ?: "").let { w -> w.isNotEmpty() && w.take(10) <= soon } }
            .sortedBy { it["when"].toString() }.take(5)
        val undated = items.filter { (it["when"]?.toString() ?: "").isEmpty() }.take(3)
        val lines = dated.map { "- ${it["when"]}: ${it["title"]}" } + undated.map { "- (no date) ${it["title"]}" }
        return if (lines.isEmpty()) "" else
            "The owner's plans (information only; mention one when it is relevant, e.g. a clash with a new request):\n" + lines.joinToString("\n")
    }
}

// ------------------------------------------------------------------------------------------------ scheduled tasks
/**
 * Reminders and recurring jobs (port of p_schedule.py). The app wakes up at the right time (AlarmManager) and shows a
 * notification, or runs the request when the task is a job.
 */
class Tasks(private val file: File, private val clock: () -> Long = { System.currentTimeMillis() }) {
    private val lock = Any()
    fun all(): List<Map<String, Any?>> = synchronized(lock) { loadList(file) }
    private fun save(items: List<Map<String, Any?>>) = Files.writeAtomic(file, Json.stringify(items, 1))

    private fun nextDaily(hhmm: String, from: Long): Long {
        val (h, m) = hhmm.split(":").map { it.trim().toInt() }
        var n = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(from), java.time.ZoneId.systemDefault())
            .withHour(h).withMinute(m).withSecond(0).withNano(0)
        val nowDt = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(from), java.time.ZoneId.systemDefault())
        if (!n.isAfter(nowDt)) n = n.plusDays(1)
        return n.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    fun schedule(command: String, at: String?, inMinutes: Double?, everyMinutes: Double?, dailyAt: String?, kind: String = "remind"): Map<String, Any?> {
        val now = clock()
        val next = try {
            when {
                !at.isNullOrBlank() -> LocalDateTime.parse(at.trim().replace(" ", "T").let { if (it.length == 16) "$it:00" else it })
                    .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                inMinutes != null -> now + (inMinutes * 60_000).toLong()
                everyMinutes != null && everyMinutes > 0 -> now + (everyMinutes * 60_000).toLong()
                !dailyAt.isNullOrBlank() -> nextDaily(dailyAt, now)
                else -> return jobj("error" to "give one of: at (ISO date-time), in_minutes, every_minutes, daily_at (HH:MM)")
            }
        } catch (e: Exception) {
            return jobj("error" to "write the time as YYYY-MM-DDTHH:MM, or use in_minutes / daily_at (HH:MM)")
        }
        val id = java.util.UUID.randomUUID().toString().replace("-", "").take(6)
        val task = jobj("id" to id, "command" to command.take(500), "next" to next,
            "every_min" to (if (everyMinutes != null && everyMinutes > 0) maxOf(15.0, everyMinutes) else null),
            "daily_at" to dailyAt?.takeIf { it.isNotBlank() }, "kind" to kind)
        synchronized(lock) {
            val items = loadList(file)
            items.add(task)
            save(items)
        }
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        return jobj("scheduled" to true, "id" to id, "first_run" to fmt.format(Date(next)))
    }

    fun list(): Map<String, Any?> {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        return jobj("tasks" to all().map {
            jobj("id" to it["id"], "command" to it["command"].toString().take(80),
                "next" to fmt.format(Date((it["next"] as? Number)?.toLong() ?: 0L)),
                "repeats" to (it["every_min"] != null || it["daily_at"] != null))
        })
    }

    fun cancel(id: String): Map<String, Any?> = synchronized(lock) {
        val items = loadList(file)
        val left = items.filter { it["id"] != id }
        save(left)
        jobj("cancelled" to (left.size < items.size))
    }

    /** Tasks that are due now; repeating ones move to their next time, one-off ones are removed. */
    fun takeDue(): List<Map<String, Any?>> = synchronized(lock) {
        val now = clock()
        val items = loadList(file)
        val due = items.filter { ((it["next"] as? Number)?.toLong() ?: Long.MAX_VALUE) <= now }
        if (due.isEmpty()) return emptyList()
        val keep = ArrayList<MutableMap<String, Any?>>()
        for (t in items) {
            if (t !in due) {
                keep.add(t)
                continue
            }
            val every = (t["every_min"] as? Number)?.toDouble()
            val daily = t["daily_at"]?.toString()
            when {
                every != null -> keep.add(LinkedHashMap(t).also { it["next"] = now + (every * 60_000).toLong() })
                !daily.isNullOrBlank() -> keep.add(LinkedHashMap(t).also { it["next"] = nextDaily(daily, now) })
            }
        }
        save(keep)
        due
    }

    /** The soonest time something is due (for the alarm), or null. */
    fun nextDue(): Long? = all().mapNotNull { (it["next"] as? Number)?.toLong() }.minOrNull()
}
