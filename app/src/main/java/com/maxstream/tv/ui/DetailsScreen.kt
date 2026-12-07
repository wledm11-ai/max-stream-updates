package com.maxstream.tv.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.maxstream.tv.core.CastMember
import com.maxstream.tv.core.Episode
import com.maxstream.tv.core.MediaEntry
import java.net.URLEncoder

@Composable
fun DetailsScreen(vm: MainViewModel, onBack: () -> Unit, onActor: () -> Unit = {}) {
    BackHandler(onBack = onBack)
    val entry by vm.detail.collectAsStateWithLifecycle()
    val episodes by vm.episodes.collectAsStateWithLifecycle()
    val cast by vm.cast.collectAsStateWithLifecycle()
    val actorMedia by vm.actorMedia.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val watch by vm.prefs.watch.collectAsStateWithLifecycle()
    val tmdbTrailerUrl by vm.trailerUrl.collectAsStateWithLifecycle()
    val initial = remember { FocusRequester() }
    LaunchedEffect(Unit) { initial.requestFocus() }
    val item = entry ?: return
    val tmdbShowcase = item.id.startsWith("tmdb:")
    val savedWatch = watch.firstOrNull { it.subscriptionId == item.subscriptionId && it.kind == item.kind && it.itemId == item.id }
    val canResume = item.kind != "LIVE" && savedWatch != null && savedWatch.positionMs >= 15_000L
    val context = LocalContext.current
    var season by remember(item.id) { mutableStateOf<Int?>(null) }
    var resumeDialog by remember(item.id) { mutableStateOf(false) }

    fun playWithChoice(episode: Episode? = null) {
        if (episode == null && canResume) resumeDialog = true else vm.play(item, episode)
    }

    Box(Modifier.fillMaxSize().background(MaxNavy)) {
        AsyncImage(
            model = item.backdrop.ifBlank { item.poster }.ifBlank { null },
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            alpha = .96f
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
            Color.Transparent, Color.Transparent, MaxNavy.copy(alpha = .52f)
        ))))
        LazyColumn(
            Modifier.fillMaxSize().padding(start = 48.dp, end = 42.dp, top = 28.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            item {
                Spacer(Modifier.height(270.dp))
                Column(
                    Modifier.fillMaxWidth(.90f)
                        .background(Brush.verticalGradient(listOf(
                            Color.Transparent, Color.Black.copy(alpha = .10f), Color.Black.copy(alpha = .17f), Color.Transparent
                        )))
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Text(if (item.kind == "SERIES") l("مسلسل", "Series") else l("فيلم", "Movie"),
                        color = LocalAccent.current, fontSize = 13.sp, letterSpacing = 1.3.sp, fontWeight = FontWeight.Bold)
                    Text(item.title, color = Color.White, fontSize = 38.sp, lineHeight = 43.sp,
                        fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(metadata(item), color = Color(0xFFE6D49B), fontSize = 14.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.overview.ifBlank { l("لا يوجد وصف متاح لهذا العنصر.", "No description is available for this title.") },
                        color = Color.White, fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.Medium,
                        maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        MsButton(l("رجوع", "Back"), Modifier.focusRequester(initial).height(42.dp), onClick = onBack)
                        if (!tmdbShowcase) {
                            MsButton(if (item.favorite) l("إزالة من المفضلة", "Remove favorite") else l("إضافة إلى المفضلة", "Add to favorites"), Modifier.height(42.dp)) {
                                vm.favorite(item)
                            }
                            if (item.kind != "SERIES") {
                                MsButton(l("تشغيل الآن", "Play now"), Modifier.height(42.dp), enabled = !busy) { playWithChoice() }
                                MsButton(l("مشغل خارجي", "External player"), Modifier.height(42.dp), enabled = !busy) { vm.playExternal(item) }
                            }
                            MsButton(l("▶ مشاهدة التريلر", "▶ Watch trailer"), Modifier.height(42.dp), enabled = !busy,
                                containerColor = MaxRoyalPurple.copy(alpha = .82f)) {
                                val query = URLEncoder.encode("${item.title} official trailer", "UTF-8")
                                val target = tmdbTrailerUrl ?: "https://www.youtube.com/results?search_query=$query"
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target))) }
                            }
                        }
                    }
                }
            }
            if (notice.isNotBlank()) item { Notice(notice) }
            if (busy) item { Text(l("جارٍ تحميل التفاصيل…", "Loading details…"), color = LocalAccent.current, fontSize = 13.sp) }
            if (cast.isNotEmpty()) {
                item { Text(l("طاقم التمثيل", "Cast"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold) }
                item { CastRow(cast, onClick = { member -> vm.actorMedia(member); onActor() }) }
            } else if (!busy) {
                item { Text(l("أضف مفتاح TMDB في الإعدادات لإظهار صور الممثلين.", "Add a TMDB API key in Settings to show cast photos."), color = Color(0xFF9DAAC0), fontSize = 12.sp) }
            }
            if (actorMedia.isNotEmpty()) {
                item { Text(l("أعمال الممثل الموجودة في اشتراكك", "This actor's titles in your subscription"), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.SemiBold) }
                items(actorMedia, key = { "actor:${it.kind}:${it.id}" }) { title ->
                    MsButton("${if (title.kind == "SERIES") "مسلسل" else "فيلم"} · ${title.title}", Modifier.fillMaxWidth().height(44.dp), enabled = !busy) { vm.details(title) }
                }
            }
            if (item.kind == "SERIES") {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(l("الحلقات", "Episodes"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                        MsButton(l("الموسم", "Season") + ": " + (season?.toString() ?: l("الكل", "All")), Modifier.height(36.dp)) {
                            val seasons = episodes.map { it.season }.distinct().sorted()
                            val index = seasons.indexOf(season)
                            season = if (index + 1 >= seasons.size) null else seasons[index + 1]
                        }
                    }
                }
                items(episodes.filter { season == null || it.season == season }, key = { "${it.season}:${it.id}" }) { ep ->
                    MsButton("S${ep.season} · E${ep.number}  ${ep.title}", Modifier.fillMaxWidth().height(42.dp), enabled = !busy) { playWithChoice(ep) }
                }
                if (!busy && episodes.isEmpty()) item {
                    Text(if (tmdbShowcase) l("هذا العرض من TMDB للمعلومات فقط؛ الحلقات تتوفر من اشتراك IPTV.", "This TMDB showcase is informational only; episodes are available from an IPTV subscription.") else l("لم يرسل المزود أي حلقات لهذا المسلسل.", "The provider returned no episodes for this series."), color = Color(0xFFADB8C9))
                }
            }
        }
    }
    if (resumeDialog && savedWatch != null) {
        ResumeDialog(savedWatch.positionMs,
            onResume = { resumeDialog = false; vm.play(item) },
            onRestart = { resumeDialog = false; vm.playFromStart(item) },
            onDismiss = { resumeDialog = false })
    }
}

