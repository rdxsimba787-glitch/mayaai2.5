package com.mrluma.maya.ui

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import com.mrluma.maya.data.*
import com.mrluma.maya.service.MayaNotificationListener
import com.mrluma.maya.tools.Messaging
import com.mrluma.maya.tools.runOcr
import kotlinx.coroutines.launch
import java.util.*

// ======================= CAMERA VISION =======================
@Composable
fun CameraScreen(nav: NavController, vm: MayaVM) {
    val ctx = LocalContext.current; val owner = LocalLifecycleOwner.current; val scope = rememberCoroutineScope(); val p = LocalPal.current
    var granted by remember { mutableStateOf(hasPerm(ctx, Manifest.permission.CAMERA)) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    var question by remember { mutableStateOf("") }; var answer by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) { bmp = decodeUri(ctx, uri); answer = "" } }
    val controller = remember { LifecycleCameraController(ctx).apply { setEnabledUseCases(CameraController.IMAGE_CAPTURE) } }
    DisposableEffect(owner, granted) { if (granted) controller.bindToLifecycle(owner); onDispose { controller.unbind() } }

    fun ask(q: String) {
        val b = bmp ?: return; busy = true; answer = ""
        scope.launch {
            if (!vm.ensureAiAccess()) { busy = false; return@launch }
            val r = vm.a.assistant.oneShot("You are MAYA, a helpful vision assistant. Answer in the user's language (Bengali, English or Hindi). Be clear and concise. Never reveal passwords, OTPs or card numbers you may see; tell the user to hide them instead.", q, b.toJpegB64())
            answer = r.getOrElse { "⚠ ${it.message}" }; busy = false
        }
    }
    Page(nav, "Camera Vision", "Ask MAYA about what you see", Icons.Filled.CameraAlt, Color(0xFF1FB8A6)) {
        if (bmp == null) {
            if (!granted) MCard("Camera permission") { Body("MAYA only opens the camera on this screen, and only takes a picture when you tap Capture."); PBtn("Allow camera", { perm.launch(Manifest.permission.CAMERA) }, filled = true) }
            else Box(Modifier.fillMaxWidth().height(380.dp).clip(RoundedCornerShape(26.dp)).border(1.dp, p.border, RoundedCornerShape(26.dp))) {
                AndroidView({ c -> PreviewView(c).apply { this.controller = controller } }, Modifier.fillMaxSize())
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (granted) PBtn("📷 Capture", {
                    controller.takePicture(ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) { val b = image.toBitmap().rotated(image.imageInfo.rotationDegrees); image.close(); bmp = b; answer = "" }
                        override fun onError(e: ImageCaptureException) { toast(ctx, "Capture failed: ${e.message}") }
                    })
                }, filled = true)
                PBtn("Upload image / screenshot", { pick.launch("image/*") })
            }
        } else {
            Image(bmp!!.asImageBitmap(), null, Modifier.fillMaxWidth().heightIn(max = 380.dp).clip(RoundedCornerShape(22.dp)), contentScale = ContentScale.Fit)
            PBtn("Retake / choose another", { bmp = null; answer = "" })
            MCard("Ask") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PBtn("Describe", { ask("Describe this image in detail.") }, enabled = !busy); PBtn("Explain object", { ask("What is the main object? Explain what it is and how it is used.") }, enabled = !busy) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PBtn("Read text (AI)", { ask("Read ALL text in this image exactly, in its original language.") }, enabled = !busy); PBtn("Analyze document", { ask("This is a document. Summarize it and list the key points, dates and amounts.") }, enabled = !busy) }
                PBtn("Read text (on-device OCR, Latin)", { busy = true; scope.launch { val t = runOcr(bmp!!); answer = t.ifBlank { "No Latin text found. Try \"Read text (AI)\" for Bengali or Hindi." }; busy = false } }, enabled = !busy)
                MField(question, { question = it }, "Ask your own question")
                PBtn("Ask MAYA", { if (question.isNotBlank()) ask(question) }, filled = true, enabled = !busy && question.isNotBlank())
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.accent)
        if (answer.isNotBlank()) MCard("Answer") { MarkdownText(answer, p.text); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PBtn("Copy", { copyText(ctx, answer) }); PBtn("Read aloud", { vm.speak(answer) }) } }
        Body("Images are sent to your chosen AI provider only when you tap an action. Configure a vision-capable model in AI Model.")
    }
}

