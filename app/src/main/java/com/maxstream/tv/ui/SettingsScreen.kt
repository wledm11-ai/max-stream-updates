package com.maxstream.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.maxstream.tv.core.Subscription

@Composable fun SettingsScreen(vm: MainViewModel, onBack: () -> Unit, onEdit: (Subscription) -> Unit, onAdd: () -> Unit) {
    BackHandler(onBack = onBack)
    val s by vm.settings.collectAsStateWithLifecycle()
    val subscriptions by vm.subscriptions.collectAsStateWithLifecycle()
    val active by vm.activeId.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val kind by vm.section.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val updateScope = rememberCoroutineScope()
    var updateStatus by remember { mutableStateOf("") }
    var tmdb by remember { mutableStateOf(s.tmdbKey) }
    var subtitle by remember { mutableStateOf(s.subtitleKey) }
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize().padding(30.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            SectionTitle(l("إعدادات MAX STREAM", "MAX STREAM settings"))
            MsButton(l("رجوع", "Back"), Modifier.focusRequester(focus), onClick = onBack)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(6.dp)) {
            item { SettingsSectionHeader(l("الاشتراكات", "Subscriptions"), "01") }
            items(subscriptions, key = { "sub:${it.id}" }) { sub ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(sub.name + if (sub.id == active) l(" — نشط", " — active") else "", fontSize = 19.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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
            item {
                MsButton(if (busy) l("جارٍ تحديث قائمة التشغيل…", "Refreshing playlist…")
                    else l("تحديث قائمة التشغيل الآن", "Refresh playlist now"),
                    enabled = !busy && active.isNotBlank(), onClick = { vm.refresh() })
            }
            item { SettingsSectionHeader(l("المظهر واللغة", "Appearance and language"), "02") }
            item { ChoiceRow(l("لغة التطبيق واتجاهه", "App language and direction"), if (s.language == "ar") "العربية / RTL" else "English / LTR", listOf("العربية / RTL", "English / LTR")) { value -> vm.prefs.updateSettings { it.copy(language = if (value.startsWith("العربية")) "ar" else "en") } } }
            item { ChoiceRow(l("الثيم والخلفية", "Theme and background"), s.theme,
                listOf("DARK", "AMOLED", "OCEAN", "SLATE", "WARM")) { value -> vm.prefs.updateSettings { it.copy(theme = value) } } }
            item { ChoiceRow(l("اللون المميز", "Accent color"), s.accent,
                listOf("CYAN", "PURPLE", "BLUE", "MAGENTA", "ROSE", "GREEN", "GOLD")) { value -> vm.prefs.updateSettings { it.copy(accent = value) } } }
            item { ChoiceRow(l("لون الأيقونة النشطة", "Active icon color"), s.activeIconColor,
                listOf("CYAN", "PURPLE", "MAGENTA", "BLUE", "ROSE", "GOLD")) { value -> vm.prefs.updateSettings { it.copy(activeIconColor = value) } } }
            item { Text(l("الثيم يغير الخلفية الأساسية، واللون المميز يطبق على التركيز والأزرار والإضاءة. يتم الحفظ فوراً.",
                "The theme changes the base background, while the accent applies to focus, buttons and highlights. Changes save instantly."),
                color = MaxMutedText, fontSize = 13.sp) }
            item { ChoiceRow(l("حجم البطاقات", "Card size"), s.cardSize, listOf("SMALL", "MEDIUM", "LARGE")) { value -> vm.prefs.updateSettings { it.copy(cardSize = value) } } }
            item { ChoiceRow(l("شكل صورة البطاقة", "Card image shape"), s.cardShape, listOf("LANDSCAPE", "PORTRAIT")) { value -> vm.prefs.updateSettings { it.copy(cardShape = value) } } }
            item { ChoiceRow(l("ترتيب المحتوى", "Content order"), s.sortOrder,
                listOf("PROVIDER", "ADDED", "ALPHA", "RATING")) { value -> vm.prefs.updateSettings { it.copy(sortOrder = value) } } }
            item { ChoiceRow(l("عدد عناصر صفحة التحميل", "Items per loading page"), s.pageSize.toString(), listOf("20", "40", "80")) { value -> vm.prefs.updateSettings { it.copy(pageSize = value.toInt()) } } }
            item { ToggleRow(l("الخلفية الديناميكية", "Dynamic backdrop"), s.dynamicBackdrop) { value -> vm.prefs.updateSettings { it.copy(dynamicBackdrop = value) } } }
            item { ChoiceRow(l("شدة تعتيم الخلفية", "Backdrop dimming"), "${(s.dim * 100).toInt()}%", listOf("0%", "40%", "55%", "68%", "80%", "90%")) { value -> vm.prefs.updateSettings { it.copy(dim = value.removeSuffix("%").toFloat() / 100) } } }
            item { SettingsSectionHeader(l("تخطيط الصفحة الرئيسية", "Home layout"), "03") }
            items((s.sections + listOf("LIVE", "VOD", "SERIES", "FAVORITES", "SEARCH", "SETTINGS")).distinct(), key = { "section:$it" }) { section ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(sectionName(section), Modifier.weight(1f).padding(top = 12.dp), fontSize = 17.sp)
                    MsButton(if (section in s.sections) l("إخفاء", "Hide") else l("إظهار", "Show")) {
                        vm.prefs.updateSettings { current -> current.copy(sections = if (section in current.sections) current.sections - section else current.sections + section) }
                    }
                    MsButton(l("قبل", "Earlier"), enabled = section in s.sections && s.sections.indexOf(section) > 0) {
                        vm.prefs.updateSettings { current ->
                            val list = current.sections.toMutableList(); val i = list.indexOf(section)
                            if (i > 0) java.util.Collections.swap(list, i, i - 1)
                            current.copy(sections = list)
                        }
                    }
                    MsButton(l("بعد", "Later"), enabled = section in s.sections && s.sections.indexOf(section) < s.sections.lastIndex) {
                        vm.prefs.updateSettings { current ->
                            val list = current.sections.toMutableList(); val i = list.indexOf(section)
                            if (i in 0 until list.lastIndex) java.util.Collections.swap(list, i, i + 1)
                            current.copy(sections = list)
                        }
                    }
                }
            }
            item { Text(l("يبقى زر الإعدادات الثابت متاحاً حتى عند إخفاء قسمه. الإخفاء ليس بديلاً لقفل التطبيق.", "The fixed Settings button remains available. Hiding sections is not an access-control boundary."), fontSize = 13.sp) }
            item { SettingsSectionHeader(l("البيانات الوصفية والترجمات", "Metadata and subtitles"), "04") }
            item { MsField("TMDB API Key (v3)", tmdb, { tmdb = it }, secret = true) }
            item { MsField("OpenSubtitles API Key", subtitle, { subtitle = it }, secret = true) }
            item { MsButton(l("حفظ مفاتيح API", "Save API keys")) { vm.prefs.updateSettings { it.copy(tmdbKey = tmdb.trim(), subtitleKey = subtitle.trim()) }; message = "OK" } }
            item { Text(l("TMDB: طلب عند التركيز فقط، وكاش لمدة 7 أيام. OpenSubtitles يطبق حصص تنزيل وقد يرفض المفتاح أو الحساب.", "TMDB is queried on focus with a 7-day cache. OpenSubtitles applies download quotas and may reject API credentials."), fontSize = 13.sp) }
            item { ChoiceRow(l("لغة الترجمة الافتراضية", "Default subtitle language"), s.subtitleLanguage, listOf("ar", "en", "fr", "es", "tr")) { value -> vm.prefs.updateSettings { it.copy(subtitleLanguage = value) } } }
            item { ChoiceRow(l("حجم خط الترجمة", "Subtitle font size"), s.subtitleSize.toInt().toString(), listOf("18", "24", "30", "36")) { value -> vm.prefs.updateSettings { it.copy(subtitleSize = value.toFloat()) } } }
            item { ChoiceRow(l("لون الترجمة", "Subtitle color"), s.subtitleColor, listOf("WHITE", "YELLOW", "CYAN")) { value -> vm.prefs.updateSettings { it.copy(subtitleColor = value) } } }
            item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(l("توقيت الترجمة الخارجية", "External subtitle offset") + ": ${s.subtitleOffsetMs} ms", Modifier.weight(1f).padding(top = 12.dp))
                MsButton("−500 ms") { vm.prefs.updateSettings { it.copy(subtitleOffsetMs = (it.subtitleOffsetMs - 500).coerceAtLeast(-60_000)) } }
                MsButton("+500 ms") { vm.prefs.updateSettings { it.copy(subtitleOffsetMs = (it.subtitleOffsetMs + 500).coerceAtMost(60_000)) } }
                MsButton("0") { vm.prefs.updateSettings { it.copy(subtitleOffsetMs = 0) } }
            } }
            item { SettingsSectionHeader(l("المشغل والتحديث", "Player and refresh"), "05") }
            item {
                MsButton(
                    if (updateStatus == "loading") l("جارٍ تنزيل التحديث…", "Downloading update…")
                    else l("تحديث التطبيق", "Update app"),
                    enabled = updateStatus != "loading",
                    onClick = {
                        updateStatus = "loading"
                        updateScope.launch {
                            AppUpdater.downloadLatest(context).onSuccess { apk ->
                                updateStatus = "installing"
                                runCatching { AppUpdater.install(context, apk) }
                                    .onFailure { updateStatus = "error" }
                            }.onFailure { updateStatus = "error" }
                        }
                    })
            }
            item { Text(
                when (updateStatus) {
                    "loading" -> l("يتم تنزيل أحدث APK تلقائياً… لا تغلق التطبيق.", "The latest APK is downloading automatically… do not close the app.")
                    "installing" -> l("اكتمل التنزيل، جارٍ فتح شاشة التثبيت.", "Download complete, opening the installer.")
                    "error" -> l("تعذر تنزيل التحديث. تحقق من اتصال الإنترنت ووجود إصدار منشور.", "Update download failed. Check internet and that a release is published.")
                    else -> l("ينزّل أحدث APK من GitHub تلقائياً ثم يفتح شاشة تثبيته. هذا مختلف عن تحديث قائمة التشغيل.",
                        "Downloads the latest APK from GitHub automatically, then opens its installer. This is separate from playlist refresh.")
                },
                color = MaxMutedText, fontSize = 13.sp) }
            item { ChoiceRow(l("حد أقصى لدقة الفيديو", "Maximum video height"), s.maxVideoHeight.toString(), listOf("0", "480", "720", "1080", "2160")) { value -> vm.prefs.updateSettings { it.copy(maxVideoHeight = value.toInt()) } } }
            item { Text(l("0 = تلقائي. يطبق حد الجودة عندما يوفر البث مسارات متعددة، ولا يحوّل جودة قناة ثابتة.", "0 = automatic. A quality cap requires multiple source tracks; it does not transcode fixed-quality channels."), fontSize = 13.sp) }
            item { ChoiceRow(l("Buffer بالثواني", "Buffer in seconds"), s.bufferSeconds.toString(), listOf("5", "15", "30", "60")) { value -> vm.prefs.updateSettings { it.copy(bufferSeconds = value.toInt()) } } }
            item { ToggleRow(l("فتح بمشغل خارجي", "Open in external player"), s.externalPlayer) { value -> vm.prefs.updateSettings { it.copy(externalPlayer = value) } } }
            item { ChoiceRow(l("تحديث تلقائي بالساعات، 0 للإيقاف", "Refresh interval hours, 0 disables"), s.autoRefreshHours.toString(), listOf("0", "6", "12", "24")) { value -> vm.prefs.updateSettings { it.copy(autoRefreshHours = value.toInt()) } } }
            item { Text(l("التحديث الدوري عبر WorkManager تقريبي ويتأثر بالنوم والشبكة. خيارات Buffer تحتاج إعادة فتح المشغل.", "WorkManager refresh is approximate and depends on sleep/network conditions. Reopen the player to apply buffer settings."), fontSize = 13.sp) }
            item { SettingsSectionHeader(l("الحماية وPIN", "Protection and PIN"), "06") }
            item { MsField(l("PIN جديد من 4 إلى 12 رقماً", "New PIN, 4–12 digits"), pin, { pin = it }, secret = true, numeric = true) }
            item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MsButton(l("حفظ PIN وتفعيل القفل", "Save PIN and enable lock")) {
                    if (pin.length in 4..12 && pin.all(Char::isDigit)) {
                        vm.prefs.savePin(pin); vm.prefs.updateSettings { it.copy(parentalEnabled = true) }; pin = ""; message = "OK"
                    } else message = "PIN: 4–12"
                }
                if (s.parentalEnabled) MsButton(l("إيقاف القفل", "Disable lock")) { vm.prefs.updateSettings { it.copy(parentalEnabled = false) } }
            } }
            item { Text(l("القفل يغطي التطبيق عند فتحه، بما في ذلك الإعدادات. بعد إدخال PIN تبقى الجلسة مفتوحة حتى إغلاق التطبيق أو قفلها من الرئيسية.", "The lock covers the app including settings at startup. A verified session stays unlocked until the app closes or is locked from Home."), fontSize = 13.sp) }
            item { Notice(message) }
            item { SettingsSectionHeader(l("تصنيفات الاشتراك", "Subscription categories"), "07") }
            item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { listOf("LIVE", "VOD", "SERIES").forEach { section -> MsButton(sectionName(section)) { vm.section(section) } } } }
            items(categories, key = { "cat:${it.kind}:${it.id}" }) { cat ->
                val key = "${cat.kind}:${cat.id}"
                ToggleRow(cat.name, key !in s.hiddenCategories) { show ->
                    vm.prefs.updateSettings { it.copy(hiddenCategories = if (show) it.hiddenCategories - key else (it.hiddenCategories + key).distinct()) }
                }
            }
            item { Text(l("معرّفات التصنيفات المخفية مشتركة بين الاشتراكات؛ الكتالوج والمفضلة والبيانات الوصفية منفصلة لكل اشتراك.", "Hidden category IDs are shared across subscriptions; catalogs, favorites and metadata caches are subscription-scoped."), fontSize = 13.sp) }
            item { Text("MAX STREAM 1.1.0 · This product uses the TMDB API but is not endorsed or certified by TMDB.", fontSize = 12.sp) }
        }
    }
}

@Composable private fun SettingsSectionHeader(title: String, number: String) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp)
        .background(Color(0xB50F1830), RoundedCornerShape(12.dp))
        .border(1.dp, MaxRoyalPurple.copy(alpha = .48f), RoundedCornerShape(12.dp))
        .padding(horizontal = 16.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(number, color = LocalAccent.current, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
    }
}
