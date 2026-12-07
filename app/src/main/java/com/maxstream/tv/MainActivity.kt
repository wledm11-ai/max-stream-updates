package com.maxstream.tv

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import coil.compose.AsyncImage
import com.maxstream.tv.core.Subscription
import com.maxstream.tv.player.PlayerActivity
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.maxstream.tv.qr.QrScreen
import com.maxstream.tv.ui.*
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaxStreamRoot(onExit = { finish() }) }
    }
    @Composable private fun MaxStreamRoot(onExit: () -> Unit) {
        val vm: MainViewModel = hiltViewModel()
        val s by vm.settings.collectAsStateWithLifecycle()
        val subscriptions by vm.subscriptions.collectAsStateWithLifecycle()
        val focused by vm.focused.collectAsStateWithLifecycle()
        val section by vm.section.collectAsStateWithLifecycle()
        val category by vm.category.collectAsStateWithLifecycle()
        val detail by vm.detail.collectAsStateWithLifecycle()
        val busy by vm.busy.collectAsStateWithLifecycle()
        val notice by vm.notice.collectAsStateWithLifecycle()
        var livePreview by remember { mutableStateOf<com.maxstream.tv.core.MediaEntry?>(null) }
        var returnLiveEntry by remember { mutableStateOf<com.maxstream.tv.core.MediaEntry?>(null) }
        var route by remember { mutableStateOf("HOME") }
        val previewPlayer = remember { ExoPlayer.Builder(this@MainActivity).build() }
        val stopLivePreview = {
            previewPlayer.pause()
            previewPlayer.clearMediaItems()
            livePreview = null
        }
        DisposableEffect(Unit) { onDispose { previewPlayer.release() } }
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_PAUSE) stopLivePreview()
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
        val livePlayerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == android.app.Activity.RESULT_OK && section == "LIVE") {
                val id = result.data?.getStringExtra(PlayerActivity.RESULT_LIVE_ITEM_ID).orEmpty()
                if (id.isNotBlank()) vm.previewLiveById(id) else returnLiveEntry?.let { vm.previewLive(it) }
            }
        }
        LaunchedEffect(section, route) {
            if (route != "HOME" || section != "LIVE") stopLivePreview()
        }
        LaunchedEffect(Unit) {
            vm.livePreview.collect { request ->
                livePreview = request.entry
                previewPlayer.setMediaItem(MediaItem.fromUri(request.url))
                previewPlayer.prepare()
                previewPlayer.playWhenReady = true
            }
        }
        var splash by remember { mutableStateOf(true) }
        var editing by remember { mutableStateOf<Subscription?>(null) }
        var authorized by remember { mutableStateOf(!s.parentalEnabled) }
        var playerError by remember { mutableStateOf("") }
        var showExitConfirmation by remember { mutableStateOf(false) }
        var lastHomeBackAt by remember { mutableLongStateOf(0L) }
        val voiceSearchLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotBlank()) {
                vm.section("SEARCH")
                vm.search(spoken)
            }
        }
        val startVoiceSearch: () -> Unit = {
            runCatching {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (s.language == "ar") "ar" else "en")
                    putExtra(RecognizerIntent.EXTRA_PROMPT, if (s.language == "ar") "تحدث للبحث في MAX STREAM" else "Speak to search MAX STREAM")
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                voiceSearchLauncher.launch(intent)
            }.onFailure {
                Toast.makeText(this@MainActivity, if (s.language == "ar") "البحث الصوتي غير متاح على هذا الجهاز" else "Voice search is not available on this device", Toast.LENGTH_SHORT).show()
            }
        }
        val requestExit = { showExitConfirmation = true }
        BackHandler(enabled = splash, onBack = requestExit)
        LaunchedEffect(Unit) { delay(800); splash = false }
        LaunchedEffect(Unit) {
            vm.playback.collect { request ->
                stopLivePreview()
                try {
                    if (request.external || vm.settings.value.externalPlayer) {
                        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(request.url), "video/*")
                            .putExtra(Intent.EXTRA_TITLE, request.episode?.title ?: request.entry.title))
                    } else {
                        val playerIntent = PlayerActivity.intent(this@MainActivity, request.url,
                            request.episode?.title ?: request.entry.title, request.entry.tmdbId, request.entry.imdbId,
                            request.entry.kind == "LIVE", request.episode?.season ?: 0, request.episode?.number ?: 0,
                            request.entry.subscriptionId, request.entry.kind, request.entry.id)
                        if (request.entry.kind == "LIVE") livePlayerLauncher.launch(playerIntent)
                        else startActivity(playerIntent)
                    }
                    if (request.entry.kind == "LIVE") {
                        returnLiveEntry = request.entry
                    }
                } catch (_: ActivityNotFoundException) { playerError = "لا يوجد مشغل خارجي مثبت / No external player installed" }
                catch (_: Exception) { playerError = "تعذر فتح المشغل / Unable to open player" }
            }
        }
        // The catalogue sections stay clean and card-focused. The cinematic backdrop
        // is reserved for Home and the dedicated Details screen after selection.
        val backdrop = when (route) {
            "DETAILS" -> detail?.backdrop
            "HOME" -> if (section == "HOME") focused?.backdrop else null
            else -> null
        }
        CompositionLocalProvider(LocalArabic provides (s.language == "ar"), LocalAccent provides accent(s),
            LocalContentColor provides Color.White,
            LocalLayoutDirection provides if (s.language == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr) {
            MaterialTheme(colorScheme = darkColorScheme(primary = MaxRoyalPurple, secondary = MaxElectricCyan,
                background = baseColor(s), surface = Color(0xFF0D1428))) {
                Box(Modifier.fillMaxSize().background(baseColor(s))) {
                    if (!splash && authorized && s.dynamicBackdrop && !backdrop.isNullOrBlank()) {
                        Crossfade(backdrop, animationSpec = tween(700), label = "wholeAppBackdrop") { url ->
                            AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = s.dim.coerceIn(0f, 1f))))
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                            Color.Transparent, baseColor(s).copy(alpha = (s.dim * .35f).coerceIn(0f, .35f))))))
                    }
                    when {
                        splash -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            Image(painterResource(R.drawable.ic_logo), "MAX STREAM logo", Modifier.size(100.dp))
                            Text("MAX STREAM", color = accent(s), fontSize = 38.sp)
                        }
                        s.parentalEnabled && !authorized -> PinScreen(vm, requestExit) { authorized = true }
                        route == "QR" -> QrScreen(onBack = { route = if (subscriptions.isEmpty()) "LOGIN" else "HOME" }, onAdded = { id -> vm.switchSubscription(id); route = "HOME" })
                        route == "LOGIN" || subscriptions.isEmpty() -> LoginScreen(editing, busy, notice,
                            onSave = { vm.save(it) { route = "HOME"; editing = null } }, onQr = { route = "QR" },
                            onBack = { if (subscriptions.isEmpty()) requestExit() else route = "HOME" })
                        route == "SETTINGS" -> SettingsScreen(vm, onBack = { route = "HOME" }, onEdit = { editing = it; vm.clearNotice(); route = "LOGIN" }, onAdd = { editing = null; vm.clearNotice(); route = "LOGIN" })
                        route == "DETAILS" -> DetailsScreen(vm, onBack = { route = "HOME" }, onActor = { route = "ACTOR" })
                        route == "ACTOR" -> ActorScreen(vm, onBack = { route = "DETAILS" }, onSelect = { vm.details(it); route = "DETAILS" })
                            else -> {
                                BackHandler {
                                if (section != "HOME") {
                                    // Step back through the current section before leaving it.
                                    if (category != null) vm.category(null) else vm.section("HOME")
                                    lastHomeBackAt = 0L
                                } else {
                                    val now = android.os.SystemClock.elapsedRealtime()
                                    if (now - lastHomeBackAt <= 900L) {
                                        lastHomeBackAt = 0L
                                        requestExit()
                                    } else {
                                        // First Back on Home arms the double-press exit guard.
                                        lastHomeBackAt = now
                                    }
                                }
                            }
                            Box(Modifier.fillMaxSize()) {
                                HomeScreen(vm, onAdd = { editing = null; vm.clearNotice(); route = "LOGIN" }, onSettings = { route = "SETTINGS" },
                                    onDetail = { vm.details(it); route = "DETAILS" }, livePreview = livePreview,
                                    onLivePreview = { vm.previewLive(it) }, onVoiceSearch = startVoiceSearch)
                                if (section == "LIVE" && livePreview != null) {
                                    val preview = livePreview!!
                                    Column(Modifier.align(Alignment.TopEnd).padding(top = 58.dp, end = 116.dp)
                                        .width(360.dp).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Box(Modifier.fillMaxWidth().height(205.dp)
                                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                                            .background(Color(0xEE0B1124))
                                            .border(3.dp, MaxElectricCyan.copy(alpha = .85f), androidx.compose.foundation.shape.RoundedCornerShape(12.dp)),
                                            contentAlignment = Alignment.Center) {
                                            AndroidView(factory = { context -> PlayerView(context).apply {
                                                useController = false
                                                player = previewPlayer
                                            } }, modifier = Modifier.fillMaxSize())
                                        }
                                        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(preview.title, modifier = Modifier.weight(1f), color = Color.White, fontSize = 13.sp,
                                                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                            MsButton(if (preview.favorite) l("إزالة من المفضلة", "Remove from favorites")
                                                else l("أضف إلى المفضلة", "Add to favorites"),
                                                Modifier.width(112.dp).height(32.dp), textSize = 10.sp) {
                                                vm.favorite(preview)
                                                livePreview = preview.copy(favorite = !preview.favorite)
                                            }
                                        }
                                    }
                                }
                            }
                            if (s.parentalEnabled) MsButton(l("قفل", "Lock"), Modifier.align(Alignment.BottomStart).padding(10.dp)) { authorized = false }
                        }
                    }
                    if (playerError.isNotEmpty()) Column(Modifier.align(Alignment.Center).width(430.dp)
                        .background(Color(0xFF0B1124), androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                        .border(1.dp, MaxRoyalPurple.copy(alpha = .65f), androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                        .padding(24.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
                        Text(playerError)
                        MsButton(l("إغلاق", "Close")) { playerError = "" }
                    }
                    if (showExitConfirmation) ExitConfirmationDialog(
                        onCancel = { showExitConfirmation = false },
                        onConfirm = { showExitConfirmation = false; onExit() }
                    )
                }
            }
        }
    }
}

@Composable private fun PinScreen(vm: MainViewModel, onExit: () -> Unit, onUnlocked: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var attempts by remember { mutableIntStateOf(0) }
    var waiting by remember { mutableStateOf(false) }
    LaunchedEffect(waiting) { if (waiting) { delay(30_000); waiting = false; attempts = 0 } }
    BackHandler(onBack = onExit)
    Column(Modifier.fillMaxSize().padding(70.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        SectionTitle(l("MAX STREAM مقفل", "MAX STREAM is locked"))
        MsField("PIN", pin, { pin = it }, Modifier.width(360.dp), secret = true, numeric = true)
        Notice(error)
        MsButton(if (waiting) l("انتظر 30 ثانية", "Wait 30 seconds") else l("فتح", "Unlock"), enabled = !waiting) {
            if (vm.prefs.checkPin(pin)) { pin = ""; onUnlocked() }
            else { pin = ""; attempts++; error = "PIN غير صحيح / Incorrect PIN"; if (attempts >= 5) waiting = true }
        }
        MsButton(l("خروج", "Exit"), onClick = onExit)
    }
}