// ======================= REMINDERS =======================
private fun nextAt(hour: Int, min: Int, addDays: Int = 0): Long = Calendar.getInstance().apply {
    set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, min); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    if (addDays > 0) add(Calendar.DAY_OF_YEAR, addDays) else if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
}.timeInMillis

@Composable
fun RemindersScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current; val ctx = LocalContext.current
    val list by vm.reminders.collectAsState()
    var quick by remember { mutableStateOf("") }; var dialog by remember { mutableStateOf<Reminder?>(null) }; var showNew by remember { mutableStateOf(false) }
    var notifOk by remember { mutableStateOf(Build.VERSION.SDK_INT < 33 || hasPerm(ctx, Manifest.permission.POST_NOTIFICATIONS)) }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notifOk = it }
    fun add(t: Long) { vm.addReminder(Reminder(title = quick.ifBlank { "Reminder" }, time = t)); quick = ""; toast(ctx, "Reminder set for ${fmtDateTime(t)}") }
    val now = System.currentTimeMillis()
    Page(nav, "Reminders", "Never forget anything", Icons.Filled.Notifications, Color(0xFFD9A441)) {
        if (Build.VERSION.SDK_INT >= 33 && !notifOk) MCard("Notifications are off") { Body("Allow notifications so reminders can alert you."); PBtn("Allow notifications", { notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS) }, filled = true) }
        MCard("Quick add") {
            MField(quick, { quick = it }, "Remind me to …")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PBtn("In 10 min", { add(now + 600_000) }); PBtn("In 30 min", { add(now + 1_800_000) }); PBtn("In 1 hour", { add(now + 3_600_000) }) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PBtn("In 3 hours", { add(now + 10_800_000) }); PBtn("Tonight 9 PM", { add(nextAt(21, 0)) }) }
            PBtn("Tomorrow 8 AM", { add(nextAt(8, 0, 1)) })
        }
        MCard("🍽 Daily routine / দৈনিক রুটিন") {
            Body("Daily notifications for breakfast, lunch and dinner. Switch them on, change the time or edit the text.")
            PBtn("Add routine reminders", {
                listOf("সকালের নাস্তার সময় / Breakfast time" to (8 to 0), "দুপুরের খাবারের সময় / Lunch time" to (14 to 0), "রাতের খাবারের সময় / Dinner time" to (20 to 0)).forEach { (t, hm) -> vm.addReminder(Reminder(title = t, time = nextAt(hm.first, hm.second), repeat = "DAILY")) }
            })
        }
        list.forEach { r ->
            Row(Modifier.fillMaxWidth().glass(22.dp).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { dialog = r }) {
                    Text(r.title, color = p.text, fontSize = 16.sp)
                    Text(fmtDateTime(r.time) + if (r.repeat != "NONE") "  ·  ${r.repeat.lowercase()}" else "", color = p.accent, fontSize = 13.sp)
                }
                Switch(r.enabled, { vm.saveReminder(r.copy(enabled = it, time = if (it && r.time < System.currentTimeMillis() && r.repeat == "NONE") System.currentTimeMillis() + 3_600_000 else r.time)) },
                    colors = SwitchDefaults.colors(checkedTrackColor = p.accent2))
                IconButton({ vm.deleteReminder(r) }) { Icon(Icons.Filled.Delete, "Delete", tint = Red) }
            }
        }
        PBtn("+ New reminder (all options)", { showNew = true })
        Body("Reminders use Android WorkManager, so they survive restarts. Timing can be a few minutes late when battery saver is on.")
    }
    if (showNew || dialog != null) ReminderDialog(dialog, { showNew = false; dialog = null }) { r -> if (r.id == 0L) vm.addReminder(r) else vm.saveReminder(r); showNew = false; dialog = null }
}

