package com.hfatech.artu.core

import java.io.File
import java.time.LocalDateTime

/** Tests for the text logic: JSON, languages, instant commands, routing, self-checks, the token meter. */
object TextSuites {
    private val NOW: LocalDateTime = LocalDateTime.of(2026, 12, 1, 9, 5)
    private fun hit(t: String) = Intents.match(t, null, NOW)

    val json = Suite("JSON", listOf(
        "round trip keeps order, unicode and numbers" to {
            val text = """{"b":1,"a":[true,false,null,2.5,"é\n\"x\""],"c":{"d":-3}}"""
            val v = Json.parse(text)
            Check.eq(Json.stringify(v), text, "stringify(parse(x)) == x")
            Check.eq((Json.asMap(v)!!["c"] as Map<*, *>)["d"], -3L, "integers are Long")
        },
        "escapes and \\u sequences" to {
            Check.eq(Json.parse("\"\\u00e9t\\u00e9 \\/ ok\""), "été / ok", "unicode escapes")
            Check.eq(Json.parseOrNull("{bad"), null, "bad JSON gives null")
            Check.eq(Json.stringify(mapOf("t" to "a\u0001b")), "{\"t\":\"a\\u0001b\"}", "control characters are escaped")
        },
    ))

    val lang = Suite("Language (EN/FR)", listOf(
        "detects French and English" to {
            for (t in listOf("ouvre WhatsApp s'il te plaît", "quelle heure est-il", "mets le volume à 30", "allume la lampe torche",
                "envoie un message à maman", "réveille-moi à 6 h")) Check.eq(Lang.detect(t), "fr", "fr: $t")
            for (t in listOf("open WhatsApp please", "what time is it", "turn on the flashlight", "send a message to mum", "call my brother")) {
                Check.eq(Lang.detect(t), "en", "en: $t")
            }
        },
        "reply language is only set when it is clear" to {
            Check.eq(Lang.replyLanguage("Peux-tu écrire une lettre pour mon propriétaire ?"), "French", "French request")
            Check.eq(Lang.replyLanguage("Can you write a letter to my landlord?"), "English", "English request")
            Check.eq(Lang.replyLanguage("WhatsApp"), null, "one word: unknown")
        },
        "spoken yes / no answers the confirm card (strict yes, easy no)" to {
            val yes = listOf("Yes.", "yes, go ahead", "Yes please", "Go ahead!", "I approve", "Oui", "Oui, vas-y !", "D'accord", "J'approuve")
            val no = listOf("No.", "No, don't delete it", "nope", "Don't", "Non merci", "Non, ne fais pas ça", "stop", "Cancel that", "wait")
            val unclear = listOf("okay", "ok", "yes no wait", "yes but only the first one", "what time is it", "maybe", "yesterday", "", "oui mais non")
            yes.forEach { Check.eq(Lang.approvalAnswer(it), true, "yes: $it") }
            no.forEach { Check.eq(Lang.approvalAnswer(it), false, "no: $it") }
            unclear.forEach { Check.eq(Lang.approvalAnswer(it), null, "unclear: $it") }
        },
        "Hey Artu is recognised, the rest of the sentence kept" to {
            Check.eq(Lang.stripWake("Hey Artu, open WhatsApp"), true to "open WhatsApp", "hey artu")
            Check.eq(Lang.stripWake("Arthur ouvre la caméra"), true to "ouvre la caméra", "arthur")
            Check.eq(Lang.stripWake("hey arto what time is it").first, true, "close sound after a greeting")
            Check.eq(Lang.stripWake("party tonight").first, false, "party is not arty")
            Check.eq(Lang.stripWake("open whatsapp").first, false, "no name")
        },
        "spoken prompt is one short sentence without paths" to {
            Check.eq(Lang.spokenPrompt("Move /storage/emulated/0/Download/x.pdf to Artu's trash?\n\nmore"),
                "Move x.pdf to Artu's trash? Say yes or no.", "EN prompt")
            Check.that(Lang.spokenPrompt("Supprimer ?", "fr").endsWith("Dites oui ou non."), "FR prompt")
        },
        "speakable removes links and markdown" to {
            Check.eq(Lang.speakable("**Done**: see https://x.com/a and /storage/emulated/0/Documents/Artu/a.docx"),
                "Done : see a link and a.docx", "cleaned")
        },
    ))

