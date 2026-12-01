@file:Suppress("ktlint:standard:max-line-length") // long prompt texts, patterns and signed test data

package com.hfatech.artu.core

import java.security.MessageDigest

/** Where the API keys come from (the app: the Android Keystore vault; tests: a map). Never logged, never shown. */
fun interface KeyProvider {
    fun key(name: String): String?
}

class StepOut(val text: String, val calls: List<ToolCall>, val extra: Map<String, Any?>? = null)

/**
 * A brain: one AI service. step() sends the conversation so far and returns what the AI says and which tools it wants
 * to run. Port of adapters.py (neutral history, converted for each API).
 */
interface Brain {
    val name: String
    val cfg: BrainConfig
    val model: String
    val vision: Boolean
    val streams: Boolean
    fun available(): Boolean
    fun listModels(): List<String>
    fun step(system: String, msgs: List<Msg>, specs: List<ToolSpec>, onText: ((String?) -> Unit)?, acc: Usage.Acc?,
        modelOverride: String? = null): StepOut
}

object BrainErrors {
    private val TRANSIENT = Regex("\\b(429|500|502|503|504|529)\\b|overloaded|high demand|unavailable|timed? ?out|rate limit",
        RegexOption.IGNORE_CASE)
    private val MODEL_PROBLEM = Regex("\\b(400|404)\\b|not found|not exist|model_not_found|not supported|only supports|" +
        "does not support|unsupported|invalid model|unknown model|bidirectional|real-time", RegexOption.IGNORE_CASE)

    /** Models that cannot hold a normal chat with tools (voice-only, speech, images, embeddings…). */
    val NOT_CHAT = Regex("embed|tts|whisper|imagen|image|veo|lyria|audio|moderation|rerank|guard|dall-e|realtime|transcrib|" +
        "speech|aqa|ocr|voxtral|deep-research|computer-use|robotics|(^|[-_/.])live([-_.]|$)", RegexOption.IGNORE_CASE)

    private fun text(e: Throwable) = "${e.javaClass.simpleName}: ${e.message}"

    /** True for problems that usually pass by themselves (busy service, rate limit, time-out). */
    fun isTransient(e: Throwable): Boolean {
        val t = text(e)
        if ("daily_limit" in t || "site_budget" in t) return false
        return TRANSIENT.containsMatchIn(t) || e is java.net.SocketTimeoutException
    }

    /** True when the key is fine but this particular model cannot do the job. */
    fun isModelProblem(e: Throwable): Boolean {
        val t = text(e)
        return MODEL_PROBLEM.containsMatchIn(t) && !Regex("\\b(401|402|403|429)\\b|api key", RegexOption.IGNORE_CASE).containsMatchIn(t)
    }

    /** Clean a provider's model list: drop non-chat models, put the usual choices first. */
    fun chatModels(ids: List<String?>, hints: List<String>): List<String> {
        val seen = LinkedHashSet<String>()
        for (raw in ids) {
            val m = (raw ?: "").removePrefix("models/")
            if (m.isNotEmpty() && !NOT_CHAT.containsMatchIn(m)) seen.add(m)
        }
        fun rank(m: String) = hints.indexOfFirst { it in m.lowercase() }.let { if (it < 0) hints.size else it }
        return seen.toList().sortedBy { rank(it) }
    }

