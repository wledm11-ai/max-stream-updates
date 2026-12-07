package com.maxstream.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.maxstream.tv.core.Subscription

@Composable fun LoginScreen(existing: Subscription?, busy: Boolean, notice: String,
    onSave: (Subscription) -> Unit, onQr: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var name by remember(existing?.id) { mutableStateOf(existing?.name ?: "") }
    var server by remember(existing?.id) { mutableStateOf(existing?.server ?: "") }
    var user by remember(existing?.id) { mutableStateOf(existing?.username ?: "") }
    var password by remember(existing?.id) { mutableStateOf(existing?.password ?: "") }
    var m3u by remember(existing?.id) { mutableStateOf(existing?.m3uUrl ?: "") }
    var type by remember(existing?.id) { mutableStateOf(existing?.type ?: "XTREAM") }
    val initial = remember { FocusRequester() }
    LaunchedEffect(Unit) { initial.requestFocus() }
    Row(Modifier.fillMaxSize().padding(34.dp), horizontalArrangement = Arrangement.spacedBy(48.dp)) {
        Column(Modifier.weight(0.9f).padding(top = 35.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text("MAX", fontSize = 42.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Black, color = MaxPurpleSoft)
            Text("STREAM", fontSize = 25.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = MaxText)
            Text(l("كل اشتراكاتك، في واجهة واحدة للتلفاز.", "All your subscriptions. One TV experience."), fontSize = 24.sp)
            Text(l("تحكم بالريموت، واستمتع بالمكتبة والمفضلة والترجمات. أضف فقط مصادر تملك حق استخدامها.",
                "Navigate with your remote. Browse your library, favorites and subtitles. Use authorized sources only."), fontSize = 17.sp)
            Text(l("يفضل HTTPS. اتصال HTTP وQR ينقلان بيانات الدخول على الشبكة دون تشفير النقل.",
                "Prefer HTTPS. HTTP and local QR pairing send credentials without transport encryption."), fontSize = 14.sp)
            MsButton(l("إضافة باستخدام QR", "Add using QR"), enabled = !busy, onClick = onQr)
            if (existing != null) MsButton(l("رجوع", "Back"), onClick = onBack)
        }
        Column(Modifier.weight(1.1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionTitle(if (existing == null) l("إضافة اشتراك", "Add subscription") else l("تعديل الاشتراك", "Edit subscription"))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MsButton("Xtream Codes", Modifier.focusRequester(initial), !busy) { type = "XTREAM" }
                MsButton("M3U", enabled = !busy) { type = "M3U" }
            }
            MsField(l("اسم الاشتراك", "Subscription name"), name, { name = it })
            if (type == "XTREAM") {
                MsField(l("السيرفر مع http:// أو https://", "Server with http:// or https://"), server, { server = it })
                MsField(l("اسم المستخدم", "Username"), user, { user = it })
                MsField(l("كلمة المرور", "Password"), password, { password = it }, secret = true)
            } else MsField(l("رابط M3U", "M3U URL"), m3u, { m3u = it }, secret = true)
            Notice(notice)
            MsButton(if (busy) l("جارٍ التحقق والتحميل…", "Validating and loading…") else l("حفظ وتحميل", "Save and load"), enabled = !busy) {
                onSave(Subscription(id = existing?.id ?: java.util.UUID.randomUUID().toString(), name = name.trim(),
                    server = server.trim(), username = user.trim(), password = password, m3uUrl = m3u.trim(), type = type))
            }
            MsButton(l("رجوع", "Back"), onClick = onBack)
        }
    }
}