    val intents = Suite("Instant commands (EN/FR)", listOf(
        "time, date and help answer at once" to {
            Check.eq(hit("what time is it?")!!.say(emptyMap(), true), "It's 09:05.", "EN time")
            Check.eq(hit("Quelle heure est-il ?")!!.say(emptyMap(), true), "Il est 9 h 05.", "FR time")
            Check.eq(hit("what's the date today")!!.say(emptyMap(), true), "Today is Tuesday, 1 December 2026.", "EN date")
            Check.eq(hit("on est quel jour")!!.say(emptyMap(), true), "Nous sommes le mardi 1 décembre 2026.", "FR date")
            Check.eq(hit("que peux-tu faire")!!.lang, "fr", "FR help")
        },
        "open an app or a website" to {
            val h = hit("Open WhatsApp please")!!
            Check.eq(h.tool, "open_app", "tool")
            Check.eq(h.args["name"], "whatsapp", "name")
            Check.eq(h.say(mapOf("launched" to true, "app" to "WhatsApp"), true), "WhatsApp is open.", "EN reply")
            val f = hit("ouvre telegram")!!
            Check.eq(f.say(mapOf("launched" to true, "app" to "Telegram"), true), "Telegram est ouvert.", "FR reply")
            Check.eq(hit("open youtube")!!.tool, "open_url", "website")
            Check.eq(hit("open example.org")!!.args["url"], "https://example.org", "domain")
            Check.eq(hit("open report.pdf"), null, "a file goes to the brain")
            Check.eq(hit("open the file I downloaded"), null, "unclear goes to the brain")
            Check.eq(hit("start a virus scan"), null, "a task is not an app")
        },
        "combined or long requests go to the brain" to {
            Check.eq(hit("open WhatsApp and send hi to mum"), null, "combined EN")
            Check.eq(hit("ouvre la caméra et prends une photo"), null, "combined FR")
        },
        "volume, mute and brightness" to {
            Check.eq(hit("volume 30")!!.args["percent"], 30, "volume 30")
            Check.eq(hit("mets le volume à 150")!!.args["percent"], 100, "capped to 100")
            Check.eq(hit("louder")!!.args["action"], "volume_up", "louder")
            Check.eq(hit("moins fort")!!.args["action"], "volume_down", "moins fort")
            Check.eq(hit("coupe le son")!!.args["action"], "mute", "mute FR")
            Check.eq(hit("brightness 40%")!!.args["percent"], 40, "brightness")
            Check.eq(hit("luminosité à 70")!!.tool, "set_brightness", "luminosité")
        },
        "switches: Wi-Fi, Bluetooth, airplane, hotspot, torch (EN/FR)" to {
            Check.eq(hit("turn off bluetooth")!!.args, mapOf("kind" to "bluetooth", "state" to "off"), "bluetooth off")
            Check.eq(hit("wifi on")!!.args, mapOf("kind" to "wifi", "state" to "on"), "wifi on")
            Check.eq(hit("active le wi-fi")!!.args, mapOf("kind" to "wifi", "state" to "on"), "FR wifi")
            Check.eq(hit("mode avion"), null, "bare 'mode avion' needs a state (the brain decides)")
            Check.eq(hit("active le mode avion")!!.args, mapOf("kind" to "airplane", "state" to "on"), "active le mode avion")
            Check.eq(hit("turn on airplane mode")!!.args["kind"], "airplane", "airplane")
            Check.eq(hit("turn on the wifi hotspot")!!.args["kind"], "hotspot", "hotspot before wifi")
            Check.eq(hit("turn on the flashlight")!!.tool, "flashlight", "flashlight")
            Check.eq(hit("allume la lampe torche")!!.args, mapOf("state" to "on"), "lampe torche")
            Check.eq(hit("éteins la torche")!!.args, mapOf("state" to "off"), "torche off")
            Check.eq(hit("turn on the light"), null, "'the light' is not dark mode")
            Check.eq(hit("light mode")!!.args, mapOf("kind" to "dark_mode", "state" to "off"), "light mode")
            val r = hit("allume le bluetooth")!!
            Check.eq(r.say(mapOf("done" to true), true), "Le Bluetooth est activé.", "FR reply")
            Check.contains(hit("turn on wifi")!!.say(mapOf("done" to false, "panel" to true), true), "tap it", "panel opened")
            Check.contains(r.say(mapOf("needs_permission" to true, "permission" to "accessibility"), false), "accessibilité", "permission FR")
        },
        "do not disturb" to {
            Check.eq(hit("turn on do not disturb")!!.args, mapOf("state" to "on"), "dnd on")
            Check.eq(hit("turn off do not disturb")!!.args, mapOf("state" to "off"), "dnd off")
            Check.eq(hit("active le mode ne pas déranger")!!.tool, "do_not_disturb", "FR dnd")
        },
        "buttons, battery, screenshot" to {
            Check.eq(hit("lock the phone")!!.args, mapOf("button" to "lock"), "lock")
            Check.eq(hit("verrouille l'écran")!!.args, mapOf("button" to "lock"), "verrouille")
            Check.eq(hit("go home")!!.args, mapOf("button" to "home"), "home")
            Check.eq(hit("retour")!!.args, mapOf("button" to "back"), "back FR")
            Check.eq(hit("shut down")!!.args, mapOf("button" to "power_menu"), "power menu")
            val b = hit("batterie")!!
            Check.eq(b.say(mapOf("battery_percent" to 64, "plugged_in" to true), true), "La batterie est à 64 %, en charge.", "battery FR")
            Check.eq(hit("how much battery do i have")!!.tool, "device_info", "battery EN")
            Check.eq(hit("take a screenshot")!!.tool, "screenshot", "screenshot")
            Check.eq(hit("fais une capture d'écran")!!.tool, "screenshot", "capture FR")
        },
        "alarms and timers" to {
            Check.eq(hit("set an alarm for 7:30 am")!!.args, mapOf("hour" to 7, "minute" to 30), "alarm am")
            Check.eq(hit("wake me up at 6 pm")!!.args, mapOf("hour" to 18, "minute" to 0), "alarm pm")
            Check.eq(hit("mets une alarme à 6 h 45")!!.args, mapOf("hour" to 6, "minute" to 45), "alarme FR")
            Check.eq(hit("réveille-moi à 5h30")!!.args, mapOf("hour" to 5, "minute" to 30), "réveille-moi")
            Check.eq(hit("set a timer for 5 minutes")!!.args, mapOf("seconds" to 300), "timer EN")
            Check.eq(hit("minuteur de 10 minutes")!!.args, mapOf("seconds" to 600), "minuteur")
            Check.eq(hit("minuteur de 10 minutes")!!.say(mapOf("set" to true), true), "Minuteur réglé sur 10 minutes.", "minuteur reply")
            Check.eq(hit("timer 30 seconds")!!.args, mapOf("seconds" to 30), "seconds")
        },
        "calls (the call tool asks first)" to {
            Check.eq(hit("call mum")!!.args, mapOf("name" to "mum"), "call mum")
            Check.eq(hit("appelle maman")!!.lang, "fr", "appelle maman")
            Check.eq(hit("call 677 12 34 56")!!.args, mapOf("number" to "677123456"), "number")
            Check.eq(hit("call me later"), null, "not a call")
            Check.eq(hit("call mum on whatsapp"), null, "WhatsApp calls go to the brain")
            Check.eq(hit("appelle maman")!!.say(mapOf("done" to false, "reason" to "owner declined"), false), "D'accord, je n'appelle pas.", "declined FR")
        },
        "web searches and settings pages" to {
            Check.contains(hit("google weather in Douala")!!.args["url"].toString(), "q=weather+in+douala", "google")
            Check.contains(hit("cherche sur youtube Niska")!!.args["url"].toString(), "search_query=niska", "youtube FR")
            Check.eq(hit("open wifi settings")!!.args, mapOf("page" to "wifi"), "wifi settings")
            Check.eq(hit("ouvre les paramètres de batterie")!!.args, mapOf("page" to "battery"), "paramètres batterie")
            Check.eq(hit("open settings")!!.args, mapOf("page" to "main"), "settings")
            Check.eq(hit("open the unicorn settings"), null, "unknown page")
        },
        "teach a word" to {
            val h = hit("learn the word Niska")!!
            Check.eq(h.args["words"], "Niska", "keeps capitals")
        },
    ))

