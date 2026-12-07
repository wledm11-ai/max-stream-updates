package com.maxstream.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text

/** Back dismisses the prompt. Only an explicit click on Exit closes MainActivity. */
@Composable
fun ExitConfirmationDialog(onCancel: () -> Unit, onConfirm: () -> Unit) {
    val stayFocus = remember { FocusRequester() }
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false, usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier.widthIn(max = 460.dp).fillMaxWidth(.88f)
                .background(Color(0xFF0B1124), RoundedCornerShape(20.dp))
                .border(1.dp, MaxRoyalPurple.copy(alpha = .65f), RoundedCornerShape(20.dp))
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("MAX STREAM", color = LocalAccent.current, fontSize = 13.sp)
            Text(l("هل تريد الخروج من التطبيق؟", "Exit the application?"), color = Color.White, fontSize = 24.sp)
            Text(l("اختر البقاء لمتابعة التصفح والمشاهدة.", "Choose Stay to keep browsing and watching."),
                color = MaxMutedText, fontSize = 15.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                MsButton(l("البقاء", "Stay"), Modifier.weight(1f).focusRequester(stayFocus), onClick = onCancel)
                MsButton(l("خروج", "Exit"), Modifier.weight(1f), onClick = onConfirm)
            }
        }
        LaunchedEffect(Unit) { stayFocus.requestFocus() }
    }
}
