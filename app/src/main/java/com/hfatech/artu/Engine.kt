@file:Suppress("ktlint:standard:max-line-length") // long prompt texts, patterns and signed test data

package com.hfatech.artu

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import com.hfatech.artu.access.ArtuAccessibilityService
import com.hfatech.artu.core.Agent
import com.hfatech.artu.core.AgentEnv
import com.hfatech.artu.core.Attachments
import com.hfatech.artu.core.BrainFactory
import com.hfatech.artu.core.Chats
import com.hfatech.artu.core.Checkpoints
import com.hfatech.artu.core.Community
import com.hfatech.artu.core.CoreTools
import com.hfatech.artu.core.FileEnv
import com.hfatech.artu.core.Files
import com.hfatech.artu.core.Helpers
import com.hfatech.artu.core.Json
import com.hfatech.artu.core.Lang
import com.hfatech.artu.core.Lessons
import com.hfatech.artu.core.NeedsAccess
import com.hfatech.artu.core.Notes
import com.hfatech.artu.core.Owner
import com.hfatech.artu.core.Plans
import com.hfatech.artu.core.Reply
import com.hfatech.artu.core.RequestContext
import com.hfatech.artu.core.Routines
import com.hfatech.artu.core.Settings
import com.hfatech.artu.core.Skills
import com.hfatech.artu.core.Tasks
import com.hfatech.artu.core.Toolbox
import com.hfatech.artu.core.Trash
import com.hfatech.artu.core.UrlTransport
import com.hfatech.artu.core.Usage
import com.hfatech.artu.core.Web
import com.hfatech.artu.core.jobj
import com.hfatech.artu.reminders.Reminders
import com.hfatech.artu.security.KeyVault
import com.hfatech.artu.tools.CommTools
import com.hfatech.artu.tools.MediaTools
import com.hfatech.artu.tools.PhoneTools
import com.hfatech.artu.tools.ScreenTools
import com.hfatech.artu.tools.WebAppTools
import com.hfatech.artu.voice.Ears
import com.hfatech.artu.voice.HandsFreeService
import com.hfatech.artu.voice.Mouth
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** One line in the chat. kind: you | artu | error | step | meta | files */
data class ChatItem(
    val id: Long,
    val kind: String,
    val text: String,
    val files: List<String> = emptyList(),
    val time: Long = System.currentTimeMillis(),
)

class ConfirmRequest(val prompt: String, val voice: Boolean, val answer: CompletableFuture<Boolean> = CompletableFuture())

class QuestionRequest(val question: String, val options: List<String>, val answer: CompletableFuture<String?> = CompletableFuture())

/**
 * The heart of the app: builds Artu's brain (from :core), adds the phone tools, runs requests (several at once),
 * and connects the confirm cards, questions and voice to the screen.
 */
class Engine(val app: Context) {
    val dataDir = File(app.filesDir, "artu").apply { mkdirs() }
    val settings = Settings(File(dataDir, "settings.json"))
    val vault = KeyVault(app)
    val http = UrlTransport()
    val usage = Usage(File(dataDir, "usage.json"))
    val lessons = Lessons(File(dataDir, "lessons.json"))
    val notes = Notes(File(dataDir, "notes.json"))
    val plans = Plans(File(dataDir, "plans.json"))
    val tasks = Tasks(File(dataDir, "tasks.json"))
    val chats = Chats(File(dataDir, "chats"))
    val routines = Routines(File(dataDir, "routines.json")) { settings.bool("ROUTINES") }
    val log = ActivityLog(File(dataDir, "activity.json"))
    val home: File = Environment.getExternalStorageDirectory()
    val trash = Trash(File(app.getExternalFilesDir(null) ?: app.filesDir, "trash"))
    val checkpoints = Checkpoints(File(dataDir, "checkpoints"), trash)
    val fileEnv = FileEnv(home, listOfNotNull(app.filesDir.parentFile, dataDir), File(home, "Artu"))
    val skills = Skills(File(dataDir, "skills"), BuiltInSkills.ALL, http, licence = { settings.str("LICENCE") })
    val web = Web(http)
    val helpers = Helpers(settings, http)
    val toolbox = Toolbox(settings)
    val brains = BrainFactory.build(settings, vault, http, usage)
    val community = Community(http, settings, dataDir, "Android ${Build.VERSION.RELEASE}") { token ->
        vault.put(KeyVault.RELAY, token)
        agent.resetBrains()
    }
    @Volatile var netState = "good"
    val agent = Agent(toolbox, brains, settings, usage, lessons, routines, chats, checkpoints, AgentEnv(
        home = home.absolutePath,
        now = { SimpleDateFormat("EEEE dd MMMM yyyy, HH:mm", Locale.US).format(Date()) },
        frontApp = { ArtuAccessibilityService.instance?.frontAppLabel() ?: "" },
        netState = { netState },
    ))
    val ears = Ears(app)
    val mouth = Mouth(app) { settings }
    private val main = Handler(Looper.getMainLooper())
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // ------------------------------------------------------------------------------------------- what the screen shows
    val items = MutableStateFlow<List<ChatItem>>(emptyList())
    val chatList = MutableStateFlow<List<Chats.Entry>>(emptyList())
    val currentChat = MutableStateFlow(chats.current())
    val running = MutableStateFlow(0)
    val orb = MutableStateFlow("idle")
    val confirm = MutableStateFlow<ConfirmRequest?>(null)
    val question = MutableStateFlow<QuestionRequest?>(null)
    val plan = MutableStateFlow<List<Pair<String, Boolean>>>(emptyList())
    val listening = MutableStateFlow(false)
    val heard = MutableStateFlow("")
    val update = MutableStateFlow<Map<String, Any?>?>(null)
    val toast = MutableStateFlow<String?>(null)

