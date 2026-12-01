package com.hfatech.artu.core

/**
 * Making Artu fast and smart (port of speed.py): simple requests go to a quick model, hard ones to the strongest brain
 * that is set up, and the AI is given only the tools a request needs (fewer words to read = faster and cheaper).
 */
object Speed {
    private val I = RegexOption.IGNORE_CASE

    private val HEAVY = Regex(
        "\\b(write|draft|letter|essay|document|report|cv|resume|résumé|email|e-mail|mail|analy[sz]e|research|compare|summar\\w*|" +
            "explain|code|script|program|install|uninstall|organi[sz]e|tidy|sort|clean ?up|every (day|week|morning|night)|schedule|" +
            "remind|why|how do|how can|translate|plan|fix|repair|troubleshoot|r[ée]dige|[ée]cris|lettre|r[ée]sume|installe|" +
            "d[ée]sinstalle|organise|range|traduis|explique|pourquoi|comment)\\b", I)
    private val JOINS = Regex("\\b(and then|then|after that|and|puis|ensuite|et)\\b|[,;]", I)
    private val WRITING = Regex("\\b(write|draft|letter|essay|document|report|code|script|r[ée]dige|[ée]cris|lettre)\\b", I)

    /** A short, single (or double) action: "open WhatsApp and call mum", "what's the weather". */
    fun isSimple(text: String?): Boolean {
        val t = text ?: ""
        val words = t.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return words.isNotEmpty() && words.size <= 16 && !HEAVY.containsMatchIn(t) && JOINS.findAll(t).count() <= 1
    }

    private val HARD = Regex(
        "\\b(research|compare|comparison|versus|analy[sz]e|analysis|report|essay|presentation|power ?point|budget|" +
            "spreadsheet|plan|strategy|troubleshoot|diagnos\\w*|fix|repair|debug|why (is|does|did|won't|can't)|code|script|" +
            "program|automate|organi[sz]e|tidy|reorgani[sz]e|every (file|folder)|all (the|my) (files|photos|pictures|documents)|" +
            "step by step|detailed|summari[sz]e|translate|letter|" +
            "compare[rz]?|analyse[rz]?|rapport|pr[ée]sentation|r[ée]pare|d[ée]panne|pourquoi|r[ée]sume|traduis|lettre|organise)\\b", I)
    private val STEPS = Regex("\\b(and then|then|after that|afterwards|finally|next|puis|ensuite|apr[eè]s [çc]a|enfin)\\b|[;]", I)
    private val STRONG = Regex("opus|sonnet|gpt-5|gpt-4\\.1|gpt-4o(?!-mini)|\\bo[34]\\b|o[34]-|deepseek-(v[3-9]|r1|chat|reasoner)|" +
        "grok-[3-9]|gemini-[\\d.]+-pro|gemini-pro|qwen3-(235|480|coder)|kimi-k2|mistral-large|glm-4\\.[5-9]|llama-4-maverick", I)
    private val WEAK = Regex("haiku|[-_.]mini\\b|-nano\\b|-lite\\b|instant|\\b[1-9]b\\b|[:-][1-9](\\.\\d)?b\\b|gpt-oss-20b|gemma|phi-?\\d|tiny|small", I)
    val BASE_STRENGTH = mapOf("claude" to 3, "openai" to 3, "deepseek" to 3, "xai" to 3, "gemini" to 2, "mistral" to 2,
        "cerebras" to 2, "hfa" to 2, "meta" to 2, "openrouter" to 2, "custom" to 2, "groq" to 2, "local" to 1)

    /** "easy", "normal" or "hard". Hard = a job with several steps, research, writing or fixing something. */
    fun difficulty(text: String?, recent: List<String> = emptyList()): String {
        val t = text ?: ""
        val words = t.split(Regex("\\s+")).count { it.isNotEmpty() }
        if (isSimple(t)) return "easy"
        val steps = STEPS.findAll(t).count() + maxOf(0, Regex("\\band\\b|\\bet\\b|,", I).findAll(t).count() - 1)
        if (HARD.containsMatchIn(t) || steps >= 2 || words > 30) return "hard"
        return "normal"
    }

    /** How capable a brain is at long, multi-step jobs: 1 (quick, small model) to 3 (strongest). */
    fun strength(name: String, model: String): Int {
        if (model.isNotEmpty() && STRONG.containsMatchIn(model)) return 3
        if (model.isNotEmpty() && WEAK.containsMatchIn(model)) return 1
        return BASE_STRENGTH[name] ?: 2
    }

    /** Use the quick model? For simple requests, and for most requests when the network is slow. */
    fun wantFast(text: String?, fastBrain: Boolean, netState: String = "good"): Boolean {
        if (!fastBrain) return false
        if (isSimple(text)) return true
        return netState == "slow" && !WRITING.containsMatchIn(text ?: "")
    }

