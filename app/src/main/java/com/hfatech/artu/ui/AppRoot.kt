package com.hfatech.artu.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.hfatech.artu.Engine

/** The screens: chat (home), chats, settings, activity log — and the first-run steps. */
@Composable
fun AppRoot(
    engine: Engine,
    resumeTick: Int,
    attachments: List<String>,
    onAttach: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onClearAttachments: () -> Unit,
    onMic: () -> Unit,
    requestRuntime: (Array<String>) -> Unit,
) {
    var screen by rememberSaveable { mutableStateOf(if (engine.settings.bool("ONBOARDED")) "chat" else "onboarding") }
    Box(Modifier.fillMaxSize()) {
        when (screen) {
            "onboarding" -> Onboarding(engine, resumeTick, requestRuntime) { screen = "chat" }
            "settings" -> SettingsScreen(engine, resumeTick, onBack = { screen = "chat" }, onActivity = { screen = "activity" }, requestRuntime = requestRuntime)
            "activity" -> ActivityScreen(engine) { screen = "settings" }
            "chats" -> ChatsScreen(engine) { screen = "chat" }
            else -> ChatScreen(engine, attachments, onAttach, onRemoveAttachment, onClearAttachments, onMic,
                onChats = { screen = "chats" }, onSettings = { screen = "settings" })
        }
    }
}
