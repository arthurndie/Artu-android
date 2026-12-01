@file:Suppress("ktlint:standard:max-line-length") // long prompt texts, patterns and signed test data

package com.hfatech.artu.core

import java.net.URLEncoder
import java.time.LocalDateTime

/**
 * Instant commands (port of intents.py, adapted to the phone): simple, unmistakable requests that Artu carries out at
 * once, without waiting for an AI brain. English and French. "open WhatsApp", "volume 30", "turn off bluetooth",
 * "allume la lampe torche", "quelle heure est-il", "appelle maman", "minuteur de 5 minutes"…
 * Anything longer, combined ("open WhatsApp and write…") or unclear returns null and goes to the brain.
 */
object Intents {
    class Hit(
        val key: String,
        val tool: String?,
        val args: Map<String, Any?>,
        val check: (Map<String, Any?>) -> Boolean,
        val say: (Map<String, Any?>, Boolean) -> String,
        val fallback: Boolean = false,
        val times: Int = 1,
        val lang: String,
    )

    private val POLITE_START = Regex(
        "^(?:please|can you|could you|would you|will you|i want you to|i would like you to|i'd like you to|go ahead and|" +
            "s'il te plait|s'il vous plait|stp|svp|peux-tu|peux tu|tu peux|pourrais-tu|pourrais tu|est-ce que tu peux|" +
            "veux-tu|veux tu|je veux que tu|j'aimerais que tu)[ ,]+")
    private val POLITE_END = Regex(
        "[ ,]+(?:please|for me|now|right now|thanks|thank you|s'il te plait|s'il vous plait|stp|svp|pour moi|maintenant|" +
            "tout de suite|merci)$")
    private val COMBINED = Regex("[,;]| and | then | et | puis | ensuite | after that | apres ")

    val WEBSITES = mapOf(
        "youtube" to "https://www.youtube.com", "google" to "https://www.google.com", "gmail" to "https://mail.google.com",
        "facebook" to "https://www.facebook.com", "instagram" to "https://www.instagram.com", "twitter" to "https://x.com",
        "github" to "https://github.com", "wikipedia" to "https://www.wikipedia.org", "linkedin" to "https://www.linkedin.com",
        "chatgpt" to "https://chatgpt.com", "google translate" to "https://translate.google.com",
    )
    private val DOMAIN = Regex("^[a-z0-9-]+(\\.[a-z0-9-]+)*\\.(com|org|net|io|fr|cm|co|edu|gov|ai|app|dev|tv|me|info|uk|de)(/\\S*)?$")
    private val FILE_NAME = Regex("\\.(docx?|xlsx?|pptx?|pdf|txt|csv|rtf|odt|ods|odp|md|json|html?|jpe?g|png|gif|webp|bmp|heic|" +
        "mp3|wav|m4a|flac|ogg|mp4|mkv|avi|mov|webm|zip|rar|7z|apk|iso)$")
    private val NOT_AN_APP = Regex("\\b(file|folder|document|dossier|fichier|photo|picture|image|video|song|chanson|last|latest|recent|" +
        "dernier|derniere|new|nouveau|nouvelle|it|this|that|these|ca|cela|ceci|something|quelque|" +
        "in|dans|with|avec|from|depuis|on|sur|for|pour|to|about|called|named|tab|onglet|link|lien|website|" +
        "site|page|settings|parametres|my|mon|ma|mes)\\b")
    private val ARTICLES = Regex("^(?:the app|the application|l'application|l'appli|the|le|la|les|l')\\s*")

    private val ON = setOf("on", "enable", "activate", "active", "allume", "rallume", "start", "demarre", "mets", "connect", "connecte")
    private val OFF = setOf("off", "disable", "deactivate", "desactive", "eteins", "coupe", "stop", "arrete", "kill", "cut",
        "disconnect", "deconnecte")
    private val FILLER = setOf("the", "le", "la", "l", "my", "mon", "ma", "turn", "switch", "set", "put", "to", "a", "en", "mode",
        "please", "du", "de", "mettre", "sur", "back", "les")

    private class Device(val names: List<String>, val tool: String, val args: (String) -> Map<String, Any?>, val en: String, val fr: String)