    private val ids = AtomicLong(System.currentTimeMillis())
    private val runs = ConcurrentHashMap<Long, Run>()
    private val pending = ArrayList<Triple<String, String, Boolean>>()
    private val offlineQueue = ArrayList<Pair<String, Boolean>>()
    private val questionLock = Any()

    private class Run(val id: Long, val text: String, val ctx: RequestContext, var shared: Boolean = false)

    init {
        CoreTools(toolbox, settings, fileEnv, checkpoints, trash, notes, plans, tasks, lessons, skills, web, ::outDir, ::requireAccess) {
            Reminders.schedule(app, tasks)
        }.also {
            it.agent = agent
            it.registerAll()
        }
        helpers.register(toolbox)
        PhoneTools(this).register()
        CommTools(this).register()
        ScreenTools(this).register()
        MediaTools(this).register()
        WebAppTools(this).register()
        toolbox.listeners.add { ev ->
            if (ev["kind"] == "tool") {
                val name = ev["name"].toString()
                val ok = !(ev["result"]?.toString() ?: "").let { it.contains("\"error\"") || Regex("\"(done|sent|deleted|moved|launched|set)\":false").containsMatchIn(it) }
                log.add("tool", "$name ${ev["args"]} → ${ev["result"].toString().take(160)}", name in ActivityLog.RISKY, ok)
            }
            community.record(ev)
        }
        mouth.onSpeaking = { on ->
            if (on) orb.value = "speaking" else if (orb.value == "speaking") orb.value = if (isBusy()) "thinking" else "idle"
        }
        refreshChats()
        loadTranscript()
        watchNetwork()
        scope.launch { trash.purge(30) }
    }

    fun str(id: Int, vararg args: Any): String = LocaleHelper.localized(app, settings).getString(id, *args)

    // ------------------------------------------------------------------------------------------- files and access
    fun hasAllFiles(): Boolean = Perms.hasAllFiles(app)

    /** New files go to the shared folders when Artu has all-files access, else to Artu's own folder (still shareable). */
    fun outDir(kind: String): File {
        val shared = mapOf("documents" to "Documents/Artu", "pictures" to "Pictures/Artu", "downloads" to "Download/Artu", "videos" to "Movies/Artu")
        val d = if (hasAllFiles()) File(home, shared[kind] ?: "Documents/Artu") else File(app.getExternalFilesDir(null) ?: app.filesDir, kind)
        d.mkdirs()
        return d
    }

    fun requireAccess(f: File) {
        val path = f.absolutePath
        val own = listOfNotNull(app.cacheDir, app.getExternalFilesDir(null), app.externalCacheDir).any { path.startsWith(it.absolutePath) }
        if (own || hasAllFiles()) return
        throw NeedsAccess("all_files", "Artu needs “All files access” to work on ${f.name} where it is. Turn it on in Settings → Permissions, " +
            "or attach the file in the chat instead.")
    }

    // ------------------------------------------------------------------------------------------- chats + transcript
    private fun transcriptFile(chat: String) = File(dataDir, "ui/${chat.replace(Regex("[^A-Za-z0-9_-]"), "_")}.json")

