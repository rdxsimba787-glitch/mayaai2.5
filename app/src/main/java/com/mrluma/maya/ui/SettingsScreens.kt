package com.mrluma.maya.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.mrluma.maya.data.*
import com.mrluma.maya.service.MayaNotificationListener
import com.mrluma.maya.voice.VoiceManager
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ProfileScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current; val ctx = LocalContext.current; val prefs by vm.prefs.collectAsState()
    var owner by remember(prefs) { mutableStateOf(prefs.g("owner", "Sohan")) }
    var ai by remember(prefs) { mutableStateOf(prefs.g("ai_name", "MAYA")) }
    var title by remember(prefs) { mutableStateOf(prefs.g("dash_title", "MAYA AI")) }
    val ts = prefs.g("profile_ts", "0")
    val photo = remember(ts) { File(ctx.filesDir, "profile.jpg").takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }?.asImageBitmap() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u -> if (u != null && copyUriTo(ctx, u, "profile.jpg")) vm.set("profile_ts", System.currentTimeMillis().toString()) }
    Page(nav, "Profile", "Your name and how MAYA calls things", Icons.Filled.Person, Color(0xFF3FA9D6)) {
        MCard("Profile photo") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(84.dp).clip(CircleShape).border(3.dp, p.accent, CircleShape), contentAlignment = Alignment.Center) {
                    if (photo != null) Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Icon(Icons.Filled.Person, null, tint = p.sub, modifier = Modifier.size(40.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PBtn("Choose from gallery", { pick.launch("image/*") })
                    PBtn("Remove", { File(ctx.filesDir, "profile.jpg").delete(); vm.set("profile_ts", System.currentTimeMillis().toString()) }, color = Red)
                }
            }
            Body("Shown in the menu header. It stays on this phone only.")
        }
        MCard("Names") {
            MField(owner, { owner = it }, "Your name (owner)")
            MField(ai, { ai = it }, "AI assistant name")
            MField(title, { title = it }, "Dashboard title")
            PBtn("Save", { vm.set("owner", owner.trim().ifBlank { "Sohan" }); vm.set("ai_name", ai.trim().ifBlank { "MAYA" }); vm.set("dash_title", title.trim().ifBlank { "MAYA AI" }); toast(ctx, "Saved") }, filled = true)
        }
        MCard("Developer") {
            MField("Sohan", {}, "Developer (locked) 🔒")
            MField("Mr Luma", {}, "Company (locked) 🔒")
            Body("The developer and company names are part of the app and cannot be edited.")
        }
        PBtn("Saved People →", { nav.navigate("people") })
    }
}

