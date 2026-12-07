package com.maxstream.tv.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*
import com.maxstream.tv.core.AppSettings

val LocalArabic = compositionLocalOf { true }
val LocalAccent = compositionLocalOf { Color(0xFF22D3EE) }
val MaxNavy = Color(0xFF050A18)
val MaxNavySurface = Color(0xCC10172B)
val MaxRoyalPurple = Color(0xFF7048D8)
val MaxPurpleSoft = Color(0xFFA78BFA)
val MaxElectricCyan = Color(0xFF22D3EE)
val MaxText = Color(0xFFF4F7FF)
val MaxMutedText = Color(0xFF9AA8C2)

/** Kept as a compatibility modifier; the neon edge was removed from the visual identity. */
fun Modifier.maxNeonBorder(enabled: Boolean, width: androidx.compose.ui.unit.Dp = 2.dp,
    radius: androidx.compose.ui.unit.Dp = 12.dp): Modifier = this
@Composable fun l(ar: String, en: String): String = if (LocalArabic.current) ar else en
fun accent(settings: AppSettings): Color = when (settings.accent) {
    "PURPLE" -> Color(0xFFA78BFA); "GOLD" -> Color(0xFFFBBF24); "GREEN" -> Color(0xFF34D399)
    "BLUE" -> Color(0xFF60A5FA); "MAGENTA" -> Color(0xFFF05CFF); "ROSE" -> Color(0xFFFB7185)
    else -> Color(0xFF22D3EE)
}
fun activeIconAccent(settings: AppSettings): Color = when (settings.activeIconColor) {
    // PURPLE was an earlier experimental value; keep old installations on the original cyan.
    "PURPLE" -> MaxElectricCyan
    "MAGENTA" -> Color(0xFFF05CFF)
    "BLUE" -> Color(0xFF60A5FA)
    "ROSE" -> Color(0xFFFB7185)
    "GOLD" -> Color(0xFFFBBF24)
    else -> MaxElectricCyan
}
fun baseColor(settings: AppSettings): Color = when (settings.theme) {
    "AMOLED" -> Color.Black
    "OCEAN" -> Color(0xFF061A28)
    "SLATE" -> Color(0xFF111827)
    "WARM" -> Color(0xFF201318)
    else -> MaxNavy
}

@Composable fun PremiumIcon(name: String, modifier: Modifier = Modifier, tint: Color = Color.White) {
    val image = when (name.lowercase()) {
        "home" -> Icons.Outlined.Home
        "live" -> Icons.Outlined.LiveTv
        "movie" -> Icons.Outlined.Movie
        "series" -> Icons.Outlined.Tv
        "favorite" -> Icons.Outlined.FavoriteBorder
        "profile", "account" -> Icons.Outlined.AccountCircle
        "search" -> Icons.Outlined.Search
        "mic", "microphone" -> Icons.Outlined.Mic
        "settings" -> Icons.Outlined.Settings
        else -> Icons.Outlined.Tv
    }
    Image(imageVector = image, contentDescription = null, colorFilter = ColorFilter.tint(tint), modifier = modifier)
}

