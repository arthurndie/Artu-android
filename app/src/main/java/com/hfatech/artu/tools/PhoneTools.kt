package com.hfatech.artu.tools

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.view.KeyEvent
import com.hfatech.artu.Engine
import com.hfatech.artu.access.ArtuAccessibilityService
import com.hfatech.artu.core.Files
import com.hfatech.artu.core.Lang
import com.hfatech.artu.core.NeedsAccess
import com.hfatech.artu.core.T
import com.hfatech.artu.core.ToolSpec
import com.hfatech.artu.core.b
import com.hfatech.artu.core.jobj
import com.hfatech.artu.core.n
import com.hfatech.artu.core.s
import com.hfatech.artu.security.Blocklist
import java.time.LocalDateTime
import java.time.ZoneId

/** Apps, switches, buttons, device information, alarms, timers and calendar events. */
class PhoneTools(private val e: Engine) {
    private val ctx: Context = e.app
    private val box = e.toolbox
    private val P = setOf("phone")

    data class App(val label: String, val pkg: String)

    fun apps(): List<App> {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(i, 0).map { App(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
    }

    private fun norm(s: String) = Lang.stripAccents(s.lowercase()).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    /** The installed app a spoken name most likely means. */
    fun findApp(name: String): App? {
        val q = norm(name)
        if (q.isEmpty()) return null
        val all = apps()
        return all.firstOrNull { norm(it.label) == q } ?: all.firstOrNull { norm(it.label).startsWith(q) }
            ?: all.firstOrNull { q in norm(it.label) } ?: all.firstOrNull { norm(it.pkg).contains(q.replace(" ", "")) }
            ?: all.maxByOrNull { Lang.similarity(norm(it.label), q) }?.takeIf { Lang.similarity(norm(it.label), q) >= 0.8 }
    }

    /** Apps Android names by role (camera, dialer, calculator…), in English and French. */
    private fun roleIntent(name: String): Intent? {
        val q = norm(name)
        fun selector(cat: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, cat)
        return when (q) {
            "camera", "camera app", "appareil photo", "camera photo" -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            "video camera", "camescope" -> Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA)
            "settings", "parametres", "reglages" -> Intent(Settings.ACTION_SETTINGS)
            "phone", "telephone", "dialer", "clavier", "appels" -> Intent(Intent.ACTION_DIAL)
            "messages", "sms", "texto", "textos" -> Telephony.Sms.getDefaultSmsPackage(ctx)?.let { ctx.packageManager.getLaunchIntentForPackage(it) }
            "browser", "navigateur", "internet", "web" -> Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
            "calculator", "calculatrice" -> selector(Intent.CATEGORY_APP_CALCULATOR)
            "calendar", "agenda", "calendrier" -> selector(Intent.CATEGORY_APP_CALENDAR)
            "contacts", "repertoire" -> selector(Intent.CATEGORY_APP_CONTACTS)
            "gallery", "galerie", "photos" -> selector(Intent.CATEGORY_APP_GALLERY)
            "music", "musique" -> selector(Intent.CATEGORY_APP_MUSIC)
            "email", "mail", "e mail", "courriel" -> selector(Intent.CATEGORY_APP_EMAIL)
            "maps", "carte", "cartes", "plans" -> selector(Intent.CATEGORY_APP_MAPS)
            "files", "fichiers", "file manager", "gestionnaire de fichiers", "downloads", "telechargements" ->
                Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)
            "clock", "horloge", "alarms", "alarmes", "reveil" -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
            else -> null
        }
    }

