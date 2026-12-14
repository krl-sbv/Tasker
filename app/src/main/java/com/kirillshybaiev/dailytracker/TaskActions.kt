package com.kirillshybaiev.dailytracker

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min

// ═══════════════ TaskActions ═══════════════

@Composable
private fun ActionRow(icon: String, label: String, value: String = "", onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().springClick(RectangleShape, 0.99f, onClick = onClick).heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LineIcon(icon, 20.dp, cs.primary)
        Spacer(Modifier.width(14.dp))
        Text(label, fontSize = 16.sp, modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) Text(value, fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
fun TaskActionsDialog(
    task: Task, date: LocalDate, weekStartDay: Int, paused: Boolean, onDismiss: () -> Unit,
    onMove: (LocalDate) -> Unit, onShift: (Int) -> Unit, onSkip: (List<LocalDate>) -> Unit,
    onPause: (LocalDate) -> Unit, onResume: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val springy = LocalSpringy.current
    val today = LocalDate.now()
    val tabs = listOfNotNull(
        "Move", if (task.repeating || task.isTask) "Skip" else null, if (task.repeating) "Pause" else null
    )
    var tab by remember { mutableIntStateOf(0) }
    PopDialog(onDismiss) { closeThen ->
        DialogTitle(task.title)
        Spacer(Modifier.height(4.dp))
        Text(dayTitle(date, today), fontSize = 13.sp, color = cs.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        if (tabs.size > 1) {
            Segmented(tabs.map { tx(it) }, tab, { tab = it }, Modifier.padding(horizontal = 16.dp), live = true)
            Spacer(Modifier.height(12.dp))
        }
        AnimatedContent(
            targetState = tab, label = "actionsTab",
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                if (springy) {
                    (slideInHorizontally(fluidOffset(0.36f)) { it * dir / 4 } + fadeIn(fluid(0.26f))) togetherWith
                        (slideOutHorizontally(fluidOffset(0.32f)) { -it * dir / 4 } + fadeOut(fluid(0.16f))) using
                        SizeTransform(clip = true) { _, _ -> fluidSize(0.36f) }
                } else fadeIn(tween(120)) togetherWith fadeOut(tween(120))
            }
        ) { t ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = if (tabs.size == 3) 312.dp else 0.dp, max = 380.dp).verticalScroll(rememberScrollState())) {
                val cards = cs.onSurface.copy(alpha = 0.05f)
                CompositionLocalProvider(LocalCardColor provides cards) {
                    when (tabs[t]) {
                        "Move" -> MoveOptions(
                            task, date, today, { d -> closeThen { onMove(d) } }, { n -> closeThen { onShift(n) } },
                            { askDate(maxOf(date, today).plusDays(1), today) { d -> closeThen { onMove(d) } } }
                        )
                        "Skip" -> SkipOptions(task, date, weekStartDay) { list -> closeThen { onSkip(list) } }
                        else -> PauseOptions(
                            today, paused, { d -> closeThen { onPause(d) } }, { closeThen(onResume) },
                            { askDate(today.plusDays(1), today) { d -> closeThen { onPause(d) } } }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        DialogButton(tx("Cancel"), cs.onSurface.copy(alpha = 0.06f), cs.onSurface, Modifier.padding(horizontal = 16.dp).fillMaxWidth()) { closeThen(onDismiss) }
    }
}

@Composable
private fun MoveOptions(
    task: Task, date: LocalDate, today: LocalDate, onMove: (LocalDate) -> Unit, onShift: (Int) -> Unit, onPick: () -> Unit
) {
    val tomorrow = today.plusDays(1)
    val week = maxOf(date, today).plusDays(7)
    if (task.repeating) GroupLabel(tx("Only this time"), Modifier.padding(top = 0.dp))
    CardGroup(inset = 50.dp) {
        if (date != today) ActionRow("home", tx("Today"), fmtDate(today)) { onMove(today) }
        if (date != tomorrow) ActionRow("day", tx("Tomorrow"), fmtDate(tomorrow)) { onMove(tomorrow) }
        ActionRow("week", tx("In a week"), fmtDate(week)) { onMove(week) }
        ActionRow("event", tx("Pick a date"), onClick = onPick)
    }
    if (task.repeating) {
        GroupLabel(tx("Whole schedule"))
        CardGroup(inset = 50.dp) {
            ActionRow("move", tx("1 day later")) { onShift(1) }
            ActionRow("move", tx("1 week later")) { onShift(7) }
        }
    }
}

@Composable
private fun SkipOptions(task: Task, date: LocalDate, weekStartDay: Int, onSkip: (List<LocalDate>) -> Unit) {
    CardGroup(inset = 50.dp) {
        if (!task.repeating) {
            ActionRow("skip", tx("Skip this task")) { onSkip(listOf(task.date)) }
        } else {
            val three = remember(task, date) { task.nextOccurrences(date, 3) }
            val weekEnd = weekStart(date, weekStartDay).plusDays(6)
            val week = remember(task, date) { task.nextOccurrences(date, 7).filter { !it.isAfter(weekEnd) } }
            ActionRow("skip", tx("Only this day"), fmtDate(date)) { onSkip(listOf(date)) }
            if (three.size == 3) ActionRow("skip", tx("Next 3 times"), "→ ${fmtDate(three.last())}") { onSkip(three) }
            if (week.size > 1) ActionRow("skip", tx("Rest of the week"), "→ ${fmtDate(weekEnd)}") { onSkip(week) }
        }
    }
}

@Composable
private fun PauseOptions(
    today: LocalDate, paused: Boolean, onPause: (LocalDate) -> Unit, onResume: () -> Unit, onPick: () -> Unit
) {
    CardGroup(inset = 50.dp) {
        if (paused) ActionRow("move", tx("Resume"), onClick = onResume)
        listOf(
            tx("For 3 days") to today.plusDays(2), tx("For 1 week") to today.plusDays(6),
            tx("For 2 weeks") to today.plusDays(13), tx("For 1 month") to today.plusMonths(1).minusDays(1)
        ).forEach { (label, end) -> ActionRow("pause", label, "→ ${fmtDate(end)}") { onPause(end) } }
        ActionRow("event", tx("Pick a date"), onClick = onPick)
    }
}
