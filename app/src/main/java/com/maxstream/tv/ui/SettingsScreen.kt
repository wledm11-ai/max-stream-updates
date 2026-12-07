package com.maxstream.tv.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.maxstream.tv.core.Subscription
import com.maxstream.tv.BuildConfig
import kotlinx.coroutines.launch

private data class SettingsTile(val id: String, val icon: String, val titleAr: String, val titleEn: String,
    val subtitleAr: String, val subtitleEn: String, val color: Color)

private val settingsTiles = listOf(
    SettingsTile("GENERAL", "⚙", "عام", "General", "الاشتراكات والخروج والحماية", "Subscriptions, exit and protection", Color(0xFFB86A32)),
    SettingsTile("LANGUAGE", "文", "اللغة والمنطقة", "Language & region", "اللغة واتجاه الشاشة", "Language and direction", Color(0xFFE6A900)),
    SettingsTile("VIEW", "▦", "العرض", "View", "حجم البطاقات والشبكة", "Card size and grid", Color(0xFFB7C600)),
    SettingsTile("DESIGN", "✦", "التصميم والألوان", "Design and color", "الثيم والألوان والإضاءة", "Themes, colors and highlights", Color(0xFF8DB500)),
    SettingsTile("MENU", "☷", "القائمة", "Menu", "ترتيب الأقسام وإظهارها", "Order and visibility", Color(0xFF54C900)),
    SettingsTile("PLAYER", "▶", "المشغل", "Player", "الجودة والـ Buffer والتشغيل", "Quality, buffer and playback", Color(0xFF16B873)),
    SettingsTile("AUDIO", "♫", "الصوت والترجمة", "Audio & subtitles", "اللغة والحجم والتوقيت", "Language, size and timing", Color(0xFF00BFC0)),
    SettingsTile("CATEGORIES", "◇", "التصنيفات", "Categories", "إخفاء تصنيفات الاشتراك", "Hide subscription categories", Color(0xFF079BD2)),
    SettingsTile("API", "★", "مفاتيح API", "API keys", "TMDB وOpenSubtitles", "TMDB and OpenSubtitles", Color(0xFF3979D8)),
    SettingsTile("PROFILES", "♙", "البروفايلات", "Profiles", "المفضلة وسجل كل مشاهد", "Favorites and history per viewer", Color(0xFF7657D9)),
    SettingsTile("UPDATE", "⇩", "التحديث", "Updates", "تحديث التطبيق وقائمة التشغيل", "App and playlist updates", Color(0xFFB047C8)),
    SettingsTile("ABOUT", "ⓘ", "حول MAX STREAM", "About MAX STREAM", "الإصدار والمصادر", "Version and sources", Color(0xFFC43879))
)

