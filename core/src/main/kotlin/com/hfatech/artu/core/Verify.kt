package com.hfatech.artu.core

import java.io.File

/**
 * Self-checking (port of verify.py): Artu does not take a step's word for it, and does not let the brain say "done"
 * when it is not.
 *  1. outcome(): read what a tool answered. {"copied": false, "reason": …} counts as a failure too.
 *  2. recheck(): after a step that says it worked, look for ourselves (the file is really there and not empty…).
 *  3. audit(): when the brain wants to finish, compare what it says with what really happened.
 */
object Verify {
    val FLAGS = listOf("done", "ok", "success", "copied", "moved", "deleted", "written", "saved", "created", "downloaded",
        "installed", "uninstalled", "verified", "verified_running", "opened", "connected", "started", "scheduled", "shown",
        "approved", "sent", "applied", "changed", "played", "tapped", "typed", "renamed", "restored", "launched", "set")
    private val DECLINED = Regex("declined|owner said no|cancel+ed by the owner", RegexOption.IGNORE_CASE)
    val OUT_KEYS = listOf("path", "to", "saved", "file", "output", "dest", "folder", "zip", "created_path")
    val MAKES_FILES = setOf("copy_path", "move_path", "rename_path", "make_folder", "write_file", "zip_path", "unzip",
        "word_doc", "excel", "powerpoint", "download_file", "edit_text", "image_edit", "video_edit", "generate_image",
        "transcribe_audio", "make_chart", "render_pdf", "screenshot")
    val LOOK_ONLY = setOf("read_screen", "list_apps", "find_files", "read_file", "clipboard_get", "wait", "wait_for",
        "list_folder", "device_info", "read_document", "notify", "ask_user", "update_plan", "web_search", "web_fetch",
        "recall", "use_skill", "store_search", "find_downloads", "search_in_files", "list_changes", "propose_plan",
        "list_tasks", "more_tools", "delegate", "delegate_many", "view_image", "media_info", "list_plans", "list_lessons",
        "read_notifications", "find_contact", "list_trash", "app_info")

    /** Requests that ask Artu to DO something on the phone (a reply alone cannot do them). */
    private val ACTION = Regex(
        "^\\s*(?:(?:please|can you|could you|hey \\w+,?)\\s+)*(open|close|launch|start|turn (on|off)|switch (on|off)|set|mute|" +
            "unmute|create|delete|remove|move|copy|rename|download|install|uninstall|play|pause|stop|save|zip|unzip|" +
            "organi[sz]e|tidy|schedule|remind|lock|connect|disconnect|increase|decrease|lower|raise|call|send|text|" +
            "ouvre|ferme|lance|allume|[ée]teins|cr[ée]e|supprime|d[ée]place|copie|renomme|t[ée]l[ée]charge|installe|" +
            "joue|mets|range|rappelle|appelle|envoie)\\b", RegexOption.IGNORE_CASE)

    /** "ok", "failed" or "declined" (the owner said no: not a failure to retry). */
    fun outcome(name: String, result: Map<String, Any?>?): String {
        if (result == null) return "ok"
        if (DECLINED.containsMatchIn(result["reason"]?.toString() ?: "") || DECLINED.containsMatchIn(result["note"]?.toString() ?: "")) {
            return "declined"
        }
        if (result["answered"] == false && name == "ask_user") return "ok"
        if (name == "propose_plan" && result["approved"] == false && "give the steps" !in (result["reason"]?.toString() ?: "")) {
            return "declined"
        }
        if (truthy(result["error"])) return "failed"
        for (k in FLAGS) if (result[k] == false) return "failed"
        return "ok"
    }

    private fun existsOk(p: String): Boolean = try {
        val f = File(p)
        f.isDirectory || (f.isFile && f.length() > 0)
    } catch (e: Exception) {
        true // cannot tell: do not block
    }

    /** A second look after a step that says it worked. Returns "" (fine or cannot tell) or what is wrong. */
    fun recheck(name: String, args: Map<String, Any?>, result: Map<String, Any?>?): String {
        if (result == null || result["simulated"] == true) return ""
        try {
            if (name == "delete_path" && !args["path"]?.toString().isNullOrEmpty()) {
                val p = File(args["path"].toString())
                return if (p.exists()) "${p.name} is still there" else ""
            }
            if ((name == "move_path" || name == "rename_path") && !args["src"]?.toString().isNullOrEmpty()) {
                val s = File(args["src"].toString())
                val to = result["to"]?.toString()
                if (s.exists() && to != null && File(to).absolutePath != s.absolutePath) return "${s.name} is still in its old place"
            }
            if (name in MAKES_FILES) {
                for (k in OUT_KEYS) {
                    val v = result[k]
                    if (v is String && v.length > 2 && '/' in v) {
                        if (!existsOk(v)) return "${File(v).name} is not there (or is empty)"
                        break
                    }
                }
            }
        } catch (e: Exception) {
            return ""
        }
        return ""
    }

    /** The file a successful step made or changed (to show it to the owner), or null. */
    fun produced(name: String, result: Map<String, Any?>?): String? {
        if (name !in MAKES_FILES || name == "make_folder" || result == null) return null
        for (k in OUT_KEYS) {
            val v = result[k]
            if (v is String && v.length > 2 && '/' in v) {
                return try {
                    if (File(v).isFile) v else null
                } catch (e: Exception) {
                    null
                }
            }
        }
        return null
    }

    fun isAction(text: String?) = ACTION.containsMatchIn(text ?: "")

    /** steps of this request, in order. Returns the note for the brain, or "". */
    fun audit(request: String, claimsSuccess: Boolean, steps: List<Step>): String {
        if (!claimsSuccess) return ""
        val failed = ArrayList<Step>()
        for ((i, s) in steps.withIndex()) {
            if (s.state != "failed" || s.name in LOOK_ONLY) continue
            val later = steps.subList(i + 1, steps.size)
            if (later.any { x -> x.state == "ok" && (x.name == s.name || x.name !in LOOK_ONLY) }) continue
            failed.add(s)
        }
        if (failed.isNotEmpty()) {
            val lines = failed.take(4).joinToString("; ") { "${it.name} (${it.why.take(120)})" }
            return "CHECK BEFORE YOU FINISH: these steps did not work and nothing fixed them afterwards: $lines. Try ONE " +
                "other way now (a different tool or method), then check the result. If it still does not work, tell the " +
                "owner honestly what failed and end with RESULT: FAILED."
        }
        val did = steps.filter { it.name !in LOOK_ONLY && it.state == "ok" }
        if (isAction(request) && did.isEmpty() && steps.none { it.name == "ask_user" }) {
            return "CHECK BEFORE YOU FINISH: the owner asked you to DO something, but no step was run. Saying it is done " +
                "does not do it. Use your tools now. If it cannot be done, say so honestly and end with RESULT: FAILED."
        }
        return ""
    }
}
