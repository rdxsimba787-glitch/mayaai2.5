package com.mrluma.maya.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import com.mrluma.maya.data.Project
import com.mrluma.maya.tools.*
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

// ======================= shared workspace (file list, editor, AI tools, export, Termux) =======================
@Composable
fun Workspace(vm: MayaVM, dirState: MutableState<File?>, commands: List<String>, preview: Boolean) {
    val p = LocalPal.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val dir = dirState.value ?: return
    var files by remember(dir) { mutableStateOf(ProjectFiles.list(dir)) }
    var sel by remember(dir) { mutableStateOf(files.firstOrNull { it == "index.html" } ?: files.firstOrNull()) }
    var text by remember(dir, sel) { mutableStateOf(sel?.let { runCatching { File(dir, it).readText() }.getOrDefault("") } ?: "") }
    var out by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    var change by remember { mutableStateOf("") }; var log by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<String?>(null) }
    var pv by remember { mutableStateOf("off") }; var reload by remember { mutableIntStateOf(0) }
    val name = dir.name

    fun allFilesText() = files.joinToString("\n") { f -> "=== FILE: $f ===\n" + runCatching { File(dir, f).readText() }.getOrDefault("") + "\n=== END FILE ===" }.take(24000)
    fun runAi(system: String, user: String, after: (String) -> Unit = { out = it }) { busy = true; out = ""; scope.launch { after(vm.a.assistant.oneShot(system, user).getOrElse { "⚠ ${it.message}" }); busy = false } }

    MCard("Project: $name") {
        Body("${files.size} files · saved in the app's private folder")
        files.forEach { f -> ChoiceRow(f, selected = f == sel) { sel = f } }
    }
    if (sel != null) MCard("Editor: $sel") {
        MField(text, { text = it }, "File content", singleLine = false, minLines = 8)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PBtn("Save file", { File(dir, sel!!).writeText(text); reload++; toast(ctx, "Saved") }, filled = true)
            PBtn("Explain", { runAi("Explain this source file simply for a beginner. Reply in the language the user probably speaks (English unless the code comments are Bengali).", "Path: $sel\n\n${text.take(12000)}") }, enabled = !busy)
        }
    }
    if (preview) MCard("Live preview (renders the real files)") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PBtn("Mobile", { pv = "mobile"; reload++ }, filled = pv == "mobile"); PBtn("Desktop", { pv = "desktop"; reload++ }, filled = pv == "desktop"); PBtn("Close", { pv = "off" }) }
        if (pv != "off") {
            if (!File(dir, "index.html").exists()) Text("No index.html in this project.", color = Gold)
            else Box(Modifier.fillMaxWidth().height(460.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, p.border, RoundedCornerShape(16.dp)).background(Color.White), contentAlignment = Alignment.TopCenter) {
                SitePreview(dir, pv == "mobile", reload, if (pv == "mobile") Modifier.width(360.dp).fillMaxHeight() else Modifier.fillMaxSize())
            }
        }
    }
    MCard("AI tools") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PBtn("Find errors", { runAi("You are a careful code reviewer. List real bugs, syntax errors and security problems, then give the corrected code. Be concise.", allFilesText()) }, enabled = !busy)
        }
        MField(change, { change = it }, "Ask for a change, e.g. add a dark mode", singleLine = false)
        PBtn("Update files", {
            busy = true; out = ""
            scope.launch {
                val r = vm.a.assistant.oneShot(ProjectGen.SYSTEM + "\nOutput ONLY the files that change, each with its COMPLETE new content.", "Current project files:\n${allFilesText()}\n\nChange request: $change")
                r.onSuccess { t -> val g = ProjectGen.parse(t); if (g.files.isEmpty()) out = t else { ProjectFiles.write(ctx, name, g.files); files = ProjectFiles.list(dir); text = sel?.let { runCatching { File(dir, it).readText() }.getOrDefault("") } ?: ""; reload++; out = "Updated: " + g.files.keys.joinToString(", ") } }.onFailure { out = "⚠ ${it.message}" }
                busy = false
            }
        }, enabled = !busy && change.isNotBlank())
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.accent)
        if (out.isNotBlank()) { MarkdownText(out, p.text); PBtn("Copy", { copyText(ctx, out) }) }
    }
    MCard("Move to Termux / build") {
        Body("1) Export saves ${name}.zip into Download/MAYA.  2) Termux unzips it to ~/projects/$name.  3) You run the build commands below. MAYA never runs anything without asking you first.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PBtn("Export ZIP", { val r = ProjectFiles.exportToDownloads(ctx, dir); toast(ctx, if (r != null) "Saved to $r" else "Use Share instead (Android 9 or older)") })
            PBtn("Share ZIP", { ProjectFiles.shareZip(ctx, dir) })
        }
        PBtn("Export + unzip in Termux…", { ProjectFiles.exportToDownloads(ctx, dir); confirm = TermuxBridge.unzipCommand("$name.zip") })
        commands.forEach { c ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF080C26)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(c, color = Color(0xFFBFE6FF), fontSize = 12.sp, modifier = Modifier.weight(1f))
                TextButton({ copyText(ctx, c) }) { Text("Copy") }; TextButton({ confirm = "cd ~/projects/$name && $c" }) { Text("Run") }
            }
        }
        MField(log, { log = it }, "Paste a build log or error here", singleLine = false, minLines = 3)
        PBtn("Diagnose log", { runAi("You diagnose build and runtime logs for Android/Gradle/Termux/Python/Node projects. State the root cause and give exact fix steps.", log.takeLast(8000)) }, enabled = !busy && log.isNotBlank())
    }
    confirm?.let { cmd ->
        AlertDialog({ confirm = null }, containerColor = p.card2, title = { Text("Run in Termux?", color = p.text) }, text = { Column { Body("MAYA will ask Termux to run:"); Text(cmd, color = Color(0xFFBFE6FF), fontSize = 13.sp) } },
            confirmButton = { TextButton({ val e = TermuxBridge.run(ctx, cmd); if (e != null) toast(ctx, e); confirm = null }) { Text("Run") } }, dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } })
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SitePreview(dir: File, mobile: Boolean, reload: Int, modifier: Modifier) {
    AndroidView({ c -> WebView(c).apply {
        webViewClient = WebViewClient()
        settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.allowFileAccess = true
        settings.allowFileAccessFromFileURLs = false; settings.allowUniversalAccessFromFileURLs = false
    } }, modifier, update = { w ->
        if (w.tag != "$mobile-$reload") {
            w.tag = "$mobile-$reload"
            w.settings.userAgentString = if (mobile) null else "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
            w.settings.useWideViewPort = !mobile; w.settings.loadWithOverviewMode = !mobile
            w.loadUrl("file://${File(dir, "index.html").absolutePath}")
        }
    })
}

