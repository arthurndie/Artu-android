@file:Suppress("ktlint:standard:max-line-length") // long prompt texts, patterns and signed test data

package com.hfatech.artu.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hfatech.artu.Engine
import com.hfatech.artu.LocaleHelper
import com.hfatech.artu.Perms
import com.hfatech.artu.R
import com.hfatech.artu.core.BrainConfig
import com.hfatech.artu.core.Brains
import com.hfatech.artu.core.Distribution
import com.hfatech.artu.core.Helpers
import com.hfatech.artu.core.Skills
import com.hfatech.artu.overlay.OrbOverlayService
import com.hfatech.artu.security.KeyVault
import com.hfatech.artu.voice.HandsFreeService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ------------------------------------------------------------------------------------------------ small building blocks
@Composable
fun Section(title: String) {
    Text(title.uppercase(), color = C.ACCENT, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
        modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
}

@Composable
fun Card(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(C.CARD).padding(12.dp)) { content() }
}

@Composable
fun Muted(text: String, size: Int = 12) = Text(text, color = C.MUTED, fontSize = size.sp)

@Composable
fun Toggle(title: String, note: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) C.INK else C.MUTED, fontSize = 15.sp)
            if (note != null) Muted(note)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = C.ACCENT))
    }
}

@Composable
fun Choice(options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    Column {
        options.forEach { (value, label) ->
            Row(Modifier.fillMaxWidth().clickable { onPick(value) }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = value == selected, onClick = { onPick(value) })
                Text(label, color = C.INK)
            }
        }
    }
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, label: String, secret: Boolean = false, modifier: Modifier = Modifier.fillMaxWidth()) {
    OutlinedTextField(value, onChange, modifier = modifier, label = { Text(label) }, singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = if (secret) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = C.FIELD, unfocusedContainerColor = C.FIELD, focusedBorderColor = C.ACCENT,
            unfocusedBorderColor = C.LINE, focusedTextColor = C.INK, unfocusedTextColor = C.INK, focusedLabelColor = C.ACCENT, unfocusedLabelColor = C.MUTED))
}

