package com.hfatech.artu

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import com.hfatech.artu.overlay.OrbOverlayService
import com.hfatech.artu.ui.AppRoot
import com.hfatech.artu.ui.ArtuTheme
import com.hfatech.artu.voice.HandsFreeService
import java.io.File

/**
 * The only activity. It shows the Compose screens and receives: shared files (share sheet), "talk now" (assistant
 * gesture, Quick Settings tile, widget, shortcut, floating orb) and "run this" from a reminder notification.
 */
class MainActivity : AppCompatActivity() {
    companion object {
        const val ACTION_LISTEN = "com.hfatech.artu.LISTEN"
        const val EXTRA_RUN = "com.hfatech.artu.RUN"
    }

    private lateinit var engine: Engine
    private val attachments = mutableStateListOf<String>()
    private val resumeTick = mutableIntStateOf(0)
    private var listenAfterPermission = false

    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        resumeTick.intValue++
        if (listenAfterPermission && result[Manifest.permission.RECORD_AUDIO] == true) engine.talk()
        listenAfterPermission = false
    }

    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { copyIn(it)?.let { p -> attachments.add(p) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine = Engine.get(this)
        enableEdgeToEdge() // the screens pad themselves for the status bar, navigation bar and keyboard
        setContent {
            ArtuTheme {
                AppRoot(
                    engine = engine,
                    resumeTick = resumeTick.intValue,
                    attachments = attachments,
                    onAttach = { pickFiles.launch(arrayOf("*/*")) },
                    onRemoveAttachment = { attachments.remove(it) },
                    onClearAttachments = { attachments.clear() },
                    onMic = { listen() },
                    requestRuntime = { perms -> askPermissions.launch(perms) },
                )
            }
        }
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
        val s = engine.settings
        if (s.bool("HANDS_FREE") && Perms.granted(this, "microphone")) HandsFreeService.start(this)
        if (s.bool("ORB_OVERLAY") && Perms.granted(this, "overlay")) OrbOverlayService.start(this)
    }

    private fun listen() {
        if (!Perms.granted(this, "microphone")) {
            listenAfterPermission = true
            val perms = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
            else arrayOf(Manifest.permission.RECORD_AUDIO)
            askPermissions.launch(perms)
            return
        }
        engine.talk()
    }

    private fun handle(i: Intent?) {
        i ?: return
        when (i.action) {
            ACTION_LISTEN, Intent.ACTION_ASSIST, Intent.ACTION_VOICE_COMMAND -> if (engine.settings.bool("ONBOARDED")) listen()
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                (i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let { copyIn(it)?.let { p -> attachments.add(p) } }
                // Shared text (a link, an article…) becomes an attached note: it is information, and the owner says what to do with it.
                i.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() && i.getParcelableExtraCompat() == null }?.let { text ->
                    val dir = File(cacheDir, "attached/" + System.currentTimeMillis()).apply { mkdirs() }
                    val f = File(dir, "shared text.txt").apply { writeText(text.take(100_000)) }
                    attachments.add(f.absolutePath)
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.forEach { u -> copyIn(u)?.let { attachments.add(it) } }
            }
        }
        i.getStringExtra(EXTRA_RUN)?.let { cmd ->
            i.removeExtra(EXTRA_RUN)
            engine.submit(cmd, "schedule")
        }
        setIntent(Intent(this, MainActivity::class.java))
    }

    @Suppress("DEPRECATION")
    private fun Intent.getParcelableExtraCompat(): Uri? = getParcelableExtra(Intent.EXTRA_STREAM)

    /** Shared and picked files are copied into Artu's own folder, so Artu can work on them without extra permissions. */
    private fun copyIn(uri: Uri): String? = try {
        var name = "file"
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) name = c.getString(0) ?: name
        }
        name = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val dir = File(cacheDir, "attached/" + System.currentTimeMillis()).apply { mkdirs() }
        val out = File(dir, name)
        contentResolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
        if (out.length() > 0) out.absolutePath else null
    } catch (e: Exception) {
        null
    }
}