    private fun loadTranscript() {
        val list = Json.asList(Json.parseOrNull(Files.readOrNull(transcriptFile(currentChat.value))))?.mapNotNull { Json.asMap(it) }?.map {
            ChatItem((it["id"] as? Number)?.toLong() ?: 0L, it["kind"].toString(), it["text"].toString(),
                Json.asList(it["files"])?.map { f -> f.toString() } ?: emptyList(), (it["time"] as? Number)?.toLong() ?: 0L)
        } ?: emptyList()
        items.value = list
    }

    private fun saveTranscript(chat: String, list: List<ChatItem>) {
        val data = list.takeLast(300).map { jobj("id" to it.id, "kind" to it.kind, "text" to it.text, "files" to it.files, "time" to it.time) }
        Files.writeAtomic(transcriptFile(chat), Json.stringify(data))
    }

    /** Add a line to a chat (shown at once when it is the chat on screen). */
    fun post(chat: String, kind: String, text: String, files: List<String> = emptyList()) {
        val item = ChatItem(ids.incrementAndGet(), kind, text, files)
        synchronized(this) {
            if (chat == currentChat.value) {
                val list = (items.value + item).takeLast(300)
                items.value = list
                saveTranscript(chat, list)
            } else {
                val f = transcriptFile(chat)
                val old = Json.asList(Json.parseOrNull(Files.readOrNull(f))) ?: emptyList()
                Files.writeAtomic(f, Json.stringify((old + jobj("id" to item.id, "kind" to kind, "text" to text, "files" to files, "time" to item.time)).takeLast(300)))
            }
        }
    }

    fun refreshChats() {
        chatList.value = chats.listing()
        currentChat.value = chats.current()
    }

    fun switchChat(id: String) {
        chats.setCurrent(id)
        refreshChats()
        loadTranscript()
    }

    fun newChat() {
        chats.create()
        refreshChats()
        loadTranscript()
    }

    fun renameChat(id: String, name: String) {
        chats.rename(id, name)
        refreshChats()
    }

    fun deleteChat(id: String) {
        transcriptFile(id).delete()
        chats.delete(id)
        refreshChats()
        loadTranscript()
    }

    // ------------------------------------------------------------------------------------------- requests
    /** A request from the owner (typed, spoken, shared, a scheduled job). Returns false if it was not taken. */
    fun submit(text0: String, source: String = "typed", attachments: List<String> = emptyList(), speak: Boolean = source == "voice"): Boolean {
        val text = text0.trim()
        if (text.isEmpty() && attachments.isEmpty()) return false
        question.value?.let { q ->
            if (source != "schedule") {
                post(currentChat.value, "you", text)
                q.answer.complete(text)
                return true
            }
        }
        val full = (text.ifEmpty { str(R.string.look_at_attached) }) + Attachments.note(attachments)
        val chat = currentChat.value
        post(chat, "you", Attachments.shown(full, str(R.string.attached)))
        log.add("request", Attachments.shown(full), false, null)
        community.record(mapOf("kind" to "command"))
        synchronized(runs) {
            if (runs.size >= settings.parallel) {
                if (pending.size >= 5) {
                    post(chat, "artu", str(R.string.too_much_to_do))
                    return false
                }
                pending.add(Triple(full, chat, speak))
                post(chat, "artu", str(R.string.queued_parallel))
                return true
            }
            start(full, chat, speak)
        }
        return true
    }

    private fun tag(run: Run): String = if (runs.size >= 2 || run.shared) Attachments.tag(Attachments.shown(run.text)) else ""

    private fun start(text: String, chat: String, speak: Boolean) {
        val id = ids.incrementAndGet()
        val ctx = RequestContext(chat, RunOwner(chat, speak))
        val run = Run(id, text, ctx)
        runs[id] = run
        running.value = runs.size
        if (runs.size > 1) runs.values.forEach { it.shared = true }
        orb.value = "thinking"
        ctx.onStep = { name ->
            if (runs.containsKey(id)) post(chat, "step", tag(run) + stepLabel(name))
        }
        val speaker = if (speak && runs.size == 1 && settings.bool("SPEAK_REPLIES")) mouth.speaker() else null
        scope.launch {
            val reply: Reply = try {
                agent.run(text, ctx, speaker?.let { s -> { piece: String? -> s.feed(piece) } })
            } catch (e: Exception) {
                Reply(str(R.string.something_broke, e.message ?: e.javaClass.simpleName), false, "error")
            }
            finish(run, reply, speak, speaker)
        }
    }

