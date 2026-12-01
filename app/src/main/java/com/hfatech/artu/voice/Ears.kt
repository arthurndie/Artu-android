package com.hfatech.artu.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.hfatech.artu.core.Lang
import java.util.Locale

/**
 * Listening with Android's speech recognition (English and French). Must be used on the main thread.
 * It binds to a real recognizer (Google's, or the phone's own) and never to Artu's own RecognitionService: once Artu
 * is the default assistant, Android may point "voice input" at Artu, and asking ourselves would go round in circles.
 */
class Ears(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null

    companion object {
        private val PREFERRED = listOf("com.google.android.googlequicksearchbox", "com.google.android.as", "com.google.android.tts")

        fun otherRecognizer(context: Context): ComponentName? {
            val found = context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
                .map { ComponentName(it.serviceInfo.packageName, it.serviceInfo.name) }
                .filter { it.packageName != context.packageName }
            return found.sortedBy { c -> PREFERRED.indexOf(c.packageName).let { if (it < 0) 99 else it } }.firstOrNull()
        }

        /** "auto" + hint -> the language tag to ask for. */
        fun tag(setting: String, hint: String?): String {
            val lang = when {
                setting == "en" || setting == "fr" -> setting
                hint == "en" || hint == "fr" -> hint
                else -> if (Locale.getDefault().language == "fr") "fr" else "en"
            }
            return if (lang == "fr") "fr-FR" else "en-US"
        }
    }

    fun available(): Boolean = otherRecognizer(context) != null || SpeechRecognizer.isRecognitionAvailable(context)

    fun intent(setting: String, hint: String?): Intent {
        val tag = tag(setting, hint)
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            if (setting != "en" && setting != "fr" && Build.VERSION.SDK_INT >= 34) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES, arrayListOf("en-US", "fr-FR"))
            }
        }
    }

    fun create(): SpeechRecognizer {
        val comp = otherRecognizer(context)
        return if (comp != null) SpeechRecognizer.createSpeechRecognizer(context, comp) else SpeechRecognizer.createSpeechRecognizer(context)
    }

    /** Listen once. onResult(text, "en"|"fr") is called exactly once ("" when nothing was understood). */
    fun listen(setting: String, hint: String?, onPartial: (String) -> Unit = {}, onResult: (String, String) -> Unit) {
        cancel()
        val r = try {
            create()
        } catch (e: Exception) {
            onResult("", "")
            return
        }
        recognizer = r
        var done = false
        fun finish(text: String, lang: String) {
            if (done) return
            done = true
            onResult(text, lang)
            if (recognizer === r) {
                r.destroy()
                recognizer = null
            }
        }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onError(error: Int) = finish("", "")
            override fun onPartialResults(partial: Bundle?) {
                partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onPartial)
            }
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                val detected = if (Build.VERSION.SDK_INT >= 34) results?.getString(SpeechRecognizer.DETECTED_LANGUAGE) else null
                finish(text, detected?.take(2)?.takeIf { it == "fr" || it == "en" } ?: Lang.detect(text))
            }
        })
        r.startListening(intent(setting, hint))
    }

    fun stop() {
        recognizer?.stopListening()
    }

    fun cancel() {
        recognizer?.let {
            it.cancel()
            it.destroy()
        }
        recognizer = null
    }
}
