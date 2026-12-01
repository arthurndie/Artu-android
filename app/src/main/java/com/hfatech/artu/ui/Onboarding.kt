package com.hfatech.artu.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hfatech.artu.Engine
import com.hfatech.artu.LocaleHelper
import com.hfatech.artu.Perms
import com.hfatech.artu.R
import com.hfatech.artu.core.Brains
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** First run, in five short steps: welcome → language → a brain → permissions → (optional) default assistant. */
@Composable
fun Onboarding(engine: Engine, resumeTick: Int, requestRuntime: (Array<String>) -> Unit, onDone: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var accepted by rememberSaveable { mutableStateOf(engine.settings.bool("ACCEPTED_TERMS")) }
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().background(C.BG).statusBarsPadding().navigationBarsPadding().padding(20.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            (0..4).forEach { i -> Text(if (i <= step) "●" else "○", color = if (i <= step) C.ACCENT else C.LINE, modifier = Modifier.padding(4.dp)) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            when (step) {
                0 -> {
                    Spacer(Modifier.height(20.dp))
                    Orb("happy", 150.dp)
                    Title(stringResource(R.string.ob_welcome))
                    Body(stringResource(R.string.ob_welcome_text))
                    Card {
                        Muted(stringResource(R.string.ob_disclosure), 13)
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { accepted = !accepted }) {
                            Checkbox(checked = accepted, onCheckedChange = { accepted = it })
                            Text(stringResource(R.string.ob_accept), color = C.INK, fontSize = 14.sp)
                        }
                    }
                }
                1 -> {
                    Orb("idle", 100.dp)
                    Title(stringResource(R.string.ob_language))
                    Card {
                        Choice(listOf("auto" to stringResource(R.string.lang_auto), "en" to "English", "fr" to "Français"), engine.settings.str("UI_LANG").ifBlank { "auto" }) {
                            engine.settings.save("UI_LANG" to it, "VOICE_LANG" to it)
                            LocaleHelper.apply(it)
                        }
                    }
                }
                2 -> {
                    Orb("thinking", 100.dp)
                    Title(stringResource(R.string.ob_brain))
                    Body(stringResource(R.string.ob_brain_text))
                    Card { ActivationBlock(engine) }
                    Body(stringResource(R.string.ob_or_key))
                    OwnKey(engine)
                }
                3 -> {
                    Orb("listening", 100.dp)
                    Title(stringResource(R.string.ob_permissions))
                    Body(stringResource(R.string.ob_permissions_text))
                    androidx.compose.runtime.key(resumeTick) {
                        PermissionList(engine, requestRuntime, setOf("microphone", "notifications", "accessibility", "notifications_access", "all_files", "battery"))
                    }
                }
                else -> {
                    Orb("happy", 120.dp)
                    Title(stringResource(R.string.ob_assistant))
                    Body(stringResource(R.string.ob_assistant_text))
                    androidx.compose.runtime.key(resumeTick) {
                        val isDefault = Perms.granted(ctx, "assistant")
                        Text(if (isDefault) stringResource(R.string.granted) else stringResource(R.string.not_granted_optional), color = if (isDefault) C.MINT else C.ORANGE)
                        Button(stringResource(R.string.ob_make_default), primary = true) { Perms.open(ctx, "assistant") }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (step > 0) Button(stringResource(R.string.back)) { step-- } else Spacer(Modifier.height(1.dp))
            Button(if (step < 4) stringResource(R.string.next) else stringResource(R.string.ob_start), primary = true, enabled = step != 0 || accepted) {
                if (step == 0) {
                    engine.settings.save("ACCEPTED_TERMS" to true)
                    engine.daily()
                }
                if (step < 4) step++ else {
                    engine.settings.save("ONBOARDED" to true)
                    onDone()
                }
            }
        }
    }
}

@Composable
private fun Title(t: String) = Text(t, color = C.INK, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))

@Composable
private fun Body(t: String) = Text(t, color = C.MUTED, fontSize = 14.sp, modifier = Modifier.padding(vertical = 6.dp))

/** Your own key for one of the usual providers (Groq and Gemini have free tiers). */
@Composable
private fun OwnKey(engine: Engine) {
    val scope = rememberCoroutineScope()
    var provider by remember { mutableStateOf("groq") }
    var key by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    Card {
        Choice(listOf("groq", "gemini", "openai", "claude", "deepseek", "openrouter").map { it to (Brains.find(it)?.label ?: it) }, provider) { provider = it }
        Field(key, { key = it }, stringResource(R.string.api_key), secret = true)
        Button(stringResource(R.string.save_and_test), primary = true, enabled = key.isNotBlank()) {
            val cfg = Brains.find(provider) ?: return@Button
            engine.vault.put(cfg.keyName!!, key)
            key = ""
            if (provider == "groq" && engine.settings.strMap("MODELS")["groq"] == null) {
                engine.settings.save("MODELS" to engine.settings.strMap("MODELS") + ("groq" to "openai/gpt-oss-120b"))
            }
            if (provider == "gemini" && engine.settings.strMap("MODELS")["gemini"] == null) {
                engine.settings.save("MODELS" to engine.settings.strMap("MODELS") + ("gemini" to "gemini-2.5-flash"))
            }
            if (provider == "openai" && engine.settings.strMap("MODELS")["openai"] == null) {
                engine.settings.save("MODELS" to engine.settings.strMap("MODELS") + ("openai" to "gpt-4.1-mini"))
            }
            scope.launch {
                val (ok, m) = withContext(Dispatchers.IO) { engine.testBrain(provider) }
                msg = (if (ok) "✓ " else "✗ ") + m
            }
        }
        msg?.let { Text(it, color = C.INK, fontSize = 13.sp) }
    }
}
