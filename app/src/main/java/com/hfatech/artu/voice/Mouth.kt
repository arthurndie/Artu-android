package com.hfatech.artu.voice

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.hfatech.artu.core.Lang
import com.hfatech.artu.core.Settings
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Artu's voice: Android text-to-speech, in the reply's language (or the voice you chose), interruptible. */
class Mouth(context: Context, private val settings: () -> Settings) {
    @Volatile private var ready = false
    private val waiting = ArrayList<() -> Unit>()
    private val done = ConcurrentHashMap<String, () -> Unit>()
    private val counter = AtomicLong()
    @Volatile var speaking = false
        private set
    var onSpeaking: (Boolean) -> Unit = {}

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        synchronized(waiting) {
            if (ready) waiting.forEach { it() }
            waiting.clear()
        }
    }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                speaking = true
                onSpeaking(true)
            }
            override fun onDone(utteranceId: String?) = end(utteranceId)
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = end(utteranceId)
            override fun onStop(utteranceId: String?, interrupted: Boolean) = end(utteranceId)
        })
    }

    private fun end(id: String?) {
        if (!tts.isSpeaking) {
            speaking = false
            onSpeaking(false)
        }
        id?.let { done.remove(it)?.invoke() }
    }

    private fun whenReady(block: () -> Unit) {
        if (ready) block() else synchronized(waiting) { if (ready) block() else waiting.add(block) }
    }

    /** Voices for Settings (name and language), English and French first. */
    fun voices(): List<Pair<String, String>> = try {
        tts.voices?.filter { it.locale.language in setOf("en", "fr") && !it.isNetworkConnectionRequired }
            ?.sortedWith(compareBy({ it.locale.language }, { it.name }))?.map { it.name to it.locale.toLanguageTag() } ?: emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    private fun prepare(text: String) {
        val s = settings()
        tts.setSpeechRate(s.dbl("SPEECH_RATE").toFloat().coerceIn(0.5f, 2.0f))
        val wanted = s.str("VOICE_NAME")
        val lang = if (s.str("VOICE_LANG") in setOf("en", "fr")) s.str("VOICE_LANG") else Lang.detect(text)
        val chosen = if (wanted.isNotBlank()) tts.voices?.firstOrNull { it.name == wanted && it.locale.language == lang } else null
        if (chosen != null) tts.voice = chosen else tts.language = if (lang == "fr") Locale.FRANCE else Locale.US
    }

    private fun speak(text: String, flush: Boolean, onDone: (() -> Unit)?) {
        val clean = Lang.speakable(text)
        if (clean.isBlank()) {
            onDone?.invoke()
            return
        }
        whenReady {
            prepare(clean)
            val id = "u" + counter.incrementAndGet()
            if (onDone != null) done[id] = onDone
            tts.speak(clean, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, Bundle(), id)
        }
    }

    fun say(text: String, onDone: (() -> Unit)? = null) = speak(text, true, onDone)

    /** Call onDone once everything already queued has been said (a short silence is queued after it). */
    fun after(onDone: () -> Unit) = whenReady {
        val id = "u" + counter.incrementAndGet()
        done[id] = onDone
        tts.playSilentUtterance(60, TextToSpeech.QUEUE_ADD, id)
    }

    fun stop() {
        done.clear()
        if (ready) tts.stop()
        speaking = false
        onSpeaking(false)
    }

    fun speaker() = Speaker()

    /** Speaks an answer sentence by sentence while it is still being written (port of the desktop's Speaker). */
    inner class Speaker {
        private val full = StringBuilder()
        private var spoken = 0
        @Volatile private var stopped = false

        @Synchronized
        fun feed(piece: String?) {
            if (stopped) return
            if (piece == null) { // a new answer starts: what was said of the previous one stays said
                if (full.isNotEmpty()) {
                    this@Mouth.stop()
                    full.clear()
                    spoken = 0
                }
                return
            }
            full.append(piece)
            val text = full.toString()
            val end = Regex("[.!?…](\\s)|\\n").findAll(text).lastOrNull()?.range?.last?.plus(1) ?: return
            if (end <= spoken) return
            val chunk = text.substring(spoken, end)
            spoken = end
            if ("RESULT:" !in chunk && chunk.isNotBlank()) speak(chunk, false, null)
        }

        @Synchronized
        fun finish(message: String) {
            if (stopped) return
            val already = full.substring(0, spoken.coerceAtMost(full.length)).trim()
            val rest = when {
                spoken == 0 -> message
                message.startsWith(already) -> message.substring(already.length)
                else -> ""
            }
            if (rest.isNotBlank()) speak(rest, spoken == 0, null)
        }

        fun stop() {
            stopped = true
            this@Mouth.stop()
        }
    }
}