private suspend fun generate(vm: MayaVM, ctx: android.content.Context, name: String, kind: String, req: String, extra: String, onResult: (File, List<String>, String?) -> Unit) {
    val r = vm.a.assistant.oneShot(ProjectGen.SYSTEM + extra, "Project type: $kind\nProject name: $name\nRequirements: $req")
    r.onSuccess { t ->
        val g = ProjectGen.parse(t)
        if (g.files.isEmpty()) { onResult(File(""), emptyList(), "The AI did not return files in the expected format. Try again or shorten the request.\n\n" + t.take(600)); return }
        val dir = ProjectFiles.write(ctx, name, g.files)
        vm.dao.addProject(Project(name = dir.name, kind = kind, path = dir.absolutePath))
        onResult(dir, g.commands, null)
    }.onFailure { onResult(File(""), emptyList(), "⚠ ${it.message}") }
}

// ======================= CODE BUILDER =======================
@Composable
fun CodeScreen(nav: NavController, vm: MayaVM) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val p = LocalPal.current
    val kinds = listOf("Android App (Kotlin)", "Website (HTML/CSS/JS)", "Python", "Telegram Bot", "Discord Bot", "Minecraft Plugin", "Kotlin", "Java", "C/C++", "Node.js", "Backend API")
    var name by remember { mutableStateOf("") }; var kind by remember { mutableStateOf(kinds[2]) }; var req by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf("") }
    val dir = remember { mutableStateOf<File?>(null) }; var cmds by remember { mutableStateOf<List<String>>(emptyList()) }
    Page(nav, "Code Builder", "Describe it, MAYA writes the whole project", Icons.Filled.Code, Color(0xFF4B8BEC)) {
        MCard("New project") {
            MField(name, { name = it }, "Project name")
            kinds.chunked(2).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row.forEach { k -> PBtn(k, { kind = k }, filled = kind == k) } } }
            MField(req, { req = it }, "What should it do?", singleLine = false, minLines = 4)
            PBtn(if (busy) "Generating…" else "Generate project", {
                busy = true; err = ""; dir.value = null
                scope.launch { generate(vm, ctx, name.ifBlank { "project" }, kind, req, "") { d, c, e -> if (e != null) err = e else { dir.value = d; cmds = c } }; busy = false }
            }, filled = true, enabled = !busy && req.isNotBlank())
            if (busy) { LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.accent); Body("Asking the AI to write all files…") }
            if (err.isNotBlank()) Text(err, color = Gold, fontSize = 13.sp)
        }
        Workspace(vm, dir, cmds, preview = kind.startsWith("Website"))
    }
}

