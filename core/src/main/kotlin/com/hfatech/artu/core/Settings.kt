package com.hfatech.artu.core

import java.io.File

/** What the publisher built into this copy (the desktop app's distribution.json). Nothing here is a secret. */
object Distribution {
    const val APP = "artu"
    const val VERSION = "1.0.0"
    const val SERVER = "https://hfatech.pages.dev"

    /** Public Ed25519 key that signs Store skills (same as the desktop's distribution.json "skills_key"). */
    const val SKILLS_KEY = "samlsiTFjHBRdX3PGwe-GUWr2xi6Zaytxtp_xNFi_I0"
    const val DEFAULT_BRAIN = "hfa"
    const val PRIVACY_URL = "https://hfatech.pages.dev/privacy/"
    const val WEBSITE = "https://hfatech.pages.dev"

    /** Empty, as on the desktop: the opt-in usage counts have nowhere to go until the publisher sets an address. */
    const val STATS_URL = ""

    val activateUrl get() = "$SERVER/api/activate"
    val feedbackUrl get() = "$SERVER/api/feedback"
    val relayUrl get() = "$SERVER/api/brain/v1"
    val skillsUrl get() = "$SERVER/api/skills"
    fun skillUrl(id: String) = "$SERVER/api/skill/$id"

    /** The Android build has its own update file (the desktop one is for Windows versions). */
    val updateUrl get() = "$SERVER/updates/artu-android.json"
}

/** One AI service Artu can use. "type" is how Artu talks to it: Anthropic's own format, or the OpenAI-style one. */
data class BrainConfig(
    val name: String,
    val label: String,
    val type: String,
    val baseUrl: String,
    val keyName: String?,
    val suggested: String,
    val vision: Boolean,
    val site: String,
    val hints: List<String> = emptyList(),
    val extra: Map<String, Any?> = emptyMap(),
    val omitEmptyParams: Boolean = false,
    val noStream: Boolean = false,
    val shortIds: Boolean = false,
    val managed: Boolean = false,
    val custom: Boolean = false,
    val local: Boolean = false,
    val slow: Boolean = false,
)

object Brains {
    /**
     * Every brain Artu for Android can use (the desktop list, minus "Claude subscription via Claude Code", which needs
     * the Claude Code program and cannot run on a phone). You can type any model name the provider has.
     */
    val ALL = listOf(
        BrainConfig("hfa", "HFA Tech (built in, no key needed)", "openai", "", "HFA_RELAY_TOKEN", "main", false, "",
            hints = listOf("main", "quick"), managed = true),
        BrainConfig("claude", "Claude (Anthropic)", "anthropic", "https://api.anthropic.com", "ANTHROPIC_API_KEY",
            "claude-sonnet-5-5", true, "console.anthropic.com", hints = listOf("sonnet", "claude")),
        BrainConfig("deepseek", "DeepSeek", "openai", "https://api.deepseek.com", "DEEPSEEK_API_KEY", "deepseek-v4-pro",
            false, "platform.deepseek.com", hints = listOf("deepseek"),
            extra = mapOf("thinking" to mapOf("type" to "disabled"))),
        BrainConfig("gemini", "Gemini (Google, free tier)", "openai",
            "https://generativelanguage.googleapis.com/v1beta/openai", "GEMINI_API_KEY", "", true,
            "aistudio.google.com/api-keys", hints = listOf("flash", "gemini"), omitEmptyParams = true, noStream = true),
        BrainConfig("openai", "OpenAI (GPT)", "openai", "https://api.openai.com/v1", "OPENAI_API_KEY", "", true,
            "platform.openai.com/api-keys", hints = listOf("gpt")),
        BrainConfig("groq", "Groq (very fast, free tier)", "openai", "https://api.groq.com/openai/v1", "GROQ_API_KEY", "",
            false, "console.groq.com/keys", hints = listOf("llama-3.3", "gpt-oss", "llama", "qwen")),
        BrainConfig("cerebras", "Cerebras (fastest; trial credit)", "openai", "https://api.cerebras.ai/v1",
            "CEREBRAS_API_KEY", "gpt-oss-120b", false, "cloud.cerebras.ai", hints = listOf("gpt-oss", "qwen", "llama")),
        BrainConfig("mistral", "Mistral", "openai", "https://api.mistral.ai/v1", "MISTRAL_API_KEY", "", false,
            "console.mistral.ai", hints = listOf("mistral-large", "mistral"), shortIds = true),
        BrainConfig("openrouter", "OpenRouter (hundreds of models)", "openai", "https://openrouter.ai/api/v1",
            "OPENROUTER_API_KEY", "", false, "openrouter.ai/keys"),
        BrainConfig("xai", "Grok (xAI)", "openai", "https://api.x.ai/v1", "XAI_API_KEY", "", false, "console.x.ai",
            hints = listOf("grok")),
        BrainConfig("meta", "Meta Llama", "openai", "https://api.llama.com/compat/v1", "LLAMA_API_KEY", "", false,
            "llama.developer.meta.com", hints = listOf("llama")),
        BrainConfig("custom", "Custom (any OpenAI-style service)", "openai", "", "CUSTOM_API_KEY", "", false, "",
            custom = true),
        BrainConfig("local", "Ollama on your network (free, private)", "openai", "", null, "qwen2.5:7b", false,
            "ollama.com", local = true),
    )
    val NAMES = ALL.map { it.name }
    fun find(name: String?) = ALL.firstOrNull { it.name == name }

