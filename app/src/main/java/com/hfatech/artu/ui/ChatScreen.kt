package com.hfatech.artu.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hfatech.artu.ChatItem
import com.hfatech.artu.Engine
import com.hfatech.artu.R
import com.hfatech.artu.tools.WebAppTools
import java.io.File

@Composable
fun ChatScreen(
    engine: Engine,
    attachments: List<String>,
    onAttach: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onClearAttachments: () -> Unit,
    onMic: () -> Unit,
    onChats: () -> Unit,
    onSettings: () -> Unit,
) {
    val items by engine.items.collectAsState()
    val orb by engine.orb.collectAsState()
    val running by engine.running.collectAsState()
    val confirm by engine.confirm.collectAsState()
    val question by engine.question.collectAsState()
    val plan by engine.plan.collectAsState()
    val listening by engine.listening.collectAsState()
    val heard by engine.heard.collectAsState()
    val update by engine.update.collectAsState()
    val chatList by engine.chatList.collectAsState()
    val current by engine.currentChat.collectAsState()
    var text by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    LaunchedEffect(items.size) { if (items.isNotEmpty()) list.animateScrollToItem(items.size + 1) } // the spacer after the last line
    val title = chatList.firstOrNull { it.id == current }?.title?.ifBlank { null } ?: stringResource(R.string.app_name)

    Column(Modifier.fillMaxSize().background(C.BG).statusBarsPadding().navigationBarsPadding().imePadding()) {
        // ---- top bar
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onChats) { Icon(Icons.Filled.Menu, stringResource(R.string.chats), tint = C.INK) }
            Orb(orb, 40.dp, glow = false)
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(title, color = C.INK, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        listening -> stringResource(R.string.status_listening)
                        running > 1 -> stringResource(R.string.status_working_many, running)
                        running == 1 -> stringResource(R.string.status_working)
                        else -> stringResource(R.string.status_ready)
                    },
                    color = C.MUTED, fontSize = 12.sp,
                )
            }
            IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, stringResource(R.string.settings), tint = C.INK) }
        }
        update?.let { u ->
            val ctx = LocalContext.current
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(12.dp)).background(C.CARD).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.update_available, u["version"].toString()), color = C.INK, modifier = Modifier.weight(1f), fontSize = 13.sp)
                TextButton(onClick = { openUrl(ctx, u["url"].toString().ifBlank { "https://hfatech.pages.dev/apps/artu/" }) }) {
                    Text(stringResource(R.string.see), color = C.ORANGE)
                }
            }
        }
        // ---- the conversation
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (items.isEmpty()) {
                Welcome(engine, orb) { engine.submit(it) }
            } else {
                LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { Spacer(Modifier.height(6.dp)) }
                    items(items, key = { it.id }) { Bubble(it) }
                    item { Spacer(Modifier.height(6.dp)) }
                }
            }
        }
        if (plan.isNotEmpty()) PlanCard(plan)
        question?.let { q -> QuestionCard(q.question, q.options) { engine.submit(it) } }
        if (listening) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Orb("listening", 28.dp, glow = false)
                Text(heard.ifBlank { stringResource(R.string.speak_now) }, color = C.MUTED, modifier = Modifier.padding(start = 8.dp), maxLines = 2)
            }
        }
        // ---- attachments
        if (attachments.isNotEmpty()) {
            AttachmentRow(attachments, onRemoveAttachment)
        }
        // ---- input
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onAttach) { Icon(painterResource(R.drawable.ic_attach), stringResource(R.string.attach), tint = C.MUTED) }
            OutlinedTextField(
                value = text, onValueChange = { text = it }, modifier = Modifier.weight(1f),
                placeholder = { Text(stringResource(R.string.type_here), color = C.MUTED) }, maxLines = 5,
                shape = RoundedCornerShape(18.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = C.FIELD, unfocusedContainerColor = C.FIELD,
                    focusedBorderColor = C.ACCENT, unfocusedBorderColor = C.LINE, focusedTextColor = C.INK, unfocusedTextColor = C.INK),
            )
            Spacer(Modifier.width(6.dp))
            val busy = running > 0
            val canSend = text.isNotBlank() || attachments.isNotEmpty()
            Box(Modifier.size(48.dp).clip(CircleShape).background(if (busy && !canSend) Brush.linearGradient(listOf(Color(0xFF7A3B52), Color(0xFF96465F))) else C.PRIMARY)
                .clickable {
                    when {
                        canSend -> {
                            engine.submit(text, "typed", attachments)
                            text = ""
                            onClearAttachments()
                        }
                        busy -> engine.stopAll()
                        else -> onMic()
                    }
                }, contentAlignment = Alignment.Center) {
                when {
                    canSend -> Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.send), tint = Color.White)
                    busy -> Icon(painterResource(R.drawable.ic_stop), stringResource(R.string.stop), tint = Color.White)
                    else -> Icon(painterResource(R.drawable.ic_mic), stringResource(R.string.talk), tint = Color.White)
                }
            }
        }
    }
    confirm?.let { c -> ConfirmCard(c.prompt, c.voice, onYes = { c.answer.complete(true) }, onNo = { c.answer.complete(false) }) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Welcome(engine: Engine, orb: String, onPick: (String) -> Unit) {
    val examples = listOf(R.string.ex_1, R.string.ex_2, R.string.ex_3, R.string.ex_4, R.string.ex_5, R.string.ex_6)
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Orb(orb, 150.dp)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.hello, engine.settings.name), color = C.INK, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.hello_hint), color = C.MUTED, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(16.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            examples.forEach { id ->
                val s = stringResource(id)
                Text(s, color = C.INK, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(C.CARD)
                    .border(1.dp, C.LINE, RoundedCornerShape(14.dp)).clickable { onPick(s) }.padding(horizontal = 12.dp, vertical = 7.dp))
            }
        }
    }
}