// ======================= WEBSITE BUILDER =======================
@Composable
fun WebsiteScreen(nav: NavController, vm: MayaVM) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("my_site") }; var title by remember { mutableStateOf("My Website") }; var req by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf("") }
    val dir = remember { mutableStateOf<File?>(null) }
    Page(nav, "Website Builder", "HTML, CSS, JavaScript, React, dashboards, logins", Icons.Filled.Web, Color(0xFF9C6BF0)) {
        MCard("Start from a template (works offline)") {
            MField(name, { name = it }, "Project folder name"); MField(title, { title = it }, "Site title")
            Templates.WEB_NAMES.chunked(2).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row.forEach { k ->
                PBtn(k, { val d = ProjectFiles.write(ctx, name, Templates.web(k, title)); scope.launch { vm.dao.addProject(Project(name = d.name, kind = "Website: $k", path = d.absolutePath)) }; dir.value = d }) } } }
            Body("The login template is a front-end demo only. Real logins need a server.")
        }
        MCard("Or let AI build a custom site") {
            MField(req, { req = it }, "Describe the website", singleLine = false, minLines = 3)
            PBtn(if (busy) "Generating…" else "Generate with AI", {
                busy = true; err = ""
                scope.launch { generate(vm, ctx, name, "Website", req, "\nThe entry file MUST be index.html. Use relative paths. Only CDN scripts from cdnjs.cloudflare.com are allowed. Make it responsive.") { d, _, e -> if (e != null) err = e else dir.value = d }; busy = false }
            }, filled = true, enabled = !busy && req.isNotBlank())
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (err.isNotBlank()) Text(err, color = Gold, fontSize = 13.sp)
        }
        Workspace(vm, dir, listOf("python3 -m http.server 8080"), preview = true)
    }
}

// ======================= APK BUILDER =======================
@Composable
fun ApkScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var appName by remember { mutableStateOf("My App") }; var pkg by remember { mutableStateOf("com.example.myapp") }
    var vc by remember { mutableStateOf("1") }; var vn by remember { mutableStateOf("1.0") }; var kotlin by remember { mutableStateOf(true) }
    var logo by remember { mutableStateOf<Bitmap?>(null) }; var err by remember { mutableStateOf("") }
    val dir = remember { mutableStateOf<File?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u: Uri? -> if (u != null) logo = decodeUri(ctx, u, 192) }
    val folder = ProjectFiles.safeName(appName)
    val buildCmd = "cd ~/projects/$folder && gradle assembleDebug && mkdir -p ~/storage/downloads/MAYA && cp app/build/outputs/apk/debug/app-debug.apk ~/storage/downloads/MAYA/$folder.apk && echo BUILD SUCCESSFUL || echo BUILD FAILED"
    Page(nav, "APK Builder", "Generate a real Android project and build it", Icons.Filled.Android, Color(0xFF59B84B)) {
        MCard("App settings") {
            MField(appName, { appName = it }, "App name"); MField(pkg, { pkg = it }, "Package name")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MField(vc, { vc = it }, "Version code", Modifier.weight(1f), keyboard = KeyboardType.Number); MField(vn, { vn = it }, "Version name", Modifier.weight(1f)) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PBtn("Kotlin", { kotlin = true }, filled = kotlin); PBtn("Java", { kotlin = false }, filled = !kotlin) }
            PBtn(if (logo == null) "Choose custom logo" else "Logo chosen ✓ (tap to change)", { pick.launch("image/*") })
            PBtn("Generate project", {
                val spec = Templates.ApkSpec(appName.trim(), pkg.trim(), vc.toIntOrNull() ?: 0, vn.trim(), kotlin)
                val bad = Templates.validate(spec)
                if (bad != null) err = bad else {
                    err = ""; val files = Templates.androidProject(spec).toMutableMap()
                    if (logo != null) files.remove("app/src/main/res/drawable/ic_logo.xml")
                    val d = ProjectFiles.write(ctx, folder, files)
                    logo?.let { b -> val f = File(d, "app/src/main/res/drawable/ic_logo.png"); f.parentFile?.mkdirs(); FileOutputStream(f).use { o -> Bitmap.createScaledBitmap(b, 192, 192, true).compress(Bitmap.CompressFormat.PNG, 100, o) } }
                    File(d, "gradlew").setExecutable(true); File(d, "build.sh").setExecutable(true)
                    scope.launch { vm.dao.addProject(Project(name = d.name, kind = "Android APK (${if (kotlin) "Kotlin" else "Java"})", path = d.absolutePath)) }
                    dir.value = d
                }
            }, filled = true)
            if (err.isNotBlank()) Text(err, color = Gold, fontSize = 13.sp)
        }
        if (dir.value != null) MCard("Build") {
            Body("A real APK exists only after a successful Gradle build. MAYA cannot build inside its own sandbox, so the build runs in Termux (needs JDK 17 + Android SDK + Gradle) or on GitHub Actions (the project includes .github/workflows/build.yml).")
            Body("Build command:"); Text(buildCmd, color = Color(0xFFBFE6FF), fontSize = 12.sp)
            Body("Output: Download/MAYA/$folder.apk (only if the Termux window shows BUILD SUCCESSFUL). Build logs appear in the Termux window; paste them under \"Diagnose log\" for help with errors.")
            Body("Install: open the APK from your Files app, allow \"Install unknown apps\" for that app when Android asks, then tap Install.")
        }
        Workspace(vm, dir, if (dir.value != null) listOf(buildCmd.substringAfter("&& ")) else emptyList(), preview = false)
    }
}