    private fun start(i: Intent): Boolean = try {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (ex: Exception) {
        false
    }

    private val acc get() = ArtuAccessibilityService.instance

    private fun needAccessibility(): ArtuAccessibilityService = acc
        ?: throw NeedsAccess("accessibility", "Artu's accessibility service is off. Turn it on in Settings → Permissions (Accessibility).")

    fun register() {
        // ------------------------------------------------------------------------------------- apps
        box.add(ToolSpec("open_app", "Open an app on the phone by its name (WhatsApp, Telegram, camera, calculator, settings, YouTube…).",
            mapOf("name" to T.S), listOf("name")), P) { a, _ ->
            val name = a.s("name")
            if (norm(name) in setOf("artu", "arthur")) return@add jobj("launched" to true, "app" to "Artu")
            roleIntent(name)?.let { i -> if (start(i)) return@add jobj("launched" to true, "app" to name.replaceFirstChar { it.uppercase() }) }
            val app = findApp(name) ?: return@add jobj("launched" to false, "reason" to "no app called “$name” is installed",
                "similar" to apps().sortedByDescending { Lang.similarity(norm(it.label), norm(name)) }.take(5).map { it.label })
            val i = ctx.packageManager.getLaunchIntentForPackage(app.pkg) ?: return@add jobj("launched" to false, "reason" to "${app.label} cannot be opened")
            val ok = start(i)
            val out = jobj("launched" to ok, "app" to app.label, "package" to app.pkg)
            if (Blocklist.isBlocked(app.pkg, app.label, e.settings)) {
                out["note"] = "This is a money, banking or password app: I opened it, but I never read, tap or type inside it. The owner continues."
            }
            out
        }
        box.add(ToolSpec("list_apps", "List the apps installed on the phone (names and package ids). filter: part of a name.",
            mapOf("filter" to T.S), emptyList()), P) { a, _ ->
            val f = norm(a.s("filter"))
            val list = apps().filter { f.isEmpty() || f in norm(it.label) }
            jobj("count" to list.size, "apps" to list.take(200).map { "${it.label} (${it.pkg})" })
        }
        box.add(ToolSpec("app_info", "Details of an installed app: version, package id, install date.", mapOf("name" to T.S), listOf("name")), P) { a, _ ->
            val app = findApp(a.s("name")) ?: return@add jobj("error" to "no app called “${a.s("name")}”")
            val pi = ctx.packageManager.getPackageInfo(app.pkg, 0)
            jobj("app" to app.label, "package" to app.pkg, "version" to pi.versionName, "installed" to java.util.Date(pi.firstInstallTime).toString(),
                "updated" to java.util.Date(pi.lastUpdateTime).toString())
        }

        // ------------------------------------------------------------------------------------- switches
        box.add(ToolSpec("set_radio", "Switch Wi-Fi, Bluetooth, airplane mode, location, hotspot, mobile data, NFC or dark mode on/off. " +
            "Android 10+ does not let apps flip most of these: with Artu's accessibility service on, Artu flips the Quick Settings " +
            "tile like a person; otherwise it opens the right switch for the owner to tap (panel=true).",
            mapOf("kind" to T.enum("wifi", "bluetooth", "airplane", "location", "hotspot", "mobile_data", "nfc", "dark_mode"),
                "state" to T.enum("on", "off")), listOf("kind", "state")), P) { a, _ -> radio(a.s("kind"), a.s("state") == "on") }
        box.add(ToolSpec("flashlight", "Turn the flashlight (torch) on or off.", mapOf("state" to T.enum("on", "off")), listOf("state")), P) { a, _ ->
            val cm = ctx.service<CameraManager>()
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                ?: return@add jobj("done" to false, "reason" to "this phone has no flashlight")
            cm.setTorchMode(id, a.s("state") == "on")
            jobj("done" to true, "state" to a.s("state"))
        }
        box.add(ToolSpec("set_volume", "Set the media volume in percent (0-100).", mapOf("percent" to T.N), listOf("percent")), P) { a, _ ->
            val am = ctx.service<AudioManager>()
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val pct = (a.n("percent") ?: 50.0).coerceIn(0.0, 100.0)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(max * pct / 100).toInt(), AudioManager.FLAG_SHOW_UI)
            jobj("volume_set_to_about" to Math.round(100.0 * am.getStreamVolume(AudioManager.STREAM_MUSIC) / max))
        }
        box.add(ToolSpec("media_control", "Music/video keys and volume: play_pause, next, previous, stop, volume_up, volume_down, mute.",
            mapOf("action" to T.enum("play_pause", "next", "previous", "stop", "volume_up", "volume_down", "mute")), listOf("action")), P) { a, _ ->
            val am = ctx.service<AudioManager>()
            fun key(code: Int) {
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            }
            when (a.s("action")) {
                "play_pause" -> key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                "next" -> key(KeyEvent.KEYCODE_MEDIA_NEXT)
                "previous" -> key(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                "stop" -> key(KeyEvent.KEYCODE_MEDIA_STOP)
                "volume_up" -> repeat(2) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI) }
                "volume_down" -> repeat(2) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI) }
                "mute" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
            }
            jobj("pressed" to a.s("action"))
        }
        box.add(ToolSpec("set_brightness", "Set the screen brightness in percent (needs the 'change system settings' permission).",
            mapOf("percent" to T.N), listOf("percent")), P) { a, _ ->
            if (!Settings.System.canWrite(ctx)) throw NeedsAccess("write_settings", "Artu may not change system settings yet: allow it in Settings → Permissions.")
            val pct = (a.n("percent") ?: 50.0).coerceIn(0.0, 100.0)
            Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, Math.round(255 * pct / 100).toInt().coerceIn(1, 255))
            jobj("brightness_now" to Math.round(pct))
        }
        box.add(ToolSpec("do_not_disturb", "Turn Do Not Disturb on (only priority interruptions) or off.", mapOf("state" to T.enum("on", "off")),
            listOf("state")), P) { a, _ ->
            val nm = ctx.service<NotificationManager>()
            if (!nm.isNotificationPolicyAccessGranted) throw NeedsAccess("dnd", "Artu has no Do Not Disturb access yet: allow it in Settings → Permissions.")
            nm.setInterruptionFilter(if (a.s("state") == "on") NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
            jobj("done" to true, "state" to a.s("state"))
        }
        box.add(ToolSpec("open_settings", "Open a page of the phone's Settings: main, wifi, bluetooth, display, sound, battery, storage, apps, " +
            "location, accessibility, notifications, security, date, language, network, data, nfc, developer, about, hotspot, airplane, dnd, " +
            "default apps, assistant.", mapOf("page" to T.S), listOf("page")), P) { a, _ ->
            jobj("opened" to start(settingsIntent(a.s("page"))), "page" to a.s("page"))
        }

        // ------------------------------------------------------------------------------------- buttons
        box.add(ToolSpec("press_button", "Press a phone button: home, back, recents, notifications, quick_settings, lock (locks the " +
            "screen), power_menu, enter (the keyboard's Enter key). Most need Artu's accessibility service.",
            mapOf("button" to T.enum("home", "back", "recents", "notifications", "quick_settings", "lock", "power_menu", "enter")),
            listOf("button")), P) { a, _ ->
            val b = a.s("button")
            if (b == "home" && acc == null) {
                return@add jobj("pressed" to b).also { start(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)) }
            }
            val s = needAccessibility()
            val ok = when (b) {
                "home" -> s.global(AccessibilityService.GLOBAL_ACTION_HOME)
                "back" -> s.global(AccessibilityService.GLOBAL_ACTION_BACK)
                "recents" -> s.global(AccessibilityService.GLOBAL_ACTION_RECENTS)
                "notifications" -> s.global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
                "quick_settings" -> s.global(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
                "lock" -> Build.VERSION.SDK_INT >= 28 && s.global(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
                "power_menu" -> s.global(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
                "enter" -> s.pressEnter()
                else -> false
            }
            if (ok) jobj("pressed" to b) else jobj("done" to false, "reason" to "the phone did not accept that button")
        }
        box.add(ToolSpec("screenshot", "Take a screenshot (Android saves it in Pictures/Screenshots). look=true also gives you the picture " +
            "to look at (Android 11+, for brains that can see pictures).", mapOf("look" to T.B), emptyList()), P) { a, _ ->
            val s = needAccessibility()
            if (Blocklist.isBlocked(s.frontPackage(), s.frontAppLabel(), e.settings)) return@add jobj("taken" to false, "reason" to "blocked: a money or password app is on screen")
            if (a.b("look")) {
                val bmp = s.capture() ?: return@add jobj("taken" to false, "reason" to "this Android version cannot give the picture to Artu")
                return@add MediaTools.lookAt(bmp, "screen").also { it["taken"] = true }
            }
            val ok = Build.VERSION.SDK_INT >= 28 && s.global(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
            jobj("taken" to ok, "where" to "Pictures/Screenshots")
        }

        // ------------------------------------------------------------------------------------- information
        box.add(ToolSpec("device_info", "The phone's battery, storage, memory, network, model and Android version. what: all (default) | battery | storage | network.",
            mapOf("what" to T.enum("all", "battery", "storage", "network")), emptyList()), P) { a, _ -> deviceInfo(a.s("what", "all")) }

        // ------------------------------------------------------------------------------------- alarms, timers, calendar
        box.add(ToolSpec("set_alarm", "Set an alarm in the clock app. hour 0-23, minute 0-59, optional label and days (e.g. 'mon,tue').",
            mapOf("hour" to T.N, "minute" to T.N, "label" to T.S, "days" to T.S), listOf("hour")), P) { a, _ ->
            val i = Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, (a.n("hour") ?: 7.0).toInt().coerceIn(0, 23))
                .putExtra(AlarmClock.EXTRA_MINUTES, (a.n("minute") ?: 0.0).toInt().coerceIn(0, 59)).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            if (a.s("label").isNotBlank()) i.putExtra(AlarmClock.EXTRA_MESSAGE, a.s("label"))
            val days = a.s("days").lowercase().split(Regex("[ ,;]+")).mapNotNull {
                mapOf("sun" to java.util.Calendar.SUNDAY, "mon" to java.util.Calendar.MONDAY, "tue" to java.util.Calendar.TUESDAY,
                    "wed" to java.util.Calendar.WEDNESDAY, "thu" to java.util.Calendar.THURSDAY, "fri" to java.util.Calendar.FRIDAY,
                    "sat" to java.util.Calendar.SATURDAY)[it.take(3)]
            }
            if (days.isNotEmpty()) i.putExtra(AlarmClock.EXTRA_DAYS, ArrayList(days))
            jobj("set" to start(i))
        }
        box.add(ToolSpec("set_timer", "Start a countdown timer in the clock app. seconds: its length.", mapOf("seconds" to T.N, "label" to T.S),
            listOf("seconds")), P) { a, _ ->
            val i = Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, (a.n("seconds") ?: 60.0).toInt().coerceIn(1, 86400))
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            if (a.s("label").isNotBlank()) i.putExtra(AlarmClock.EXTRA_MESSAGE, a.s("label"))
            jobj("set" to start(i))
        }
        box.add(ToolSpec("calendar_add", "Prepare a calendar event (the calendar app opens with everything filled in; the owner taps Save). " +
            "start/end: 'YYYY-MM-DD HH:MM'.", mapOf("title" to T.S, "start" to T.S, "end" to T.S, "location" to T.S, "notes" to T.S),
            listOf("title", "start")), P) { a, _ ->
            fun ms(t: String) = LocalDateTime.parse(t.trim().replace(" ", "T").let { if (it.length == 16) "$it:00" else it })
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val begin = try {
                ms(a.s("start"))
            } catch (ex: Exception) {
                return@add jobj("done" to false, "reason" to "write start as YYYY-MM-DD HH:MM")
            }
            val end = try {
                if (a.s("end").isBlank()) begin + 3_600_000 else ms(a.s("end"))
            } catch (ex: Exception) {
                begin + 3_600_000
            }
            val i = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.Events.TITLE, a.s("title")).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end).putExtra(CalendarContract.Events.EVENT_LOCATION, a.s("location"))
                .putExtra(CalendarContract.Events.DESCRIPTION, a.s("notes"))
            jobj("opened" to start(i), "note" to "The calendar is open with the event filled in: the owner taps Save.")
        }
    }

    private val QS_LABELS = mapOf(
        "wifi" to listOf("Wi-Fi", "Wi‑Fi", "WLAN", "Wifi", "Internet"),
        "bluetooth" to listOf("Bluetooth"),
        "airplane" to listOf("Airplane mode", "Aeroplane mode", "Flight mode", "Mode avion", "Mode Avion"),
        "location" to listOf("Location", "Localisation", "GPS", "Position", "Données de localisation"),
        "hotspot" to listOf("Hotspot", "Mobile hotspot", "Point d'accès", "Partage de connexion", "Partage connexion"),
        "mobile_data" to listOf("Mobile data", "Données mobiles", "Data", "Données"),
        "nfc" to listOf("NFC"),
        "dark_mode" to listOf("Dark theme", "Dark mode", "Thème sombre", "Mode sombre", "Mode nuit"),
    )

    private fun radio(kind: String, on: Boolean): Map<String, Any?> {
        val state = if (on) "on" else "off"
        if (kind == "wifi" && Build.VERSION.SDK_INT < 29 && legacyWifi(on)) return jobj("done" to true, "state" to state)
        if (kind == "bluetooth" && Build.VERSION.SDK_INT < 31 && legacyBluetooth(on)) return jobj("done" to true, "state" to state)
        acc?.let { s ->
            val r = try {
                s.toggleQuickSetting(QS_LABELS[kind] ?: emptyList(), on)
            } catch (ex: Exception) {
                null
            }
            if (r == true) return jobj("done" to true, "state" to state, "how" to "Quick Settings")
        }
        val panel = when (kind) {
            "wifi" -> if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "airplane" -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            "location" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            "hotspot" -> Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.TetherSettings"))
            "mobile_data" -> if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY) else Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
            "nfc" -> if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_NFC) else Intent(Settings.ACTION_NFC_SETTINGS)
            else -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
        }
        val opened = start(panel) || start(Intent(Settings.ACTION_WIRELESS_SETTINGS))
        return jobj("panel" to true, "opened" to opened, "wanted" to state,
            "note" to "Android does not let apps switch this by themselves. The switch is open on screen: the owner taps it" +
                (if (acc == null) " (with Artu's accessibility service on, Artu can flip it from Quick Settings)." else "."))
    }

    /** Android 8–9 still let apps switch Wi-Fi. */
    @Suppress("DEPRECATION")
    private fun legacyWifi(on: Boolean): Boolean = try {
        ctx.applicationContext.getSystemService(WifiManager::class.java)?.setWifiEnabled(on) == true
    } catch (ex: Exception) {
        false
    }

    /** Android 8–11 still let apps switch Bluetooth. */
    @Suppress("DEPRECATION", "MissingPermission")
    private fun legacyBluetooth(on: Boolean): Boolean = try {
        val ad = BluetoothAdapter.getDefaultAdapter()
        ad != null && (if (on) ad.enable() else ad.disable())
    } catch (ex: Exception) {
        false
    }

    private fun settingsIntent(page: String): Intent {
        val p = norm(page)
        return when (p) {
            "wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "display", "screen" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            "sound", "volume" -> Intent(Settings.ACTION_SOUND_SETTINGS)
            "battery" -> Intent(Intent.ACTION_POWER_USAGE_SUMMARY)
            "storage" -> Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
            "apps", "applications" -> Intent(Settings.ACTION_APPLICATION_SETTINGS)
            "location" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            "accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            "notifications" -> Intent("android.settings.NOTIFICATION_SETTINGS")
            "security" -> Intent(Settings.ACTION_SECURITY_SETTINGS)
            "date", "time" -> Intent(Settings.ACTION_DATE_SETTINGS)
            "language" -> Intent(Settings.ACTION_LOCALE_SETTINGS)
            "network" -> Intent(Settings.ACTION_WIRELESS_SETTINGS)
            "data" -> Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
            "nfc" -> Intent(Settings.ACTION_NFC_SETTINGS)
            "developer" -> Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            "about" -> Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)
            "hotspot" -> Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.TetherSettings"))
            "airplane" -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            "dnd" -> Intent("android.settings.ZEN_MODE_SETTINGS")
            "default apps" -> Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
            "assistant" -> Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
            else -> Intent(Settings.ACTION_SETTINGS)
        }.let { i -> if (i.resolveActivity(ctx.packageManager) != null) i else Intent(Settings.ACTION_SETTINGS) }
    }

    private fun deviceInfo(what: String): Map<String, Any?> {
        val out = jobj()
        if (what == "all" || what == "battery") {
            val bm = ctx.service<BatteryManager>()
            out["battery_percent"] = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            out["plugged_in"] = bm.isCharging
        }
        if (what == "all" || what == "storage") {
            val st = StatFs(Environment.getExternalStorageDirectory().path)
            out["storage_free"] = Files.humanSize(st.availableBytes)
            out["storage_total"] = Files.humanSize(st.totalBytes)
        }
        if (what == "all" || what == "network") {
            val cm = ctx.service<ConnectivityManager>()
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            out["network"] = when {
                caps == null -> "offline"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
                else -> "connected"
            }
        }
        if (what == "all") {
            val am = ctx.service<ActivityManager>()
            val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            out["memory_free"] = Files.humanSize(mi.availMem)
            out["memory_total"] = Files.humanSize(mi.totalMem)
            out["phone"] = "${Build.MANUFACTURER} ${Build.MODEL}"
            out["android"] = Build.VERSION.RELEASE
            out["apps_installed"] = apps().size
            out["has_flashlight"] = ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
        }
        return out
    }
}