    val speed = Suite("Smart routing", listOf(
        "difficulty: easy, normal, hard" to {
            Check.eq(Speed.difficulty("open WhatsApp"), "easy", "easy")
            Check.eq(Speed.difficulty("ouvre la caméra"), "easy", "easy FR")
            Check.eq(Speed.difficulty("write a letter to my landlord asking to pay the rent late"), "hard", "writing is hard")
            Check.eq(Speed.difficulty("compare the prices of the iPhone 16 and the Samsung S25"), "hard", "research is hard")
            Check.eq(Speed.difficulty("open Telegram, search for One Piece then download the latest episode and then tell me"), "hard", "several steps")
            Check.eq(Speed.difficulty("rédige une lettre de motivation"), "hard", "FR writing")
        },
        "strength comes from the model" to {
            Check.eq(Speed.strength("claude", "claude-sonnet-5-5"), 3, "sonnet")
            Check.eq(Speed.strength("groq", "llama-3.1-8b-instant"), 1, "8b instant")
            Check.eq(Speed.strength("hfa", "main"), 2, "relay")
            Check.eq(Speed.strength("openai", "gpt-4o-mini"), 1, "mini")
        },
        "only the tools a request needs, plus more_tools" to {
            val specs = (Speed.CORE + Speed.GROUPS.values.flatten()).distinct().map { ToolSpec(it, it) }
            val picked = Speed.select(specs, "make this photo black and white").map { it.name }
            Check.that("image_edit" in picked && "more_tools" in picked && "excel" !in picked, "pictures group: $picked")
            val msg = Speed.select(specs, "envoie un message à maman sur WhatsApp").map { it.name }
            Check.that("send_message" in msg && "find_contact" in msg, "messages group")
            val (unlocked, added) = Speed.unlock(specs, Speed.select(specs, "hello"), "office")
            Check.that("excel" in added && unlocked.any { it.name == "excel" }, "unlock office")
            Check.eq(Speed.select(specs, "hello", smart = false).size, specs.size, "smart tools off = all")
        },
        "quick model for simple requests" to {
            Check.that(Speed.wantFast("open WhatsApp", true), "simple -> fast")
            Check.that(!Speed.wantFast("write an essay about Cameroon", true, "slow"), "writing stays on the main model")
            Check.that(!Speed.wantFast("open WhatsApp", false), "setting off")
        },
    ))

