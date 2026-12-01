package com.hfatech.artu.assist

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.RemoteException
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import com.hfatech.artu.MainActivity
import com.hfatech.artu.voice.Ears

/**
 * Artu as the phone's DEFAULT DIGITAL ASSISTANT (Settings → Apps → Default apps → Digital assistant app → Artu).
 * Long-press power or home (or the assistant gesture) then opens Artu, already listening — instead of Gemini.
 */
class ArtuInteractionService : VoiceInteractionService()

class ArtuSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = ArtuSession(this)
}

class ArtuSession(private val service: VoiceInteractionSessionService) : VoiceInteractionSession(service) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        val i = Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_LISTEN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            if (Build.VERSION.SDK_INT >= 29) startAssistantActivity(i) else context.startActivity(i)
        } catch (e: Exception) {
            try {
                context.startActivity(i)
            } catch (e2: Exception) {
                // nothing else to try
            }
        }
        hide()
    }
}

/**
 * The recognition service an assistant must declare. It does not recognise speech itself: it passes the request on to
 * the phone's real recognizer (Google's or the maker's), so other apps' voice input keeps working while Artu is the
 * default assistant.
 */
class ArtuRecognitionService : RecognitionService() {
    private var inner: SpeechRecognizer? = null

    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        val cb = listener ?: return
        val comp = Ears.otherRecognizer(this)
        if (comp == null) {
            safe { cb.error(SpeechRecognizer.ERROR_CLIENT) }
            return
        }
        inner?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(this, comp)
        inner = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = safe { cb.readyForSpeech(params ?: Bundle()) }
            override fun onBeginningOfSpeech() = safe { cb.beginningOfSpeech() }
            override fun onRmsChanged(rmsdB: Float) = safe { cb.rmsChanged(rmsdB) }
            override fun onBufferReceived(buffer: ByteArray?) = safe { if (buffer != null) cb.bufferReceived(buffer) }
            override fun onEndOfSpeech() = safe { cb.endOfSpeech() }
            override fun onError(error: Int) = safe { cb.error(error) }
            override fun onResults(results: Bundle?) = safe { cb.results(results ?: Bundle()) }
            override fun onPartialResults(partialResults: Bundle?) = safe { cb.partialResults(partialResults ?: Bundle()) }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(recognizerIntent ?: Intent())
    }

    override fun onStopListening(listener: Callback?) {
        inner?.stopListening()
    }

    override fun onCancel(listener: Callback?) {
        inner?.cancel()
    }

    override fun onDestroy() {
        inner?.destroy()
        inner = null
        super.onDestroy()
    }

    private fun safe(block: () -> Unit) {
        try {
            block()
        } catch (e: RemoteException) {
            // the app that asked went away
        }
    }
}