@Composable
private fun ResumeDialog(positionMs: Long, onResume: () -> Unit, onRestart: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.widthIn(min = 420.dp, max = 620.dp).background(MaxNavy, RoundedCornerShape(18.dp)).padding(26.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(l("متابعة المشاهدة", "Continue watching"), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(l("لقد شاهدت هذا العنوان من قبل. هل تريد المتابعة من موضع التوقف؟", "You watched this title before. Continue from where you stopped?"), color = Color(0xFFD5DCEA), fontSize = 16.sp)
            Text(l("موضع التوقف: ", "Saved position: ") + formatWatchPosition(positionMs), color = LocalAccent.current, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MsButton(l("متابعة", "Continue"), Modifier.height(44.dp), onClick = onResume)
                MsButton(l("البدء من جديد", "Start over"), Modifier.height(44.dp), onClick = onRestart)
                MsButton(l("إلغاء", "Cancel"), Modifier.height(44.dp), onClick = onDismiss)
            }
        }
    }
}

private fun formatWatchPosition(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d:%02d".format(total / 3600, (total / 60) % 60, total % 60)
}

@Composable private fun CastRow(cast: List<CastMember>, onClick: (CastMember) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
        items(cast, key = { it.id }) { member ->
            Column(Modifier.width(78.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Button(onClick = { onClick(member) }, modifier = Modifier.size(58.dp),
                    shape = ButtonDefaults.shape(RoundedCornerShape(29.dp), RoundedCornerShape(29.dp), RoundedCornerShape(29.dp), RoundedCornerShape(29.dp), RoundedCornerShape(29.dp)),
                    colors = ButtonDefaults.colors(containerColor = Color.Transparent, contentColor = Color.White, focusedContainerColor = LocalAccent.current.copy(alpha = .35f), focusedContentColor = Color.White),
                    contentPadding = PaddingValues(0.dp)) {
                    AsyncImage(member.photo.ifBlank { null }, member.name, Modifier.fillMaxSize().clip(RoundedCornerShape(29.dp)).background(Color(0xFF1D2A3E)), contentScale = ContentScale.Crop)
                }
                Text(member.name, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (member.character.isNotBlank()) Text(member.character, color = Color(0xFF9FACBF), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun metadata(item: MediaEntry): String = listOfNotNull(
    item.year.takeIf(String::isNotBlank), item.genre.takeIf(String::isNotBlank),
    if (item.rating > 0) "★ %.1f %s".format(item.rating, item.ratingSource) else null
).joinToString("  ·  ")