    private fun finish(run: Run, reply: Reply, speak: Boolean, speaker: Mouth.Speaker?) {
        val chat = run.ctx.chatId
        val t = tag(run)
        community.record(mapOf("kind" to "reply", "ok" to reply.ok, "brain" to reply.mode))
        when (reply.mode) {
            "stopped" -> {
                speaker?.stop()
                post(chat, "artu", t + str(R.string.stopped))
                orb.value = "idle"
            }
            else -> {
                if (reply.mode == "queued") synchronized(offlineQueue) { offlineQueue.add(run.text to speak) }
                post(chat, if (reply.ok) "artu" else "error", t + reply.message)
                if (reply.files.isNotEmpty()) post(chat, "files", "", reply.files)
                if (settings.bool("SHOW_TOKENS") && reply.tokens > 0) post(chat, "meta", Usage.line(reply.tokens, reply.cached) + " · " + reply.mode)
                orb.value = if (reply.ok) "happy" else "sad"
                if (speak && !run.ctx.cancelled && settings.bool("SPEAK_REPLIES")) {
                    if (speaker != null) speaker.finish(reply.message) else mouth.say(reply.message)
                    if (settings.bool("FOLLOW_UP") && reply.mode != "queued") mouth.after { main.post { followUp(Lang.detect(reply.message)) } }
                }
                main.postDelayed({ if (runs.isEmpty() && orb.value in setOf("happy", "sad")) orb.value = "idle" }, 4000)
            }
        }
        plan.value = emptyList()
        synchronized(runs) {
            runs.remove(run.id)
            running.value = runs.size
            while (pending.isNotEmpty() && runs.size < settings.parallel) {
                val (text, c, s) = pending.removeAt(0)
                start(text, c, s)
            }
        }
        refreshChats()
    }

    /** Stop everything Artu is doing now (and what was waiting). */
    fun stopAll() {
        synchronized(runs) {
            pending.clear()
            runs.values.forEach { it.ctx.cancel.set(true) }
        }
        confirm.value?.answer?.complete(false)
        question.value?.answer?.complete(null)
        mouth.stop()
        main.post { ears.cancel() }
    }

    fun isBusy() = runs.isNotEmpty()

    private fun stepLabel(name: String): String {
        val id = app.resources.getIdentifier("step_$name", "string", app.packageName)
        return if (id != 0) str(id) else name.replace('_', ' ').replaceFirstChar { it.uppercase() } + "…"
    }

    // ------------------------------------------------------------------------------------------- confirm cards + questions
    /** How a running request talks to the owner. */
    inner class RunOwner(private val chat: String, private val byVoice: Boolean) : Owner {
        override fun confirm(prompt: String, always: Boolean): Boolean {
            if (!always && settings.approvalMode == "none") return true
            synchronized(questionLock) {
                val voice = settings.bool("VOICE_APPROVE") && (byVoice || settings.bool("HANDS_FREE"))
                val req = ConfirmRequest(prompt, voice)
                confirm.value = req
                orb.value = "thinking"
                if (voice) voiceAnswer(prompt) { req.answer.complete(it) }
                val yes = try {
                    req.answer.get(170, TimeUnit.SECONDS) // no answer = no
                } catch (e: Exception) {
                    false
                }
                confirm.value = null
                main.post { ears.cancel() }
                log.add("confirm", prompt.lines().first(), true, yes)
                post(chat, "step", if (yes) str(R.string.you_allowed) else str(R.string.you_refused))
                return yes
            }
        }

        override fun ask(question: String, options: List<String>?): String? {
            synchronized(questionLock) {
                val req = QuestionRequest(question, options ?: emptyList())
                this@Engine.question.value = req
                post(chat, "artu", question)
                if (byVoice && settings.bool("SPEAK_REPLIES")) {
                    mouth.say(question) { main.post { listenOnce(Lang.detect(question)) { heard -> if (heard.isNotBlank()) submit(heard, "voice") } } }
                }
                val a = try {
                    req.answer.get(300, TimeUnit.SECONDS)
                } catch (e: Exception) {
                    null
                }
                this@Engine.question.value = null
                return a
            }
        }

        override fun plan(steps: List<Pair<String, Boolean>>) {
            plan.value = steps
        }

        override fun notify(title: String, message: String) = Notifier.show(app, title, message)
    }

    /** Say the question, then listen for "yes"/"no"/"oui"/"non" (three tries; anything unclear changes nothing). */
    private fun voiceAnswer(prompt: String, done: (Boolean) -> Unit) {
        val lang = Lang.detect(prompt)
        var tries = 0
        fun listen() {
            if (confirm.value == null || tries++ >= 3) return
            listenOnce(lang) { heard ->
                when (Lang.approvalAnswer(heard)) {
                    true -> done(true)
                    false -> done(false)
                    null -> listen()
                }
            }
        }
        mouth.say(Lang.spokenPrompt(prompt, lang)) { main.post { listen() } }
    }

