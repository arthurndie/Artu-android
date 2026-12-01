package com.hfatech.artu.voice

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.hfatech.artu.Engine
import com.hfatech.artu.LocaleHelper
import com.hfatech.artu.Notifier
import com.hfatech.artu.R
import com.hfatech.artu.core.Lang

/**
 * Optional "Hey Artu" hands-free listening (off by default). Runs as a foreground service with a permanent
 * notification, so you always know the microphone is in use; it uses more battery. Stop it from the notification or
 * in Settings → Voice. Android only lets it start while Artu is open on screen.
 */
class HandsFreeService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private lateinit var engine: Engine
    private var running = false

    companion object {
        private const val ID = 4101
        private const val STOP = "com.hfatech.artu.STOP_HANDS_FREE"
        @Volatile private var held = false
        @Volatile private var instance: HandsFreeService? = null

        fun start(context: Context) {
            val i = Intent(context, HandsFreeService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
        }

        fun stop(context: Context) = context.stopService(Intent(context, HandsFreeService::class.java))

        /** The app's own microphone use (the mic button, a yes/no answer) pauses hands-free listening. */
        fun hold(on: Boolean) {
            held = on
            if (on) instance?.let { s -> s.main.post { s.cancel() } } else instance?.let { s -> s.main.postDelayed({ s.next() }, 800) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        engine = Engine.get(this)
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            engine.settings.save("HANDS_FREE" to false)
            stopSelf()
            return START_NOT_STICKY
        }
        val l = LocaleHelper.localized(this, engine.settings)
        val stop = PendingIntent.getService(this, 1, Intent(this, HandsFreeService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, Notifier.CH_SERVICE).setSmallIcon(R.drawable.ic_stat_artu)
            .setContentTitle(l.getString(R.string.handsfree_on)).setContentText(l.getString(R.string.handsfree_note))
            .setOngoing(true).setContentIntent(Notifier.openApp(this)).addAction(0, l.getString(R.string.stop), stop).build()
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                ServiceCompat.startForeground(this, ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(ID, n)
            }
        } catch (e: Exception) {
            stopSelf() // Android refused (e.g. started from the background, or no microphone permission)
            return START_NOT_STICKY
        }
        if (!running) {
            running = true
            next()
        }
        return START_STICKY
    }

    private fun cancel() {
        recognizer?.let {
            it.cancel()
            it.destroy()
        }
        recognizer = null
    }

    private fun next(delay: Long = 300) {
        main.removeCallbacksAndMessages(null)
        main.postDelayed({ listen() }, delay)
    }

    private fun listen() {
        if (!running) return
        if (held || engine.mouth.speaking || engine.listening.value || engine.confirm.value != null) {
            next(1200)
            return
        }
        cancel()
        val r = try {
            engine.ears.create()
        } catch (e: Exception) {
            next(5000)
            return
        }
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onError(error: Int) {
                when (error) {
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> stopSelf()
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> next(1500)
                    else -> next(400)
                }
            }
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                val (named, rest) = Lang.stripWake(text, engine.settings.name)
                when {
                    !named -> next(200)
                    Lang.plain(rest) in Lang.STOP_WORDS -> {
                        engine.stopAll()
                        next(600)
                    }
                    rest.isNotBlank() -> {
                        engine.submit(rest, "voice")
                        next(1500)
                    }
                    else -> {
                        engine.talk() // "Hey Artu" alone: listen for the request now
                        next(8000)
                    }
                }
            }
        })
        r.startListening(engine.ears.intent(engine.settings.str("VOICE_LANG"), null))
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacksAndMessages(null)
        cancel()
        instance = null
        super.onDestroy()
    }
}