@Composable
fun AiModelScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current; val scope = rememberCoroutineScope(); val prefs by vm.prefs.collectAsState()
    val provider = prefs.g("provider", "gemini")
    var free by remember { mutableStateOf<List<String>>(emptyList()) }
    var info by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val verifiedGem = prefs.g("verified_default_gemini", "gemini-2.5-flash")
    val defModel = when (provider) {
        "gemini" -> verifiedGem
        "openrouter" -> "meta-llama/llama-3.3-70b-instruct:free"
        else -> ""
    }
    var model by remember(provider, prefs) { mutableStateOf(prefs.g("model_$provider", defModel)) }
    val hasKey = vm.a.secure.get(provider).isNotEmpty()
    val verification by vm.geminiVerification.collectAsState()
    val verifying by vm.verifyingModels.collectAsState()
    val verifyErr by vm.verifyError.collectAsState()
    val responseMode = prefs.g("response_mode", "fast")

    LaunchedEffect(provider, hasKey) {
        if (provider == "gemini" && hasKey && verification == null) {
            vm.verifyGeminiModels(force = false)
        }
    }

    Page(nav, "AI Model", "Verified model selection & fast streaming", Icons.Filled.AutoAwesome, Color(0xFF9B6BFF)) {
        MCard("API Connection Status") {
            val statusColor = when {
                !hasKey -> Gold
                info.startsWith("❌") || verifyErr != null -> Red
                info.startsWith("✅") || verification != null -> Green
                else -> MayaCyan
            }
            val statusText = when {
                !hasKey -> "● Not connected (No API key for $provider)"
                info.startsWith("❌") -> "● Connection error"
                verification != null -> "● Gemini API verified (${verification!!.availableModels.size} models)"
                info.startsWith("✅") -> "● Connected"
                else -> "● API key saved (ready to test)"
            }
            Text(statusText, color = statusColor, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Body("Active provider: $provider  ·  Active model: ${model.ifBlank { "(none)" }}")
            if (!hasKey) PBtn("Add API key", { nav.navigate("apikey") }, filled = true)
        }

        MCard("Provider") {
            listOf("gemini" to "Google Gemini", "openrouter" to "OpenRouter", "custom" to "Custom (OpenAI-compatible)").forEach { (k, n) ->
                ChoiceRow(n, if (vm.a.secure.get(k).isEmpty()) "No key yet" else "Key saved", provider == k) { vm.set("provider", k) }
            }
        }

        if (provider == "gemini") {
            MCard("Gemini 3.8 Flash Availability Check") {
                Body("Requested default: Gemini 3.8 Flash. MAYA queries the live Gemini API (/v1beta/models) and never labels another model as Gemini 3.8 Flash.")
                PBtn(
                    if (verifying) "Checking Gemini API…" else "Verify Gemini Models",
                    { vm.verifyGeminiModels(force = true) },
                    enabled = hasKey && !verifying,
                    filled = true
                )
                if (verifyErr != null) Text("⚠ $verifyErr", color = Gold, fontSize = 13.sp)
                verification?.let { v ->
                    Text(
                        v.statusMessage,
                        color = if (v.requestedAvailable) Green else Gold,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    v.recommendedDefaultId?.let { rec ->
                        PBtn(
                            "Use verified default: $rec",
                            { model = rec; vm.set("model_gemini", rec); info = "Saved verified model $rec" }
                        )
                    }
                    if (v.availableModels.isNotEmpty()) {
                        Text("Verified Gemini models on this API:", color = p.accent, fontSize = 14.sp)
                        v.availableModels.take(12).forEach { m ->
                            ChoiceRow(m.displayName, m.id, model == m.id) {
                                model = m.id
                                vm.set("model_gemini", m.id)
                            }
                        }
                    }
                }
            }
        }

        MCard("Model & Response Mode") {
            MField(model, { model = it }, "Model ID")
            if (provider == "gemini" && verification == null) {
                Body("Quick verified presets (verify with API key above for exact live list):")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("gemini-2.5-flash", "gemini-2.0-flash").forEach {
                        PBtn(it, { model = it })
                    }
                }
            }
            if (provider == "openrouter") {
                PBtn("Load free models", {
                    busy = true
                    scope.launch {
                        vm.a.ai.freeOpenRouterModels()
                            .onSuccess { free = it; info = "${it.size} free models loaded" }
                            .onFailure { info = "⚠ ${it.message}" }
                        busy = false
                    }
                }, enabled = !busy)
                free.take(30).forEach { id -> ChoiceRow(id, selected = model == id) { model = id } }
            }
            PBtn("Save model", { vm.set("model_$provider", model.trim()); info = "Saved ${model.trim()}" }, filled = true)
            Spacer(Modifier.height(4.dp))
            Text("AI Response Mode", color = p.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            ChoiceRow("Fast (Low Latency)", "Shortest answers, fastest first token & speech", responseMode == "fast") { vm.set("response_mode", "fast") }
            ChoiceRow("Balanced", "Clear conversational answers with moderate detail", responseMode == "balanced") { vm.set("response_mode", "balanced") }
            ChoiceRow("Detailed", "Longer, thorough explanations", responseMode == "detailed") { vm.set("response_mode", "detailed") }
        }

        MCard("Live Connection Test") {
            PBtn(if (busy) "Testing…" else "Test connection", {
                busy = true; info = ""
                scope.launch {
                    vm.set("model_$provider", model.trim())
                    kotlinx.coroutines.delay(250)
                    vm.a.assistant.oneShot("Reply with the single word OK.", "ping")
                        .onSuccess { info = "✅ Connected ($model). Reply: ${it.take(40)}" }
                        .onFailure { info = "❌ ${it.message}" }
                    busy = false
                }
            }, enabled = !busy && hasKey, filled = true)
            if (info.isNotBlank()) Text(info, color = if (info.startsWith("✅") || info.startsWith("Saved") || info.contains("loaded")) Green else Gold, fontSize = 14.sp)
        }

        MCard("Usage on this phone") {
            Body("Requests: ${prefs.gi("usage_requests", 0)}   ·   Characters sent+received: ${prefs.gi("usage_chars", 0)}")
            PBtn("Reset counter", { vm.set("usage_requests", "0"); vm.set("usage_chars", "0") })
        }
    }
}

@Composable
fun ApiKeyScreen(nav: NavController, vm: MayaVM) {
    var tick by remember { mutableIntStateOf(0) }
    Page(nav, "API Key", "Encrypted storage on this phone", Icons.Filled.VpnKey, Color(0xFFC98A4B)) {
        key(tick) {
            KeyCard(vm, "gemini", "Gemini API key", "https://aistudio.google.com/apikey") { tick++ }
            KeyCard(vm, "elevenlabs", "ElevenLabs API key (Shirin Female Voice)", "https://elevenlabs.io/app/settings/api-keys") {
                tick++
                vm.voice.refreshActiveVoiceLabel(vm.prefs.value.g("lang", "bn"), vm.prefs.value.g("voice_name", ""))
            }
            KeyCard(vm, "openrouter", "OpenRouter API key", "https://openrouter.ai/keys") { tick++ }
            KeyCard(vm, "custom", "Custom provider key", null, base = true) { tick++ }
        }
        Body("Keys are never stored in source code or logs. They are saved with AES-256 encryption (Android Keystore) and sent only to your chosen provider.")
    }
}

@Composable
private fun KeyCard(vm: MayaVM, name: String, label: String, url: String?, base: Boolean = false, changed: () -> Unit) {
    val ctx = LocalContext.current; val prefs by vm.prefs.collectAsState()
    var v by remember { mutableStateOf("") }; var show by remember { mutableStateOf(false) }; var b by remember { mutableStateOf(prefs.g("base_custom", "")) }
    MCard(label) {
        val saved = vm.a.secure.mask(name)
        Body(if (saved.isEmpty()) "No key saved" else "Saved: $saved")
        MField(v, { v = it }, "Paste new key", password = !show)
        if (base) MField(b, { b = it }, "Base URL, e.g. https://api.groq.com/openai/v1")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PBtn(if (show) "Hide" else "Show", { show = !show })
            PBtn("Save", { if (v.isNotBlank()) vm.a.secure.put(name, v); if (base) vm.set("base_custom", b.trim()); v = ""; toast(ctx, "Saved"); changed() }, filled = true)
            if (saved.isNotEmpty()) PBtn("Clear", { vm.a.secure.clear(name); changed() }, color = Red)
        }
        if (url != null) PBtn("Get key", { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) })
    }
}

