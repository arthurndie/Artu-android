package com.hfatech.artu

import com.hfatech.artu.core.Files
import com.hfatech.artu.core.Json
import com.hfatech.artu.core.jobj
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The visible activity log (Settings → Activity): every step Artu took, with risky ones (messages, calls, deleting,
 * installing, money) marked, and every confirm card with your answer. Kept on the phone only (last 500 entries).
 */
class ActivityLog(private val file: File) {
    data class Entry(val time: String, val kind: String, val text: String, val risky: Boolean, val ok: Boolean?)

    companion object {
        val RISKY = setOf("send_message", "call_contact", "delete_path", "install_apk", "uninstall_app", "download_file", "move_path",
            "rename_path", "organize_files", "write_file", "edit_text", "store_add", "set_radio", "do_not_disturb", "tap", "type_text",
            "clipboard_set", "restore_trash", "undo_changes", "excel", "word_doc", "powerpoint")
    }

    private val lock = Any()
    private val fmt = SimpleDateFormat("dd MMM HH:mm:ss", Locale.US)

    fun add(kind: String, text: String, risky: Boolean = false, ok: Boolean? = null) = synchronized(lock) {
        val items = (Json.asList(Json.parseOrNull(Files.readOrNull(file))) ?: emptyList()).toMutableList()
        items.add(jobj("t" to fmt.format(Date()), "k" to kind, "x" to text.take(400), "r" to risky, "ok" to ok))
        Files.writeAtomic(file, Json.stringify(items.takeLast(500)))
    }

    fun entries(): List<Entry> = synchronized(lock) {
        (Json.asList(Json.parseOrNull(Files.readOrNull(file))) ?: emptyList()).mapNotNull { Json.asMap(it) }.map {
            Entry(it["t"].toString(), it["k"].toString(), it["x"].toString(), it["r"] == true, it["ok"] as? Boolean)
        }.reversed()
    }

    fun clear() = synchronized(lock) { file.delete() }
}