@Composable
fun Button(text: String, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Text(text, color = if (enabled) Color.White else C.MUTED, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
        modifier = Modifier.padding(end = 8.dp, top = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(if (primary && enabled) C.PRIMARY else androidx.compose.ui.graphics.SolidColor(C.BTN))
            .clickable(enabled = enabled) { onClick() }.padding(horizontal = 14.dp, vertical = 9.dp))
}

@Composable
fun TopBar(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = C.INK) }
        Text(title, color = C.INK, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

// ------------------------------------------------------------------------------------------------ settings
@Composable
fun SettingsScreen(engine: Engine, resumeTick: Int, onBack: () -> Unit, onActivity: () -> Unit, requestRuntime: (Array<String>) -> Unit) {
    BackHandler(onBack = onBack)
    val s = engine.settings
    var tick by remember { mutableIntStateOf(0) }
    fun set(k: String, v: Any?) {
        s.save(k to v)
        engine.agent.resetBrains()
        tick++
    }
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().background(C.BG).statusBarsPadding().navigationBarsPadding()) {
        TopBar(stringResource(R.string.settings), onBack)
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
            item(key = "lang" + tick) {
                Section(stringResource(R.string.sec_language))
                Card {
                    Choice(listOf("auto" to stringResource(R.string.lang_auto), "en" to "English", "fr" to "Français"), s.str("UI_LANG").ifBlank { "auto" }) {
                        set("UI_LANG", it)
                        LocaleHelper.apply(it)
                    }
                }
            }
            item(key = "brains") {
                Section(stringResource(R.string.sec_brains))
                Muted(stringResource(R.string.brains_note))
                BrainsSection(engine)
            }
            item(key = "voice" + tick) {
                Section(stringResource(R.string.sec_voice))
                Card {
                    Text(stringResource(R.string.voice_lang), color = C.INK)
                    Choice(listOf("auto" to stringResource(R.string.lang_auto), "en" to "English", "fr" to "Français"), s.str("VOICE_LANG").ifBlank { "auto" }) { set("VOICE_LANG", it) }
                    Toggle(stringResource(R.string.speak_replies), null, s.bool("SPEAK_REPLIES")) { set("SPEAK_REPLIES", it) }
                    Toggle(stringResource(R.string.follow_up), stringResource(R.string.follow_up_note), s.bool("FOLLOW_UP")) { set("FOLLOW_UP", it) }
                    Toggle(stringResource(R.string.voice_approve), stringResource(R.string.voice_approve_note), s.bool("VOICE_APPROVE")) { set("VOICE_APPROVE", it) }
                    Text(stringResource(R.string.speech_rate, String.format("%.1f", s.dbl("SPEECH_RATE"))), color = C.INK, modifier = Modifier.padding(top = 8.dp))
                    Slider(value = s.dbl("SPEECH_RATE").toFloat(), onValueChange = { set("SPEECH_RATE", Math.round(it * 10) / 10.0) }, valueRange = 0.5f..2f)
                    VoicePicker(engine) { set("VOICE_NAME", it) }
                    var wakeName by remember { mutableStateOf(s.name) }
                    Field(wakeName, { wakeName = it.take(20) }, stringResource(R.string.assistant_name))
                    Muted(stringResource(R.string.assistant_name_note))
                    Button(stringResource(R.string.save)) { set("NAME", wakeName.trim().ifBlank { "Artu" }) }
                    Toggle(stringResource(R.string.hands_free), stringResource(R.string.hands_free_note), s.bool("HANDS_FREE"),
                        enabled = Perms.granted(ctx, "microphone")) { on ->
                        set("HANDS_FREE", on)
                        if (on) HandsFreeService.start(ctx) else HandsFreeService.stop(ctx)
                    }
                    Toggle(stringResource(R.string.floating_orb), stringResource(R.string.floating_orb_note), s.bool("ORB_OVERLAY")) { on ->
                        if (on && !Perms.granted(ctx, "overlay")) {
                            Perms.open(ctx, "overlay")
                        } else {
                            set("ORB_OVERLAY", on)
                            if (on) OrbOverlayService.start(ctx) else OrbOverlayService.stop(ctx)
                        }
                    }
                }
            }
            item(key = "smart" + tick) {
                Section(stringResource(R.string.sec_smarter))
                Card {
                    Toggle(stringResource(R.string.smart_routing), stringResource(R.string.smart_routing_note), s.bool("SMART_ROUTING")) { set("SMART_ROUTING", it) }
                    Toggle(stringResource(R.string.self_check), stringResource(R.string.self_check_note), s.bool("SELF_CHECK")) { set("SELF_CHECK", it) }
                    Toggle(stringResource(R.string.learn), stringResource(R.string.learn_note), s.bool("LEARN")) { set("LEARN", it) }
                    Toggle(stringResource(R.string.suggest), null, s.bool("SUGGEST")) { set("SUGGEST", it) }
                    Toggle(stringResource(R.string.show_tokens), null, s.bool("SHOW_TOKENS")) { set("SHOW_TOKENS", it) }
                    Toggle(stringResource(R.string.fast_commands), stringResource(R.string.fast_commands_note), s.bool("FAST_COMMANDS")) { set("FAST_COMMANDS", it) }
                    Toggle(stringResource(R.string.plan_first), stringResource(R.string.plan_first_note), s.bool("PLAN_FIRST")) { set("PLAN_FIRST", it) }
                    Toggle(stringResource(R.string.routines), stringResource(R.string.routines_note), s.bool("ROUTINES")) { set("ROUTINES", it) }
                    Text(stringResource(R.string.parallel, s.parallel), color = C.INK, modifier = Modifier.padding(top = 8.dp))
                    Slider(value = s.parallel.toFloat(), onValueChange = { set("PARALLEL", it.toLong().coerceIn(1, 3)) }, valueRange = 1f..3f, steps = 1)
                    Muted(engine.usage.todaySummary(LocaleHelper.current(ctx, s)))
                }
                LessonsCard(engine)
                HelpersCard(engine)
            }
            item(key = "perms" + resumeTick) {
                Section(stringResource(R.string.sec_permissions))
                PermissionList(engine, requestRuntime)
            }
            item(key = "privacy" + tick) {
                Section(stringResource(R.string.sec_privacy))
                Card {
                    Muted(stringResource(R.string.privacy_text), 13)
                    Spacer(Modifier.height(8.dp))
                    Toggle(stringResource(R.string.share_stats), if (Distribution.STATS_URL.isBlank()) stringResource(R.string.share_stats_off) else stringResource(R.string.share_stats_note),
                        s.bool("SHARE_STATS"), enabled = Distribution.STATS_URL.isNotBlank()) { set("SHARE_STATS", it) }
                    Text(stringResource(R.string.approvals), color = C.INK, modifier = Modifier.padding(top = 8.dp))
                    Choice(listOf("risky" to stringResource(R.string.approve_risky), "all" to stringResource(R.string.approve_all)), s.approvalMode) { set("APPROVAL_MODE", it) }
                    Muted(stringResource(R.string.always_ask_note))
                    var extra by remember { mutableStateOf(s.strList("EXTRA_BLOCKED_APPS").joinToString(", ")) }
                    Field(extra, { extra = it }, stringResource(R.string.extra_blocked))
                    Button(stringResource(R.string.save)) { set("EXTRA_BLOCKED_APPS", extra.split(",").map { it.trim() }.filter { it.isNotEmpty() }) }
                    Button(stringResource(R.string.activity_log)) { onActivity() }
                }
            }
            item(key = "skills") {
                Section(stringResource(R.string.sec_skills))
                SkillsCard(engine)
            }
            item(key = "about") {
                Section(stringResource(R.string.sec_about))
                AboutCard(engine)
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

@Composable
private fun VoicePicker(engine: Engine, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val voices = remember { engine.mouth.voices() }
    val current = engine.settings.str("VOICE_NAME")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.tts_voice) + ": " + current.ifBlank { stringResource(R.string.voice_auto) }, color = C.INK, modifier = Modifier.weight(1f), fontSize = 14.sp)
        TextButton(onClick = { open = true }) { Text(stringResource(R.string.change), color = C.ACCENT) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.voice_auto)) }, onClick = { onPick(""); open = false })
            voices.take(40).forEach { (name, lang) ->
                DropdownMenuItem(text = { Text("$name ($lang)") }, onClick = { onPick(name); open = false; engine.mouth.say(if (lang.startsWith("fr")) "Bonjour, je suis Artu." else "Hello, I am Artu.") })
            }
        }
    }
}

