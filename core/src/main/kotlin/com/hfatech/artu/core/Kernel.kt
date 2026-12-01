package com.hfatech.artu.core

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

// ------------------------------------------------------------------------------------------------ neutral messages
/** The agent keeps history in a neutral format; each brain adapter converts it for its own API. */
data class ToolCall(val id: String, val name: String, val args: Map<String, Any?>)

data class ToolResult(val id: String, val name: String, val text: String, val image: String? = null)

sealed class Msg {
    data class User(val text: String) : Msg()
    data class Assistant(val text: String, val calls: List<ToolCall> = emptyList(), val extra: Map<String, Any?>? = null) : Msg()
    data class Tool(val results: List<ToolResult>) : Msg()
}

/** A tool's description for the AI: name, what it does, its inputs (JSON-schema "properties") and the required ones. */
data class ToolSpec(
    val name: String,
    val description: String,
    val properties: Map<String, Any?> = emptyMap(),
    val required: List<String> = emptyList(),
)

/** Short builders for tool input types. */
object T {
    val S: Map<String, Any?> = mapOf("type" to "string")
    val N: Map<String, Any?> = mapOf("type" to "number")
    val B: Map<String, Any?> = mapOf("type" to "boolean")
    fun enum(vararg values: String): Map<String, Any?> = mapOf("type" to "string", "enum" to values.toList())
    fun arr(items: Map<String, Any?> = S): Map<String, Any?> = mapOf("type" to "array", "items" to items)
    val ARR_ANY: Map<String, Any?> = mapOf("type" to "array")
}

/** The answer of one request. */
data class Reply(
    val message: String,
    val ok: Boolean,
    val mode: String,
    var tokens: Int = 0,
    var cached: Int = 0,
    var files: List<String> = emptyList(),
)

/** Talking to the owner while a request runs (the app shows cards and listens for "yes"/"no"). */
interface Owner {
    /** Ask for the owner's OK. always = ask even when approvals are switched off (sending, paying, deleting…). */
    fun confirm(prompt: String, always: Boolean = false): Boolean
    fun ask(question: String, options: List<String>? = null): String?
    fun plan(steps: List<Pair<String, Boolean>>) {}
    fun notify(title: String, message: String) {}
}

object NoOwner : Owner {
    override fun confirm(prompt: String, always: Boolean) = false
    override fun ask(question: String, options: List<String>?): String? = null
}

data class Step(val name: String, val args: Map<String, Any?>, val state: String, val why: String)

data class CallRecord(val name: String, val args: Map<String, Any?>, val ok: Boolean)

/** Everything one running request owns. Several requests can run at once, each with its own context. */
class RequestContext(
    val chatId: String = "main",
    val owner: Owner = NoOwner,
    val cancel: AtomicBoolean = AtomicBoolean(false),
) {
    val files: MutableList<String> = CopyOnWriteArrayList()
    var steps: MutableList<Step> = CopyOnWriteArrayList()
    val calls: MutableList<CallRecord> = CopyOnWriteArrayList()
    @Volatile var depth = 0
    @Volatile var summary: String? = null
    /** "en" or "fr": the language of the request (for messages Artu writes itself). */
    @Volatile var lang: String = "en"
    val usage = Usage.Acc()
    @Volatile var holdsScreen = false
    var checkpoint: Checkpoints.Group? = null
    var onStep: (String) -> Unit = {}
    val cancelled get() = cancel.get()

    /** A context for a sub-agent working for this request (shares cancel, usage and owner). */
    fun child(): RequestContext {
        val c = RequestContext(chatId, owner, cancel)
        c.depth = depth + 1
        c.lang = lang
        c.usageParent = usage
        c.checkpoint = checkpoint
        return c
    }

    internal var usageParent: Usage.Acc? = null
    val meter: Usage.Acc get() = usageParent ?: usage
}

// ------------------------------------------------------------------------------------------------ the tool registry
fun interface ToolFn {
    fun run(args: Map<String, Any?>, ctx: RequestContext): Map<String, Any?>
}

class Tool(val spec: ToolSpec, val modes: Set<String> = setOf("phone"), val fn: ToolFn)

/**
 * Thrown by a tool that needs an Android permission or special access the owner has not given yet.
 * permission: a key the app understands ("accessibility", "notifications_access", "all_files", "write_settings",
 * "dnd", "overlay", "microphone", "contacts", "calendar", "phone", "sms", "camera", "install").
 */
class NeedsAccess(val permission: String, message: String) : RuntimeException(message)