@Composable
fun VoiceEngineScreen(nav: NavController, vm: MayaVM) {
    val ctx = LocalContext.current
    val prefs by vm.prefs.collectAsState()
    val cfg by vm.appConfig.collectAsState()
    val activePkg by vm.voice.activeEnginePkg.collectAsState()
    val activeLabel by vm.voice.activeVoiceLabel.collectAsState()
    val engines = remember(activePkg) { vm.voice.availableEngines() }
    val lang = prefs.g("lang", "bn")
    val elEnabled = prefs.gb("elevenlabs_enabled", true)
    val defaultVid = cfg.elevenLabsVoiceId.ifBlank { com.mrluma.maya.voice.ElevenLabsTts.DEFAULT_VOICE_ID }
    var elVoiceId by remember(prefs, cfg.elevenLabsVoiceId) {
        mutableStateOf(prefs.g("elevenlabs_voice_id", "").ifBlank { defaultVid })
    }
    val hasElKey = vm.voice.hasElevenLabsKey()
    val keySource = vm.voice.elevenKeySource()

    Page(nav, "Voice Engine", "Natural female voice, engine & speed", Icons.Filled.RecordVoiceOver, Color(0xFF3D8BFF)) {
        MCard("ElevenLabs Female Voice (Primary)") {
            Body("Active voice: $activeLabel", MayaCyan)
            SwitchRow(
                "Use ElevenLabs Female Voice",
                elEnabled,
                { on ->
                    vm.setB("elevenlabs_enabled", on)
                    vm.voice.configureElevenLabs(on, elVoiceId, cfg.elevenLabsVoiceName, cfg.elevenLabsApiKey)
                },
                "Default: Shirin - Bold and Assured (ID: LfOfAMiRitn3E5dOWmra). Automatically falls back to Android female TTS if offline."
            )
            Text(
                if (hasElKey) "✓ ElevenLabs API key active ($keySource)"
                else "⚠ Add ElevenLabs API key in Admin Panel → Settings (or Settings → API Key) to enable ElevenLabs audio",
                color = if (hasElKey) Green else Gold,
                fontSize = 13.sp
            )
            MField(elVoiceId, { elVoiceId = it }, "ElevenLabs Voice ID (Shirin)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PBtn("Save Voice ID", {
                    val clean = elVoiceId.trim().ifBlank { defaultVid }
                    elVoiceId = clean
                    vm.set("elevenlabs_voice_id", clean)
                    vm.voice.configureElevenLabs(elEnabled, clean, cfg.elevenLabsVoiceName, cfg.elevenLabsApiKey)
                    toast(ctx, "ElevenLabs voice updated")
                }, filled = true)
                if (!hasElKey) {
                    PBtn("Add Key →", { nav.navigate("apikey") })
                }
            }
        }
        MCard("Installed Android TTS Engines (Fallback / Offline)") {
            if (engines.isEmpty()) {
                ChoiceRow("System Default TTS", "Using default Android Text-to-Speech", true) {}
            } else {
                engines.forEach { e ->
                    ChoiceRow(e.label.ifBlank { e.name }, e.name, e.name == activePkg) {
                        vm.voice.setEngine(e.name)
                        vm.set("tts_engine", e.name)
                    }
                }
            }
            PBtn("Select Female Voice in Voice Pack →", { nav.navigate("voicepack") })
        }
        MCard("Speed, Volume & Tone") {
            MSlider(prefs.gf("speed", 1f), { vm.set("speed", it.toString()) }, 0.5f..2f) { "Speaking speed: ${"%.2f".format(it)}x" }
            MSlider(prefs.gf("voice_volume", 1f), { vm.set("voice_volume", it.toString()) }, 0.1f..1f) { "Voice volume: ${(it * 100).toInt()}%" }
            MSlider(prefs.gf("pitch", 1.1f), { vm.set("pitch", it.toString()) }, 0.7f..1.6f) { "Tone pitch: ${"%.2f".format(it)}" }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PBtn("Test Female Voice", {
                    vm.speak(
                        when (lang) {
                            "bn" -> "বলো, শুনছি। আমি মায়া, তোমাকে কীভাবে সাহায্য করতে পারি?"
                            "bn-en" -> "হ্যালো! বলো, শুনছি। Tell me how I can help you today."
                            "hi" -> "नमस्ते, मैं माया हूँ। बताइए, मैं आपकी क्या मदद कर सकती हूँ?"
                            else -> "Hello! I am Maya. Tell me how I can help you today."
                        }
                    )
                }, filled = true)
                PBtn("Stop", { vm.voice.stopSpeaking() }, color = Red)
            }
        }
    }
}