@Composable
private fun ReminderDialog(initial: Reminder?, onDismiss: () -> Unit, onSave: (Reminder) -> Unit) {
    val p = LocalPal.current; val ctx = LocalContext.current
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var time by remember { mutableLongStateOf(initial?.time ?: (System.currentTimeMillis() + 3_600_000)) }
    var repeat by remember { mutableStateOf(initial?.repeat ?: "NONE") }
    AlertDialog(onDismiss, containerColor = p.card2, title = { Text(if (initial == null) "New reminder" else "Edit reminder", color = p.text) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MField(title, { title = it }, "What to remember")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PBtn("📅 " + fmtDate(time), { val c = Calendar.getInstance().apply { timeInMillis = time }
                    DatePickerDialog(ctx, { _, y, m, d -> time = Calendar.getInstance().apply { timeInMillis = time; set(y, m, d) }.timeInMillis }, c[Calendar.YEAR], c[Calendar.MONTH], c[Calendar.DAY_OF_MONTH]).show() })
                val curCal = Calendar.getInstance().apply { timeInMillis = time }
                PBtn("⏰ " + String.format(Locale.US, "%02d:%02d", curCal[Calendar.HOUR_OF_DAY], curCal[Calendar.MINUTE]), {
                    val c = Calendar.getInstance().apply { timeInMillis = time }
                    TimePickerDialog(ctx, { _, h, mi -> time = Calendar.getInstance().apply { timeInMillis = time; set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, mi); set(Calendar.SECOND, 0) }.timeInMillis }, c[Calendar.HOUR_OF_DAY], c[Calendar.MINUTE], true).show() })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("NONE", "DAILY", "WEEKLY").forEach { PBtn(it.lowercase().replaceFirstChar { c -> c.uppercase() }, { repeat = it }, filled = repeat == it) } }
        }
    }, confirmButton = { TextButton({ onSave((initial ?: Reminder(title = "", time = time)).copy(title = title.ifBlank { "Reminder" }, time = time, repeat = repeat, enabled = true)) }) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

// ======================= EXPENSES =======================
@Composable
fun ExpensesScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current; val scope = rememberCoroutineScope()
    val all by vm.expenses.collectAsState(); val prefs by vm.prefs.collectAsState()
    var offset by remember { mutableIntStateOf(0) }; var edit by remember { mutableStateOf<Expense?>(null) }; var showAdd by remember { mutableStateOf(false) }
    val cal = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); add(Calendar.MONTH, offset) }
    val start = cal.timeInMillis; val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val end = (cal.clone() as Calendar).apply { add(Calendar.MONTH, 1) }.timeInMillis
    val month = all.filter { it.date in start until end }
    val total = month.sumOf { it.amount }
    val today = Calendar.getInstance()
    val inCurrent = offset == 0
    val daysCounted = if (inCurrent) today[Calendar.DAY_OF_MONTH] else daysInMonth
    val dayStart = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    val todayTotal = all.filter { it.date in dayStart until dayStart + 86_400_000 }.sumOf { it.amount }
    fun money(v: Double) = "BDT " + String.format(Locale.US, "%,.2f", v)
    Page(nav, "Expenses", "Daily and monthly spending (BDT)", Icons.Filled.Payments, Color(0xFF3DBE8B)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            PBtn("‹", { offset-- }); Text(android.text.format.DateFormat.format("MMMM yyyy", cal.time).toString(), color = p.text, fontSize = 18.sp); PBtn("›", { if (offset < 0) offset++ }, enabled = offset < 0)
        }
        MCard("Monthly summary") {
            Text(money(total), color = p.accent, fontSize = 28.sp)
            Body("Average per day: ${money(if (daysCounted > 0) total / daysCounted else 0.0)}   ·   Entries: ${month.size}")
            if (inCurrent) Body("Today: ${money(todayTotal)}")
            val byCat = month.groupBy { it.category }.mapValues { e -> e.value.sumOf { it.amount } }.toList().sortedByDescending { it.second }
            byCat.forEach { (c, v) ->
                Text("$c  ·  ${money(v)}", color = p.text, fontSize = 14.sp)
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(p.card2)) { Box(Modifier.fillMaxWidth((v / total).toFloat().coerceIn(0.02f, 1f)).height(6.dp).background(p.accent)) }
            }
            val byMem = month.groupBy { it.member }.mapValues { e -> e.value.sumOf { it.amount } }
            if (byMem.size > 1) { Text("Members", color = p.accent, fontSize = 15.sp); byMem.forEach { (m, v) -> Body("$m: ${money(v)}") } }
        }
        PBtn("+ Add expense", { showAdd = true }, Modifier.fillMaxWidth(), filled = true)
        month.forEach { e ->
            Row(Modifier.fillMaxWidth().glass(20.dp).clickable { edit = e }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(e.title, color = p.text, fontSize = 16.sp); Text("${e.category} · ${e.member} · ${fmtDate(e.date)}", color = p.sub, fontSize = 12.sp) }
                Text(money(e.amount), color = p.accent, fontSize = 15.sp)
                IconButton({ scope.launch { vm.dao.deleteExpense(e) } }) { Icon(Icons.Filled.Delete, "Delete", tint = Red) }
            }
        }
        if (month.isEmpty()) Body("No expenses this month.")
    }
    if (showAdd || edit != null) ExpenseDialog(edit, prefs.g("owner", "Sohan"), all.map { it.member }.distinct(), { showAdd = false; edit = null }) { e -> scope.launch { if (e.id == 0L) vm.dao.addExpense(e) else vm.dao.updateExpense(e) }; showAdd = false; edit = null }
}

