@file:Suppress("ktlint:standard:max-line-length") // long prompt texts, patterns and signed test data

package com.hfatech.artu.tools

import android.view.accessibility.AccessibilityNodeInfo
import com.hfatech.artu.Engine
import com.hfatech.artu.access.ArtuAccessibilityService
import com.hfatech.artu.core.Lang
import com.hfatech.artu.core.NeedsAccess
import com.hfatech.artu.core.RequestContext
import com.hfatech.artu.core.T
import com.hfatech.artu.core.ToolSpec
import com.hfatech.artu.core.b
import com.hfatech.artu.core.jobj
import com.hfatech.artu.core.n
import com.hfatech.artu.core.s
import com.hfatech.artu.security.Blocklist

/**
 * Generic screen automation through Artu's accessibility service: read the screen, tap, type, scroll, wait for
 * something to appear. This is how "open Telegram, search for an anime and download it" works. Never inside money or
 * password apps, never into password fields; buttons that pay, send, delete or install ask the owner first.
 */
class ScreenTools(private val e: Engine) {
    private val box = e.toolbox
    private val P = setOf("phone")
    private val SENSITIVE = Regex("\\b(pay|buy|purchase|order|checkout|place order|confirm|delete|remove|send|submit|transfer|subscribe|" +
        "donate|install|uninstall|acheter|payer|commander|confirmer|supprimer|envoyer|valider|s'abonner|transf[ée]rer|installer|d[ée]sinstaller)\\b",
        RegexOption.IGNORE_CASE)

    private fun service(): ArtuAccessibilityService {
        val s = ArtuAccessibilityService.instance
            ?: throw NeedsAccess("accessibility", "Artu's accessibility service is off. Turn it on in Settings → Permissions (Accessibility).")
        if (Blocklist.isBlocked(s.frontPackage(), s.frontAppLabel(), e.settings)) {
            throw SecurityException("blocked: ${s.frontAppLabel()} is a money, banking or password app. Artu never reads, taps or types " +
                "inside those apps: the owner does that part himself.")
        }
        return s
    }

    private fun describe(n: AccessibilityNodeInfo) = (n.text ?: n.contentDescription ?: n.viewIdResourceName ?: "").toString().take(80)

    fun register() {
        box.add(ToolSpec("read_screen", "Read what is on the phone's screen now: the app, then numbered lines like “3. [button] Send”. " +
            "picture=true also gives you a picture of the screen (Android 11+, for brains that can see pictures).",
            mapOf("picture" to T.B), emptyList()), P) { a, _ ->
            val s = service()
            val out = LinkedHashMap(s.readScreen())
            if (a.b("picture")) s.capture()?.let { bmp -> MediaTools.lookAt(bmp, "screen")["_image_b64"]?.let { out["_image_b64"] = it } }
            out
        }
        box.add(ToolSpec("tap", "Tap something on the screen: text = the words on it (or its description), or number = its number from " +
            "read_screen, or x and y in pixels. Buttons that pay, send, delete or install ask the owner first.",
            mapOf("text" to T.S, "number" to T.N, "x" to T.N, "y" to T.N), emptyList()), P) { a, ctx ->
            val s = service()
            val x = a.n("x")
            val y = a.n("y")
            if (x != null && y != null && a.s("text").isBlank() && a.n("number") == null) {
                return@add jobj("tapped" to s.tapAt(x.toFloat(), y.toFloat()), "at" to "${x.toInt()},${y.toInt()}")
            }
            val node = a.n("number")?.let { s.byNumber(it.toInt()) } ?: if (a.s("text").isNotBlank()) s.find(a.s("text")) else null
            if (node == null) return@add jobj("tapped" to false, "reason" to "nothing on screen matches “${a.s("text").ifBlank { a.s("number") }}”. Use read_screen to see what is there.")
            val label = describe(node)
            if (SENSITIVE.containsMatchIn(label) && !confirmTap(ctx, label, s.frontAppLabel())) return@add jobj("tapped" to false, "reason" to "owner declined")
            jobj("tapped" to s.click(node), "on" to label)
        }
        box.add(ToolSpec("type_text", "Type text into a field on the screen: the field named by field (its label or hint), or the field " +
            "that has the cursor. Never for passwords, PIN codes or card numbers.", mapOf("text" to T.S, "field" to T.S, "enter" to T.B),
            listOf("text")), P) { a, _ ->
            val s = service()
            val f = s.field(a.s("field").ifBlank { null }) ?: return@add jobj("typed" to false, "reason" to "no text field on screen. Tap the search icon or the box first.")
            if (f.isPassword || Regex("pass|pin|cvv|cvc|card", RegexOption.IGNORE_CASE).containsMatchIn(f.viewIdResourceName ?: "")) {
                return@add jobj("typed" to false, "reason" to "I never type passwords, PIN codes or card numbers. The owner types this one.")
            }
            val ok = s.setText(f, a.s("text"))
            if (ok && a.b("enter")) s.pressEnter()
            jobj("typed" to ok, "into" to describe(f))
        }
        box.add(ToolSpec("scroll", "Scroll the screen: down, up, left or right.", mapOf("direction" to T.enum("down", "up", "left", "right")),
            listOf("direction")), P) { a, _ -> jobj("scrolled" to service().scroll(a.s("direction")), "direction" to a.s("direction")) }
        box.add(ToolSpec("wait_for", "Wait until some words appear on the screen (max 20 seconds), e.g. after opening an app.",
            mapOf("text" to T.S, "seconds" to T.N), listOf("text")), P) { a, ctx ->
            val end = System.currentTimeMillis() + ((a.n("seconds") ?: 8.0).coerceIn(1.0, 20.0) * 1000).toLong()
            val s = ArtuAccessibilityService.instance ?: throw NeedsAccess("accessibility", "Artu's accessibility service is off.")
            while (System.currentTimeMillis() < end && !ctx.cancelled) {
                if (s.find(a.s("text")) != null) return@add jobj("found" to true, "app" to s.frontAppLabel())
                Thread.sleep(400)
            }
            jobj("found" to false, "app" to s.frontAppLabel(), "reason" to "“${a.s("text")}” did not appear")
        }
    }

    private fun confirmTap(ctx: RequestContext, label: String, app: String): Boolean {
        val q = if (ctx.lang == "fr") "Toucher « $label » dans $app ?" else "Tap “$label” in $app?"
        return ctx.owner.confirm(q, always = true)
    }

    @Suppress("unused")
    private fun plain(s: String) = Lang.plain(s)
}