@Composable fun SettingsScreen(vm: MainViewModel, onBack: () -> Unit, onEdit: (Subscription) -> Unit, onAdd: () -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val subscriptions by vm.subscriptions.collectAsStateWithLifecycle()
    val active by vm.activeId.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<String?>(null) }
    var tmdb by remember { mutableStateOf(s.tmdbKey) }
    var subtitle by remember { mutableStateOf(s.subtitleKey) }
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<String?>(null) }
    var updateStatus by remember { mutableStateOf("") }
    val context = LocalContext.current
    val updateScope = rememberCoroutineScope()
    val back = { if (selected != null) selected = null else onBack() }
    BackHandler(onBack = back)

    if (selected == null) {
        SettingsHome(onBack = onBack) { selected = it }
    } else {
        val tile = settingsTiles.first { it.id == selected }
        Column(Modifier.fillMaxSize().padding(horizontal = 30.dp, vertical = 22.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tile.icon, color = tile.color, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Column {
                        Text(l(tile.titleAr, tile.titleEn), color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                        Text(l(tile.subtitleAr, tile.subtitleEn), color = MaxMutedText, fontSize = 13.sp)
                    }
                }
                MsButton(l("رجوع", "Back"), Modifier.width(110.dp).height(38.dp), onClick = { selected = null })
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(6.dp)) {
                when (selected) {
                    "GENERAL" -> {
                        item { SettingsSectionHeader(l("الاشتراكات", "Subscriptions"), "01") }
                        items(subscriptions, key = { "sub:${it.id}" }) { sub ->
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(sub.name + if (sub.id == active) l(" — نشط", " — active") else "", fontSize = 19.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    MsButton(l("تبديل", "Switch"), enabled = !busy) { vm.switchSubscription(sub.id) }
                                    MsButton(l("تعديل", "Edit"), enabled = !busy) { onEdit(sub) }
                                    MsButton(l("حذف", "Delete"), enabled = !busy) { deleting = sub.id }
                                    if (deleting == sub.id) {
                                        MsButton(l("تأكيد الحذف", "Confirm delete")) { vm.remove(sub.id); deleting = null }
                                        MsButton(l("إلغاء", "Cancel")) { deleting = null }
                                    }
                                }
                            }
                        }
                        item { MsButton(l("إضافة اشتراك", "Add subscription"), onClick = onAdd) }
                        item { ProtectionSettings(vm, s.parentalEnabled, pin, { pin = it }) { value ->
                            if (value == "disable") vm.prefs.updateSettings { it.copy(parentalEnabled = false) }
                            else if (pin.length in 4..12 && pin.all(Char::isDigit)) { vm.prefs.savePin(pin); vm.prefs.updateSettings { it.copy(parentalEnabled = true) }; pin = ""; message = "OK" }
                            else message = "PIN: 4–12"
                        } }
                        item { Notice(message) }
                    }
                    "LANGUAGE" -> {
                        item { ChoiceRow(l("لغة التطبيق واتجاهه", "App language and direction"), if (s.language == "ar") "العربية / RTL" else "English / LTR", listOf("العربية / RTL", "English / LTR")) { value -> vm.prefs.updateSettings { it.copy(language = if (value.startsWith("العربية")) "ar" else "en") } } }
                        item { Text(l("تغيير اللغة يطبق فوراً على النصوص واتجاه التنقل.", "Changing language applies immediately to text and navigation direction."), color = MaxMutedText, fontSize = 13.sp) }
                    }
                    "VIEW" -> {
                        item { ChoiceRow(l("حجم البطاقات", "Card size"), s.cardSize, listOf("SMALL", "MEDIUM", "LARGE")) { value -> vm.prefs.updateSettings { it.copy(cardSize = value) } } }
                        item { ChoiceRow(l("شكل صورة البطاقة", "Card image shape"), s.cardShape, listOf("LANDSCAPE", "PORTRAIT")) { value -> vm.prefs.updateSettings { it.copy(cardShape = value) } } }
                        item { ChoiceRow(l("عدد عناصر صفحة التحميل", "Items per loading page"), s.pageSize.toString(), listOf("20", "40", "80")) { value -> vm.prefs.updateSettings { it.copy(pageSize = value.toInt()) } } }
                        item { ToggleRow(l("الخلفية الديناميكية", "Dynamic backdrop"), s.dynamicBackdrop) { value -> vm.prefs.updateSettings { it.copy(dynamicBackdrop = value) } } }
                        item { ChoiceRow(l("شدة تعتيم الخلفية", "Backdrop dimming"), "${(s.dim * 100).toInt()}%", listOf("0%", "40%", "55%", "68%", "80%", "90%")) { value -> vm.prefs.updateSettings { it.copy(dim = value.removeSuffix("%").toFloat() / 100) } } }
                    }
                    "DESIGN" -> {
                        item { ChoiceRow(l("الثيم والخلفية", "Theme and background"), s.theme, listOf("DARK", "AMOLED", "OCEAN", "SLATE", "WARM")) { value -> vm.prefs.updateSettings { it.copy(theme = value) } } }
                        item { ChoiceRow(l("اللون المميز", "Accent color"), s.accent, listOf("CYAN", "PURPLE", "BLUE", "MAGENTA", "ROSE", "GREEN", "GOLD")) { value -> vm.prefs.updateSettings { it.copy(accent = value) } } }
                        item { ChoiceRow(l("لون الأيقونة النشطة", "Active icon color"), s.activeIconColor, listOf("CYAN", "PURPLE", "MAGENTA", "BLUE", "ROSE", "GOLD")) { value -> vm.prefs.updateSettings { it.copy(activeIconColor = value) } } }
                        item { Text(l("الثيم يغير الخلفية الأساسية، واللون المميز يطبق على التركيز والأزرار والإضاءة. يتم الحفظ فوراً.", "Theme changes the base background, while accent applies to focus, buttons and highlights. Changes save instantly."), color = MaxMutedText, fontSize = 13.sp) }
                    }
                    "MENU" -> {
                        items((s.sections + listOf("LIVE", "VOD", "SERIES", "FAVORITES", "SEARCH", "SETTINGS")).distinct(), key = { "section:$it" }) { section ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(sectionName(section), Modifier.weight(1f).padding(top = 12.dp), fontSize = 17.sp)
                                MsButton(if (section in s.sections) l("إخفاء", "Hide") else l("إظهار", "Show")) { vm.prefs.updateSettings { current -> current.copy(sections = if (section in current.sections) current.sections - section else current.sections + section) } }
                                MsButton(l("قبل", "Earlier"), enabled = section in s.sections && s.sections.indexOf(section) > 0) { vm.prefs.updateSettings { current -> current.copy(sections = current.sections.toMutableList().also { list -> val i = list.indexOf(section); if (i > 0) java.util.Collections.swap(list, i, i - 1) }) } }
                                MsButton(l("بعد", "Later"), enabled = section in s.sections && s.sections.indexOf(section) < s.sections.lastIndex) { vm.prefs.updateSettings { current -> current.copy(sections = current.sections.toMutableList().also { list -> val i = list.indexOf(section); if (i in 0 until list.lastIndex) java.util.Collections.swap(list, i, i + 1) }) } }
                            }
                        }
                    }
                    "PLAYER" -> {
                        item { ChoiceRow(l("حد أقصى لدقة الفيديو", "Maximum video height"), s.maxVideoHeight.toString(), listOf("0", "480", "720", "1080", "2160")) { value -> vm.prefs.updateSettings { it.copy(maxVideoHeight = value.toInt()) } } }
                        item { ChoiceRow(l("Buffer بالثواني", "Buffer in seconds"), s.bufferSeconds.toString(), listOf("5", "15", "30", "60")) { value -> vm.prefs.updateSettings { it.copy(bufferSeconds = value.toInt()) } } }
                        item { ToggleRow(l("فتح بمشغل خارجي", "Open in external player"), s.externalPlayer) { value -> vm.prefs.updateSettings { it.copy(externalPlayer = value) } } }
                        item { ChoiceRow(l("تحديث تلقائي بالساعات، 0 للإيقاف", "Refresh interval hours, 0 disables"), s.autoRefreshHours.toString(), listOf("0", "6", "12", "24")) { value -> vm.prefs.updateSettings { it.copy(autoRefreshHours = value.toInt()) } } }
                        item { Text(l("0 = تلقائي. أعد فتح المشغل لتطبيق إعدادات Buffer.", "0 = automatic. Reopen the player to apply buffer settings."), color = MaxMutedText, fontSize = 13.sp) }
                    }
                    "AUDIO" -> {
                        item { ChoiceRow(l("لغة الترجمة الافتراضية", "Default subtitle language"), s.subtitleLanguage, listOf("ar", "en", "fr", "es", "tr")) { value -> vm.prefs.updateSettings { it.copy(subtitleLanguage = value) } } }
                        item { ChoiceRow(l("حجم خط الترجمة", "Subtitle font size"), s.subtitleSize.toInt().toString(), listOf("18", "24", "30", "36")) { value -> vm.prefs.updateSettings { it.copy(subtitleSize = value.toFloat()) } } }
                        item { ChoiceRow(l("لون الترجمة", "Subtitle color"), s.subtitleColor, listOf("WHITE", "YELLOW", "CYAN")) { value -> vm.prefs.updateSettings { it.copy(subtitleColor = value) } } }
                        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Text(l("توقيت الترجمة", "Subtitle offset") + ": ${s.subtitleOffsetMs} ms", Modifier.weight(1f).padding(top = 12.dp)); MsButton("−500 ms") { vm.prefs.updateSettings { it.copy(subtitleOffsetMs = (it.subtitleOffsetMs - 500).coerceAtLeast(-60_000)) } }; MsButton("+500 ms") { vm.prefs.updateSettings { it.copy(subtitleOffsetMs = (it.subtitleOffsetMs + 500).coerceAtMost(60_000)) } }; MsButton("0") { vm.prefs.updateSettings { it.copy(subtitleOffsetMs = 0) } } } }
                    }
                    "CATEGORIES" -> {
                        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { listOf("LIVE", "VOD", "SERIES").forEach { section -> MsButton(sectionName(section)) { vm.section(section) } } } }
                        items(categories, key = { "cat:${it.kind}:${it.id}" }) { cat -> val key = "${cat.kind}:${cat.id}"; ToggleRow(cat.name, key !in s.hiddenCategories) { show -> vm.prefs.updateSettings { it.copy(hiddenCategories = if (show) it.hiddenCategories - key else (it.hiddenCategories + key).distinct()) } } }
                    }
                    "API" -> {
                        item { MsField("TMDB API Key (v3)", tmdb, { tmdb = it }, secret = true) }
                        item { MsField("OpenSubtitles API Key", subtitle, { subtitle = it }, secret = true) }
                        item { MsButton(l("حفظ مفاتيح API", "Save API keys")) { vm.prefs.updateSettings { it.copy(tmdbKey = tmdb.trim(), subtitleKey = subtitle.trim()) }; message = "OK" } }
                        item { Notice(message) }
                    }
                    "PROFILES" -> item { Text(l("تتم إدارة البروفايلات من زر المشاهد في أعلى الواجهة الرئيسية. لكل بروفايل مفضلات وسجل مشاهدة مستقل.", "Profiles are managed from the viewer button at the top of Home. Each profile has separate favorites and watch history."), color = MaxMutedText, fontSize = 17.sp, modifier = Modifier.padding(top = 20.dp)) }
                    "UPDATE" -> {
                        item { MsButton(if (busy) l("جارٍ تحديث قائمة التشغيل…", "Refreshing playlist…") else l("تحديث قائمة التشغيل الآن", "Refresh playlist now"), enabled = !busy && active.isNotBlank(), onClick = { vm.refresh() }) }
                        item { MsButton(if (updateStatus == "loading") l("جارٍ فحص التحديث…", "Checking for updates…") else l("تحديث التطبيق", "Update app"), enabled = updateStatus != "loading", onClick = {
                            updateStatus = "loading"
                            updateScope.launch {
                                AppUpdater.latestRelease().onSuccess { release ->
                                    val installed = AppUpdater.installedVersion(context)
                                    if (!AppUpdater.isNewer(release.version, installed)) {
                                        updateStatus = "upToDate"
                                    } else {
                                        AppUpdater.downloadLatest(context, release).onSuccess { apk ->
                                            updateStatus = "installing"
                                            runCatching { AppUpdater.install(context, apk) }.onFailure { updateStatus = "error" }
                                        }.onFailure { updateStatus = "error" }
                                    }
                                }.onFailure { updateStatus = "error" }
                            }
                        }) }
                        item { Text(when (updateStatus) {
                            "loading" -> l("يتم فحص رقم الإصدار قبل التنزيل…", "Checking the version before downloading…")
                            "upToDate" -> l("هذا أحدث إصدار مثبت بالفعل.", "This is already the latest installed version.")
                            "installing" -> l("اكتمل التنزيل، جارٍ فتح شاشة التثبيت.", "Download complete, opening the installer.")
                            "error" -> l("تعذر فحص التحديث أو تنزيله. تحقق من اتصال الإنترنت.", "Update check or download failed. Check your internet connection.")
                            else -> l("يفحص رقم النسخة أولاً، ولا ينزّل APK إذا كانت النسخة الحالية هي الأحدث.", "Checks the version first and will not download the APK when this version is already current.")
                        }, color = if (updateStatus == "upToDate") LocalAccent.current else MaxMutedText, fontSize = 13.sp) }
                    }
                    "ABOUT" -> { item { Text("MAX STREAM ${BuildConfig.VERSION_NAME}", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold) }; item { Text(l("مشغل IPTV للتلفاز يدعم Xtream Codes وM3U وMedia3 وTMDB وOpenSubtitles.\n\nهذا المنتج يستخدم TMDB API لكنه غير معتمد أو مصدق من TMDB.", "TV IPTV player supporting Xtream Codes, M3U, Media3, TMDB and OpenSubtitles.\n\nThis product uses the TMDB API but is not endorsed or certified by TMDB."), color = MaxMutedText, fontSize = 15.sp) } }
                }
            }
        }
    }
}

