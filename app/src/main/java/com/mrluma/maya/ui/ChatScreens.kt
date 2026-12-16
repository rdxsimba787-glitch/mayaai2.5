package com.mrluma.maya.ui

import android.Manifest
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.mrluma.maya.R
import com.mrluma.maya.data.*
import com.mrluma.maya.voice.VoiceManager
import kotlinx.coroutines.launch

// ---------------- Markdown ----------------
private fun splitFences(t: String): List<Pair<Boolean, String>> {
    val out = mutableListOf<Pair<Boolean, String>>(); var last = 0
    Regex("```[^\\n]*\\n([\\s\\S]*?)```").findAll(t).forEach {
        if (it.range.first > last) out += false to t.substring(last, it.range.first)
        out += true to it.groupValues[1].trimEnd(); last = it.range.last + 1
    }
    if (last < t.length) out += false to t.substring(last)
    return out
}

private fun inline(line: String, accent: Color): AnnotatedString = buildAnnotatedString {
    var last = 0
    Regex("\\*\\*(.+?)\\*\\*|`([^`]+)`").findAll(line).forEach { m ->
        append(line.substring(last, m.range.first))
        if (m.groupValues[1].isNotEmpty()) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.groupValues[1]) }
        else withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Color(0x33000000), color = accent)) { append(m.groupValues[2]) }
        last = m.range.last + 1
    }
    append(line.substring(last))
}

@Composable
fun MarkdownText(text: String, color: Color) {
    val p = LocalPal.current; val ctx = LocalContext.current
    val parts = remember(text) { splitFences(text) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        parts.forEach { (code, body) ->
            if (code) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF080C26)).padding(10.dp)) {
                Text("Copy code", color = p.accent, fontSize = 12.sp, modifier = Modifier.align(Alignment.End).clickable { copyText(ctx, body) })
                Text(body, color = Color(0xFFBFE6FF), fontFamily = FontFamily.Monospace, fontSize = 13.sp, modifier = Modifier.horizontalScroll(rememberScrollState()))
            } else body.lines().forEach { raw ->
                val l = raw.trimEnd()
                when {
                    l.isBlank() -> Spacer(Modifier.height(2.dp))
                    l.startsWith("#") -> Text(inline(l.trimStart('#', ' '), p.accent), color = color, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    l.trimStart().startsWith("- ") || l.trimStart().startsWith("* ") -> Text(inline("•  " + l.trimStart().drop(2), p.accent), color = color, fontSize = 15.sp, lineHeight = 22.sp)
                    else -> Text(inline(l, p.accent), color = color, fontSize = 15.sp, lineHeight = 22.sp)
                }
            }
        }
    }
}

// ---------------- chat list ----------------
@Composable
fun ChatListScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current
    val chats by vm.chats.collectAsState(); val scope = rememberCoroutineScope()
    var rename by remember { mutableStateOf<Chat?>(null) }; var del by remember { mutableStateOf<Chat?>(null) }
    Page(nav, "Chats", "Your conversations with MAYA", Icons.Filled.ChatBubbleOutline, Color(0xFF4B7BEC)) {
        PBtn("+ New chat", {
            scope.launch {
                val id = vm.newChat()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    nav.navigate("chat/$id")
                }
            }
        }, Modifier.fillMaxWidth(), filled = true)
        PBtn("Saved memory", { nav.navigate("memory") }, Modifier.fillMaxWidth())
        if (chats.isEmpty()) Body("No chats yet. Tap New chat to start.")
        chats.forEach { c ->
            Row(Modifier.fillMaxWidth().glass(20.dp).clickable { nav.navigate("chat/${c.id}") }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(c.title, color = p.text, fontSize = 16.sp, maxLines = 1); Text(fmtDateTime(c.updated), color = p.sub, fontSize = 12.sp) }
                IconButton({ rename = c }) { Icon(Icons.Filled.Edit, "Rename", tint = p.accent) }
                IconButton({ del = c }) { Icon(Icons.Filled.Delete, "Delete", tint = Red) }
            }
        }
    }
    rename?.let { c ->
        var t by remember { mutableStateOf(c.title) }
        AlertDialog({ rename = null }, containerColor = p.card2, title = { Text("Rename chat", color = p.text) }, text = { MField(t, { t = it }, "Title") },
            confirmButton = { TextButton({ scope.launch { vm.dao.updateChat(c.copy(title = t.ifBlank { c.title })) }; rename = null }) { Text("Save") } }, dismissButton = { TextButton({ rename = null }) { Text("Cancel") } })
    }
    del?.let { c ->
        AlertDialog({ del = null }, containerColor = p.card2, title = { Text("Delete chat?", color = p.text) }, text = { Body("\"${c.title}\" and all its messages will be deleted.") },
            confirmButton = { TextButton({ scope.launch { vm.dao.deleteMsgs(c.id); vm.dao.deleteChat(c.id) }; del = null }) { Text("Delete", color = Red) } }, dismissButton = { TextButton({ del = null }) { Text("Cancel") } })
    }
}