    /** Can this key give a quick model for simple requests? (best first) */
    val FAST_MODELS = mapOf(
        "hfa" to listOf("quick"),
        "groq" to listOf("openai/gpt-oss-20b", "llama-3.1-8b-instant"),
        "cerebras" to listOf("gpt-oss-120b"),
    )
}

/**
 * Artu's settings, kept in settings.json. Defaults mirror the desktop's config.py where they make sense on a phone.
 * Thread-safe: requests running at the same time read them.
 */
class Settings(private val file: File?) {
    companion object {
        val DEFAULTS: Map<String, Any?> = linkedMapOf(
            "NAME" to "Artu",
            "SPEAK_REPLIES" to true,
            "FOLLOW_UP" to true,
            "SPEECH_RATE" to 1.0,
            "VOICE_NAME" to "",
            "VOICE_LANG" to "auto",
            "UI_LANG" to "auto",
            "HANDS_FREE" to false,
            "ORB_OVERLAY" to false,
            "VOICE_APPROVE" to true,
            "SHARE_STATS" to false,
            "FAST_COMMANDS" to true,
            "FAST_BRAIN" to true,
            "SMART_TOOLS" to true,
            "SMART_ROUTING" to true,
            "SELF_CHECK" to true,
            "LEARN" to true,
            "SUGGEST" to true,
            "PARALLEL" to 2L,
            "SHOW_TOKENS" to true,
            "IMAGE_MODEL" to "",
            "ROUTINES" to true,
            "PLAN_FIRST" to true,
            "ACTIVATED" to false,
            "PASSKEY" to "",
            "CONTACT" to "",
            "CHECKIN" to "",
            "APPROVAL_MODE" to "risky",
            "BLOCKED_TOOLS" to emptyList<String>(),
            "EXTRA_BLOCKED_APPS" to emptyList<String>(),
            "HELPERS" to emptyList<Any?>(), // the owner's own automations (n8n webhooks): [{name, url, about}]
            "HELPERS_OK" to emptyList<String>(), // helper addresses already allowed once
            "MODELS" to emptyMap<String, Any?>(),
            "MAIN_BRAIN" to null,
            "BRAIN_ORDER" to emptyList<String>(),
            "VISION" to emptyMap<String, Any?>(),
            "CUSTOM_URL" to "",
            "LOCAL_URL" to "",
            "LICENCE" to "",
            "ACCEPTED_TERMS" to false,
            "ONBOARDED" to false,
            "VOCAB" to emptyList<String>(),
        )
        val MAX_STEPS = mapOf("phone" to 25, "research" to 8)
    }

    private val values = LinkedHashMap<String, Any?>()

    init {
        load()
    }

    @Synchronized
    fun load() {
        values.clear()
        val saved = file?.let { f -> if (f.isFile) Json.obj(f.readText()) else null } ?: emptyMap()
        for ((k, d) in DEFAULTS) values[k] = saved[k] ?: d
    }

    @Synchronized
    fun save(changes: Map<String, Any?>) {
        val unknown = changes.keys.filter { it !in DEFAULTS }
        require(unknown.isEmpty()) { "unknown setting(s): $unknown" }
        values.putAll(changes)
        file?.let { Files.writeAtomic(it, Json.stringify(values, 1)) }
    }

    fun save(vararg changes: Pair<String, Any?>) = save(changes.toMap())

    @Synchronized
    fun get(key: String): Any? = values[key]