/** Plain-language names of the accesses, for instant replies (the brain words its own answers). */
object AccessNames {
    private val EN = mapOf(
        "accessibility" to "Artu's Accessibility service", "notifications_access" to "notification access",
        "all_files" to "access to all files", "write_settings" to "permission to change system settings",
        "dnd" to "Do Not Disturb access", "overlay" to "permission to show over other apps", "microphone" to "the microphone",
        "contacts" to "access to your contacts", "calendar" to "access to your calendar", "phone" to "permission to make calls",
        "sms" to "permission to send SMS", "camera" to "the camera", "install" to "permission to install apps",
    )
    private val FR = mapOf(
        "accessibility" to "le service d'accessibilité d'Artu", "notifications_access" to "l'accès aux notifications",
        "all_files" to "l'accès à tous les fichiers", "write_settings" to "l'autorisation de modifier les paramètres système",
        "dnd" to "l'accès « Ne pas déranger »", "overlay" to "l'autorisation d'affichage par-dessus les autres applis",
        "microphone" to "le micro", "contacts" to "l'accès à vos contacts", "calendar" to "l'accès à votre agenda",
        "phone" to "l'autorisation de passer des appels", "sms" to "l'autorisation d'envoyer des SMS", "camera" to "la caméra",
        "install" to "l'autorisation d'installer des applis",
    )

    fun sentence(permission: String?, lang: String): String {
        val fr = lang == "fr"
        val name = (if (fr) FR else EN)[permission] ?: (if (fr) "une autorisation" else "a permission")
        return if (fr) "Pour cela, il me faut $name. Ouvrez Réglages → Autorisations dans Artu pour l'activer."
        else "To do that I need $name. Open Settings → Permissions in Artu to turn it on."
    }
}

/** Tools that only look and never change anything: no approval needed even in approval mode "all". */
val READ_ONLY = setOf(
    "read_screen", "list_apps", "find_files", "read_file", "clipboard_get", "wait", "wait_for", "list_folder",
    "device_info", "read_document", "notify", "ask_user", "update_plan", "web_search", "web_fetch", "recall",
    "use_skill", "store_search", "find_downloads", "search_in_files", "list_changes", "propose_plan", "list_tasks",
    "list_plans", "list_lessons", "media_info", "view_image", "read_notifications", "find_contact", "list_trash",
    "delegate", "delegate_many",
)

/** Steps that use the screen through the accessibility service: two requests must not drive it together. */
val SCREEN = setOf("read_screen", "tap", "type_text", "scroll", "press_button", "wait_for", "screenshot", "send_message")

/**
 * The kernel: tool registry, argument repair, approval policy and the activity trace. Every action on the phone goes
 * through execute().
 */
class Toolbox(private val settings: Settings) {
    private val tools = LinkedHashMap<String, Tool>()
    val promptParts = ArrayList<Pair<Set<String>, () -> String>>()
    val listeners = CopyOnWriteArrayList<(Map<String, Any?>) -> Unit>()
    private val screen = Semaphore(1)

    fun add(tool: Tool) {
        tools[tool.spec.name] = tool
    }

    fun add(spec: ToolSpec, modes: Set<String> = setOf("phone"), fn: ToolFn) = add(Tool(spec, modes, fn))

    operator fun contains(name: String) = name in tools
    fun names() = tools.keys.toList()
    fun spec(name: String) = tools[name]?.spec

    fun specs(mode: String): List<ToolSpec> =
        tools.values.filter { mode in it.modes && it.spec.name !in settings.blockedTools }.map { it.spec }

    fun promptExtra(mode: String): String = promptParts.filter { mode in it.first }.mapNotNull {
        try {
            it.second().takeIf { s -> s.isNotBlank() }
        } catch (e: Exception) {
            null
        }
    }.joinToString("\n\n")

    fun trace(kind: String, data: Map<String, Any?>) {
        val ev = linkedMapOf<String, Any?>("t" to System.currentTimeMillis(), "kind" to kind) + data
        for (l in listeners) {
            try {
                l(ev)
            } catch (e: Exception) {
                // a listener must never break a request
            }
        }
    }

    fun releaseScreen(ctx: RequestContext) {
        if (ctx.holdsScreen) {
            ctx.holdsScreen = false
            screen.release()
        }
    }