// ---------------- chat ----------------
@Composable
fun ChatScreen(nav: NavController, vm: MayaVM, chatId: Long) {
    val p = LocalPal.current; val ctx = LocalContext.current
    val msgFlow = remember(chatId) { vm.dao.msgs(chatId) }
    val msgs by msgFlow.collectAsState(emptyList())
    val chats by vm.chats.collectAsState(); val prefs by vm.prefs.collectAsState()
    val streaming by vm.streamingChatReply.collectAsState()
    val pending by vm.pendingAction.collectAsState()
    var input by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val listening by vm.voice.state.collectAsState()

    LaunchedEffect(msgs.size, busy, streaming) {
        if (msgs.isNotEmpty() || streaming.isNotEmpty()) list.animateScrollToItem(msgs.size)
    }
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (!it) toast(ctx, "Microphone permission needed") }
    fun sendNow() {
        val t = input.trim(); if (t.isEmpty() || busy) return
        input = ""; busy = true; vm.send(chatId, t) { busy = false }
    }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(p.bg2, p.bg))).statusBarsPadding().navigationBarsPadding().imePadding()) {
        TopBar(nav)
        Text(chats.firstOrNull { it.id == chatId }?.title ?: "Chat", color = p.text, fontSize = 20.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        pending?.let { act ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).glass(18.dp).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Confirm Action: ${act.summary}", color = MayaCyan, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PBtn("Confirm", { vm.confirmPendingAction(speakReply = false) }, Modifier.weight(1f), filled = true)
                    PBtn("Cancel", { vm.cancelPendingAction() }, Modifier.weight(1f), color = Red)
                }
            }
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp), state = list, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { if (msgs.isEmpty()) Body("Say hello to ${prefs.g("ai_name", "MAYA")}. Ask in বাংলা, English, or Banglish.") }
            items(msgs, key = { it.id }) { m ->
                val mine = m.role == "user"
                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                    Column(Modifier.widthIn(max = 330.dp).clip(RoundedCornerShape(20.dp))
                        .background(if (mine) Brush.linearGradient(listOf(p.accent2, p.accent)) else Brush.verticalGradient(listOf(p.card, p.card2)))
                        .border(1.dp, if (mine) Color.Transparent else p.border, RoundedCornerShape(20.dp)).padding(12.dp)) {
                        SelectionContainer { MarkdownText(m.text, if (mine) Color.White else p.text) }
                    }
                    Row {
                        IconButton({ copyText(ctx, m.text) }, Modifier.size(34.dp)) { Icon(Icons.Filled.ContentCopy, "Copy", tint = p.sub, modifier = Modifier.size(17.dp)) }
                        IconButton({ ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, m.text), "Share")) }, Modifier.size(34.dp)) { Icon(Icons.Filled.Share, "Share", tint = p.sub, modifier = Modifier.size(17.dp)) }
                        if (!mine) IconButton({ vm.speak(m.text) }, Modifier.size(34.dp)) { Icon(Icons.Filled.VolumeUp, "Read aloud", tint = p.sub, modifier = Modifier.size(17.dp)) }
                    }
                }
            }
            if (busy) {
                item {
                    if (streaming.isNotBlank()) {
                        Column(Modifier.widthIn(max = 330.dp).clip(RoundedCornerShape(20.dp)).background(Brush.verticalGradient(listOf(p.card, p.card2))).border(1.dp, p.accent.copy(0.5f), RoundedCornerShape(20.dp)).padding(12.dp)) {
                            MarkdownText(streaming, p.text)
                        }
                    } else {
                        Text("${prefs.g("ai_name", "MAYA")} is thinking…", color = p.sub, fontSize = 13.sp)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Icons.Filled.Mic, {
                if (!hasPerm(ctx, Manifest.permission.RECORD_AUDIO)) micPerm.launch(Manifest.permission.RECORD_AUDIO)
                else if (listening == VoiceManager.St.LISTENING) vm.voice.cancelListening()
                else vm.voice.listen(prefs.g("lang", "bn")) { t -> input = t; vm.voice.state.value = VoiceManager.St.IDLE }
            }, 50.dp, tint = if (listening == VoiceManager.St.LISTENING) Red else null, round = true)
            Spacer(Modifier.width(8.dp))
            MField(input, { input = it }, if (listening == VoiceManager.St.LISTENING) "Listening…" else "Message", Modifier.weight(1f), singleLine = false)
            Spacer(Modifier.width(8.dp))
            IconBtn(Icons.AutoMirrored.Filled.Send, { sendNow() }, 50.dp, round = true)
        }
    }
}

