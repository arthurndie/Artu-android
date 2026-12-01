package com.hfatech.artu.core

import java.text.Normalizer

/**
 * English or French? (port of intents.detect_lang / reply_language from the desktop app)
 * Also the voice helpers: spoken yes/no answers, "Hey Artu" detection, text cleaned for speaking.
 */
object Lang {
    val FR_WORDS = setOf(
        "le", "la", "les", "un", "une", "des", "du", "est", "et", "je", "tu", "il", "vous", "nous", "pas", "pour", "dans",
        "sur", "avec", "que", "qui", "mon", "ma", "mes", "ton", "ce", "cette", "ouvre", "ferme", "mets", "lance",
        "quelle", "quel", "heure", "ai", "au", "aux", "ne", "se", "en", "ou", "fait", "ouvert", "active",
        "desactive", "eteins", "allume", "merci", "bonjour", "salut", "oui", "non", "tout", "bien", "aussi", "peux",
        "chanson", "musique", "suivant", "suivante", "precedent", "precedente", "batterie", "luminosite", "capture",
        "bureau", "verrouille", "redemarre", "veille", "aide", "repete", "combien", "niveau", "son", "baisse", "monte",
        "cherche", "recherche", "parametres", "affiche", "montre", "quitte", "demarre", "coupe", "moins", "fort",
        "appelle", "envoie", "lampe", "torche", "reveille", "minuteur", "alarme", "rappelle",
    )
    val EN_WORDS = setOf(
        "the", "a", "an", "is", "are", "and", "i", "you", "it", "not", "for", "in", "on", "with", "that", "this", "my",
        "your", "open", "close", "turn", "what", "time", "have", "to", "of", "do", "did", "was", "please", "thanks",
        "hello", "hi", "yes", "no", "all", "now", "can", "could", "set", "off", "call", "send", "wake", "me",
    )
    private val ACCENTED = Regex("[éèêàùçôîûœ]")
    private val WORD = Regex("[a-z']+")
    private val COMBINING = Regex("\\p{Mn}+")

    fun stripAccents(text: String): String =
        COMBINING.replace(Normalizer.normalize(text, Normalizer.Form.NFKD), "")

    /** (French clues, English clues) found in the text. */
    fun scores(text: String?): Pair<Int, Int> {
        val low = (text ?: "").lowercase()
        val words = WORD.findAll(stripAccents(low).replace('’', '\'')).map { it.value }.toList()
        var fr = words.count { it in FR_WORDS } + 2 * ACCENTED.findAll(low).count()
        fr += words.count { w -> listOf("l'", "d'", "j'", "c'", "qu'", "n'", "s'").any { w.startsWith(it) } }
        val en = words.count { it in EN_WORDS }
        return fr to en
    }

    /** "fr" or "en", from the words used. Good enough to choose a voice and a reply language. */
    fun detect(text: String?): String {
        val (fr, en) = scores(text)
        return if (fr > en) "fr" else "en"
    }

    /** "French" or "English" when the request clearly uses one; null when it is too short to tell. */
    fun replyLanguage(text: String?): String? {
        val (fr, en) = scores(text)
        return when {
            fr > en -> "French"
            en > fr -> "English"
            else -> null
        }
    }

    // ------------------------------------------------------------------------------------------- voice answers
    val YES_WORDS = setOf(
        "yes", "yes please", "yes go ahead", "yes do it", "yes you can", "yes i approve", "yes allow it", "go ahead",
        "ok go ahead", "okay go ahead", "do it", "allow", "allow it", "i allow it", "approve", "approved", "i approve",
        "i agree", "confirm", "i confirm", "sure go ahead", "you can", "yes its fine", "yes thats fine",
        "oui", "oui vas y", "oui fais le", "oui sil te plait", "vas y", "ok vas y", "fais le", "daccord", "oui daccord",
        "jaccepte", "japprouve", "je confirme", "autorise", "jautorise", "tu peux", "oui tu peux",
    )
    val NO_WORDS = setOf(
        "no", "nope", "deny", "denied", "refuse", "refused", "reject", "rejected", "dont", "do not", "not now",
        "never", "i refuse", "i dont approve", "wait", "non", "pas maintenant", "jamais", "je refuse",
        "attends", "ne fais pas ca", "ne le fais pas",
    )
    val STOP_WORDS = setOf(
        "stop", "stop it", "stop that", "cancel", "cancel that", "abort", "be quiet", "quiet", "shut up",
        "arrete", "arrete ca", "stoppe", "annule", "annule ca", "tais toi", "silence",
    )
    val GREETINGS = setOf("hey", "hi", "ok", "okay", "hello", "salut", "yo", "dis", "he", "eh", "bonjour")
    val ARTU_SOUNDS = listOf(
        "artu", "arthur", "artoo", "arty", "arto", "artou", "artue", "artur", "archie", "ar2", "r2", "art you",
        "art too", "ar too",
    )

    /** Lower-case, no accents, no punctuation: "Arrête ça !" -> "arrete ca". */
    fun plain(text: String?): String {
        val t = stripAccents((text ?: "").lowercase()).replace("'", "").replace("’", "")
        return t.replace(Regex("[^a-z0-9 ]+"), " ").replace(Regex("\\s+"), " ").trim()
    }

