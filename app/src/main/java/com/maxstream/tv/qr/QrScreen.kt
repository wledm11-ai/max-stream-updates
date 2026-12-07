package com.maxstream.tv.qr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text
import kotlinx.coroutines.delay

@Composable
fun QrScreen(onBack: () -> Unit, onAdded: (String) -> Unit) {
    val viewModel: PairingViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnAdded by rememberUpdatedState(onAdded)
    val latestOnBack by rememberUpdatedState(onBack)
    val backFocus = remember { FocusRequester() }
    val leave: () -> Unit = {
        viewModel.detach()
        latestOnBack()
    }

    DisposableEffect(viewModel, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.attach()
                Lifecycle.Event.ON_STOP -> viewModel.detach()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) viewModel.attach()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.detach()
        }
    }
    BackHandler(onBack = leave)
    LaunchedEffect(Unit) { backFocus.requestFocus() }
    LaunchedEffect(state.addedId) {
        val id = state.addedId ?: return@LaunchedEffect
        // Give the phone's generic HTTP 202 response time to complete before navigation stops sockets.
        delay(500)
        viewModel.acknowledgeAdded(id)
        latestOnAdded(id)
    }

    val inProgress = state.phase in setOf(PairingPhase.SAVING, PairingPhase.REFRESHING)
    val retryEnabled = !inProgress && state.phase != PairingPhase.STARTING && state.phase != PairingPhase.SUCCESS
    val retryLabel = when (state.phase) {
        PairingPhase.SAVED_REFRESH_ERROR -> "إعادة محاولة التحديث"
        PairingPhase.EXPIRED -> "إنشاء رمز جديد"
        else -> "إعادة الاتصال / رمز جديد"
    }
    val accent = Color(0xFF55D8EF)
    val foreground = Color(0xFFEEF5FC)
    val muted = Color(0xFFB8C7D5)
    val error = state.phase in setOf(PairingPhase.ERROR, PairingPhase.SAVED_REFRESH_ERROR, PairingPhase.EXPIRED)

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF07111C))) {
            val qrSize = if (maxHeight < 640.dp) 244.dp else 300.dp
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text("الاقتران بالهاتف", color = foreground, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text("MAX STREAM  /  إضافة اشتراك", color = accent, fontSize = 14.sp)
                    }
                    Text(phaseLabel(state.phase), color = if (error) Color(0xFFF2CA7F) else accent,
                        fontSize = 16.sp, fontWeight = FontWeight.Medium)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(30.dp),
                    verticalAlignment = Alignment.Top) {
                    Column(Modifier.width(qrSize + 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(qrSize).clip(RoundedCornerShape(16.dp))
                            .background(if (state.qrBitmap != null) Color.White else Color(0xFF101E2D))
                            .border(1.dp, Color(0xFF294157), RoundedCornerShape(16.dp)).padding(8.dp),
                            contentAlignment = Alignment.Center) {
                            val bitmap = state.qrBitmap
                            if (bitmap != null) {
                                Image(bitmap = bitmap.asImageBitmap(), contentDescription = "رمز الاقتران المحلي: امسحه بهاتفك",
                                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                            } else {
                                Text(if (state.phase == PairingPhase.STARTING) "جارٍ إنشاء الرمز…" else "الرمز غير متاح",
                                    color = muted, fontSize = 18.sp)
                            }
                        }
                        if (state.url != null) {
                            val minutes = state.remainingSeconds / 60
                            val seconds = state.remainingSeconds % 60
                            Text("صلاحية الجلسة: $minutes:${seconds.toString().padStart(2, '0')}",
                                color = muted, fontSize = 15.sp)
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(state.url.orEmpty(), color = foreground, fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("١  اتصل بالشبكة نفسها على الهاتف والتلفاز.\n٢  امسح الرمز، أو اكتب الرابط في متصفح الهاتف.\n٣  أدخل الاسم والخادم واسم المستخدم وكلمة المرور.",
                            color = foreground, fontSize = 17.sp, lineHeight = 25.sp)
                        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF101E2D))
                            .padding(12.dp)) {
                            Text(state.message.ifBlank { "اتصل بشبكة محلية خاصة لبدء الاقتران." },
                                color = if (error) Color(0xFFF2CA7F) else accent, fontSize = 16.sp)
                        }
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF282313))
                            .border(1.dp, Color(0xFF594B20), RoundedCornerShape(12.dp)).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("تنبيه: اتصال LAN غير مشفّر", color = Color(0xFFF3DFA0),
                                fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text("تنتقل بيانات الدخول عبر HTTP نصًا صريحًا. استخدم Wi-Fi أو Ethernet خاصًا وموثوقًا فقط، وليس شبكة عامة. الرابط سري؛ لا تشاركه ولا تفتح منفذًا في الراوتر.",
                                color = Color(0xFFE2CF9A), fontSize = 14.sp)
                        }
                        Text("الرمز صالح ١٠ دقائق. يُغلق الاتصال عند مغادرة الشاشة أو انتقال التطبيق إلى الخلفية. شبكات الضيوف وعزل الأجهزة وVPN قد تمنع الاتصال. روابط M3U تُضاف من شاشة تسجيل الدخول.",
                            color = muted, fontSize = 13.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Button(onClick = { viewModel.retry() }, enabled = retryEnabled,
                        colors = ButtonDefaults.colors(containerColor = Color(0xFF18384A), contentColor = foreground,
                            focusedContainerColor = accent, focusedContentColor = Color(0xFF07111C))) {
                        Text(retryLabel, fontSize = 17.sp)
                    }
                    Button(onClick = leave, modifier = Modifier.focusRequester(backFocus),
                        colors = ButtonDefaults.colors(containerColor = Color(0xFF243343), contentColor = foreground,
                            focusedContainerColor = accent, focusedContentColor = Color(0xFF07111C))) {
                        Text("رجوع", fontSize = 17.sp)
                    }
                }
            }
        }
    }
}

private fun phaseLabel(phase: PairingPhase): String = when (phase) {
    PairingPhase.OFFLINE -> "غير متصل"
    PairingPhase.STARTING -> "بدء الاتصال"
    PairingPhase.READY -> "جاهز للاقتران"
    PairingPhase.SAVING -> "التحقق والحفظ…"
    PairingPhase.REFRESHING -> "تحديث المحتوى…"
    PairingPhase.ERROR -> "تعذر الاقتران"
    PairingPhase.SAVED_REFRESH_ERROR -> "التحديث يحتاج إعادة محاولة"
    PairingPhase.EXPIRED -> "انتهت الجلسة"
    PairingPhase.SUCCESS -> "تمت الإضافة"
}