// ---------------- memory ----------------
@Composable
fun MemoryScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current; val scope = rememberCoroutineScope()
    val mem by vm.memories.collectAsState(); val prefs by vm.prefs.collectAsState()
    var add by remember { mutableStateOf("") }; var edit by remember { mutableStateOf<Memory?>(null) }
    Page(nav, "Memory", "What MAYA remembers about you", Icons.Filled.Memory, Color(0xFF9B7BFF)) {
        MCard {
            SwitchRow("Use memory in answers", prefs.gb("memory_on", true), { vm.setB("memory_on", it) }, "Saved notes are sent to your AI provider as context.")
            Body("You can also say or type: \"remember that I like tea\".")
        }
        MCard("Add memory") { MField(add, { add = it }, "e.g. My sister's name is Nila"); PBtn("Save", { if (add.isNotBlank()) { scope.launch { vm.dao.addMemory(Memory(text = add.trim())) }; add = "" } }, filled = true) }
        mem.forEach { m ->
            Row(Modifier.fillMaxWidth().glass(20.dp).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(m.text, color = p.text, modifier = Modifier.weight(1f), fontSize = 15.sp)
                IconButton({ edit = m }) { Icon(Icons.Filled.Edit, "Edit", tint = p.accent) }
                IconButton({ scope.launch { vm.dao.deleteMemory(m) } }) { Icon(Icons.Filled.Delete, "Delete", tint = Red) }
            }
        }
        if (mem.isEmpty()) Body("Nothing saved yet.")
    }
    edit?.let { m ->
        var t by remember { mutableStateOf(m.text) }
        AlertDialog({ edit = null }, containerColor = p.card2, title = { Text("Edit memory", color = p.text) }, text = { MField(t, { t = it }, "Memory", singleLine = false) },
            confirmButton = { TextButton({ scope.launch { vm.dao.updateMemory(m.copy(text = t)) }; edit = null }) { Text("Save") } }, dismissButton = { TextButton({ edit = null }) { Text("Cancel") } })
    }
}