    val verify = Suite("Self-check", listOf(
        "outcome reads failures and refusals" to {
            Check.eq(Verify.outcome("copy_path", mapOf("copied" to false, "reason" to "x")), "failed", "flag false")
            Check.eq(Verify.outcome("x", mapOf("error" to "boom")), "failed", "error")
            Check.eq(Verify.outcome("delete_path", mapOf("deleted" to false, "reason" to "owner declined")), "declined", "declined")
            Check.eq(Verify.outcome("ask_user", mapOf("answered" to false)), "ok", "no answer is not a failure")
            Check.eq(Verify.outcome("open_app", mapOf("launched" to true)), "ok", "ok")
        },
        "recheck looks for itself" to {
            val d = Tmp.dir()
            val f = File(d, "a.txt").apply { writeText("x") }
            Check.contains(Verify.recheck("delete_path", mapOf("path" to f.path), mapOf("deleted" to true)), "still there", "file still there")
            Check.contains(Verify.recheck("write_file", emptyMap(), mapOf("path" to File(d, "missing.txt").path)), "not there", "missing output")
            Check.eq(Verify.recheck("write_file", emptyMap(), mapOf("path" to f.path)), "", "real output")
            Check.eq(Verify.produced("write_file", mapOf("path" to f.path)), f.path, "produced file is shown")
        },
        "audit stops a false 'done'" to {
            val failed = listOf(Step("send_message", emptyMap(), "failed", "no Send button"))
            Check.contains(Verify.audit("send hi to mum", true, failed), "did not work", "unfixed failure")
            val fixed = failed + Step("tap", emptyMap(), "ok", "")
            Check.eq(Verify.audit("send hi to mum", true, fixed), "", "fixed later")
            Check.contains(Verify.audit("delete the old photos", true, emptyList()), "no step was run", "action without steps")
            Check.eq(Verify.audit("what is the capital of Cameroon?", true, emptyList()), "", "a question needs no step")
            Check.eq(Verify.audit("delete it", false, emptyList()), "", "an honest failure needs no check")
            Check.that(Verify.isAction("envoie un message à Paul") && Verify.isAction("please call mum"), "FR/EN actions")
        },
    ))