    // -------------------------------------------------------------------------------------------- which tools
    val CORE = setOf(
        "ask_user", "update_plan", "propose_plan", "open_app", "open_url", "find_files", "notify", "wait", "remember",
        "recall", "learn_words", "delegate", "use_skill", "store_search", "ask_helper", "device_info", "media_control", "set_volume",
        "undo_changes", "read_screen", "tap", "type_text", "press_button", "send_message", "call_contact",
    )
    val GROUPS: Map<String, Set<String>> = linkedMapOf(
        "files" to setOf("copy_path", "move_path", "rename_path", "delete_path", "make_folder", "list_folder", "read_file",
            "write_file", "zip_path", "unzip", "read_document", "clipboard_get", "clipboard_set", "edit_text",
            "search_in_files", "list_changes", "list_trash", "restore_trash", "open_file", "share_file"),
        "research" to setOf("delegate_many", "delegate"),
        "documents" to setOf("word_doc", "read_document", "write_file", "read_file", "open_file", "share_file"),
        "settings" to setOf("set_radio", "flashlight", "set_volume", "set_brightness", "do_not_disturb", "open_settings",
            "media_control", "press_button"),
        "apps" to setOf("list_apps", "open_app", "install_apk", "uninstall_app", "download_file", "app_info"),
        "screen" to setOf("read_screen", "tap", "type_text", "scroll", "press_button", "wait_for", "screenshot"),
        "schedule" to setOf("schedule_task", "list_tasks", "cancel_task", "set_alarm", "set_timer", "calendar_add"),
        "memory" to setOf("remember", "recall", "forget", "learn_words"),
        "skills" to setOf("store_search", "store_add", "use_skill"),
        "downloads" to setOf("find_downloads", "download_file"),
        "media" to setOf("media_control", "set_volume", "media_info", "video_edit", "open_file"),
        "browser" to setOf("open_url"),
        "office" to setOf("word_doc", "excel", "powerpoint", "read_document", "render_pdf", "open_file", "share_file"),
        "network" to setOf("set_radio", "device_info", "open_settings"),
        "tidy" to setOf("organize_files", "list_folder", "make_folder"),
        "pictures" to setOf("view_image", "image_edit", "media_info", "generate_image", "make_chart", "render_pdf", "share_file"),
        "video" to setOf("video_edit", "media_info", "transcribe_audio", "view_image"),
        "plans" to setOf("plan_add", "list_plans", "plan_done", "list_lessons", "note_lesson", "forget_lesson", "schedule_task"),
        "messages" to setOf("send_message", "call_contact", "find_contact", "read_notifications", "share_file"),
    )
    private val CLUES = linkedMapOf(
        "files" to "edit|change the (text|line|word)|replace|contains?|mention|search (in|inside)|which (file|document)|" +
            "file|folder|copy|move|delete|remove|rename|zip|unzip|extract|pdf|docx?|cv|downloads?|documents|" +
            "photos?|pictures?|videos?|music folder|clipboard|paste|trash|fichier|dossier|copie|d[ée]place|supprime|renomme|corbeille",
        "documents" to "write|draft|letter|essay|document|word|report|read (the|this|my)|r[ée]dige|[ée]cris|lettre|rapport",
        "settings" to "wi-?fi|bluetooth|volume|sound|mute|brightness|torch|flashlight|airplane|flight|hotspot|location|gps|" +
            "do not disturb|dnd|silent|music|song|pause|play|next|previous|settings|display|son|luminosit|lampe|avion|" +
            "ne pas d[ée]ranger|silencieux|param[eè]tres|localisation|point d'acc[eè]s",
        "apps" to "install|uninstall|apk|update|app|application|download|store|play store|installe|d[ée]sinstalle|t[ée]l[ée]charge",
        "screen" to "tap|click|press|scroll|screen|button|search for|type|log ?in|sign ?in|inside the app|in the app|" +
            "[ée]cran|bouton|appuie|clique|tape|d[ée]file|dans l'appli",
        "schedule" to "remind|reminder|schedule|every|tomorrow|tonight|at \\d|in \\d+ (min|hour)|alarm|timer|wake me|calendar|" +
            "event|meeting|rappel|chaque|demain|r[ée]veil|minuteur|agenda|calendrier|rendez-vous|r[ée]union",
        "memory" to "remember|recall|forget|note|my preference|souviens|retiens|oublie",
        "skills" to "skills?|store|learn (how|to)|teach|comp[ée]tences?|boutique|apprends",
        "downloads" to "download|save (the|this|that) (video|song|music|audio|file)|mp3|mp4|t[ée]l[ée]charge",
        "media" to "movie|film|song|music|audio|sound|mute|unmute|volume|louder|quieter|trim|cut|playlist|musique|chanson|coupe",
        "browser" to "browser|website|web ?site|web ?page|page|google|navigate|site|navigateur|recherche",
        "office" to "word|excel|power ?point|spreadsheet|sheet|slides?|presentation|cell|column|row|docx|xlsx|pptx|table|" +
            "budget|tableau|diapo|feuille|classeur|pdf",
        "network" to "wi-?fi|network|bluetooth|headphones?|earbuds|connect|disconnect|data|r[ée]seau|connecte|donn[ée]es mobiles",
        "research" to "compare|versus|vs\\.?|which is (better|cheaper)|prices?|several|each of|research|find out|look up|" +
            "weather|news|compare[rz]?|prix|cherche|m[ée]t[ée]o|actualit[ée]s",
        "tidy" to "organi[sz]e|sort|tidy|clean up|classify|arrange|order|range|trie|classe|ordonne",
        "pictures" to "photo|picture|image|pic|selfie|logo|poster|resize|crop|rotate|compress|chart|graph|diagram|draw|" +
            "black and white|grayscale|\\.(jpe?g|png|webp|gif|bmp|heic)|attached|attachment|look at|what do you see|" +
            "dessine|graphique|redimensionne|recadre|noir et blanc",
        "video" to "video|clip|movie|film|record|recording|voice note|audio|transcri|subtitle|gif|what (is|was) said|" +
            "\\.(mp4|mkv|mov|avi|webm|mp3|wav|m4a|ogg|opus)|attached|attachment|vid[ée]o|enregistrement|note vocale",
        "plans" to "plan|planned|planning|goal|later|next week|next month|tomorrow|to-?do|agenda|lesson|learn(ed|t)? from|" +
            "mistake|remember to|objectif|pr[ée]vu|semaine prochaine|le[çc]on",
        "messages" to "message|sms|text (him|her|my|to)|whatsapp|telegram|call|phone|contact|notification|sent me|wrote me|" +
            "send|envoie|appelle|texto|[ée]cris [àa]|m'a envoy[ée]|contacte",
    )
    private val CLUE_RX = CLUES.mapValues { Regex("\\b(" + it.value + ")", I) }