@Composable
fun Bubble(item: ChatItem) {
    when (item.kind) {
        "you" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text(item.text, color = Color.White, modifier = Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(15.dp)).background(C.ME)
                .padding(horizontal = 12.dp, vertical = 9.dp))
        }
        "artu" -> Text(item.text, color = C.INK, modifier = Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(15.dp)).background(C.CARD)
            .padding(horizontal = 12.dp, vertical = 9.dp))
        "error" -> Text(item.text, color = C.INK, modifier = Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(15.dp)).background(C.OOPS)
            .border(1.dp, C.OOPS_LINE, RoundedCornerShape(15.dp)).padding(horizontal = 12.dp, vertical = 9.dp))
        "step" -> Text("· " + item.text, color = C.MUTED, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp))
        "meta" -> Text(item.text, color = C.ORANGE.copy(alpha = 0.85f), fontSize = 11.sp, modifier = Modifier.padding(start = 6.dp))
        "files" -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { item.files.forEach { FileCard(it) } }
        else -> Text(item.text, color = C.MUTED)
    }
}

@Composable
fun FileCard(path: String) {
    val ctx = LocalContext.current
    val f = File(path)
    Row(Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(14.dp)).background(C.CARD).border(1.dp, C.LINE, RoundedCornerShape(14.dp))
        .padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_file), null, tint = C.ACCENT)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            Text(f.name, color = C.INK, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
            Text(f.parentFile?.name ?: "", color = C.MUTED, fontSize = 11.sp, maxLines = 1)
        }
        TextButton(onClick = { WebAppTools.open(ctx, f) }) { Text(stringResource(R.string.open), color = C.ACCENT) }
        TextButton(onClick = { WebAppTools.share(ctx, f) }) { Text(stringResource(R.string.share), color = C.ORANGE) }
    }
}

@Composable
private fun AttachmentRow(attachments: List<String>, onRemove: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        attachments.take(4).forEach { p ->
            Row(Modifier.clip(RoundedCornerShape(12.dp)).background(C.CARD).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(File(p).name, color = C.INK, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 110.dp))
                IconButton(onClick = { onRemove(p) }, modifier = Modifier.size(30.dp)) { Icon(Icons.Filled.Close, stringResource(R.string.remove), tint = C.MUTED) }
            }
        }
        if (attachments.size > 4) Text("+${attachments.size - 4}", color = C.MUTED)
    }
}

@Composable
private fun PlanCard(plan: List<Pair<String, Boolean>>) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(C.CARD).padding(10.dp)) {
        Text(stringResource(R.string.plan), color = C.ACCENT, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        plan.forEach { (t, done) -> Text((if (done) "✓ " else "○ ") + t, color = if (done) C.MINT else C.INK, fontSize = 13.sp) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionCard(question: String, options: List<String>, onAnswer: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(C.CARD)
        .border(1.dp, C.ACCENT, RoundedCornerShape(14.dp)).padding(12.dp)) {
        Text(stringResource(R.string.artu_asks), color = C.ACCENT, fontSize = 12.sp)
        Text(question, color = C.INK)
        if (options.isNotEmpty()) {
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { o ->
                    Text(o, color = C.INK, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(C.BTN).clickable { onAnswer(o) }
                        .padding(horizontal = 12.dp, vertical = 7.dp))
                }
            }
        }
        Text(stringResource(R.string.answer_hint), color = C.MUTED, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

/** "Artu needs your OK" — Nothing happens unless you allow it. Answer by tapping, or say "yes"/"no" ("oui"/"non"). */
@Composable
fun ConfirmCard(prompt: String, voice: Boolean, onYes: () -> Unit, onNo: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(0xAA0D0B1E)).clickable(enabled = false) {}, contentAlignment = Alignment.Center) {
        Column(Modifier.padding(20.dp).clip(RoundedCornerShape(22.dp)).background(C.BG).border(1.dp, Color(0xFF342F60), RoundedCornerShape(22.dp))
            .padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Orb("thinking", 56.dp, glow = false)
                Column(Modifier.padding(start = 10.dp)) {
                    Text(stringResource(R.string.needs_ok), color = C.INK, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(stringResource(R.string.nothing_happens), color = C.MUTED, fontSize = 12.sp)
                }
            }
            Text(if (prompt.length < 900) prompt else prompt.take(900) + "…", color = C.INK, modifier = Modifier.padding(vertical = 12.dp)
                .clip(RoundedCornerShape(14.dp)).background(C.CARD).padding(12.dp))
            if (voice) Text(stringResource(R.string.say_yes_no), color = C.MUTED, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.no_dont), color = C.INK, modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(C.BTN).clickable { onNo() }
                    .padding(horizontal = 16.dp, vertical = 10.dp))
                Text(stringResource(R.string.yes_go), color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(12.dp))
                    .background(C.PRIMARY).clickable { onYes() }.padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }
    }
}

fun openUrl(context: android.content.Context, url: String) {
    try {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        // no browser
    }
}