    /** What a spoken reply to "I need your OK" means: true (yes), false (no) or null (not an answer: keep waiting). */
    fun approvalAnswer(text: String?): Boolean? {
        var words = plain(text)
        for (polite in listOf(" please", " sil te plait", " sil vous plait", " merci", " thanks", " thank you")) {
            if (words.endsWith(polite)) {
                val cut = words.dropLast(polite.length)
                if (cut in YES_WORDS || cut in NO_WORDS) words = cut
            }
        }
        val first = words.split(" ").firstOrNull() ?: ""
        if (words in NO_WORDS || words in STOP_WORDS || first in setOf("no", "non", "nope", "dont", "stop", "cancel")) {
            return false
        }
        if (words in YES_WORDS) return true
        return null
    }

    /** The approval card's text as one short sentence to say out loud (no code, no file contents). */
    fun spokenPrompt(prompt: String?, lang: String = "en", limit: Int = 170): String {
        var first = (prompt ?: "").trim().split("\n").first().split("{").first().trim()
        Regex("^Allow (\\w+)\\s*\\??$").find(first)?.let {
            first = (if (lang == "fr") "Puis-je utiliser " else "May I use ") + it.groupValues[1].replace('_', ' ') + " ?"
            if (lang != "fr") first = first.replace(" ?", "?")
        }
        first = Regex("/\\S+/\\S+").replace(first) { m -> m.value.split('/').last() }
        if (first.length > limit) first = first.take(limit).substringBeforeLast(' ') + "…"
        val tail = if (lang == "fr") " Dites oui ou non." else " Say yes or no."
        return (first.ifEmpty { if (lang == "fr") "J'ai besoin de votre accord." else "I need your OK." }) + tail
    }

    /** Clean a reply for reading aloud: no markdown signs, links or long paths. */
    fun speakable(text: String?, limit: Int = 700): String {
        var t = Regex("https?://\\S+").replace(text ?: "", "a link")
        t = Regex("(?:/[^/\\s]+)+/([^/\\s]+)").replace(t) { it.groupValues[1] }
        t = Regex("[*_`#>|~]+").replace(t, " ")
        t = Regex("\\s+").replace(t, " ").trim()
        if (t.length > limit) {
            val cut = t.take(limit)
            val end = maxOf(cut.lastIndexOf(". "), cut.lastIndexOf("! "), cut.lastIndexOf("? "))
            t = if (end > 0) cut.take(end + 1) else cut
        }
        return t
    }

    private val TOKEN = Regex("[\\p{L}\\p{N}]+(?:['’][\\p{L}\\p{N}]+)?")

    fun nameSounds(name: String): List<String> {
        val n = plain(name).ifEmpty { "artu" }
        return if (n == "artu") ARTU_SOUNDS else listOf(n)
    }

    private fun isName(candidate: String, greeted: Boolean, sounds: List<String>): Boolean {
        if (candidate in sounds) return true
        if (candidate.length < 4) return false
        if (' ' in candidate) return false
        if (candidate.endsWith("s") && candidate.dropLast(1) in sounds) return true
        val need = if (greeted) 0.76 else 0.84
        return sounds.any { s -> s.length >= 4 && ' ' !in s && candidate[0] == s[0] && similarity(candidate, s) >= need }
    }

    /** "Hey Artu, open WhatsApp" -> (true, "open WhatsApp"). The name must come first. */
    fun stripWake(text: String?, name: String = "Artu"): Pair<Boolean, String> {
        val t = text ?: ""
        val tokens = TOKEN.findAll(t).map { it.value to it.range.last + 1 }.toList()
        if (tokens.isEmpty()) return false to ""
        var i = 0
        var greeted = false
        if (plain(tokens[0].first) in GREETINGS && tokens.size > 1) {
            i = 1
            greeted = true
        }
        val sounds = nameSounds(name)
        for (width in listOf(2, 1)) {
            if (i + width > tokens.size) continue
            val chunk = tokens.subList(i, i + width)
            if (isName(plain(chunk.joinToString(" ") { it.first }), greeted, sounds)) {
                val rest = t.substring(chunk.last().second)
                return true to rest.replace(Regex("^[\\s,.!?:;\\-–—]+"), "").trim()
            }
        }
        return false to ""
    }

    /** difflib.SequenceMatcher(None, a, b).ratio() for short words (no junk heuristics). */
    fun similarity(a: String, b: String): Double {
        if (a.isEmpty() && b.isEmpty()) return 1.0
        fun matches(a: String, b: String): Int {
            if (a.isEmpty() || b.isEmpty()) return 0
            var bestI = 0
            var bestJ = 0
            var bestK = 0
            for (i in a.indices) {
                for (j in b.indices) {
                    var k = 0
                    while (i + k < a.length && j + k < b.length && a[i + k] == b[j + k]) k++
                    if (k > bestK) {
                        bestI = i
                        bestJ = j
                        bestK = k
                    }
                }
            }
            if (bestK == 0) return 0
            return bestK + matches(a.substring(0, bestI), b.substring(0, bestJ)) +
                matches(a.substring(bestI + bestK), b.substring(bestJ + bestK))
        }
        return 2.0 * matches(a, b) / (a.length + b.length)
    }
}