    val MORE_TOOLS = ToolSpec(
        "more_tools",
        "Unlock more tools when none of yours fit the job. Groups: files (copy, move, rename, delete to trash, zip, read and " +
            "write files, clipboard), documents (Word), settings (Wi-Fi, Bluetooth, torch, volume, brightness, do not disturb), " +
            "apps (list, install or uninstall apps), screen (read the screen, tap, type, scroll inside any app), schedule " +
            "(reminders, alarms, timers, calendar), memory (notes), skills (add a skill from the Store), downloads, media " +
            "(sound, edit videos), browser, office (Word, Excel, PowerPoint, PDF), network, tidy (put a folder in order), " +
            "research (several web searches at once), pictures (look at, edit, create pictures and charts), video (edit " +
            "videos, GIFs, transcribe recordings), plans (plans for later, lessons learned), messages (SMS, WhatsApp, " +
            "Telegram, calls, contacts, notifications), or all. Several groups: separate with commas.",
        mapOf("groups" to T.S), listOf("groups"),
    )

    fun groupsFor(vararg texts: String?): Set<String> {
        val found = LinkedHashSet<String>()
        for (t in texts) if (!t.isNullOrEmpty()) for ((g, rx) in CLUE_RX) if (rx.containsMatchIn(t)) found.add(g)
        return found
    }

    /**
     * The tools for this request: the everyday ones, the groups the request mentions, and more_tools to ask for the
     * rest. Unclear long requests get everything (being slow is better than failing).
     */
    fun select(specs: List<ToolSpec>, text: String?, recent: List<String> = emptyList(), smart: Boolean = true): List<ToolSpec> {
        if (!smart) return specs
        val groups = groupsFor(text, *recent.toTypedArray())
        val words = (text ?: "").split(Regex("\\s+")).count { it.isNotEmpty() }
        if (groups.isEmpty() && words > 12) return specs
        val names = HashSet(CORE)
        for (g in groups) names.addAll(GROUPS[g] ?: emptySet())
        val chosen = specs.filter { it.name in names }
        if (chosen.size >= specs.size - 2) return specs
        return chosen + MORE_TOOLS
    }

    /** more_tools was called: add the asked-for groups. Returns (new tool list, names added). */
    fun unlock(all: List<ToolSpec>, current: List<ToolSpec>, groupsText: String?): Pair<List<ToolSpec>, List<String>> {
        val asked = (groupsText ?: "").split(Regex("[,;/ ]+")).map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val have = current.map { it.name }.toSet()
        val extra = if ("all" in asked || asked.intersect(GROUPS.keys).isEmpty()) {
            all.filter { it.name !in have }
        } else {
            val names = asked.flatMap { GROUPS[it] ?: emptySet() }.toSet()
            all.filter { it.name in names && it.name !in have }
        }
        val base = current.filter { it.name != "more_tools" }
        val rest = base.size + extra.size < all.size
        return (base + extra + if (rest) listOf(MORE_TOOLS) else emptyList()) to extra.map { it.name }
    }
}
