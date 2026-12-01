package com.hfatech.artu.core

import java.io.File

/**
 * Files the owner attaches (picker or share sheet). The brain gets a note with their full paths; the chat shows only
 * "Attached: names" (port of ui.attachment_note / shown_request).
 */
object Attachments {
    val KINDS = mapOf(
        "picture" to setOf("jpg", "jpeg", "png", "webp", "bmp", "gif", "heic", "heif", "tif", "tiff"),
        "video" to setOf("mp4", "mkv", "mov", "avi", "webm", "3gp", "m4v"),
        "sound" to setOf("mp3", "wav", "m4a", "ogg", "flac", "aac", "opus", "amr"),
        "document" to setOf("pdf", "docx", "doc", "xlsx", "xls", "pptx", "ppt", "txt", "csv", "md", "rtf", "odt"),
    )

    fun kind(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return KINDS.entries.firstOrNull { ext in it.value }?.key ?: "file"
    }

    /** What is added to the message for the attached files. */
    fun note(paths: List<String>): String {
        if (paths.isEmpty()) return ""
        val lines = paths.map { p ->
            val f = File(p)
            val size = if (f.isFile) Files.humanSize(f.length()) else "?"
            "- $p (${kind(f.name)}, $size)"
        }
        return "\n\n[Files the owner attached:\n" + lines.joinToString("\n") + "\n]"
    }

    private val NOTE = Regex("\\n*\\[Files the owner attached:\\n(.*?)\\n]\\s*$", RegexOption.DOT_MATCHES_ALL)

    /** In the chat, attached files show as a short line with their names, not the note sent to the brain. */
    fun shown(text: String, attachedWord: String = "Attached"): String {
        val m = NOTE.find(text) ?: return text
        val names = m.groupValues[1].lines().filter { it.startsWith("- ") }.map { line ->
            File(line.substring(2).trim().replace(Regex("\\s+\\([^()]*\\)\\s*$"), "")).name
        }
        val before = text.substring(0, m.range.first).trimEnd()
        return (if (before.isEmpty()) "" else "$before\n") + "$attachedWord: " + names.joinToString(", ")
    }

    /** When several requests run at once, each answer says which request it belongs to: “open whats…” — */
    fun tag(request: String): String {
        val words = request.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return "“" + words.take(5).joinToString(" ") + (if (words.size > 5) "…" else "") + "” — "
    }
}