    fun listenOnce(lang: String?, onText: (String) -> Unit) {
        main.post {
            listening.value = true
            orb.value = "listening"
            HandsFreeService.hold(true)
            ears.listen(settings.str("VOICE_LANG"), lang, onPartial = { heard.value = it }) { text, _ ->
                HandsFreeService.hold(false)
                listening.value = false
                heard.value = ""
                if (orb.value == "listening") orb.value = if (isBusy()) "thinking" else "idle"
                onText(text)
            }
        }
    }

    /** After a spoken answer the microphone stays open a moment: no need to say "Hey Artu" again (desktop FOLLOW_UP). */
    private fun followUp(lang: String) {
        if (isBusy() || confirm.value != null || question.value != null || listening.value) return
        listenOnce(lang) { text ->
            val p = Lang.plain(text)
            when {
                p.isBlank() || p in DISMISS -> Unit
                p in Lang.STOP_WORDS -> stopAll()
                else -> submit(Lang.stripWake(text, settings.name).let { (named, rest) -> if (named && rest.isNotBlank()) rest else text }, "voice")
            }
        }
    }

    /** The mic button, the assistant gesture, the tile, the widget: listen and run what was said. */
    fun talk() {
        if (confirm.value != null || question.value != null) return
        mouth.stop()
        listenOnce(null) { text ->
            if (text.isBlank()) return@listenOnce
            val (named, rest) = Lang.stripWake(text, settings.name)
            val said = if (named && rest.isNotBlank()) rest else text
            if (Lang.plain(said) in Lang.STOP_WORDS) stopAll() else submit(said, "voice")
        }
    }

    // ------------------------------------------------------------------------------------------- network
    private fun watchNetwork() {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return
        fun update() {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            val online = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            val was = netState
            netState = if (online) "good" else "offline"
            if (was == "offline" && online) {
                val again = synchronized(offlineQueue) { offlineQueue.toList().also { offlineQueue.clear() } }
                again.forEach { (t, s) -> submit(t, "schedule", speak = s) }
            }
        }
        try {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = update()
                override fun onLost(network: Network) = update()
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = update()
            })
        } catch (e: Exception) {
            // without the callback Artu simply assumes it is online
        }
        update()
    }

    // ------------------------------------------------------------------------------------------- brains, activation, daily
    fun testBrain(name: String): Pair<Boolean, String> {
        val b = brains.firstOrNull { it.name == name } ?: return false to "?"
        if (!b.available()) return false to str(R.string.brain_not_set_up)
        return try {
            val models = try {
                b.listModels()
            } catch (e: Exception) {
                emptyList()
            }
            val out = b.step("Answer with the single word OK.", listOf(com.hfatech.artu.core.Msg.User("Say OK.")), emptyList(), null, null)
            agent.resetBrains()
            true to str(R.string.brain_works, out.text.take(40).ifBlank { "OK" }) + if (models.isNotEmpty()) "\n" + str(R.string.brain_models, models.take(8).joinToString(", ")) else ""
        } catch (e: Exception) {
            false to com.hfatech.artu.core.BrainErrors.explain(name, e, b.model, LocaleHelper.current(app, settings))
        }
    }

    fun models(name: String): List<String> = try {
        brains.firstOrNull { it.name == name }?.listModels() ?: emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    /** Once a day (after the owner accepted the terms): registration check-in and update check, as on the desktop. */
    fun daily() {
        if (!settings.bool("ACCEPTED_TERMS")) return
        scope.launch {
            try {
                if (community.checkinDue()) community.activate()
                update.value = community.checkUpdate()
                community.sendStats()
            } catch (e: Exception) {
                // offline: next time
            }
        }
    }

    /** Reminders and scheduled jobs that are due now. */
    fun fireDue() {
        for (t in tasks.takeDue()) {
            val cmd = t["command"].toString()
            if (t["kind"] == "job") Notifier.job(app, cmd) else Notifier.reminder(app, cmd)
        }
        Reminders.schedule(app, tasks)
    }

    companion object {
        private val DISMISS = setOf("thanks", "thank you", "thats all", "that is all", "never mind", "nevermind", "nothing", "no thanks",
            "goodbye", "bye", "merci", "cest tout", "rien", "laisse tomber", "non merci", "au revoir", "ok", "okay", "daccord")
        @Volatile private var instance: Engine? = null
        fun get(context: Context): Engine = instance ?: synchronized(this) {
            instance ?: Engine(context.applicationContext).also { instance = it }
        }
    }
}