    fun bool(key: String) = when (val v = get(key)) {
        is Boolean -> v
        else -> false
    }

    fun str(key: String) = get(key)?.toString() ?: ""
    fun int(key: String) = (get(key) as? Number)?.toInt() ?: 0
    fun dbl(key: String) = (get(key) as? Number)?.toDouble() ?: 0.0

    @Suppress("UNCHECKED_CAST")
    fun strList(key: String): List<String> = (get(key) as? List<Any?>)?.mapNotNull { it?.toString() } ?: emptyList()

    fun strMap(key: String): Map<String, Any?> = Json.asMap(get(key)) ?: emptyMap()

    val name get() = str("NAME").ifBlank { "Artu" }
    val selfCheck get() = bool("SELF_CHECK")
    val learn get() = bool("LEARN")
    val smartRouting get() = bool("SMART_ROUTING")
    val smartTools get() = bool("SMART_TOOLS")
    val suggest get() = bool("SUGGEST")
    val fastBrain get() = bool("FAST_BRAIN")
    val fastCommands get() = bool("FAST_COMMANDS")
    val parallel get() = int("PARALLEL").coerceIn(1, 3)
    val blockedTools get() = strList("BLOCKED_TOOLS").toSet()
    val approvalMode get() = str("APPROVAL_MODE").ifBlank { "risky" }

    /** The model Artu uses for a brain: your choice, or the suggested one. */
    fun model(b: BrainConfig): String = (strMap("MODELS")[b.name]?.toString()?.takeIf { it.isNotBlank() } ?: b.suggested).trim()

    fun vision(b: BrainConfig): Boolean = (strMap("VISION")[b.name] as? Boolean) ?: b.vision

    fun baseUrl(b: BrainConfig): String = when {
        b.managed -> Distribution.relayUrl
        b.custom -> str("CUSTOM_URL").trim()
        b.local -> str("LOCAL_URL").trim()
        else -> b.baseUrl
    }

    /** Names of the brains in the order Artu tries them: your order, else your main brain first, then the list. */
    fun brainOrder(): List<String> {
        val names = Brains.NAMES
        val custom = strList("BRAIN_ORDER").filter { it in names }.distinct()
        if (custom.isNotEmpty()) return custom + names.filter { it !in custom }
        val main = get("MAIN_BRAIN")?.toString() ?: Distribution.DEFAULT_BRAIN
        return if (main in names) listOf(main) + names.filter { it != main } else names
    }

    fun vocabulary(limit: Int = 60): List<String> {
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        for (w in listOf(name) + strList("VOCAB")) {
            val x = w.split(Regex("\\s+")).joinToString(" ").take(40)
            if (x.isNotBlank() && seen.add(x.lowercase())) out.add(x)
        }
        return out.take(limit)
    }

    fun addVocab(words: String): List<String> {
        val have = strList("VOCAB").map { it.lowercase() }.toMutableSet()
        val new = ArrayList<String>()
        for (raw in words.replace(";", ",").split(",")) {
            val w = raw.trim(' ', '.', '"', '\'', '“', '”').split(Regex("\\s+")).joinToString(" ").take(40)
            if (w.isNotBlank() && have.add(w.lowercase()) && w.lowercase() != name.lowercase()) new.add(w)
        }
        if (new.isNotEmpty()) save("VOCAB" to (strList("VOCAB") + new).takeLast(150))
        return new
    }
}

/** Small file helpers shared by the stores. */
object Files {
    fun writeAtomic(f: File, text: String) {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text, Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(text, Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun readOrNull(f: File): String? = try {
        if (f.isFile) f.readText(Charsets.UTF_8) else null
    } catch (e: Exception) {
        null
    }

    /** "report.docx" -> "report (2).docx" until the name is free. */
    fun freeName(f: File): File {
        if (!f.exists()) return f
        val stem = f.nameWithoutExtension
        val ext = f.extension.let { if (it.isEmpty()) "" else ".$it" }
        var n = 2
        while (true) {
            val c = File(f.parentFile, "$stem ($n)$ext")
            if (!c.exists()) return c
            n++
        }
    }

    fun humanSize(bytes: Long): String = when {
        bytes >= 1_000_000_000 -> String.format("%.1f GB", bytes / 1e9)
        bytes >= 1_000_000 -> String.format("%.1f MB", bytes / 1e6)
        else -> "${maxOf(1, bytes / 1024)} KB"
    }
}