    val usage = Suite("Token meter", listOf(
        "per request and per day, with the cache share" to {
            val f = File(Tmp.dir(), "usage.json")
            val u = Usage(f) { "2026-12-01" }
            val acc = Usage.Acc()
            u.add(acc, "hfa", 6000, 1100, 5000)
            u.add(acc, "groq", 900, 100)
            u.finishedRequest()
            Check.eq(acc.total, 8100, "request total")
            Check.eq(Usage.line(7100, 5000), "7.1k tokens (5.0k from cache)", "token line")
            Check.contains(u.todaySummary(), "Today: 1 request, 8.1k tokens", "summary EN")
            Check.contains(u.todaySummary("fr"), "Aujourd'hui : 1 demande", "summary FR")
            Check.contains(Usage(f) { "2026-12-01" }.todaySummary(), "hfa 7.1k", "saved and read back")
        },
    ))

    val misc = Suite("Settings, attachments, kernel", listOf(
        "brain order: your order, else main brain first" to {
            val s = Settings(File(Tmp.dir(), "s.json"))
            Check.eq(s.brainOrder().first(), "hfa", "default brain first")
            s.save("MAIN_BRAIN" to "groq")
            Check.eq(s.brainOrder().first(), "groq", "main brain")
            s.save("BRAIN_ORDER" to listOf("claude", "gemini"))
            Check.eq(s.brainOrder().take(3), listOf("claude", "gemini", "hfa"), "custom order")
            Check.throws<IllegalArgumentException>("unknown settings are refused") { s.save("NOPE" to 1) }
        },
        "attachments: the brain gets paths, the chat shows names" to {
            val f = File(Tmp.dir(), "holiday.jpg").apply { writeBytes(ByteArray(2048)) }
            val msg = "Make it square" + Attachments.note(listOf(f.path))
            Check.contains(msg, "(picture, 2 KB)", "note")
            Check.eq(Attachments.shown(msg), "Make it square\nAttached: holiday.jpg", "shown")
            Check.eq(Attachments.shown(Attachments.note(listOf(f.path)), "Pièces jointes"), "Pièces jointes: holiday.jpg", "no text")
            Check.eq(Attachments.tag("open the camera and take a photo please"), "“open the camera and take…” — ", "tag")
        },
        "arguments are repaired, unknown tools suggest names" to {
            val spec = ToolSpec("set_volume", "", mapOf("percent" to T.N, "state" to T.enum("on", "off")), listOf("percent"))
            Check.eq(Toolbox.repairArgs(spec, mapOf("percent" to "30%", "state" to "ON", "x" to 1)).first, mapOf("percent" to 30L, "state" to "on"), "repaired")
            Check.contains(Toolbox.repairArgs(spec, emptyMap<String, Any?>()).second, "missing required", "missing")
            val s = Settings(null)
            val box = Toolbox(s)
            box.add(spec) { a, _ -> mapOf("volume_set_to_about" to a["percent"]) }
            Check.contains(box.execute("set_volum", mapOf("percent" to 3), "phone", RequestContext()), "did_you_mean", "close name")
            Check.contains(box.execute("set_volume", "{\"percent\": \"40\"}", "phone", RequestContext()), "40", "JSON text args")
        },
        "approval mode 'all' asks before any change" to {
            val s = Settings(File(Tmp.dir(), "s.json"))
            s.save("APPROVAL_MODE" to "all")
            val box = Toolbox(s)
            box.add(ToolSpec("flashlight", "", mapOf("state" to T.S))) { _, _ -> mapOf("done" to true) }
            val asked = ArrayList<String>()
            val ctx = RequestContext(owner = object : Owner {
                override fun confirm(prompt: String, always: Boolean): Boolean {
                    asked.add(prompt)
                    return false
                }
                override fun ask(question: String, options: List<String>?): String? = null
            })
            Check.contains(box.execute("flashlight", mapOf("state" to "on"), "phone", ctx), "owner declined", "declined")
            Check.eq(asked.size, 1, "asked once")
        },
        "a missing permission becomes a plain sentence" to {
            val box = Toolbox(Settings(null))
            box.add(ToolSpec("read_screen", "")) { _, _ -> throw NeedsAccess("accessibility", "turn on the service") }
            val out = Json.obj(box.execute("read_screen", emptyMap<String, Any?>(), "phone", RequestContext()))!!
            Check.eq(out["permission"], "accessibility", "permission key")
            Check.contains(AccessNames.sentence("accessibility", "fr"), "Réglages → Autorisations", "FR sentence")
        },
    ))

    val all = listOf(json, lang, intents, speed, verify, usage, misc)
}