@Composable
fun VoicePackScreen(nav: NavController, vm: MayaVM) {
    val prefs by vm.prefs.collectAsState()
    val lang = prefs.g("lang", "bn")
    val cur = prefs.g("voice_name", "")
    val ready by vm.voice.ttsReadyFlow.collectAsState()
    val voices = remember(lang, ready) { vm.voice.voices(lang) }
    val femaleVoices = remember(voices) { voices.filter { VoiceManager.looksFemale(it.name) } }

    Page(nav, "Voice Pack", "Female voices for ${lang.uppercase()}", Icons.Filled.GraphicEq, Color(0xFF8B5CF6)) {
        MCard("Female Voice Status") {
            if (femaleVoices.isNotEmpty()) {
                Text("✓ ${femaleVoices.size} female voice(s) available on this engine", color = Green, fontSize = 14.sp)
            } else {
                Text("⚠ This TTS engine does not report female voice tags for ${lang.uppercase()}. Showing all installed voices honestly.", color = Gold, fontSize = 14.sp)
            }
            ChoiceRow("Auto-select best natural female voice", "Automatically chooses the cleanest available female voice", cur.isEmpty()) {
                vm.set("voice_name", "")
                vm.voice.refreshActiveVoiceLabel(lang, "")
                vm.speak(if (lang.startsWith("bn")) "হ্যালো, আমি মায়া।" else "Hello, I am Maya.")
            }
        }
        MCard("Available Voices (${voices.size})") {
            if (voices.isEmpty()) Body("No voices found for this language. Install voice data in Android Settings → Text-to-speech output.")
            voices.forEach { v ->
                val tag = when {
                    VoiceManager.looksFemale(v.name) -> "Female · "
                    VoiceManager.looksMale(v.name) -> "Male · "
                    else -> "Voice · "
                }
                val net = if (v.isNetworkConnectionRequired) "needs network" else "offline ready"
                ChoiceRow(v.name, "$tag$net", cur == v.name) {
                    vm.set("voice_name", v.name)
                    vm.voice.refreshActiveVoiceLabel(lang, v.name)
                    vm.voice.speak(
                        if (lang.startsWith("bn")) "হ্যালো, আমি মায়া। বলো, কী বলবে?" else "Hello, I am Maya. How can I help?",
                        lang, prefs.gf("speed", 1f), prefs.gf("pitch", 1.1f), v.name, prefs.gf("voice_volume", 1f)
                    )
                }
            }
        }
    }
}

