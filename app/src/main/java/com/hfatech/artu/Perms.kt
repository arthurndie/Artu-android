package com.hfatech.artu

import android.Manifest
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hfatech.artu.access.ArtuAccessibilityService
import com.hfatech.artu.notify.ArtuNotificationListener

/**
 * Every permission and special access Artu can use: is it granted, and which system screen turns it on.
 * Shown in Settings → Permissions and in the first-run steps, each with a plain explanation.
 */
object Perms {
    enum class Kind { RUNTIME, SCREEN }

    data class Item(val key: String, val title: Int, val why: Int, val kind: Kind, val runtime: Array<String> = emptyArray(), val optional: Boolean = true)

    val ALL: List<Item> by lazy {
        listOfNotNull(
            Item("microphone", R.string.perm_mic, R.string.perm_mic_why, Kind.RUNTIME, arrayOf(Manifest.permission.RECORD_AUDIO), optional = false),
            if (Build.VERSION.SDK_INT >= 33) Item("notifications", R.string.perm_notif, R.string.perm_notif_why, Kind.RUNTIME,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS), optional = false) else null,
            Item("accessibility", R.string.perm_access, R.string.perm_access_why, Kind.SCREEN),
            Item("notifications_access", R.string.perm_notif_access, R.string.perm_notif_access_why, Kind.SCREEN),
            Item("all_files", R.string.perm_files, R.string.perm_files_why, Kind.SCREEN),
            Item("overlay", R.string.perm_overlay, R.string.perm_overlay_why, Kind.SCREEN),
            Item("write_settings", R.string.perm_write_settings, R.string.perm_write_settings_why, Kind.SCREEN),
            Item("dnd", R.string.perm_dnd, R.string.perm_dnd_why, Kind.SCREEN),
            Item("contacts", R.string.perm_contacts, R.string.perm_contacts_why, Kind.RUNTIME, arrayOf(Manifest.permission.READ_CONTACTS)),
            Item("phone", R.string.perm_phone, R.string.perm_phone_why, Kind.RUNTIME, arrayOf(Manifest.permission.CALL_PHONE)),
            Item("sms", R.string.perm_sms, R.string.perm_sms_why, Kind.RUNTIME, arrayOf(Manifest.permission.SEND_SMS)),
            Item("install", R.string.perm_install, R.string.perm_install_why, Kind.SCREEN),
            Item("assistant", R.string.perm_assistant, R.string.perm_assistant_why, Kind.SCREEN),
            Item("battery", R.string.perm_battery, R.string.perm_battery_why, Kind.SCREEN),
        )
    }

    fun granted(context: Context, key: String): Boolean = when (key) {
        "microphone" -> has(context, Manifest.permission.RECORD_AUDIO)
        "notifications" -> Build.VERSION.SDK_INT < 33 || has(context, Manifest.permission.POST_NOTIFICATIONS)
        "accessibility" -> ArtuAccessibilityService.isEnabled(context)
        "notifications_access" -> NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        "all_files" -> hasAllFiles(context)
        "overlay" -> Settings.canDrawOverlays(context)
        "write_settings" -> Settings.System.canWrite(context)
        "dnd" -> context.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true
        "contacts" -> has(context, Manifest.permission.READ_CONTACTS)
        "phone" -> has(context, Manifest.permission.CALL_PHONE)
        "sms" -> has(context, Manifest.permission.SEND_SMS)
        "install" -> context.packageManager.canRequestPackageInstalls()
        "assistant" -> isDefaultAssistant(context)
        "battery" -> context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true
        else -> false
    }

    fun has(context: Context, permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun hasAllFiles(context: Context): Boolean = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
    else has(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)

    fun isDefaultAssistant(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = context.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) return rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)
        }
        val current = Settings.Secure.getString(context.contentResolver, "voice_interaction_service") ?: ""
        return current.startsWith(context.packageName + "/")
    }

    /** The system screen where the owner turns this access on. */
    fun screen(context: Context, key: String): Intent {
        val pkg = Uri.parse("package:" + context.packageName)
        return when (key) {
            "accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).also {
                val cn = ComponentName(context, ArtuAccessibilityService::class.java).flattenToString()
                it.putExtra(":settings:fragment_args_key", cn)
            }
            "notifications_access" -> if (Build.VERSION.SDK_INT >= 30) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(context, ArtuNotificationListener::class.java).flattenToString(),
                )
            } else {
                Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
            }
            "all_files" -> if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg)
            else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
            "overlay" -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)
            "write_settings" -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkg)
            "dnd" -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            "install" -> Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkg)
            "assistant" -> Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)
            "battery" -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
            else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Some phones (XOS among them) hide a screen: fall back to Artu's app page. */
    fun open(context: Context, key: String) {
        val i = screen(context, key)
        try {
            context.startActivity(i)
        } catch (e: Exception) {
            val fallback = if (key == "assistant") Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS) else
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
            try {
                context.startActivity(fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e2: Exception) {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}