    /** Turn a technical error into one sentence the owner can act on (port of adapters.explain_error). */
    fun explain(brain: String, e: Throwable, model: String? = null, lang: String = "en"): String {
        val raw = text(e).replace("\n", " ")
        val low = raw.lowercase()
        val fr = lang == "fr"
        if (brain == "hfa") { // the publisher's relay writes its own plain-language messages
            Regex("\"message\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.){10,400})\"").find(raw)?.let { m ->
                return (Json.parseOrNull("\"" + m.groupValues[1] + "\"") as? String) ?: m.groupValues[1]
            }
        }
        if (brain == "local" && ("connect" in low || "refused" in low || "timeout" in low || "unreachable" in low)) {
            return if (fr) "Ollama ne répond pas à cette adresse. Vérifiez que le PC est allumé, sur le même Wi-Fi, et qu'Ollama écoute sur le réseau (OLLAMA_HOST=0.0.0.0)."
            else "Ollama is not answering at that address. Check the PC is on, on the same Wi-Fi, and that Ollama listens on the network (OLLAMA_HOST=0.0.0.0)."
        }
        if ("real-time" in low || "bidirectional" in low || "live api" in low) {
            return if (fr) "C'est un modèle vocal « live » : il ne peut pas discuter normalement. Choisissez un autre modèle dans Réglages."
            else "This is a live voice model: it cannot do normal chat. Choose another model in Settings (for Gemini, one with “flash” or “pro” in its name, without “live”)."
        }
        if (Regex("\\b(500|502|503|504|529)\\b").containsMatchIn(low) || "overloaded" in low || "high demand" in low) {
            return if (fr) "Ce modèle est surchargé en ce moment. Réessayez dans une minute, ou choisissez un autre modèle."
            else "This model is overloaded right now. Try again in a minute, or choose another model in Settings."
        }
        if ("no model chosen" in low) {
            return if (fr) "Aucun modèle choisi. Ouvrez Réglages, choisissez un modèle pour ce cerveau et appuyez sur Tester."
            else "No model chosen yet. Open Settings, choose a model for this brain, and press Test."
        }
        if (("tool" in low && ("not support" in low || "unsupported" in low)) || "function calling is not" in low) {
            return if (fr) "Ce modèle ne sait pas utiliser d'outils, dont Artu a besoin pour agir sur le téléphone. Choisissez-en un autre."
            else "This model cannot use tools, which Artu needs to act on the phone. Choose another model."
        }
        if ("401" in low || "authentication" in low || "invalid api key" in low || "invalid x-api-key" in low ||
            "api key not valid" in low || "api_key_invalid" in low || "incorrect api key" in low
        ) {
            return if (fr) "Le service a refusé cette clé (401). Copiez-la à nouveau depuis le site du fournisseur."
            else "The service rejected this key (401). Copy the key again from the provider's website."
        }
        if ("402" in low || "insufficient balance" in low || "credit balance" in low) {
            return if (fr) "Ce compte n'a plus de crédit (402). Rechargez-le sur le site du fournisseur, puis testez à nouveau."
            else "This account has no credit left (402). Add balance on the provider's website, then test again."
        }
        if ("403" in low || ("permission" in low && "denied" in low)) {
            return if (fr) "Cette clé n'a pas le droit de faire cela (403). Vérifiez ses permissions, ou si le service fonctionne dans votre pays."
            else "This key is not allowed to use that (403). Check the key's permissions, or whether the service works in your country."
        }
        if ("404" in low || "model not exist" in low || "model_not_found" in low || "not_found_error" in low) {
            val which = if (model.isNullOrBlank()) (if (fr) "ce nom de modèle" else "this model name") else "“$model”"
            return if (fr) "Ce cerveau ne peut pas utiliser $which pour discuter. Dans Réglages, appuyez sur Tester à côté et choisissez un modèle de la liste."
            else "This brain cannot use $which for chat. In Settings, press Test next to it and pick a model from the list."
        }
        if ("429" in low || "rate limit" in low) {
            return if (fr) "Trop de demandes en ce moment (429). Attendez une minute et réessayez."
            else "Too many requests right now (429). Wait a minute and try again."
        }
        if ("cleartext" in low || "only https" in low) {
            return if (fr) "Adresse refusée : seules les adresses https (ou http sur votre propre réseau) sont permises."
            else "Address refused: only https addresses (or http on your own network) are allowed."
        }
        if ("connect" in low || "timeout" in low || "timed out" in low || "unknownhost" in low || "unable to resolve" in low) {
            return if (fr) "Impossible de joindre le service. Vérifiez la connexion Internet (ou un VPN)."
            else "Could not reach the service. Check the internet connection (or a VPN)."
        }
        return raw.take(200)
    }
}