    private fun radio(kind: String) = { s: String -> mapOf<String, Any?>("kind" to kind, "state" to s) }
    private val DEVICES = listOf(
        Device(listOf("hotspot", "wifi", "wi-fi", "mobile", "personal"), "set_radio", radio("hotspot"), "The hotspot", "Le point d'accès"),
        Device(listOf("wifi"), "set_radio", radio("wifi"), "Wi-Fi", "Le Wi-Fi"),
        Device(listOf("wi-fi"), "set_radio", radio("wifi"), "Wi-Fi", "Le Wi-Fi"),
        Device(listOf("bluetooth"), "set_radio", radio("bluetooth"), "Bluetooth", "Le Bluetooth"),
        Device(listOf("airplane"), "set_radio", radio("airplane"), "Airplane mode", "Le mode avion"),
        Device(listOf("flight"), "set_radio", radio("airplane"), "Airplane mode", "Le mode avion"),
        Device(listOf("avion"), "set_radio", radio("airplane"), "Airplane mode", "Le mode avion"),
        Device(listOf("location", "gps"), "set_radio", radio("location"), "Location", "La localisation"),
        Device(listOf("gps"), "set_radio", radio("location"), "Location", "La localisation"),
        Device(listOf("localisation", "gps"), "set_radio", radio("location"), "Location", "La localisation"),
        Device(listOf("data", "mobile", "cellular"), "set_radio", radio("mobile_data"), "Mobile data", "Les données mobiles"),
        Device(listOf("donnees", "mobiles", "mobile"), "set_radio", radio("mobile_data"), "Mobile data", "Les données mobiles"),
        Device(listOf("nfc"), "set_radio", radio("nfc"), "NFC", "Le NFC"),
        Device(listOf("flashlight"), "flashlight", { s -> mapOf("state" to s) }, "The flashlight", "La lampe torche"),
        Device(listOf("torch"), "flashlight", { s -> mapOf("state" to s) }, "The flashlight", "La lampe torche"),
        Device(listOf("lampe", "torche"), "flashlight", { s -> mapOf("state" to s) }, "The flashlight", "La lampe torche"),
        Device(listOf("torche"), "flashlight", { s -> mapOf("state" to s) }, "The flashlight", "La lampe torche"),
        Device(listOf("dark"), "set_radio", radio("dark_mode"), "Dark mode", "Le mode sombre"),
        Device(listOf("sombre"), "set_radio", radio("dark_mode"), "Dark mode", "Le mode sombre"),
    )
    val SETTINGS_PAGES = setOf("wifi", "bluetooth", "display", "sound", "battery", "storage", "apps", "location", "accessibility",
        "notifications", "security", "date", "language", "network", "data", "nfc", "developer", "about", "hotspot", "airplane",
        "dnd", "default apps", "assistant")
    private val FR_SETTINGS = mapOf("affichage" to "display", "son" to "sound", "batterie" to "battery", "stockage" to "storage",
        "applications" to "apps", "applis" to "apps", "accessibilite" to "accessibility", "ecran" to "display",
        "localisation" to "location", "securite" to "security", "langue" to "language", "reseau" to "network",
        "donnees" to "data", "date et heure" to "date", "a propos" to "about", "wi-fi" to "wifi", "ne pas deranger" to "dnd",
        "point d'acces" to "hotspot", "mode avion" to "airplane")
    private val EN_DAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
    private val EN_MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September",
        "October", "November", "December")
    private val FR_DAYS = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")
    private val FR_MONTHS = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre",
        "novembre", "décembre")
    val HELP = mapOf(
        "en" to "I can open apps, send messages and make calls (I always ask first), set alarms, timers and reminders, switch " +
            "the torch, Wi-Fi and Bluetooth, change the volume, find, tidy and edit your files, write Word, Excel and " +
            "PowerPoint files, edit photos and videos, read your notifications and search the web. Just tell me what you need.",
        "fr" to "Je peux ouvrir des applis, envoyer des messages et passer des appels (je demande toujours avant), régler des " +
            "alarmes, minuteurs et rappels, allumer la lampe, le Wi-Fi ou le Bluetooth, changer le volume, trouver, ranger " +
            "et modifier vos fichiers, écrire des documents Word, Excel et PowerPoint, retoucher photos et vidéos, lire vos " +
            "notifications et chercher sur le web. Dites-moi simplement ce qu'il vous faut.",
    )

    /** -> (low, p): lower-case text with and without accents (same length), politeness removed. */
    fun clean(text: String): Pair<String, String> {
        var low = text.replace('’', '\'').lowercase().replace(Regex("\\s+"), " ").trim().trimEnd('.', '!', '?', '…', ' ').trim()
        while (true) {
            val p = Lang.stripAccents(low)
            if (p.length != low.length) return low to p // unusual characters: keep it simple
            val s = POLITE_START.find(p)
            if (s != null && s.range.first == 0) {
                low = low.substring(s.range.last + 1).trim()
                continue
            }
            val e = POLITE_END.find(p)
            if (e != null) {
                low = low.substring(0, e.range.first).trim()
                continue
            }
            return low to p
        }
    }

    private fun okFail(enOk: String, enFail: String, frOk: String, frFail: String, lang: String): (Map<String, Any?>, Boolean) -> String =
        { r, ok -> denied(r, lang) ?: if (lang == "fr") (if (ok) frOk else frFail) else (if (ok) enOk else enFail) }

    /** When a tool could not run because a permission is missing, say which one (in the request's language). */
    private fun denied(r: Map<String, Any?>, lang: String): String? =
        if (r["needs_permission"] == true) AccessNames.sentence(r["permission"]?.toString(), lang) else null

    private fun make(key: String, tool: String, args: Map<String, Any?>, check: (Map<String, Any?>) -> Boolean,
        say: (Map<String, Any?>, Boolean) -> String, lang: String, fallback: Boolean = false) =
        Hit(key, tool, args, check, say, fallback, 1, lang)

    private fun local(key: String, sentence: String, lang: String) = Hit(key, null, emptyMap(), { true }, { _, _ -> sentence }, false, 1, lang)

    private fun toggle(p: String, lang: String): Hit? {
        val tokens = Regex("[a-z0-9-]+").findAll(p).map { it.value }.toList()
        if (tokens.isEmpty() || tokens.size > 7) return null
        if (("light" in tokens || "clair" in tokens) && ("mode" in tokens || "theme" in tokens)) { // "light mode" = dark mode off
            val rest = tokens.toSet() - setOf("light", "clair") - FILLER - ON
            if (rest.isEmpty()) {
                return make("toggle", "set_radio", mapOf("kind" to "dark_mode", "state" to "off"), { r -> truthy(r["done"]) || truthy(r["panel"]) },
                    radioSay("Light mode", "Le mode clair", "on", lang), lang)
            }
        }
        for (d in DEVICES) {
            if (d.names[0] !in tokens) continue
            val rest = tokens.filter { it !in d.names && it !in FILLER }
            val states = rest.filter { it in ON || it in OFF }.map { if (it in ON) "on" else "off" }
            val other = rest.filter { it !in ON && it !in OFF }
            if (other.isNotEmpty()) return null
            val st = when {
                states.isEmpty() && d.args("on")["kind"] == "dark_mode" -> "on" // "dark mode" alone means: turn it on
                states.isEmpty() -> return null
                "off" in states -> "off"
                else -> "on"
            }
            return make("toggle", d.tool, d.args(st), { r -> truthy(r["done"]) || truthy(r["panel"]) }, radioSay(d.en, d.fr, st, lang), lang,
                fallback = false)
        }
        return null
    }

    private fun radioSay(en: String, fr: String, state: String, lang: String): (Map<String, Any?>, Boolean) -> String = { r, ok ->
        denied(r, lang) ?: when {
            ok && r["panel"] == true -> if (lang == "fr") {
                "Android ne laisse pas les applis changer ce réglage seules : j'ai ouvert l'interrupteur, touchez-le."
            } else {
                "Android doesn't let apps flip this one by themselves: I opened the switch for you, just tap it."
            }
            ok -> {
                val frState = (if (state == "on") "activé" else "désactivé") + when {
                    fr.startsWith("La ") -> "e"
                    fr.startsWith("Les ") -> "es"
                    else -> ""
                }
                if (lang == "fr") "$fr ${if (fr.startsWith("Les ")) "sont" else "est"} $frState." else "$en is $state."
            }
            else -> if (lang == "fr") "Je n'ai pas pu changer ${fr.replaceFirstChar { it.lowercase() }}."
            else "I could not turn ${en.replaceFirstChar { it.lowercase() }} $state."
        }
    }

    private fun battery(lang: String) = make("battery", "device_info", mapOf("what" to "battery"), { r -> "error" !in r }, { r, _ ->
        val pct = r["battery_percent"]
        if (pct != null) {
            val plugged = r["plugged_in"] == true
            if (lang == "fr") "La batterie est à $pct %" + (if (plugged) ", en charge." else ".")
            else "The battery is at $pct%" + (if (plugged) " and charging." else ".")
        } else {
            if (lang == "fr") "Je n'arrive pas à lire la batterie." else "I can't read the battery level."
        }
    }, lang)

    private fun hourMinute(h: Int, m: Int, ampm: String?): Pair<Int, Int>? {
        var hour = h
        val ap = ampm?.replace(".", "")
        if (ap == "pm" && hour < 12) hour += 12
        if (ap == "am" && hour == 12) hour = 0
        if (hour !in 0..23 || m !in 0..59) return null
        return hour to m
    }

    /** Return an instant command for a simple, unmistakable request, or null. */
    fun match(text: String, lastApp: String? = null, now: LocalDateTime = LocalDateTime.now()): Hit? {
        val (low, p) = clean(text)
        if (p.isEmpty() || p.length > 80 || COMBINED.containsMatchIn(" $p ")) return null
        val lang = Lang.detect(text)
        fun full(rx: String) = Regex(rx).matchEntire(p)

        // ---- answered directly ----
        if (full("(what time is it|what's the time|what is the time|tell me the time|the time)") != null) {
            return local("time", String.format("It's %02d:%02d.", now.hour, now.minute), "en")
        }
        if (full("(quelle heure est[- ]il|il est quelle heure|quelle heure il est|donne[- ]moi l'heure|l'heure)") != null) {
            return local("time", String.format("Il est %d h %02d.", now.hour, now.minute), "fr")
        }
        if (full("(what's the date( today)?|what is the date( today)?|what day is it( today)?|today's date|what's today's date|what is today's date)") != null) {
            return local("date", "Today is ${EN_DAYS[now.dayOfWeek.value - 1]}, ${now.dayOfMonth} ${EN_MONTHS[now.monthValue - 1]} ${now.year}.", "en")
        }
        if (full("(quelle est la date( d'aujourd'hui)?|on est quel jour|quel jour sommes[- ]nous|quel jour on est|c'est quel jour( aujourd'hui)?|quelle date sommes[- ]nous)") != null) {
            return local("date", "Nous sommes le ${FR_DAYS[now.dayOfWeek.value - 1]} ${now.dayOfMonth} ${FR_MONTHS[now.monthValue - 1]} ${now.year}.", "fr")
        }
        if (full("(help|what can you do|what do you do|what are you able to do)") != null) return local("help", HELP["en"]!!, "en")
        if (full("(aide|aide[- ]moi|que peux[- ]tu faire|qu'est[- ]ce que tu (peux|sais) faire|tu sais faire quoi)") != null) {
            return local("help", HELP["fr"]!!, "fr")
        }
        if (full("(repeat|repeat that|say that again|say it again|what did you say|pardon|repete|redis|tu peux repeter|qu'est[- ]ce que tu as dit)") != null) {
            return Hit("repeat", null, emptyMap(), { true }, { _, _ -> "" }, false, 1, lang)
        }

        // ---- teach the speech recognition a word ----
        Regex("(?:learn|remember|add|memorize|memorise) (?:the |this )?(?:word|name|spelling)s? [\"“']?([^\"”']{2,40}?)[\"”']?" +
            "(?: to (?:my|your) (?:words|vocabulary))?|(?:apprends|retiens|ajoute|memorise) (?:le |ce )?(?:mot|nom) [\"“']?([^\"”']{2,40}?)[\"”']?")
            .matchEntire(low)?.let { m ->
                val w = (m.groupValues[1].ifEmpty { m.groupValues[2] }).trim()
                val orig = Regex(Regex.escape(w), RegexOption.IGNORE_CASE).find(text)?.value ?: w
                return make("learn", "learn_words", mapOf("words" to orig), { r -> "learned" in r },
                    okFail("Got it, I'll listen for “$orig”.", "I could not save that word.",
                        "C'est noté, je reconnaîtrai « $orig ».", "Je n'ai pas pu enregistrer ce mot.", lang), lang)
            }

        // ---- do not disturb ----
        full("(?:(turn|switch|put|mets|active|desactive|allume|coupe|enable|disable)(?: on| off)? )?(?:le |the )?(?:mode )?(do not disturb|dnd|ne pas deranger|silent mode|mode silencieux|silencieux)(?: mode)?(?: (on|off))?")
            ?.let { m ->
                val verb = m.groupValues[1]
                val tail = m.groupValues[3]
                val off = tail == "off" || verb in setOf("desactive", "coupe", "disable") || Regex("\\boff\\b").containsMatchIn(p)
                val st = if (off) "off" else "on"
                return make("dnd", "do_not_disturb", mapOf("state" to st), { r -> truthy(r["done"]) },
                    okFail(if (st == "on") "Do not disturb is on." else "Do not disturb is off.", "I could not change Do not disturb.",
                        if (st == "on") "Le mode Ne pas déranger est activé." else "Le mode Ne pas déranger est désactivé.",
                        "Je n'ai pas pu changer le mode Ne pas déranger.", lang), lang)
            }

        // ---- switches: Wi-Fi, Bluetooth, airplane mode, location, hotspot, torch, dark mode ----
        toggle(p, lang)?.let { return it }

        // ---- volume and brightness ----
        full("(?:set |put |mets |regle |change )?(?:the |le )?(?:volume|son)(?: (?:to|at|a|sur))? (\\d{1,3})(?: ?%| percent| pour cent)?")?.let { m ->
            val n = m.groupValues[1].toInt().coerceIn(0, 100)
            return make("volume", "set_volume", mapOf("percent" to n), { r -> "volume_set_to_about" in r },
                okFail("Volume is at about $n%.", "I could not change the volume.", "Le volume est à environ $n %.",
                    "Je n'ai pas pu changer le volume.", lang), lang)
        }
        if (full("(volume up|turn (it |the volume )?up|louder|increase the volume|raise the volume|monte le (son|volume)|augmente le (son|volume)|plus fort)") != null) {
            return make("volume", "media_control", mapOf("action" to "volume_up"), { r -> "pressed" in r },
                okFail("Louder.", "I could not change the volume.", "Plus fort.", "Je n'ai pas pu changer le volume.", lang), lang)
        }
        if (full("(volume down|turn (it |the volume )?down|quieter|lower the volume|decrease the volume|baisse le (son|volume)|diminue le (son|volume)|moins fort)") != null) {
            return make("volume", "media_control", mapOf("action" to "volume_down"), { r -> "pressed" in r },
                okFail("Quieter.", "I could not change the volume.", "Moins fort.", "Je n'ai pas pu changer le volume.", lang), lang)
        }
        if (full("(mute|unmute|mute (the )?(sound|volume|phone)|unmute (the )?(sound|volume|phone)|coupe le son|remets le son|muet)") != null) {
            return make("volume", "media_control", mapOf("action" to "mute"), { r -> "pressed" in r },
                okFail("Done.", "I could not do that.", "C'est fait.", "Je n'ai pas pu le faire.", lang), lang)
        }
        full("(?:set |put |mets |regle |change )?(?:the |la )?(?:screen )?(?:brightness|luminosite)(?: (?:to|at|a|sur))? (\\d{1,3})(?: ?%| percent| pour cent)?")?.let { m ->
            val n = m.groupValues[1].toInt().coerceIn(0, 100)
            return make("brightness", "set_brightness", mapOf("percent" to n), { r -> r["brightness_now"] != null },
                okFail("Brightness is at $n%.", "I could not change the brightness.", "La luminosité est à $n %.",
                    "Je n'ai pas pu changer la luminosité.", lang), lang)
        }

        // ---- music and video ----
        val media = listOf(
            "(pause|pause (the )?(music|song|video)|play|play (the )?music|resume|resume (the )?(music|song|video)|mets (en )?pause|mets (la )?pause|lecture|reprends|reprends la (musique|lecture))" to "play_pause",
            "(next|skip|next (song|track|one)|skip (this|the) (song|track)|suivant|suivante|(chanson|musique|piste) suivante|titre suivant)" to "next",
            "(previous|previous (song|track|one)|go back a song|precedent|precedente|(chanson|musique|piste) precedente|titre precedent)" to "previous",
            "(stop (the )?(music|song|video)|arrete la (musique|video|chanson))" to "stop",
        )
        for ((rx, action) in media) {
            if (full(rx) != null) {
                return make("media", "media_control", mapOf("action" to action), { r -> "pressed" in r },
                    okFail("Done.", "I could not do that.", "C'est fait.", "Je n'ai pas pu le faire.", lang), lang)
            }
        }

        // ---- buttons: lock, home, back, recent apps, notifications, power menu ----
        val buttons = listOf(
            Triple("(lock|lock (the |my )?(phone|screen)|verrouille|verrouille (le |l'|mon )?(telephone|ecran|portable)|(go to )?sleep|mets en veille)", "lock",
                listOf("Locked.", "Verrouillé.")),
            Triple("(go home|home|home screen|go to the home screen|accueil|ecran d'accueil|retour a l'accueil|va a l'accueil)", "home",
                listOf("Here is the home screen.", "Voici l'écran d'accueil.")),
            Triple("(go back|back|retour|reviens|reviens en arriere)", "back", listOf("Back.", "Retour.")),
            Triple("(recent apps|recents|show (my )?recent apps|applications recentes|applis recentes)", "recents",
                listOf("Here are your recent apps.", "Voici vos applis récentes.")),
            Triple("(show (my )?notifications|open (the )?notifications|notifications|affiche (les |mes )?notifications)", "notifications",
                listOf("Here are your notifications.", "Voici vos notifications.")),
            Triple("(shut ?down|turn off (the |my )?phone|restart|reboot|restart (the |my )?phone|eteins (le |mon )?(telephone|portable)|redemarre|redemarre (le |mon )?(telephone|portable))", "power_menu",
                listOf("Android doesn't let apps turn the phone off, so I opened the power menu for you.",
                    "Android ne laisse pas les applis éteindre le téléphone : j'ai ouvert le menu d'alimentation.")),
        )
        for ((rx, button, says) in buttons) {
            if (full(rx) != null) {
                return make("button", "press_button", mapOf("button" to button), { r -> "pressed" in r },
                    okFail(says[0], "I could not do that.", says[1], "Je n'ai pas pu le faire.", lang), lang)
            }
        }

        // ---- quick information and actions ----
        if (full("(battery|battery level|(how much|what's the|what is the|check( the)?) battery( level| left| is left| percentage| do i have)?|how much battery (do i have|is left)( left)?|batterie|niveau de (la )?batterie|combien de batterie( il reste| reste[- ]t[- ]il| j'ai)?|il reste combien de batterie)") != null) {
            return battery(lang)
        }
        if (full("((take|grab|capture|make) a screenshot|screenshot|screen shot|capture d'ecran|(fais|prends) une capture( d'ecran)?)") != null) {
            return make("screenshot", "screenshot", emptyMap(), { r -> truthy(r["taken"]) || truthy(r["saved"]) },
                okFail("Screenshot taken: it is in your Screenshots folder.", "I could not take the screenshot.",
                    "Capture faite : elle est dans le dossier Captures d'écran.", "Je n'ai pas pu faire la capture.", lang), lang)
        }

        // ---- alarms and timers ----
        val alarmEn = Regex("(?:set (?:an |the |my )?alarm|wake me up|wake me)(?: for| at)? (\\d{1,2})(?:[:h.](\\d{2}))? ?(am|pm|a\\.m\\.|p\\.m\\.)?(?: tomorrow)?")
        val alarmFr = Regex("(?:(?:mets|regle|programme|mettre) )?(?:une |un |l'|mon )?(?:alarme|reveil) (?:a|pour) (\\d{1,2}) ?(?:h|heures?|:)? ?(\\d{2})?(?: demain)?|" +
            "reveille[- ]moi (?:a|demain a) (\\d{1,2}) ?(?:h|heures?|:)? ?(\\d{2})?")
        (alarmEn.matchEntire(p))?.let { m ->
            val hm = hourMinute(m.groupValues[1].toInt(), m.groupValues[2].ifEmpty { "0" }.toInt(), m.groupValues[3].ifEmpty { null })
                ?: return null
            return alarm(hm, "en")
        }
        (alarmFr.matchEntire(p))?.let { m ->
            val h = m.groupValues[1].ifEmpty { m.groupValues[3] }
            val mm = m.groupValues[2].ifEmpty { m.groupValues[4] }.ifEmpty { "0" }
            val hm = hourMinute(h.toInt(), mm.toInt(), null) ?: return null
            return alarm(hm, "fr")
        }
        val timer = Regex("(?:set (?:a |the )?timer (?:for )?|start a timer (?:for )?|timer (?:for )?|(?:mets |lance |regle |programme )?(?:un )?minuteur (?:de |pour )?)" +
            "(\\d{1,3}) ?(seconds?|secs?|secondes?|minutes?|mins?|min|hours?|hrs?|heures?|h)")
        timer.matchEntire(p)?.let { m ->
            val n = m.groupValues[1].toInt()
            val unit = m.groupValues[2]
            val secs = when {
                unit.startsWith("s") -> n
                unit.startsWith("h") -> n * 3600
                else -> n * 60
            }
            if (secs <= 0 || secs > 24 * 3600) return null
            val tl = if (p.contains("minuteur")) "fr" else lang
            val spoken = when {
                unit.startsWith("s") -> if (tl == "fr") "$n seconde${if (n > 1) "s" else ""}" else "$n second${if (n > 1) "s" else ""}"
                unit.startsWith("h") -> if (tl == "fr") "$n heure${if (n > 1) "s" else ""}" else "$n hour${if (n > 1) "s" else ""}"
                else -> "$n minute${if (n > 1) "s" else ""}"
            }
            return make("timer", "set_timer", mapOf("seconds" to secs), { r -> truthy(r["set"]) },
                okFail("Timer set for $spoken.", "I could not set the timer.", "Minuteur réglé sur $spoken.",
                    "Je n'ai pas pu régler le minuteur.", tl), tl, fallback = true)
        }

        // ---- calls (the call tool always asks first) ----
        Regex("(?:call|phone|ring|dial) (.+)|(?:appelle|appeler|telephone a|compose le|compose) (.+)").matchEntire(p)?.let { m ->
            val grp = if (m.groups[1] != null) 1 else 2
            val range = m.groups[grp]!!.range
            val who = ARTICLES.replace(low.substring(range.first, range.last + 1), "").trim()
            val plainWho = Lang.stripAccents(who)
            if (who.isEmpty() || plainWho in setOf("me", "moi", "it", "this", "that", "back", "him", "her", "them") ||
                plainWho.split(" ").size > 4 || Regex("\\b(later|tomorrow|demain|plus tard|when|quand|on whatsapp|sur whatsapp|whatsapp|telegram)\\b").containsMatchIn(plainWho)
            ) {
                return null
            }
            val cl = if (grp == 2) "fr" else lang
            val isNumber = Regex("[+\\d][\\d ]{5,}").matches(who)
            return make("call", "call_contact", if (isNumber) mapOf("number" to who.replace(" ", "")) else mapOf("name" to who),
                { r -> truthy(r["calling"]) || truthy(r["dialing"]) },
                { r, ok ->
                    denied(r, cl) ?: when {
                        "declined" in (r["reason"]?.toString() ?: "") -> if (cl == "fr") "D'accord, je n'appelle pas." else "OK, I won't call."
                        ok -> if (cl == "fr") "J'appelle ${r["who"] ?: who}." else "Calling ${r["who"] ?: who}."
                        else -> if (cl == "fr") "Je n'ai pas pu appeler $who." else "I could not call $who."
                    }
                }, cl, fallback = true)
        }

        // ---- web searches ----
        Regex("(?:google|search google for|search on google for|look up on google|cherche sur google|recherche sur google|google[- ]moi) (.+)").matchEntire(p)?.let { m ->
            val r = m.groups[1]!!.range
            val q = low.substring(r.first, r.last + 1)
            return make("search", "open_url", mapOf("url" to "https://www.google.com/search?q=" + URLEncoder.encode(q, "UTF-8")),
                { x -> truthy(x["opened"]) }, okFail("Here are the Google results for $q.", "I could not open the browser.",
                    "Voici les résultats Google pour $q.", "Je n'ai pas pu ouvrir le navigateur.", lang), lang)
        }
        Regex("(?:search youtube for|search on youtube for|cherche sur youtube|recherche sur youtube) (.+)").matchEntire(p)?.let { m ->
            val r = m.groups[1]!!.range
            val q = low.substring(r.first, r.last + 1)
            return make("search", "open_url", mapOf("url" to "https://www.youtube.com/results?search_query=" + URLEncoder.encode(q, "UTF-8")),
                { x -> truthy(x["opened"]) }, okFail("Here is YouTube for $q.", "I could not open the browser.",
                    "Voici YouTube pour $q.", "Je n'ai pas pu ouvrir le navigateur.", lang), lang)
        }

        // ---- settings pages ----
        full("(?:open|show|ouvre|affiche) (?:the |les |le |la )?(?:(.+) )?(?:settings|parametres|reglages)(?: (?:de |du |des |d'|for )?(.+))?")?.let { m ->
            val page0 = m.groupValues[1].ifEmpty { m.groupValues[2] }.trim().removePrefix("la ").removePrefix("le ").removePrefix("l'")
            if (page0.isEmpty() || page0 in setOf("phone", "telephone", "android", "system", "systeme")) {
                return make("settings", "open_settings", mapOf("page" to "main"), { r -> truthy(r["opened"]) },
                    okFail("Settings are open.", "I could not open Settings.", "Les paramètres sont ouverts.",
                        "Je n'ai pas pu ouvrir les paramètres.", lang), lang, fallback = true)
            }
            val page = FR_SETTINGS[page0] ?: page0.replace("wi-fi", "wifi")
            if (page !in SETTINGS_PAGES) return null
            return make("settings", "open_settings", mapOf("page" to page), { r -> truthy(r["opened"]) },
                okFail("The $page settings are open.", "I could not open the $page settings.", "La page des paramètres est ouverte.",
                    "Je n'ai pas pu ouvrir cette page.", lang), lang, fallback = true)
        }

        // ---- open an app or a website ----
        full("(?:open|launch|start|ouvre|lance|demarre|ouvrir|lancer) (.+)")?.let { m ->
            val r = m.groups[1]!!.range
            val name = ARTICLES.replace(low.substring(r.first, r.last + 1), "").trim()
            val plainName = Lang.stripAccents(name)
            if (name.isEmpty() || Regex("^(a|an|un|une|some|du|des) ").containsMatchIn(plainName)) return null
            if (FILE_NAME.containsMatchIn(plainName)) return null // a file, not an app: the brain finds it
            if (plainName in WEBSITES || DOMAIN.matches(plainName)) {
                val url = WEBSITES[plainName] ?: "https://$plainName"
                return make("open", "open_url", mapOf("url" to url), { x -> truthy(x["opened"]) },
                    okFail("${name.cap()} is open.", "I could not open $name.", "${name.cap()} est ouvert.", "Je n'ai pas pu ouvrir $name.", lang),
                    lang, fallback = true)
            }
            if (plainName.split(" ").size > 3 || NOT_AN_APP.containsMatchIn(plainName) || !Regex("[\\p{L}\\p{N}_ .+\\-]{1,40}").matches(name)) return null
            return make("open", "open_app", mapOf("name" to name), { x -> truthy(x["launched"]) },
                { x, ok ->
                    denied(x, lang) ?: run {
                        val label = x["app"]?.toString() ?: name.cap()
                        if (lang == "fr") (if (ok) "$label est ouvert." else "Je n'ai pas trouvé l'appli $name.")
                        else (if (ok) "$label is open." else "I could not find an app called $name.")
                    }
                }, lang, fallback = true)
        }
        return null
    }

    private fun alarm(hm: Pair<Int, Int>, lang: String): Hit {
        val t = if (lang == "fr") String.format("%d h %02d", hm.first, hm.second) else String.format("%02d:%02d", hm.first, hm.second)
        return make("alarm", "set_alarm", mapOf("hour" to hm.first, "minute" to hm.second), { r -> truthy(r["set"]) },
            okFail("Alarm set for $t.", "I could not set the alarm.", "Alarme réglée pour $t.", "Je n'ai pas pu régler l'alarme.", lang),
            lang, fallback = true)
    }

    private fun String.cap() = replaceFirstChar { it.uppercase() }
}