// ---------------- conversation ----------------
@Composable
fun ConversationScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val st by vm.voice.state.collectAsState(); val level by vm.voice.level.collectAsState(); val partial by vm.voice.partial.collectAsState()
    val err by vm.voice.error.collectAsState(); val msgs by vm.voiceMsgs.collectAsState(); val prefs by vm.prefs.collectAsState()
    val reply by vm.lastReply.collectAsState()
    val pending by vm.pendingAction.collectAsState()
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) vm.startVoiceTurn() else toast(ctx, "Microphone permission needed") }
    Page(nav, "Conversation", "Bangla, English & Banglish voice chat", Icons.Filled.Mic, Color(0xFF7C5CFF)) {
        MCard {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(104.dp).clip(CircleShape).background(Brush.verticalGradient(listOf(p.card, p.card2))).border(3.dp, if (st == VoiceManager.St.LISTENING) MayaCyan else Color(0xFFFF5CE0), CircleShape).clickable {
                    if (st == VoiceManager.St.IDLE && !hasPerm(ctx, Manifest.permission.RECORD_AUDIO)) perm.launch(Manifest.permission.RECORD_AUDIO) else vm.toggleMic()
                }, contentAlignment = Alignment.Center) {
                    Image(
                        painterResource(R.drawable.maya_voice_doll),
                        contentDescription = "Speak with MAYA AI",
                        modifier = Modifier.fillMaxSize().padding(3.dp).clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                    when (st) {
                        VoiceManager.St.THINKING -> CircularProgressIndicator(color = MayaCyan, modifier = Modifier.size(38.dp))
                        VoiceManager.St.SPEAKING -> Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).clip(RoundedCornerShape(50)).background(Color(0xCCFF3050)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                            Text("STOP", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        VoiceManager.St.LISTENING -> Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).clip(RoundedCornerShape(50)).background(Color(0xCC00C8FF)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                            Text("MIC", color = Color(0xFF060B22), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        VoiceManager.St.IDLE -> Unit
                    }
                }
                Waveform(level, st == VoiceManager.St.LISTENING || st == VoiceManager.St.SPEAKING, p.accent, Modifier.fillMaxWidth().height(40.dp))
                Text(when (st) { VoiceManager.St.IDLE -> "Tap to speak"; VoiceManager.St.LISTENING -> partial.ifBlank { "Listening…" }; VoiceManager.St.THINKING -> "Processing…"; VoiceManager.St.SPEAKING -> "Speaking… tap to interrupt" }, color = p.sub)
                if (reply.isNotBlank() && st != VoiceManager.St.LISTENING) Text(reply, color = p.text, fontSize = 14.sp)
                if (err != null) Text(err!!, color = Gold, fontSize = 13.sp)
            }
        }
        pending?.let { act ->
            MCard("Action Confirmation") {
                Body(act.summary, p.text)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PBtn("Confirm", { vm.confirmPendingAction() }, Modifier.weight(1f), filled = true)
                    PBtn("Cancel", { vm.cancelPendingAction() }, Modifier.weight(1f), color = Red)
                }
            }
        }
        MCard("Options") {
            SwitchRow("Continuous conversation", prefs.gb("continuous", false), { vm.setB("continuous", it) }, "After MAYA answers she listens again until you tap stop.")
            SwitchRow("Speak answers aloud", prefs.gb("auto_speak", true), { vm.setB("auto_speak", it) })
            PBtn("Global Voice Settings →", { nav.navigate("globalvoice") })
        }
        MCard("History") {
            if (msgs.isEmpty()) Body("No voice conversation yet.")
            msgs.takeLast(30).forEach { m -> Text((if (m.role == "user") "You: " else "MAYA: ") + m.text, color = if (m.role == "user") p.accent else p.text, fontSize = 14.sp) }
            if (msgs.isNotEmpty()) PBtn("Clear history", { scope.launch { vm.dao.deleteMsgs(vm.a.assistant.voiceChatId()) } }, color = Red)
        }
    }
}
