package com.kirillshybaiev.dailytracker

import android.Manifest
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// ═══════════════ Onboarding ═══════════════

@Composable
fun Onboarding(
    tick: Int, onAskNotifications: () -> Unit, onAskExact: () -> Unit, onFinish: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val block = remember { MutableInteractionSource() }
    var step by remember { mutableStateOf(0) }
    val springy = LocalSpringy.current
    val slide: FiniteAnimationSpec<IntOffset> =
        if (springy) fluidOffset(0.42f, 0.1f) else tween(250)

    Surface(
        Modifier.fillMaxSize().clickable(interactionSource = block, indication = null, onClick = {}),
        color = cs.background, contentColor = cs.onBackground
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(2) { i ->
                    val c by animateColorAsState(if (i <= step) cs.primary else cs.onSurface.copy(alpha = 0.1f), label = "dot$i")
                    Box(Modifier.weight(1f).height(4.dp).clip(RShape(2.dp)).background(c))
                }
            }
            AnimatedContent(
                targetState = step, modifier = Modifier.weight(1f).fillMaxWidth(), label = "onboardingStep",
                transitionSpec = {
                    (slideInHorizontally(slide) { it / 3 } + fadeIn(tween(200))) togetherWith
                        (slideOutHorizontally(slide) { -it / 3 } + fadeOut(tween(150)))
                }
            ) { st ->
                if (st == 0) {
                    val granted = remember(tick) {
                        Build.VERSION.SDK_INT < 33 ||
                            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    }
                    StepPage(
                        { Icon(Icons.Default.Notifications, null, tint = cs.primary, modifier = Modifier.size(30.dp)) },
                        tx("Notifications"), tx("Get a reminder at the time you set for each task, with Done and Snooze buttons."),
                        if (granted) tx("Continue") else tx("Allow notifications"), { if (granted) step = 1 else onAskNotifications() },
                        secondary = if (granted) null else tx("Not now"), onSecondary = { step = 1 }
                    ) { StatusLine(granted, tx("Allowed"), tx("Not allowed yet")) }
                } else {
                    val exact = remember(tick) { Reminders.canExact(ctx) }
                    StepPage(
                        { ClockIcon(28.dp, cs.primary) },
                        tx("Exact reminders"), tx("Without this, Android may delay reminders by several minutes."),
                        if (exact) tx("Start") else tx("Allow exact reminders"), { if (exact) onFinish() else onAskExact() },
                        secondary = if (exact) null else tx("Not now"), onSecondary = onFinish
                    ) { StatusLine(exact, tx("Allowed"), tx("Not allowed yet")) }
                }
            }
        }
    }
}

@Composable
private fun StepPage(
    icon: @Composable () -> Unit, title: String, text: String, primary: String, onPrimary: () -> Unit,
    modifier: Modifier = Modifier, secondary: String? = null, onSecondary: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        Spacer(Modifier.height(36.dp))
        Box(Modifier.size(64.dp).clip(CircleShape).glassBox(CircleShape, cs.primaryContainer, accent = true), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.height(22.dp))
        Text(title, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(text, fontSize = 15.sp, lineHeight = 22.sp, color = cs.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        Column(Modifier.weight(1f).fillMaxWidth(), content = content)
        SButton(onClick = onPrimary, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(primary, fontSize = 16.sp) }
        if (secondary != null) {
            STextButton(onClick = onSecondary, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(secondary) }
        } else Spacer(Modifier.height(48.dp))
    }
}

@Composable
private fun StatusLine(ok: Boolean, yes: String, no: String) {
    val cs = MaterialTheme.colorScheme
    Card {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (ok) yes else no, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            val c by animateColorAsState(if (ok) GREEN else cs.onSurface.copy(alpha = 0.15f), label = "status")
            Box(Modifier.size(22.dp).clip(CircleShape).glassBox(CircleShape, c, accent = true), contentAlignment = Alignment.Center) {
                if (ok) Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
    }
}