@Composable
fun LanguageScreen(nav: NavController, vm: MayaVM) {
    val prefs by vm.prefs.collectAsState(); val lang = prefs.g("lang", "bn")
    Page(nav, "Language", "Bangla, English & Banglish speech", Icons.Filled.Language, Color(0xFF5A6CF0)) {
        MCard("Speech & Voice Language") {
            listOf(
                "bn" to "বাংলা (Bengali)",
                "bn-en" to "Bangla + English (Banglish Mixed)",
                "en" to "English",
                "hi" to "हिन्दी (Hindi)"
            ).forEach { (k, n) ->
                ChoiceRow(n, selected = lang == k) {
                    vm.set("lang", k)
                    vm.set("voice_name", "")
                    vm.voice.refreshActiveVoiceLabel(k, "")
                }
            }
            PBtn("Test selected language", {
                vm.speak(
                    when (lang) {
                        "bn" -> "আমি বাংলায় কথা বলছি। বলো, কীভাবে সাহায্য করতে পারি?"
                        "bn-en" -> "আমি বাংলা আর English দুটোই বুঝি। Tell me what you need!"
                        "hi" -> "मैं हिंदी में बात कर रही हूँ।"
                        else -> "I am speaking English clearly."
                    }
                )
            }, filled = true)
        }
    }
}