@Composable fun MsButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true,
    containerColor: Color? = null, buttonShape: Shape = RoundedCornerShape(8.dp),
    textSize: androidx.compose.ui.unit.TextUnit = 14.sp, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val stroke by animateColorAsState(
        if (focused) LocalAccent.current else Color(0x334A5A7A), label = "buttonFocus")
    Button(onClick = onClick,
        modifier = modifier.onFocusChanged { focused = it.hasFocus }
            .border(if (focused) 1.dp else 1.dp, stroke, buttonShape)
            .maxNeonBorder(focused, 2.dp, 8.dp),
        enabled = enabled,
        shape = ButtonDefaults.shape(buttonShape, buttonShape, buttonShape, buttonShape, buttonShape),
        scale = ButtonDefaults.scale(1f, 1.025f, 1f, 1f, 1f),
        colors = ButtonDefaults.colors(containerColor = containerColor ?: MaxNavySurface, contentColor = MaxText,
            focusedContainerColor = LocalAccent.current.copy(alpha = .20f), focusedContentColor = Color.White),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
        Text(text, fontSize = textSize, lineHeight = textSize * 1.25f, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Selection remains visible when D-pad focus moves into the content area. */
@Composable fun MsNavButton(text: String, selected: Boolean, modifier: Modifier = Modifier,
    sidebar: Boolean = false, count: Int? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val accent = LocalAccent.current
    val shape = RoundedCornerShape(7.dp)
    val stroke by animateColorAsState(
        when { focused -> accent; selected -> accent.copy(alpha = .50f); else -> Color.Transparent },
        label = "navigationFocus")
    Button(onClick = onClick,
        modifier = modifier.onFocusChanged { focused = it.hasFocus }
            .border(1.dp, stroke, shape)
            .maxNeonBorder(focused, 2.dp, 7.dp),
        shape = ButtonDefaults.shape(shape, shape, shape, shape, shape),
        scale = ButtonDefaults.scale(1f, 1.02f, 1f, 1f, 1f),
        colors = ButtonDefaults.colors(
            containerColor = if (selected) MaxRoyalPurple.copy(alpha = .22f) else Color(0x221B2944),
            contentColor = if (selected) MaxText else MaxMutedText,
            focusedContainerColor = accent.copy(alpha = .23f), focusedContentColor = Color.White),
        contentPadding = PaddingValues(horizontal = if (sidebar) 9.dp else 12.dp, vertical = 6.dp)) {
        if (sidebar) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(21.dp)
                    .background(if (selected) accent else Color.Transparent, RoundedCornerShape(2.dp)))
                Text(text, modifier = Modifier.weight(1f), fontSize = 13.sp, lineHeight = 16.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                count?.let {
                    Text(it.toString(), color = if (selected) Color.White else MaxMutedText,
                        fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        } else {
            Box(Modifier.fillMaxWidth().padding(bottom = 3.dp), contentAlignment = Alignment.Center) {
                Text(text, fontSize = 14.sp, lineHeight = 18.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (selected) Box(Modifier.align(Alignment.BottomCenter).offset(y = 7.dp)
                    .width(28.dp).height(2.dp).background(accent, RoundedCornerShape(1.dp)))
            }
        }
    }
}

@Composable fun MsField(label: String, value: String, onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier, secret: Boolean = false, numeric: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val border by animateColorAsState(if (focused) LocalAccent.current else Color(0xFF3D4B60), label = "inputFocus")
    LaunchedEffect(focused) {
        if (!focused) {
            editing = false
            keyboard?.hide()
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, color = MaxMutedText, fontSize = 13.sp)
        BasicTextField(value, onValueChange, readOnly = !editing, singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
            keyboardOptions = KeyboardOptions(keyboardType = when { secret -> KeyboardType.Password; numeric -> KeyboardType.NumberPassword; else -> KeyboardType.Text }),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
                .pointerInput(Unit) {
                    detectTapGestures {
                        editing = true
                        keyboard?.show()
                    }
                }
                .onPreviewKeyEvent { event ->
                    if (focused && event.type == KeyEventType.KeyDown &&
                        (event.key == Key.DirectionCenter || event.key == Key.Enter)) {
                        editing = true
                        keyboard?.show()
                        true
                    } else false
                }
                .clip(RoundedCornerShape(10.dp)).background(MaxNavySurface)
                .border(1.dp, border, RoundedCornerShape(10.dp))
                .maxNeonBorder(focused, 2.dp, 10.dp).padding(13.dp))
    }
}

@Composable fun SectionTitle(text: String) { Text(text, fontSize = 24.sp, color = Color.White) }
@Composable fun Notice(text: String) {
    if (text.isNotBlank()) Text(text, color = Color(0xFFFFD189), fontSize = 13.sp,
        modifier = Modifier.fillMaxWidth().background(Color(0xE02B2424), RoundedCornerShape(8.dp)).padding(10.dp))
}
@Composable fun ToggleRow(label: String, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, modifier = Modifier.weight(1f).padding(top = 12.dp), fontSize = 16.sp)
        MsButton(if (enabled) l("مفعّل", "On") else l("متوقف", "Off"), onClick = { onChange(!enabled) })
    }
}
@Composable fun ChoiceRow(label: String, value: String, choices: List<String>, onChange: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, modifier = Modifier.weight(1f).padding(top = 12.dp), fontSize = 16.sp)
        MsButton(value, onClick = { onChange(choices[(choices.indexOf(value) + 1).mod(choices.size)]) })
    }
}
@Composable fun sectionName(kind: String): String = when (kind) {
    "LIVE" -> l("البث المباشر", "Live TV"); "VOD" -> l("الأفلام", "Movies")
    "SERIES" -> l("المسلسلات", "Series"); "FAVORITES" -> l("المفضلة", "Favorites")
    "SEARCH" -> l("البحث", "Search"); else -> l("الإعدادات", "Settings")
}
