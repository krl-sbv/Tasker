package com.kirillshybaiev.dailytracker

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.TextStyle as JTextStyle
import java.util.Locale

// ═══════════════ RepeatingScreen ═══════════════

fun fmtDate(d: LocalDate) =
    "${d.dayOfWeek.getDisplayName(JTextStyle.SHORT, Locale.getDefault())}, " +
        "${d.dayOfMonth} ${d.month.getDisplayName(JTextStyle.SHORT, Locale.getDefault())}"

@Composable
fun RepeatingScreen(state: AppState, onClose: () -> Unit, onOpen: (Task) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val today = LocalDate.now()
    val repeating = state.tasks.filter { it.repeating && it.isTask }
    val byInterval = repeating.filter { it.weekdays == 0 }
    val byWeekdays = repeating.filter { it.weekdays != 0 }

    LargeTitleScaffold(tx("Repeating tasks"), modifier, subtitle = tx("Tap one to fix its schedule"), onBack = onClose) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 28.dp)
        ) {
            if (repeating.isEmpty()) {
                Text(tx("No repeating tasks yet."), color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 24.dp))
            }
            if (byInterval.isNotEmpty()) RepeatSection(tx("Every X days"), byInterval, state, today, onOpen)
            if (byWeekdays.isNotEmpty()) RepeatSection(tx("Weekdays"), byWeekdays, state, today, onOpen)
        }
    }
}

@Composable
fun RepeatSection(title: String, tasks: List<Task>, state: AppState, today: LocalDate, onOpen: (Task) -> Unit) {
    val cs = MaterialTheme.colorScheme
    GroupLabel(title)
    CardGroup {
        tasks.forEach { t ->
            val next = t.nextOccurrence(today)
            val nextText = when (next) {
                null -> null
                today -> "${tx("Next")}: ${tx("today")}"
                today.plusDays(1) -> "${tx("Next")}: ${tx("tomorrow")}"
                else -> "${tx("Next")}: ${fmtDate(next)}"
            }
            Row(
                Modifier.fillMaxWidth().springClick(RectangleShape, 0.99f) { onOpen(t) }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.padding(end = 10.dp).size(10.dp).clip(CircleShape).background(taskColor(t) ?: cs.primary))
                        Text(t.title, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(t.repeatLabel(), fontSize = 14.sp)
                    val pr = state.taskStats(t, today)
                    Text(
                        if (pr.total > 0) "${pr.percent}% completion (${pr.done}/${pr.total} days)" else "No finished days counted yet",
                        fontSize = 12.sp, color = cs.onSurfaceVariant
                    )
                    Text(
                        listOfNotNull("Starts ${fmtDate(t.date)}", nextText, t.time?.toString()).joinToString("  ·  "),
                        fontSize = 12.sp, color = cs.onSurfaceVariant
                    )
                }
                Chevron()
            }
        }
    }
}