@Composable private fun SettingsHome(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Column(Modifier.fillMaxSize().padding(horizontal = 30.dp, vertical = 22.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column { Text(l("الإعدادات", "Settings"), color = Color.White, fontSize = 31.sp, fontWeight = FontWeight.Bold); Text(l("كل ما يخص المظهر والمشغل والحساب", "Everything about look, playback and account"), color = MaxMutedText, fontSize = 15.sp) }
            MsButton(l("رجوع", "Back"), Modifier.width(110.dp).height(38.dp), onClick = onBack)
        }
        Spacer(Modifier.height(18.dp))
        LazyVerticalGrid(columns = GridCells.Fixed(4), modifier = Modifier.fillMaxSize().focusGroup(), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
            items(settingsTiles, key = { it.id }) { tile ->
                MsButton("${tile.icon}  ${l(tile.titleAr, tile.titleEn)}", Modifier.fillMaxWidth().height(78.dp).then(if (tile == settingsTiles.first()) Modifier.focusRequester(first) else Modifier), containerColor = tile.color.copy(alpha = .88f), buttonShape = RoundedCornerShape(12.dp), textSize = 16.sp, onClick = { onOpen(tile.id) })
            }
        }
    }
}

@Composable private fun ProtectionSettings(vm: MainViewModel, enabled: Boolean, pin: String, onPin: (String) -> Unit, onAction: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsSectionHeader(l("الحماية وPIN", "Protection and PIN"), "06")
        MsField(l("PIN جديد من 4 إلى 12 رقماً", "New PIN, 4–12 digits"), pin, onPin, secret = true, numeric = true)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { MsButton(l("حفظ PIN وتفعيل القفل", "Save PIN and enable lock")) { onAction("save") }; if (enabled) MsButton(l("إيقاف القفل", "Disable lock")) { onAction("disable") } }
    }
}

@Composable private fun SettingsSectionHeader(title: String, number: String) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).background(Color(0xB50F1830), RoundedCornerShape(12.dp)).border(1.dp, MaxRoyalPurple.copy(alpha = .48f), RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(number, color = LocalAccent.current, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
    }
}
