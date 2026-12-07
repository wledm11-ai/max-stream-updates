package com.maxstream.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.maxstream.tv.core.CastMember
import com.maxstream.tv.core.MediaEntry

@Composable fun ActorScreen(vm: MainViewModel, onBack: () -> Unit, onSelect: (MediaEntry) -> Unit) {
    BackHandler(onBack = onBack)
    val actor by vm.selectedActor.collectAsStateWithLifecycle()
    val titles by vm.actorMedia.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val initial = androidx.compose.runtime.remember { FocusRequester() }

    Column(Modifier.fillMaxSize().background(MaxNavy).padding(start = 34.dp, end = 34.dp, top = 22.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().height(132.dp), verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            ActorPortrait(actor, Modifier.size(104.dp).clip(RoundedCornerShape(52.dp)))
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(l("الممثل", "Actor"), color = LocalAccent.current, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(actor?.name ?: l("أعمال الممثل", "Actor titles"), color = Color.White, fontSize = 30.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(l("الأعمال المتوفرة في اشتراكك", "Titles available in your subscription"), color = Color(0xFFD7DFED), fontSize = 15.sp)
            }
            MsButton(l("رجوع", "Back"), Modifier.focusRequester(initial).height(40.dp), onClick = onBack)
        }
        Text(if (busy) l("جارٍ البحث عن الأعمال…", "Loading titles…")
            else if (titles.isEmpty()) l("لا توجد أعمال لهذا الممثل في اشتراكك.", "No titles for this actor were found in your subscription.")
            else l("الأفلام والمسلسلات (${titles.size})", "Movies and series (${titles.size})"),
            color = if (titles.isEmpty()) Color(0xFFB7C2D5) else Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        if (titles.isNotEmpty()) {
            LazyVerticalGrid(columns = GridCells.Fixed(5), modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                items(titles, key = { "actor-title:${it.kind}:${it.id}" }) { title ->
                    ActorTitleCard(title) { onSelect(title) }
                }
            }
        }
    }
}

@Composable private fun ActorPortrait(actor: CastMember?, modifier: Modifier) {
    AsyncImage(actor?.photo?.ifBlank { null }, actor?.name, modifier.background(Color(0xFF1D2A3E)), contentScale = ContentScale.Crop)
}

@Composable private fun ActorTitleCard(entry: MediaEntry, onClick: () -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    androidx.tv.material3.Button(onClick = onClick, modifier = Modifier.fillMaxWidth().height(205.dp)
        .border(1.dp, Color(0x334A5A7A), shape),
        shape = androidx.tv.material3.ButtonDefaults.shape(shape, shape, shape, shape, shape),
        colors = androidx.tv.material3.ButtonDefaults.colors(containerColor = MaxNavySurface, contentColor = MaxText,
            focusedContainerColor = MaxRoyalPurple.copy(alpha = .35f), focusedContentColor = Color.White),
        contentPadding = PaddingValues(6.dp)) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AsyncImage(entry.poster.ifBlank { null }, entry.title, Modifier.fillMaxWidth().height(142.dp)
                .clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
            Text(entry.title, modifier = Modifier.fillMaxWidth(), color = Color.White, fontSize = 13.sp,
                fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (entry.kind == "SERIES") l("مسلسل", "Series") else l("فيلم", "Movie"),
                color = LocalAccent.current, fontSize = 10.sp, maxLines = 1)
        }
    }
}