@Composable
fun ThemesScreen(nav: NavController, vm: MayaVM) {
    val prefs by vm.prefs.collectAsState(); val cur = prefs.g("theme", Pals[0].name)
    Page(nav, "Themes", "Neon purple & blue and custom palettes", Icons.Filled.Palette, Color(0xFFD35FA8)) {
        Pals.forEach { t ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(t.bg)
                    .border(if (cur == t.name) 3.dp else 1.dp, if (cur == t.name) t.accent else t.border, RoundedCornerShape(26.dp))
                    .clickable { vm.set("theme", t.name) }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.size(70.dp).clip(RoundedCornerShape(16.dp)).background(t.card2).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(t.accent, t.accent2))))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { listOf(t.accent, t.accent2, t.accent3).forEach { Box(Modifier.size(14.dp).clip(CircleShape).background(it)) } }
                }
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(t.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text(t.desc, color = t.sub, fontSize = 13.sp)
                    Text(if (cur == t.name) "✓ In use" else "Tap to use", color = t.accent, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
fun PrefsScreen(nav: NavController, vm: MayaVM) {
    val ctx = LocalContext.current
    val prefs by vm.prefs.collectAsState()
    var city by remember(prefs) { mutableStateOf(prefs.g("city", "")) }
    Page(nav, "Preferences", "Assistant behaviour & Home weather", Icons.Filled.Tune, Color(0xFF5B7BD8)) {
        MCard {
            SwitchRow("Speak answers aloud", prefs.gb("auto_speak", true), { vm.setB("auto_speak", it) })
            SwitchRow("Continuous conversation", prefs.gb("continuous", false), { vm.setB("continuous", it) }, "Listen again automatically after MAYA finishes speaking.")
            SwitchRow("Use saved memory", prefs.gb("memory_on", true), { vm.setB("memory_on", it) })
        }
        MCard("Home Screen Weather Card") {
            Body("Set your city to display the live Open-Meteo glassmorphism weather card on the Home Screen. Leave blank to hide it.")
            MField(city, { city = it }, "City (e.g. Dhaka)")
            PBtn("Save Weather City", { vm.set("city", city.trim()); toast(ctx, "Weather city updated") }, filled = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PBtn("Manage memory →", { nav.navigate("memory") })
            PBtn("Global Voice →", { nav.navigate("globalvoice") }, filled = true)
        }
    }
}

@Composable
fun SmartScreen(nav: NavController, vm: MayaVM) {
    val prefs by vm.prefs.collectAsState()
    Page(nav, "Smart Features", "Message announcements", Icons.Filled.AutoAwesome, Color(0xFF8E5CE0)) {
        MCard("💬 WhatsApp, Telegram, Messenger") {
            Body("When a new message arrives MAYA can announce the sender. Requires Notification Access. Nothing is sent automatically.")
            SwitchRow("Announce new messages", prefs.gb("announce", false), { vm.setB("announce", it) })
            SwitchRow("Also read message text aloud", prefs.gb("announce_text", false), { vm.setB("announce_text", it) }, "Others nearby may hear it")
            MayaNotificationListener.WATCHED.forEach { (pkg, n) -> SwitchRow("Capture $n", prefs.gb("cap_$pkg", true), { vm.setB("cap_$pkg", it) }) }
        }
    }
}

@Composable
fun AboutScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current
    val cfg by vm.appConfig.collectAsState()
    val manualMsg by vm.manualUpdateMessage.collectAsState()
    val (_, installedVerName) = remember { vm.backend.installedVersionInfo() }
    val releaseDate = cfg.publicReleaseDate.ifBlank { "2026-12-15" }

    val defaultWhatsNew = listOf(
        "Top floating animated AI capsule widget with real-time voice states.",
        "20-minute Free Trial and Premium Licence activation with Google Sync.",
        "New Gemini Flash default model configuration with live API model verification.",
        "Improved AI response speed via real-time SSE streaming.",
        "Fixed voice listening collisions, busy errors, and timeout issues.",
        "Improved Bangla, English, and Banglish speech recognition.",
        "Natural female voice priority selection & TTS engine switching.",
        "Faster sentence-by-sentence streaming voice playback.",
        "Smart Android application launching & phone action safeguards.",
        "Global Voice Assistant & Hey MAYA wake-word detection system.",
        "Screen scanning and visual understanding via Camera & Accessibility.",
        "Improved 3D Neon Purple & Blue UI performance."
    )

    Page(nav, "ABOUT VERSION", "MAYA AI V2.5 · Advanced AI & Smart Voice Update", Icons.Filled.Info, MayaNeonBlue) {
        MCard("Application Information") {
            Body("App Name: MAYA AI", p.text)
            Body("Version: V2.5 ($installedVerName)", MayaCyan)
            Body("Update Name: Advanced AI & Smart Voice Update", p.text)
            Body("Release Date: $releaseDate", p.sub)
            Body("Developer: Sohan", p.text)
            Body("Company: Mr Luma", p.text)
            Body("Package: com.mrluma.maya", p.sub)
        }

        MCard("WHAT'S NEW IN V2.5") {
            if (cfg.publicWhatsNew.isNotBlank()) {
                Body(cfg.publicWhatsNew, p.text)
            } else {
                defaultWhatsNew.forEachIndexed { idx, item ->
                    Text("${idx + 1}. $item", color = p.text, fontSize = 13.sp, lineHeight = 19.sp)
                }
            }
        }

        MCard("Previous Version History") {
            Text("• V2.5 ($releaseDate) — Advanced AI & Smart Voice Update", color = MayaCyan, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Body("  Animated AI widget, server-verified trial & licences, Gemini Flash verification, SSE streaming, female TTS, Global Voice, 3D Neon UI.")
            Text("• V1.0.0 — Initial MAYA AI Release", color = p.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Body("  Core chat, memory, reminders, expenses, Termux bridge, camera vision, and floating avatar.")
        }

        MCard("Software Updates") {
            PBtn(
                "Check for Updates",
                { vm.checkUpdatesManual() },
                modifier = Modifier.fillMaxWidth().testTag("about_check_updates"),
                filled = true
            )
            manualMsg?.let { msg ->
                Body(msg, if (msg.startsWith("Update available")) Green else if (msg.contains("failed", true)) Red else MayaCyan)
            }
        }

        PBtn("Project history →", { nav.navigate("history") })
    }
}