@Composable
private fun ExpenseDialog(initial: Expense?, owner: String, members: List<String>, onDismiss: () -> Unit, onSave: (Expense) -> Unit) {
    val p = LocalPal.current; val ctx = LocalContext.current
    val cats = listOf("Food", "Transport", "Bills", "Shopping", "Health", "Other")
    var title by remember { mutableStateOf(initial?.title ?: "") }; var amount by remember { mutableStateOf(initial?.amount?.toString() ?: "") }
    var cat by remember { mutableStateOf(initial?.category ?: "Food") }; var member by remember { mutableStateOf(initial?.member ?: owner) }
    var date by remember { mutableLongStateOf(initial?.date ?: System.currentTimeMillis()) }
    AlertDialog(onDismiss, containerColor = p.card2, title = { Text(if (initial == null) "Add expense" else "Edit expense", color = p.text) }, text = {
        Column(Modifier.verticalScrollCompat(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MField(title, { title = it }, "What was it for?"); MField(amount, { amount = it }, "Amount (BDT)", keyboard = KeyboardType.Decimal)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { cats.take(3).forEach { PBtn(it, { cat = it }, filled = cat == it) } }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { cats.drop(3).forEach { PBtn(it, { cat = it }, filled = cat == it) } }
            MField(member, { member = it }, "Member")
            if (members.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { members.take(3).forEach { PBtn(it, { member = it }) } }
            PBtn("📅 " + fmtDate(date), { val c = Calendar.getInstance().apply { timeInMillis = date }
                DatePickerDialog(ctx, { _, y, m, d -> date = Calendar.getInstance().apply { set(y, m, d, 12, 0, 0) }.timeInMillis }, c[Calendar.YEAR], c[Calendar.MONTH], c[Calendar.DAY_OF_MONTH]).show() })
        }
    }, confirmButton = { TextButton({ val a = amount.toDoubleOrNull(); if (a == null || a <= 0) toast(ctx, "Enter a valid amount") else onSave((initial ?: Expense(title = "", amount = 0.0, category = "", member = "", date = date)).copy(title = title.ifBlank { cat }, amount = a, category = cat, member = member.ifBlank { owner }, date = date)) }) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@Composable private fun Modifier.verticalScrollCompat(): Modifier = this.then(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()))

// ======================= SAVED PEOPLE =======================
@Composable
fun PeopleScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val people by vm.people.collectAsState()
    var q by remember { mutableStateOf("") }; var edit by remember { mutableStateOf<Person?>(null) }; var showAdd by remember { mutableStateOf(false) }; var msg by remember { mutableStateOf<Person?>(null) }
    var importName by remember { mutableStateOf("") }; var importPhone by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.data?.let { uri ->
            ctx.contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { c ->
                if (c.moveToFirst()) { importName = c.getString(0) ?: ""; importPhone = c.getString(1) ?: ""; showAdd = true }
            }
        }
    }
    val shown = people.filter { q.isBlank() || it.name.contains(q, true) || it.phone.contains(q) || it.relation.contains(q, true) }
    Page(nav, "Saved People", "Contacts MAYA can message for you", Icons.Filled.Group, Color(0xFFB45CC8)) {
        MField(q, { q = it }, "Search people")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PBtn("+ Add", { importName = ""; importPhone = ""; showAdd = true }, filled = true)
            PBtn("Pick from contacts", { picker.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)) })
        }
        Body("\"Pick from contacts\" uses Android's own picker: MAYA sees only the one contact you choose and needs no contacts permission.")
        shown.forEach { pe ->
            Row(Modifier.fillMaxWidth().glass(20.dp).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(pe.name, color = p.text, fontSize = 17.sp); Text("${pe.relation.ifBlank { "—" }} · ${pe.phone} · ${Messaging.APPS[pe.app] ?: "no app"}", color = p.sub, fontSize = 12.sp) }
                IconButton({ msg = pe }) { Icon(Icons.Filled.Message, "Message", tint = p.accent) }
                IconButton({ edit = pe }) { Icon(Icons.Filled.Edit, "Edit", tint = p.accent) }
                IconButton({ scope.launch { vm.dao.deletePerson(pe) } }) { Icon(Icons.Filled.Delete, "Delete", tint = Red) }
            }
        }
        if (shown.isEmpty()) Body("No people yet.")
    }
    if (showAdd || edit != null) {
        val init = edit
        var name by remember { mutableStateOf(init?.name ?: importName) }; var phone by remember { mutableStateOf(init?.phone ?: importPhone) }
        var rel by remember { mutableStateOf(init?.relation ?: "") }; var app by remember { mutableStateOf(init?.app ?: "com.whatsapp") }
        AlertDialog({ showAdd = false; edit = null }, containerColor = p.card2, title = { Text(if (init == null) "Add person" else "Edit person", color = p.text) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MField(name, { name = it }, "Name"); MField(phone, { phone = it }, "Phone (with country code)", keyboard = KeyboardType.Phone); MField(rel, { rel = it }, "Relationship")
                Messaging.APPS.forEach { (pkg, label) -> ChoiceRow(label, selected = app == pkg) { app = pkg } }
            }
        }, confirmButton = { TextButton({
            if (name.isBlank()) toast(ctx, "Name is required") else { scope.launch { val x = Person(id = init?.id ?: 0, name = name.trim(), phone = phone.trim(), relation = rel.trim(), app = app); if (init == null) vm.dao.addPerson(x) else vm.dao.updatePerson(x) }; showAdd = false; edit = null }
        }) { Text("Save") } }, dismissButton = { TextButton({ showAdd = false; edit = null }) { Text("Cancel") } })
    }
    msg?.let { pe -> DraftDialog(vm, pe.name, pe.phone, pe.app, "", { msg = null }) }
}