// ------------------------------------------------------------------------------------------------ brains
@Composable
private fun BrainsSection(engine: Engine) {
    val order = remember { mutableStateListOf(*engine.settings.brainOrder().toTypedArray()) }
    fun saveOrder() {
        engine.settings.save("BRAIN_ORDER" to order.toList())
        engine.agent.resetBrains()
    }
    Column {
        order.forEachIndexed { i, name ->
            val cfg = Brains.find(name) ?: return@forEachIndexed
            BrainCard(engine, cfg, i, order.size, onUp = {
                if (i > 0) {
                    order.removeAt(i)
                    order.add(i - 1, name)
                    saveOrder()
                }
            }, onDown = {
                if (i < order.size - 1) {
                    order.removeAt(i)
                    order.add(i + 1, name)
                    saveOrder()
                }
            })
        }
    }
}

@Composable
private fun BrainCard(engine: Engine, cfg: BrainConfig, index: Int, count: Int, onUp: () -> Unit, onDown: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val s = engine.settings
    var open by remember { mutableStateOf(index == 0) }
    var key by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(s.model(cfg)) }
    var url by remember { mutableStateOf(if (cfg.custom) s.str("CUSTOM_URL") else s.str("LOCAL_URL")) }
    var result by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var menu by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(engine.brains.firstOrNull { it.name == cfg.name }?.available() == true) }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(C.CARD)
        .border(1.dp, if (ready) C.LINE else Color.Transparent, RoundedCornerShape(14.dp)).padding(12.dp)) {
        Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) {
            Text("${index + 1}.", color = C.MUTED, modifier = Modifier.padding(end = 6.dp))
            Column(Modifier.weight(1f)) {
                Text(cfg.label, color = C.INK, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(if (ready) stringResource(R.string.brain_ready, model.ifBlank { "?" }) else stringResource(R.string.brain_not_ready),
                    color = if (ready) C.MINT else C.MUTED, fontSize = 12.sp)
            }
            IconButton(onClick = onUp, enabled = index > 0) { Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.move_up), tint = C.MUTED) }
            IconButton(onClick = onDown, enabled = index < count - 1) { Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.move_down), tint = C.MUTED) }
        }
        if (!open) return@Column
        if (cfg.managed) {
            ActivationBlock(engine) { ready = engine.brains.firstOrNull { it.name == cfg.name }?.available() == true }
        } else {
            if (cfg.custom || cfg.local) {
                Field(url, { url = it }, if (cfg.local) stringResource(R.string.ollama_url) else stringResource(R.string.custom_url))
            }
            if (cfg.keyName != null) {
                val hint = engine.vault.hint(cfg.keyName!!)
                Field(key, { key = it }, if (hint.isBlank()) stringResource(R.string.api_key) else stringResource(R.string.api_key_saved, hint), secret = true)
                if (cfg.site.isNotBlank()) {
                    Text(stringResource(R.string.get_key_at, cfg.site), color = C.ACCENT, fontSize = 12.sp, modifier = Modifier.clickable { openUrl(ctx, "https://" + cfg.site) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Field(model, { model = it }, stringResource(R.string.model), modifier = Modifier.weight(1f))
                if (models.isNotEmpty()) {
                    TextButton(onClick = { menu = true }) { Text(stringResource(R.string.pick), color = C.ACCENT) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        models.take(60).forEach { m -> DropdownMenuItem(text = { Text(m) }, onClick = { model = m; menu = false }) }
                    }
                }
            }
            var vision by remember { mutableStateOf(s.vision(cfg)) }
            Toggle(stringResource(R.string.vision), stringResource(R.string.vision_note), vision) { on ->
                vision = on
                s.save("VISION" to LinkedHashMap(s.strMap("VISION")).also { it[cfg.name] = on })
            }
            Row {
                Button(stringResource(R.string.save), primary = true) {
                    if (key.isNotBlank()) engine.vault.put(cfg.keyName!!, key)
                    key = ""
                    val models0 = LinkedHashMap(s.strMap("MODELS"))
                    models0[cfg.name] = model.trim()
                    s.save("MODELS" to models0)
                    if (cfg.custom) s.save("CUSTOM_URL" to url.trim())
                    if (cfg.local) s.save("LOCAL_URL" to url.trim())
                    engine.agent.resetBrains()
                    ready = engine.brains.firstOrNull { it.name == cfg.name }?.available() == true
                    result = ctx.getString(R.string.saved)
                }
                Button(if (testing) stringResource(R.string.testing) else stringResource(R.string.test), enabled = !testing) {
                    testing = true
                    scope.launch {
                        val (ok, msg) = withContext(Dispatchers.IO) { engine.testBrain(cfg.name) }
                        models = withContext(Dispatchers.IO) { engine.models(cfg.name) }
                        result = (if (ok) "✓ " else "✗ ") + msg
                        testing = false
                    }
                }
                if (cfg.keyName != null && engine.vault.has(cfg.keyName!!)) {
                    Button(stringResource(R.string.remove_key)) {
                        engine.vault.put(cfg.keyName!!, null)
                        ready = false
                        result = ctx.getString(R.string.key_removed)
                    }
                }
            }
        }
        result?.let { Text(it, color = C.MUTED, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
    }
}

/** The free built-in brain: activation with a passkey from the HFA Tech website (same as the desktop). */
@Composable
fun ActivationBlock(engine: Engine, onChanged: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var passkey by remember { mutableStateOf("") }
    var email by remember { mutableStateOf(engine.settings.str("CONTACT")) }
    var msg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val active = engine.settings.bool("ACTIVATED") && engine.vault.has(KeyVault.RELAY)
    Column {
        Text(if (active) stringResource(R.string.activated) else stringResource(R.string.not_activated), color = if (active) C.MINT else C.ORANGE, fontSize = 13.sp)
        Muted(stringResource(R.string.activation_note))
        if (!active) {
            Field(passkey, { passkey = it.uppercase() }, stringResource(R.string.passkey))
            Field(email, { email = it }, stringResource(R.string.contact_optional))
            Row {
                Button(if (busy) stringResource(R.string.working) else stringResource(R.string.activate), primary = true, enabled = !busy && passkey.isNotBlank()) {
                    busy = true
                    scope.launch {
                        val (ok, m) = withContext(Dispatchers.IO) { engine.community.activate(passkey, email) }
                        msg = m.ifBlank { if (ok) ctx.getString(R.string.activated) else ctx.getString(R.string.not_activated) }
                        busy = false
                        onChanged()
                    }
                }
                Button(stringResource(R.string.get_free_key)) { openUrl(ctx, Distribution.SERVER + "/get-key/") }
            }
        }
        msg?.let { Text(it, color = C.INK, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
    }
}

// ------------------------------------------------------------------------------------------------ lessons
@Composable
private fun LessonsCard(engine: Engine) {
    var lessons by remember { mutableStateOf(engine.lessons.listing()) }
    Card {
        Text(stringResource(R.string.lessons_title, lessons.size), color = C.INK, fontWeight = FontWeight.SemiBold)
        if (lessons.isEmpty()) Muted(stringResource(R.string.lessons_none))
        lessons.take(30).forEachIndexed { i, l ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}. ${l["lesson"]}", color = C.MUTED, fontSize = 12.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = {
                    engine.lessons.forget((i + 1).toString())
                    lessons = engine.lessons.listing()
                }) { Icon(Icons.Filled.Delete, stringResource(R.string.forget), tint = C.MUTED) }
            }
        }
        Row {
            if (lessons.isNotEmpty()) Button(stringResource(R.string.forget_all_lessons)) {
                engine.lessons.forget("all")
                lessons = emptyList()
            }
            Button(stringResource(R.string.forget_shortcuts)) { engine.routines.forget("all") }
        }
    }
}

// ------------------------------------------------------------------------------------------------ permissions
@Composable
fun PermissionList(engine: Engine, requestRuntime: (Array<String>) -> Unit, only: Set<String>? = null) {
    val ctx = LocalContext.current
    Column {
        Perms.ALL.filter { only == null || it.key in only }.forEach { p ->
            val granted = Perms.granted(ctx, p.key)
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(p.title), color = C.INK, fontWeight = FontWeight.SemiBold)
                        Text(if (granted) stringResource(R.string.granted) else if (p.optional) stringResource(R.string.not_granted_optional) else stringResource(R.string.not_granted),
                            color = if (granted) C.MINT else C.ORANGE, fontSize = 12.sp)
                    }
                    if (!granted) Button(stringResource(R.string.allow), primary = true) {
                        if (p.kind == Perms.Kind.RUNTIME) requestRuntime(p.runtime) else Perms.open(ctx, p.key)
                    } else if (p.kind == Perms.Kind.SCREEN) Button(stringResource(R.string.open)) { Perms.open(ctx, p.key) }
                }
                Muted(stringResource(p.why))
                if (!granted && p.key in setOf("accessibility", "notifications_access") && Build.VERSION.SDK_INT >= 33) {
                    // Android 13+: a sideloaded app's accessibility and notification access are greyed out until allowed here.
                    Muted(stringResource(R.string.restricted_hint))
                    Button(stringResource(R.string.app_info)) { Perms.open(ctx, "app_info") }
                }
            }
        }
        Muted(stringResource(R.string.xos_tip))
    }
}