private val THINK = Regex("<think>.*?(</think>|$)", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

/** Only the newest n pictures are sent to the model. */
internal fun keepImageIds(msgs: List<Msg>, n: Int = 2): Set<String> =
    msgs.filterIsInstance<Msg.Tool>().flatMap { m -> m.results.filter { it.image != null }.map { it.id } }.takeLast(n).toSet()

// ------------------------------------------------------------------------------------------------ OpenAI-style
/** DeepSeek, Gemini, Groq, OpenAI, OpenRouter, Ollama, the HFA relay… anything that speaks /chat/completions. */
class OpenAICompat(
    override val cfg: BrainConfig,
    private val settings: Settings,
    private val keys: KeyProvider,
    private val http: Transport,
    private val usage: Usage,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) : Brain {
    override val name get() = cfg.name
    override val model get() = settings.model(cfg)
    override val vision get() = settings.vision(cfg)
    override val streams get() = !cfg.noStream
    private val baseUrl get() = settings.baseUrl(cfg)

    private fun key(): String? = cfg.keyName?.let { keys.key(it) }?.takeIf { it.isNotBlank() }

    override fun available(): Boolean = when {
        cfg.custom -> baseUrl.isNotBlank()
        cfg.local -> baseUrl.isNotBlank()
        cfg.managed -> baseUrl.isNotBlank() && key() != null
        cfg.keyName == null -> true
        else -> key() != null
    }

    fun headers(): Map<String, String> {
        val h = LinkedHashMap<String, String>()
        key()?.let { h["Authorization"] = "Bearer $it" }
        if (cfg.managed) {
            val lic = settings.str("LICENCE")
            if (lic.startsWith("HFA1.")) h["X-HFA-Licence"] = lic // Pro: a bigger daily allowance
        }
        return h
    }

    private fun url(path: String): String {
        val u = baseUrl.trimEnd('/') + path
        Net.refuse(u, allowLan = cfg.local || cfg.custom)?.let { throw HttpError(0, it) }
        return u
    }

    override fun listModels(): List<String> {
        val r = http.get(url("/models"), headers(), 20_000)
        if (r.status >= 400) throw HttpError(r.status, "HTTP ${r.status}: ${r.body.take(300)}")
        val data = Json.parseOrNull(r.body)
        val items = (Json.asMap(data)?.let { it["data"] ?: it["models"] } ?: data) as? List<*> ?: emptyList<Any?>()
        val ids = items.map { m -> (m as? Map<*, *>)?.let { (it["id"] ?: it["name"])?.toString() } ?: m?.toString() }
        return BrainErrors.chatModels(ids, cfg.hints)
    }

    /** Mistral only accepts 9-character ids; ids from another brain (after a hand-over) are shortened. */
    private fun id(callId: String): String {
        if (cfg.shortIds && !Regex("[A-Za-z0-9]{9}").matches(callId)) {
            val d = MessageDigest.getInstance("SHA-1").digest(callId.toByteArray())
            return d.joinToString("") { "%02x".format(it) }.take(9)
        }
        return callId
    }

    /** The request body for /chat/completions (public so tests can check it). */
    fun body(system: String, msgs: List<Msg>, specs: List<ToolSpec>, model: String): MutableMap<String, Any?> {
        val keep = keepImageIds(msgs)
        val conv = ArrayList<Any?>()
        conv.add(jobj("role" to "system", "content" to system))
        for (m in msgs) {
            when (m) {
                is Msg.User -> conv.add(jobj("role" to "user", "content" to m.text))
                is Msg.Assistant -> {
                    val d = jobj("role" to "assistant", "content" to m.text.ifEmpty { null })
                    val ex = m.extra ?: emptyMap()
                    if (ex["brain"] == name && ex["reasoning_content"] != null) d["reasoning_content"] = ex["reasoning_content"]
                    if (m.calls.isNotEmpty() && ex["brain"] == name && ex["raw_calls"] != null) {
                        d["tool_calls"] = ex["raw_calls"] // exactly as this provider sent them (Gemini needs its extras back)
                    } else if (m.calls.isNotEmpty()) {
                        d["tool_calls"] = m.calls.map {
                            jobj("id" to id(it.id), "type" to "function",
                                "function" to jobj("name" to it.name, "arguments" to Json.stringify(it.args)))
                        }
                    }
                    conv.add(d)
                }
                is Msg.Tool -> {
                    val extra = ArrayList<Any?>()
                    for (r in m.results) {
                        var note = ""
                        if (r.image != null) {
                            if (vision && r.id in keep) {
                                extra.add(jobj("type" to "image_url", "image_url" to jobj("url" to "data:image/jpeg;base64," + r.image)))
                            } else {
                                note = " [picture not shown: this model cannot see pictures]"
                            }
                        }
                        conv.add(jobj("role" to "tool", "tool_call_id" to id(r.id), "content" to r.text.ifEmpty { "ok" } + note))
                    }
                    if (extra.isNotEmpty()) {
                        conv.add(jobj("role" to "user", "content" to listOf(jobj("type" to "text", "text" to "Latest picture:")) + extra))
                    }
                }
            }
        }
        val body = jobj("model" to model, "messages" to conv, "stream" to false)
        if (specs.isNotEmpty()) {
            body["tools"] = specs.map { s ->
                val fn = jobj("name" to s.name, "description" to s.description)
                if (s.properties.isNotEmpty() || !cfg.omitEmptyParams) {
                    fn["parameters"] = jobj("type" to "object", "properties" to s.properties, "required" to s.required)
                }
                jobj("type" to "function", "function" to fn)
            }
        }
        body.putAll(cfg.extra)
        return body
    }

    private fun once(body: Map<String, Any?>, acc: Usage.Acc?): Map<String, Any?> {
        var r: HttpResponse? = null
        for (attempt in 0 until 3) { // a busy service often answers on the second try
            r = http.postJson(url("/chat/completions"), body, headers(), 300_000)
            if (r.status in setOf(500, 502, 503, 504, 529) && attempt < 2) {
                sleep(2000L * (attempt + 1))
                continue
            }
            break
        }
        val resp = r!!
        if (resp.status >= 400) throw HttpError(resp.status, "HTTP ${resp.status}: ${resp.body.take(300)}")
        val data = resp.json() ?: throw RuntimeException("unexpected reply: ${resp.body.take(200)}")
        val choices = data.list("choices")
        if (choices.isNullOrEmpty()) throw RuntimeException("unexpected reply: ${Json.stringify(data).take(200)}")
        val msg = Json.asMap(Json.asMap(choices[0])?.get("message")) ?: emptyMap()
        count(data.map("usage"), body, msg, acc)
        return msg
    }

    private fun count(u: Map<String, Any?>?, body: Map<String, Any?>, msg: Map<String, Any?>, acc: Usage.Acc?) {
        val pin = (u?.get("prompt_tokens") as? Number)?.toLong() ?: 0L
        val pout = (u?.get("completion_tokens") as? Number)?.toLong() ?: 0L
        if (u != null && (pin > 0 || pout > 0)) {
            val cached = (u.map("prompt_tokens_details")?.get("cached_tokens") as? Number)?.toLong()
                ?: (u["prompt_cache_hit_tokens"] as? Number)?.toLong() ?: 0L
            usage.add(acc, name, pin, pout, cached)
        } else {
            val sent = Json.stringify(body["messages"]) + Json.stringify(body["tools"])
            val got = (msg["content"]?.toString() ?: "") + Json.stringify(msg["tool_calls"])
            usage.add(acc, name, Usage.estimate(sent), Usage.estimate(got), 0, estimated = true)
        }
    }

    /** The same request, but the answer arrives in pieces: onText(piece) as soon as words arrive. */
    private fun streamed(body0: Map<String, Any?>, onText: (String?) -> Unit, acc: Usage.Acc?): Map<String, Any?> {
        val body = LinkedHashMap(body0)
        body["stream"] = true
        val content = StringBuilder()
        val reasoning = StringBuilder()
        val slots = sortedMapOf<Int, MutableMap<String, Any?>>()
        var seenUsage: Map<String, Any?>? = null
        var attempt = 0
        while (true) {
            try {
                http.stream(url("/chat/completions"), headers(), Json.stringify(body).toByteArray(), { line ->
                    if (!line.startsWith("data:")) return@stream true
                    val data = line.substring(5).trim()
                    if (data == "[DONE]") return@stream false
                    val chunk = Json.obj(data) ?: return@stream true
                    chunk["error"]?.let { throw RuntimeException("stream error: ${Json.stringify(it).take(300)}") }
                    (chunk.map("usage") ?: chunk.map("x_groq")?.map("usage"))?.let { seenUsage = it }
                    val choice = Json.asMap(chunk.list("choices")?.firstOrNull()) ?: emptyMap()
                    val delta = choice.map("delta") ?: choice.map("message") ?: emptyMap()
                    val piece = delta["content"]
                    if (piece is String && piece.isNotEmpty()) {
                        content.append(piece)
                        try {
                            onText(piece)
                        } catch (e: Exception) {
                            // speaking must never break the task
                        }
                    }
                    (delta["reasoning_content"] as? String)?.let { reasoning.append(it) }
                    delta.list("tool_calls")?.forEachIndexed { i, tc0 ->
                        val tc = Json.asMap(tc0) ?: return@forEachIndexed
                        val index = (tc["index"] as? Number)?.toInt() ?: i
                        val slot = slots.getOrPut(index) {
                            jobj("id" to null, "type" to "function", "function" to jobj("name" to "", "arguments" to ""))
                        }
                        tc["id"]?.let { if (it.toString().isNotEmpty()) slot["id"] = it }
                        @Suppress("UNCHECKED_CAST")
                        val fn = slot["function"] as MutableMap<String, Any?>
                        val f = tc.map("function") ?: emptyMap()
                        val nm = f["name"]?.toString() ?: ""
                        if (nm.isNotEmpty()) {
                            val old = fn["name"].toString()
                            fn["name"] = if (old.isEmpty() || nm.startsWith(old)) nm else old + nm
                        }
                        when (val a = f["arguments"]) {
                            is String -> fn["arguments"] = fn["arguments"].toString() + a
                            is Map<*, *> -> fn["arguments"] = Json.stringify(a)
                        }
                        for ((k, v) in tc) if (k !in setOf("index", "id", "function", "type")) slot[k] = v
                    }
                    true
                })
                break
            } catch (e: HttpError) {
                if (e.status in setOf(500, 502, 503, 504, 529) && attempt < 2 && content.isEmpty()) {
                    sleep(2000L * (attempt + 1))
                    attempt++
                    continue
                }
                throw e
            }
        }
        val msg = jobj("content" to content.toString())
        if (slots.isNotEmpty()) msg["tool_calls"] = slots.values.toList()
        if (reasoning.isNotEmpty()) msg["reasoning_content"] = reasoning.toString()
        count(seenUsage, body, msg, acc)
        return msg
    }

    override fun step(system: String, msgs: List<Msg>, specs: List<ToolSpec>, onText: ((String?) -> Unit)?, acc: Usage.Acc?,
        modelOverride: String?): StepOut {
        val m = (modelOverride ?: model).trim()
        if (m.isEmpty()) throw RuntimeException("no model chosen yet: open Settings and choose a model for this brain")
        val body = body(system, msgs, specs, m)
        val msg = if (onText != null && streams) streamed(body, onText, acc) else once(body, acc)
        return parseMessage(msg)
    }

    fun parseMessage(msg: Map<String, Any?>): StepOut {
        val raw = msg.list("tool_calls")?.mapNotNull { Json.asMap(it)?.let { m -> LinkedHashMap(m) } } ?: emptyList()
        val calls = ArrayList<ToolCall>()
        raw.forEachIndexed { i, c ->
            val fn = c.map("function") ?: emptyMap()
            val a = fn["arguments"]
            val args = when (a) {
                is String -> Json.obj(a.ifBlank { "{}" }) ?: emptyMap()
                is Map<*, *> -> Json.asMap(a) ?: emptyMap()
                else -> emptyMap()
            }
            if (c["id"]?.toString().isNullOrEmpty()) c["id"] = "call${System.currentTimeMillis() % 100000000}$i"
            calls.add(ToolCall(c["id"].toString(), fn["name"]?.toString() ?: "", args))
        }
        var text = when (val t = msg["content"]) {
            null -> ""
            is String -> t
            is List<*> -> t.joinToString("") { (it as? Map<*, *>)?.get("text")?.toString() ?: "" }
            else -> t.toString()
        }
        text = THINK.replace(text, "").trim()
        val extra = LinkedHashMap<String, Any?>()
        msg["reasoning_content"]?.let { if (it.toString().isNotEmpty()) extra["reasoning_content"] = it }
        if (raw.any { c -> (c.keys - setOf("id", "type", "function", "index")).isNotEmpty() }) extra["raw_calls"] = raw
        return StepOut(text, calls, extra.ifEmpty { null })
    }
}

// ------------------------------------------------------------------------------------------------ Anthropic
class Anthropic(
    override val cfg: BrainConfig,
    private val settings: Settings,
    private val keys: KeyProvider,
    private val http: Transport,
    private val usage: Usage,
) : Brain {
    override val name get() = cfg.name
    override val model get() = settings.model(cfg)
    override val vision get() = settings.vision(cfg)
    override val streams = false
    private fun key(): String? = cfg.keyName?.let { keys.key(it) }?.takeIf { it.isNotBlank() }
    override fun available() = key() != null

    private fun headers() = mapOf("x-api-key" to (key() ?: ""), "anthropic-version" to "2023-06-01")

    override fun listModels(): List<String> {
        val r = http.get("https://api.anthropic.com/v1/models?limit=100", headers(), 20_000)
        if (r.status >= 400) throw HttpError(r.status, "HTTP ${r.status}: ${r.body.take(300)}")
        val ids = r.json()?.list("data")?.map { Json.asMap(it)?.get("id")?.toString() } ?: emptyList()
        return BrainErrors.chatModels(ids, cfg.hints)
    }

    fun body(system: String, msgs: List<Msg>, specs: List<ToolSpec>, model: String): MutableMap<String, Any?> {
        val keep = keepImageIds(msgs)
        val conv = ArrayList<Any?>()
        for (m in msgs) {
            when (m) {
                is Msg.User -> conv.add(jobj("role" to "user", "content" to m.text))
                is Msg.Assistant -> {
                    val blocks = ArrayList<Any?>()
                    if (m.text.isNotBlank()) blocks.add(jobj("type" to "text", "text" to m.text))
                    m.calls.forEach { blocks.add(jobj("type" to "tool_use", "id" to it.id, "name" to it.name, "input" to it.args)) }
                    conv.add(jobj("role" to "assistant", "content" to blocks.ifEmpty { listOf(jobj("type" to "text", "text" to "(no text)")) }))
                }
                is Msg.Tool -> {
                    val blocks = m.results.map { r ->
                        val content: Any? = when {
                            r.image != null && r.id in keep && vision -> listOf(
                                jobj("type" to "text", "text" to r.text),
                                jobj("type" to "image", "source" to jobj("type" to "base64", "media_type" to "image/jpeg", "data" to r.image)),
                            )
                            r.image != null -> r.text + " [older picture removed]"
                            else -> r.text.ifEmpty { "ok" }
                        }
                        jobj("type" to "tool_result", "tool_use_id" to r.id, "content" to content)
                    }
                    conv.add(jobj("role" to "user", "content" to blocks))
                }
            }
        }
        val body = jobj("model" to model, "max_tokens" to 1500)
        // The long, unchanging part of the instructions is cached by Anthropic: later steps are faster and cheaper.
        val cut = system.indexOf("\n\nNow: ")
        val fixed = if (cut >= 0) system.substring(0, cut) else system
        val now = if (cut >= 0) system.substring(cut + "\n\nNow: ".length) else ""
        val sys = arrayListOf<Any?>(jobj("type" to "text", "text" to fixed, "cache_control" to jobj("type" to "ephemeral")))
        if (now.isNotEmpty()) sys.add(jobj("type" to "text", "text" to "Now: $now"))
        body["system"] = sys
        body["messages"] = conv
        if (specs.isNotEmpty()) {
            val tools = specs.map {
                jobj("name" to it.name, "description" to it.description,
                    "input_schema" to jobj("type" to "object", "properties" to it.properties, "required" to it.required))
            }
            tools.last()["cache_control"] = jobj("type" to "ephemeral")
            body["tools"] = tools
        }
        return body
    }

    override fun step(system: String, msgs: List<Msg>, specs: List<ToolSpec>, onText: ((String?) -> Unit)?, acc: Usage.Acc?,
        modelOverride: String?): StepOut {
        val m = (modelOverride ?: model).trim()
        if (m.isEmpty()) throw RuntimeException("no model chosen yet: open Settings and choose a model for this brain")
        val r = http.postJson("https://api.anthropic.com/v1/messages", body(system, msgs, specs, m), headers(), 120_000)
        if (r.status >= 400) throw HttpError(r.status, "HTTP ${r.status}: ${r.body.take(300)}")
        val data = r.json() ?: throw RuntimeException("unexpected reply: ${r.body.take(200)}")
        val content = data.list("content")?.mapNotNull { Json.asMap(it) } ?: emptyList()
        val text = content.filter { it["type"] == "text" }.joinToString("") { it["text"]?.toString() ?: "" }
        val calls = content.filter { it["type"] == "tool_use" }.map {
            ToolCall(it["id"].toString(), it["name"].toString(), Json.asMap(it["input"]) ?: emptyMap())
        }
        data.map("usage")?.let { u ->
            fun n(k: String) = (u[k] as? Number)?.toLong() ?: 0L
            val read = n("cache_read_input_tokens")
            usage.add(acc, name, n("input_tokens") + read + n("cache_creation_input_tokens"), n("output_tokens"), read)
        }
        return StepOut(text, calls)
    }
}

object BrainFactory {
    fun build(settings: Settings, keys: KeyProvider, http: Transport, usage: Usage): List<Brain> = Brains.ALL.map {
        if (it.type == "anthropic") Anthropic(it, settings, keys, http, usage) else OpenAICompat(it, settings, keys, http, usage)
    }
}