// ======================= DRAFTS =======================
@Composable
fun DraftDialog(vm: MayaVM, who: String, phone: String?, pkg: String, incoming: String, onDismiss: () -> Unit) {
    val p = LocalPal.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var app by remember { mutableStateOf(pkg) }
    fun gen(lang: String) {
        busy = true
        scope.launch {
            if (!vm.ensureAiAccess()) { busy = false; return@launch }
            val sys = "You write short, warm, natural chat messages on behalf of the user. Output ONLY the message text, no quotes, no explanation. Language: $lang. Never include passwords, OTPs or payment details."
            val usr = if (incoming.isNotBlank()) "$who sent: \"$incoming\". Write a suitable reply from me." else "Write a friendly message from me to $who."
            draft = vm.a.assistant.oneShot(sys, usr).getOrElse { "⚠ ${it.message}" }; busy = false
        }
    }
    AlertDialog(onDismiss, containerColor = p.card2, title = { Text("Message $who", color = p.text) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (incoming.isNotBlank()) Body("They wrote: $incoming")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { PBtn("AI draft (বাংলা)", { gen("Bengali") }, enabled = !busy); PBtn("AI draft (English)", { gen("English") }, enabled = !busy) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.accent)
            MField(draft, { draft = it }, "Draft (you can edit it)", singleLine = false, minLines = 3)
            Messaging.APPS.entries.chunked(2).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row.forEach { (k, v) -> PBtn(v, { app = k }, filled = app == k) } } }
            Body("MAYA never sends silently. Tapping Open fills your draft in the app and YOU press Send there.")
        }
    }, confirmButton = { TextButton({ if (draft.isBlank() || draft.startsWith("⚠")) toast(ctx, "Write or generate a draft first") else if (!Messaging.openWithDraft(ctx, app, phone, draft)) toast(ctx, "Could not open that app. Is it installed?") else onDismiss() }) { Text("Open in app") } },
        dismissButton = { Row { TextButton({ copyText(ctx, draft) }) { Text("Copy") }; TextButton(onDismiss) { Text("Close") } } })
}