// ------------------------------------------------------------------------------------------------ helpers
@Composable
private fun HelpersCard(engine: Engine) {
    var text by remember { mutableStateOf(Helpers.asText(engine.helpers.all())) }
    var msg by remember { mutableStateOf<String?>(null) }
    val saved = stringResource(R.string.saved)
    Card {
        Text(stringResource(R.string.helpers), color = C.INK)
        Muted(stringResource(R.string.helpers_note))
        OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), minLines = 2,
            placeholder = { Text("rates | https://n8n.example.com/webhook/rates | today's euro rate", fontSize = 12.sp) },
            colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = C.FIELD, unfocusedContainerColor = C.FIELD, focusedBorderColor = C.ACCENT,
                unfocusedBorderColor = C.LINE, focusedTextColor = C.INK, unfocusedTextColor = C.INK))
        Button(stringResource(R.string.save)) {
            val problems = engine.helpers.save(text)
            text = Helpers.asText(engine.helpers.all())
            msg = if (problems.isEmpty()) saved else problems.joinToString("\n")
        }
        msg?.let { Muted(it) }
    }
}

// ------------------------------------------------------------------------------------------------ skills store
@Composable
private fun SkillsCard(engine: Engine) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var rows by remember { mutableStateOf<List<Map<String, Any?>>>(emptyList()) }
    var msg by remember { mutableStateOf<String?>(null) }
    var installed by remember { mutableStateOf(engine.skills.installed()) }
    var confirmFor by remember { mutableStateOf<Map<String, Any?>?>(null) }
    Card {
        Muted(stringResource(R.string.skills_note))
        Text(stringResource(R.string.skills_installed, installed.size), color = C.INK, modifier = Modifier.padding(top = 6.dp))
        installed.forEach { sk ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("• ${sk["name"]}", color = C.MUTED, fontSize = 13.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = { engine.skills.remove(sk["id"].toString()); installed = engine.skills.installed() }) {
                    Icon(Icons.Filled.Delete, stringResource(R.string.remove), tint = C.MUTED)
                }
            }
        }
        var licence by remember { mutableStateOf(engine.settings.str("LICENCE")) }
        Field(licence, { licence = it.trim() }, stringResource(R.string.licence), secret = true)
        Button(stringResource(R.string.save)) {
            engine.settings.save("LICENCE" to licence.takeIf { it.startsWith("HFA1.") }.orEmpty())
            msg = ctx.getString(if (licence.isBlank() || licence.startsWith("HFA1.")) R.string.saved else R.string.licence_bad)
        }
        Button(stringResource(R.string.browse_store)) {
            scope.launch {
                msg = ctx.getString(R.string.working)
                val r = withContext(Dispatchers.IO) { runCatching { engine.skills.browse("") } }
                rows = r.getOrElse { emptyList() }
                msg = r.exceptionOrNull()?.message ?: if (rows.isEmpty()) ctx.getString(R.string.store_empty) else null
            }
        }
        rows.forEach { sk ->
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(sk["name"].toString(), color = C.INK, fontSize = 14.sp)
                    Muted(sk["summary"].toString())
                }
                if (sk["added"] != true || sk["update"] == true) TextButton(onClick = { confirmFor = sk }) {
                    Text(if (sk["update"] == true) stringResource(R.string.update) else stringResource(R.string.add), color = C.ACCENT)
                }
            }
        }
        msg?.let { Text(it, color = C.MUTED, fontSize = 12.sp) }
    }
    confirmFor?.let { sk -> androidx.compose.ui.window.Dialog(onDismissRequest = { confirmFor = null }) {
        ConfirmCard(ctx.getString(R.string.add_skill_q, sk["name"].toString(), sk["summary"].toString()), false, onYes = {
            confirmFor = null
            scope.launch {
                val r = withContext(Dispatchers.IO) { runCatching { engine.skills.install(engine.skills.fetch(sk["id"].toString())) } }
                msg = r.exceptionOrNull()?.let { (it as? Skills.StoreError)?.message ?: it.message } ?: ctx.getString(R.string.skill_added)
                installed = engine.skills.installed()
                rows = rows.map { if (it["id"] == sk["id"]) it + ("added" to true) + ("update" to false) else it }
            }
        }, onNo = { confirmFor = null })
    } }
}