    /** Run a tool. Returns its result as JSON text (errors included: the brain reads them). */
    fun execute(name: String, rawArgs: Any?, mode: String, ctx: RequestContext): String {
        val t = tools[name]
        if (t == null || mode !in t.modes || name in settings.blockedTools) {
            val names = tools.values.filter { mode in it.modes && it.spec.name !in settings.blockedTools }.map { it.spec.name }
            val close = names.filter { Lang.similarity(it, name) >= 0.6 }.take(3)
            return Json.stringify(jobj("error" to "tool '$name' is not available in $mode mode")
                .also { if (close.isNotEmpty()) it["did_you_mean"] = close })
        }
        val (args, problem) = repairArgs(t.spec, rawArgs)
        if (problem != null || args == null) {
            return Json.stringify(jobj("error" to problem, "inputs" to t.spec.properties.mapValues { (Json.asMap(it.value)?.get("type") ?: "") },
                "required" to t.spec.required))
        }
        if (name in SCREEN && !ctx.holdsScreen) {
            while (!screen.tryAcquire(500, TimeUnit.MILLISECONDS)) {
                if (ctx.cancelled) return Json.stringify(jobj("skipped" to "stopped by the owner"))
            }
            ctx.holdsScreen = true
        }
        if (settings.approvalMode == "all" && name !in READ_ONLY) {
            if (!ctx.owner.confirm("Allow $name ${Json.stringify(args).take(150)}?")) {
                return Json.stringify(jobj("done" to false, "reason" to "owner declined"))
            }
        }
        val out: Map<String, Any?> = try {
            t.fn.run(args, ctx)
        } catch (e: NeedsAccess) {
            jobj("done" to false, "needs_permission" to true, "permission" to e.permission, "reason" to e.message)
        } catch (e: Exception) {
            jobj("error" to "${e.javaClass.simpleName}: ${e.message}")
        }
        val text = Json.stringify(out)
        val (shown, _) = splitResult(text)
        trace("tool", linkedMapOf("name" to name, "mode" to mode, "args" to Json.stringify(args).take(300),
            "result" to shown.take(500)))
        return text
    }

    companion object {
        /** Tool output (JSON text) -> (text, picture as base64 or null). */
        fun splitResult(out: String): Pair<String, String?> {
            val d = Json.obj(out) ?: return out to null
            if ("_image_b64" !in d) return out to null
            val copy = LinkedHashMap(d)
            val img = copy.remove("_image_b64")?.toString()
            return Json.stringify(copy) to img
        }

        /**
         * Models sometimes send inputs slightly wrong (a number as text, an invented extra input, "ON" for "on").
         * Fix what can be fixed safely. Returns (clean args, null) or (null, what is wrong).
         */
        fun repairArgs(spec: ToolSpec, raw: Any?): Pair<Map<String, Any?>?, String?> {
            var args: Any? = raw
            if (args is String) args = Json.parseOrNull(args) ?: emptyMap<String, Any?>()
            val given = Json.asMap(args) ?: emptyMap()
            val clean = LinkedHashMap<String, Any?>()
            for ((key, v0) in given) {
                val prop = Json.asMap(spec.properties[key]) ?: continue
                if (v0 == null) continue
                var v: Any? = v0
                val kind = prop["type"]
                try {
                    if (kind == "number" && v is String) {
                        val n = v.trim().trimEnd('%').trim().replace(",", ".").toDouble()
                        v = if (n == Math.floor(n) && Math.abs(n) < 1e15) n.toLong() else n
                    } else if (kind == "boolean" && v is String) {
                        v = v.trim().lowercase() in setOf("true", "yes", "1", "on", "oui")
                    } else if (kind == "string" && v is Number) {
                        v = if (v is Double && v == Math.floor(v)) v.toLong().toString() else v.toString()
                    } else if (kind == "array" && v is String) {
                        v = Json.parse(v)
                    }
                } catch (e: Exception) {
                    return null to "input '$key' should be a $kind"
                }
                val allowed = Json.asList(prop["enum"])?.map { it.toString() }
                if (allowed != null && v is String && v !in allowed) {
                    val same = allowed.firstOrNull { it.equals(v.toString().trim(), ignoreCase = true) }
                        ?: return null to "input '$key' must be one of: ${allowed.joinToString(", ")}"
                    v = same
                }
                clean[key] = v
            }
            val missing = spec.required.filter { clean[it] == null || clean[it] == "" }
            if (missing.isNotEmpty()) return null to "missing required input(s): ${missing.joinToString(", ")}"
            return clean to null
        }
    }
}

/** Read helpers for tool arguments. */
fun Map<String, Any?>.s(key: String, default: String = ""): String = this[key]?.toString() ?: default

fun Map<String, Any?>.n(key: String): Double? = (this[key] as? Number)?.toDouble() ?: this[key]?.toString()?.toDoubleOrNull()

fun Map<String, Any?>.b(key: String, default: Boolean = false): Boolean = (this[key] as? Boolean) ?: default