// ======================= MESSAGES (incoming) =======================
@Composable
fun MessagesScreen(nav: NavController, vm: MayaVM) {
    val p = LocalPal.current; val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val inc by vm.incoming.collectAsState(); val people by vm.people.collectAsState(); val prefs by vm.prefs.collectAsState()
    var draftFor by remember { mutableStateOf<Incoming?>(null) }
    val listenerOn = androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
    Page(nav, "Messages & Drafts", "WhatsApp · Messenger · Telegram", Icons.Filled.Message, Color(0xFF39B0FF)) {
        MCard("Status") {
            Text(if (listenerOn) "Notification access: connected" else "Notification access: OFF", color = if (listenerOn) Green else Gold, fontSize = 16.sp)
            Body("MAYA only sees the notification text Android shows you. It never opens chat databases and never replies by itself.")
            if (!listenerOn) PBtn("Open notification access settings", { ctx.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }, filled = true)
            if (!prefs.gb("msg_master", true)) Text("Master switch is OFF (Automation page).", color = Gold)
        }
        if (inc.isEmpty()) Body("No messages captured yet. New message notifications appear here.")
        else PBtn("Clear list", { scope.launch { vm.dao.clearIncoming() } }, color = Red)
        inc.forEach { m ->
            Column(Modifier.fillMaxWidth().glass(20.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${m.appName} · ${m.sender}", color = p.accent, fontSize = 15.sp); Text(m.text, color = p.text, fontSize = 15.sp); Text(fmtDateTime(m.time), color = p.sub, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PBtn("Suggest reply", { draftFor = m }, filled = true)
                    PBtn("Open conversation", { if (!Messaging.openApp(ctx, m.pkg)) toast(ctx, "App not found") })
                }
            }
        }
    }
    draftFor?.let { m -> val ph = people.firstOrNull { it.name.equals(m.sender, true) }?.phone; DraftDialog(vm, m.sender, ph, m.pkg, m.text) { draftFor = null } }
}