// ------------------------------------------------------------------------------------------------ about + feedback
@Composable
private fun AboutCard(engine: Engine) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var rating by remember { mutableIntStateOf(0) }
    var kind by remember { mutableStateOf("feedback") }
    var text by remember { mutableStateOf("") }
    var email by remember { mutableStateOf(engine.settings.str("CONTACT")) }
    var msg by remember { mutableStateOf<String?>(null) }
    Card {
        Text(stringResource(R.string.about_line, Distribution.VERSION), color = C.INK, fontWeight = FontWeight.SemiBold)
        Muted(stringResource(R.string.about_text))
        Row {
            Button(stringResource(R.string.website)) { openUrl(ctx, Distribution.WEBSITE) }
            Button(stringResource(R.string.privacy_policy)) { openUrl(ctx, Distribution.PRIVACY_URL) }
            Button(stringResource(R.string.check_updates)) {
                scope.launch {
                    val u = withContext(Dispatchers.IO) { engine.community.checkUpdate() }
                    engine.update.value = u
                    msg = if (u == null) ctx.getString(R.string.up_to_date) else ctx.getString(R.string.update_available, u["version"].toString())
                }
            }
        }
    }
    Card {
        Text(stringResource(R.string.feedback), color = C.INK, fontWeight = FontWeight.SemiBold)
        Row { (1..5).forEach { n -> Text(if (n <= rating) "★" else "☆", color = if (n <= rating) Color(0xFFFFD866) else C.MUTED, fontSize = 26.sp, modifier = Modifier.clickable { rating = n }.padding(4.dp)) } }
        Choice(listOf("advice" to stringResource(R.string.fb_advice), "complaint" to stringResource(R.string.fb_complaint), "feedback" to stringResource(R.string.fb_other)), kind) { kind = it }
        Field(text, { text = it }, stringResource(R.string.fb_message))
        Field(email, { email = it }, stringResource(R.string.contact_optional))
        Muted(stringResource(R.string.fb_note))
        Button(stringResource(R.string.send), primary = true, enabled = text.isNotBlank() || rating > 0) {
            scope.launch {
                val (_, m) = withContext(Dispatchers.IO) { engine.community.sendFeedback(rating.takeIf { it > 0 }, text, kind, email) }
                msg = m
                if (m.startsWith("Thank")) text = ""
            }
        }
        msg?.let { Text(it, color = C.INK, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
    }
}

// ------------------------------------------------------------------------------------------------ activity log + chats
@Composable
fun ActivityScreen(engine: Engine, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var entries by remember { mutableStateOf(engine.log.entries()) }
    Column(Modifier.fillMaxSize().background(C.BG).statusBarsPadding().navigationBarsPadding()) {
        TopBar(stringResource(R.string.activity_log), onBack)
        Row(Modifier.padding(horizontal = 14.dp)) {
            Muted(stringResource(R.string.activity_note))
        }
        Row(Modifier.padding(horizontal = 14.dp)) {
            Button(stringResource(R.string.clear)) {
                engine.log.clear()
                entries = emptyList()
            }
        }
        LazyColumn(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(entries) { e ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (e.risky) C.OOPS else C.CARD)
                    .border(1.dp, if (e.risky) C.OOPS_LINE else Color.Transparent, RoundedCornerShape(10.dp)).padding(8.dp)) {
                    Text("${e.time} · ${e.kind}" + when (e.ok) {
                        true -> " · ✓"
                        false -> " · ✗"
                        null -> ""
                    }, color = if (e.risky) C.ORANGE else C.MUTED, fontSize = 11.sp)
                    Text(e.text, color = C.INK, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
fun ChatsScreen(engine: Engine, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val list by engine.chatList.collectAsState()
    val current by engine.currentChat.collectAsState()
    var renaming by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { engine.refreshChats() }
    Column(Modifier.fillMaxSize().background(C.BG).statusBarsPadding().navigationBarsPadding()) {
        TopBar(stringResource(R.string.chats), onBack)
        Row(Modifier.padding(horizontal = 14.dp)) {
            Button(stringResource(R.string.new_chat), primary = true) {
                engine.newChat()
                onBack()
            }
        }
        LazyColumn(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(list, key = { it.id }) { c ->
                val title = c.title.ifBlank { if (c.id == "main") stringResource(R.string.first_chat) else stringResource(R.string.new_chat) }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (c.id == current) C.BTN else C.CARD)
                    .clickable { engine.switchChat(c.id); onBack() }.padding(12.dp)) {
                    if (renaming == c.id) {
                        Field(name, { name = it }, stringResource(R.string.rename))
                        Row {
                            Button(stringResource(R.string.save), primary = true) { engine.renameChat(c.id, name); renaming = null }
                            Button(stringResource(R.string.cancel)) { renaming = null }
                        }
                    } else {
                        Text(title, color = C.INK, fontSize = 15.sp)
                        Row {
                            TextButton(onClick = { renaming = c.id; name = c.title }) { Text(stringResource(R.string.rename), color = C.ACCENT, fontSize = 12.sp) }
                            TextButton(onClick = { engine.deleteChat(c.id) }) { Text(stringResource(R.string.delete), color = C.RED, fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
    }
}
