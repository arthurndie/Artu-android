package com.hfatech.artu.overlay

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.hfatech.artu.Engine
import com.hfatech.artu.LocaleHelper
import com.hfatech.artu.MainActivity
import com.hfatech.artu.Notifier
import com.hfatech.artu.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The optional floating orb (off by default): a small Artu face over other apps. Tap it to talk from anywhere; drag
 * it where you like. Its ring shows what Artu is doing (listening, thinking, happy, sad).
 */
class OrbOverlayService : Service() {
    private var view: FrameLayout? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    companion object {
        private const val ID = 4102
        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            val i = Intent(context, OrbOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
        }

        fun stop(context: Context) = context.stopService(Intent(context, OrbOverlayService::class.java))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val engine = Engine.get(this)
        val l = LocaleHelper.localized(this, engine.settings)
        val n = NotificationCompat.Builder(this, Notifier.CH_SERVICE).setSmallIcon(R.drawable.ic_stat_artu)
            .setContentTitle(l.getString(R.string.orb_on)).setContentText(l.getString(R.string.orb_note)).setOngoing(true)
            .setContentIntent(Notifier.openApp(this)).build()
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                ServiceCompat.startForeground(this, ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(ID, n)
            }
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (view == null && Settings.canDrawOverlays(this)) show(engine)
        return START_STICKY
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun show(engine: Engine) {
        val wm = getSystemService(WindowManager::class.java) ?: return
        val size = (60 * resources.displayMetrics.density).toInt()
        val ring = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0x00000000)
            setStroke((3 * resources.displayMetrics.density).toInt(), 0xFF8B7DFF.toInt())
        }
        val frame = FrameLayout(this).apply {
            background = ring
            contentDescription = getString(R.string.orb_tap)
            addView(ImageView(this@OrbOverlayService).apply { setImageResource(R.drawable.artu_orb) },
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        val lp = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = resources.displayMetrics.widthPixels - size - 24
        lp.y = resources.displayMetrics.heightPixels / 3
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        frame.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = lp.x
                    startY = lp.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (Math.abs(dx) > 12 || Math.abs(dy) > 12) moved = true
                    lp.x = startX + dx.toInt()
                    lp.y = startY + dy.toInt()
                    wm.updateViewLayout(v, lp)
                }
                MotionEvent.ACTION_UP -> if (!moved) {
                    if (engine.isBusy() && engine.orb.value == "speaking") engine.mouth.stop() else
                        startActivity(Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_LISTEN)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                }
            }
            true
        }
        wm.addView(frame, lp)
        view = frame
        scope.launch {
            engine.orb.collect { state ->
                val color = when (state) {
                    "listening" -> 0xFF6FD9F7.toInt()
                    "thinking" -> 0xFFC592FF.toInt()
                    "speaking" -> 0xFF9A8BFF.toInt()
                    "happy" -> 0xFF3CC47C.toInt()
                    "sad" -> 0xFF6C84B4.toInt()
                    else -> 0xFF8B7DFF.toInt()
                }
                ring.setStroke((3 * resources.displayMetrics.density).toInt(), color)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        view?.let { getSystemService(WindowManager::class.java)?.removeView(it) }
        view = null
        super.onDestroy()
    }
}