// ======================= TERMUX =======================
@Composable
fun TermuxScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current; val ctx = LocalContext.current
    var cmd by remember { mutableStateOf("") }; var confirm by remember { mutableStateOf(false) }
    val has = TermuxBridge.installed(ctx)
    Page(nav, "Termux Integration", "Safe, approval-based bridge", Icons.Filled.Terminal, Color(0xFF3FA37A)) {
        MCard("Status") {
            Text(if (has) "Termux is installed" else "Termux not found (install it from F-Droid or GitHub)", color = if (has) Green else Gold)
            Body("MAYA cannot read Termux files or run hidden commands. It can only ask Termux to run one command at a time, after you tap Run in a confirmation dialog.")
        }
        MCard("One-time setup in Termux") {
            Text("termux-setup-storage\nmkdir -p ~/.termux\necho \"allow-external-apps=true\" >> ~/.termux/termux.properties\ntermux-reload-settings", color = Color(0xFFBFE6FF), fontSize = 12.sp)
            PBtn("Copy setup commands", { copyText(ctx, "termux-setup-storage\nmkdir -p ~/.termux\necho \"allow-external-apps=true\" >> ~/.termux/termux.properties\ntermux-reload-settings") })
            Body("Then open Permissions → \"Run commands in Termux\" → Enable.")
        }
        MCard("Run a command") {
            MField(cmd, { cmd = it }, "Command", singleLine = false)
            PBtn("Run in Termux…", { confirm = true }, filled = true, enabled = cmd.isNotBlank())
            PBtn("Copy", { copyText(ctx, cmd) })
        }
        Body("File transfer: Code/Website/APK Builder export a ZIP to Download/MAYA, then Termux unzips it from ~/storage/downloads/MAYA.")
    }
    if (confirm) AlertDialog({ confirm = false }, containerColor = p.card2, title = { Text("Run in Termux?", color = p.text) }, text = { Text(cmd, color = Color(0xFFBFE6FF), fontSize = 13.sp) },
        confirmButton = { TextButton({ TermuxBridge.run(ctx, cmd)?.let { toast(ctx, it) }; confirm = false }) { Text("Run") } }, dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
}

// ======================= HISTORY =======================
@Composable
fun HistoryScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current; val scope = rememberCoroutineScope()
    val list by vm.projects.collectAsState(); val dir = remember { mutableStateOf<File?>(null) }
    Page(nav, "Project History", "Projects MAYA generated on this phone", Icons.Filled.History, Color(0xFFB08A4B)) {
        if (list.isEmpty()) Body("No projects yet. Create one in Code Builder, Website Builder or APK Builder.")
        list.forEach { pr ->
            Row(Modifier.fillMaxWidth().glass(20.dp).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(pr.name, color = p.text, fontSize = 16.sp); Text("${pr.kind} · ${fmtDateTime(pr.time)}", color = p.sub, fontSize = 12.sp) }
                TextButton({ dir.value = File(pr.path).takeIf { it.exists() } }) { Text("Open") }
                IconButton({ scope.launch { File(pr.path).deleteRecursively(); vm.dao.deleteProject(pr); if (dir.value?.absolutePath == pr.path) dir.value = null } }) { Icon(Icons.Filled.Delete, "Delete", tint = Red) }
            }
        }
        Workspace(vm, dir, emptyList(), preview = true)
    }
}
