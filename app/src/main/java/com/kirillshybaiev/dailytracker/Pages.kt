package com.kirillshybaiev.dailytracker

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.luminance
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import java.io.File
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Period
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JTextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ═══════════════ InsightsScreen ═══════════════

data class DayStat(val date: LocalDate, val planned: Int, val done: Int) {
    val rate: Float? get() = if (planned > 0) (done.toFloat() / planned).coerceAtMost(1f) else null
}

data class Advice(val title: String, val detail: String, val gain: Int, val score: Float)

data class Analysis(val rate: Float?, val dayRates: List<Float?>, val advice: List<Advice> = emptyList())

fun pct(x: Float?) = if (x == null) "–" else "${(x * 100).roundToInt()}%"
fun fmt1(x: Float) = String.format(Locale.getDefault(), "%.1f", x)

fun rateOf(list: List<DayStat>): Float? {
    val planned = list.sumOf { it.planned }
    return if (planned > 0) list.sumOf { it.done }.toFloat() / planned else null
}

fun computeStats(state: AppState, today: LocalDate, days: Int): List<DayStat> {
    val ids = state.tasks.map { it.id }.toSet()
    val byDate = state.history.groupBy { it.date }
    return ((days - 1) downTo 0).map { i ->
        val d = today.minusDays(i.toLong())
        val sched = state.tasksOn(d)
        val deletedDone = byDate[d].orEmpty().count { it.taskId !in ids }
        DayStat(d, sched.size + deletedDone, sched.count { state.isDone(it, d) } + deletedDone)
    }
}

private class TaskTally(val task: Task, val done: Int, val total: Int) {
    val rate: Float get() = done.toFloat() / total
}

fun analyze(state: AppState, all: List<DayStat>, range: Int, today: LocalDate, lang: String): Analysis {
    val cur = all.takeLast(range)
    val rate = rateOf(cur)
    val rates = cur.map { it.rate }
    if (state.tasks.none { it.isTask } && state.history.isEmpty()) {
        return Analysis(rate, rates, listOf(Advice(Lang.tr(lang, "Add your first task"), Lang.tr(lang, "Start with one small thing you can do today."), 0, 0f)))
    }
    if (rate == null) {
        return Analysis(rate, rates, listOf(Advice(Lang.tr(lang, "Plan something for today"), Lang.tr(lang, "Start with one small thing you can do today."), 0, 0f)))
    }
    return Analysis(rate, rates, buildAdvice(state, all, cur, rate, range, today, lang))
}

fun buildAdvice(
    state: AppState, all: List<DayStat>, cur: List<DayStat>, rate: Float, range: Int, today: LocalDate, lang: String
): List<Advice> {
    fun t(en: String, vararg args: String) = Lang.fill(lang, en, *args)
    val past = cur.filter { it.date != today }
    val planned = cur.sumOf { it.planned }
    val done = cur.sumOf { it.done }
    val tallies = state.shownTasks.filter { it.isTask }.mapNotNull { task ->
        val days = past.filter { task.occursOn(it.date) && !state.isSkipped(task, it.date) }
        if (days.size < 4) null else TaskTally(task, days.count { state.isDone(task, it.date) }, days.size)
    }
    val out = mutableListOf<Advice>()
    out += todayAdvice(state, all, today, lang)
    out += slippingAdvice(tallies, planned, lang)
    out += weekdayAdvice(past, planned, lang)
    out += dayPartAdvice(tallies, planned, lang)

    val last7 = cur.takeLast(7)
    val before7 = cur.dropLast(7).takeLast(7)
    val now = rateOf(last7)
    val before = rateOf(before7)
    if (now != null && before != null && before - now >= 0.08f) {
        val more = (ceil(before * last7.sumOf { it.planned }).toInt() - last7.sumOf { it.done }).coerceAtLeast(1)
        out += Advice(t("Beat last week"), t("Before: {1}, now: {2}. Do {3} more and you are ahead again.", pct(before), pct(now), "$more"), points(before - now), (before - now) + 0.05f)
    }
    val overdue = state.overdue(today).size
    if (overdue > 0) {
        out += Advice(t("Clear your backlog"), t("Overdue: {1}. Do the quickest one now, then the next.", "$overdue"), 0, 0.06f + 0.01f * overdue)
    }
    if (rate < 0.95f && planned > 0) {
        val target = ((rate * 10f).toInt() + 1).let { if (it / 10f - rate < 0.04f) it + 1 else it }.coerceAtMost(10) / 10f
        val perWeek = ceil((target * planned - done) / (range / 7f)).toInt().coerceAtLeast(1)
        out += Advice(t("Aim for {1}", pct(target)), t("You are at {1}. Doing {2} more a week gets you there.", pct(rate), "$perWeek"), points(target - rate), 0.04f)
    }
    if (rate >= 0.85f) {
        out += Advice(t("Raise the bar"), t("You finish {1} of what you plan. Add one small habit and keep going.", pct(rate)), 0, 0.03f)
    }
    if (out.isEmpty()) out += Advice(t("Win the first hour"), t("Do one task early today. The rest gets easier."), 0, 0f)
    return out.sortedByDescending { it.score }.take(3)
}

private fun points(x: Float) = (x * 100).roundToInt().coerceAtLeast(0)

private fun todayAdvice(state: AppState, all: List<DayStat>, today: LocalDate, lang: String): List<Advice> {
    val list = state.tasksOn(today)
    val left = list.count { !state.isDone(it, today) }
    if (left == 0) return emptyList()
    val streak = state.streak(today)
    if (streak >= 2) {
        return listOf(Advice(Lang.fill(lang, "Keep your {1}-day streak", "$streak"), Lang.fill(lang, "Left today: {1}. Finish them to reach {2} days.", "$left", "${streak + 1}"), 0, 0.35f))
    }
    val week = all.filter { !it.date.isBefore(weekStart(today, state.weekStartDay)) }
    val planned = week.sumOf { it.planned }
    val rate = if (planned > 0) (week.sumOf { it.done } + left).toFloat() / planned else 1f
    return listOf(
        Advice(
            Lang.fill(lang, "Finish today strong"),
            Lang.fill(lang, "{1} of {2} done. Finish the rest and this week is at {3}.", "${list.size - left}", "${list.size}", pct(rate)), 0, 0.3f
        )
    )
}

private fun slippingAdvice(tallies: List<TaskTally>, planned: Int, lang: String): List<Advice> {
    if (planned == 0) return emptyList()
    val timed = tallies.filter { it.task.time != null }
    val timedRate = if (timed.isNotEmpty()) timed.sumOf { it.done }.toFloat() / timed.sumOf { it.total } else null
    return tallies.filter { it.rate < 0.7f }.sortedBy { it.rate }.take(2).map { x ->
        val share = (x.total - x.done).toFloat() / planned
        val name = x.task.title
        when {
            x.done == 0 -> Advice(
                Lang.fill(lang, "Start “{1}” today", name),
                Lang.fill(lang, "Missed {1} times in a row. Do the smallest version: two minutes count.", "${x.total}"), points(share * 0.6f), share + 0.15f
            )
            x.task.time == null && timedRate != null && timedRate > x.rate + 0.05f -> Advice(
                Lang.fill(lang, "Give “{1}” a fixed time", name),
                Lang.fill(lang, "Done {1} of {2} times. Your tasks with a time get done {3} of the time.", "${x.done}", "${x.total}", pct(timedRate)),
                points(share * 0.6f), share + 0.05f
            )
            else -> Advice(
                Lang.fill(lang, "Win back “{1}”", name),
                Lang.fill(lang, "Done {1} of {2} times. Do it next time, even a short version, and build from there.", "${x.done}", "${x.total}"),
                points(share * 0.6f), share
            )
        }
    }
}

private fun weekdayAdvice(past: List<DayStat>, planned: Int, lang: String): List<Advice> {
    if (planned == 0) return emptyList()
    val byDay = DayOfWeek.values().map { dow -> dow to past.filter { it.date.dayOfWeek == dow && it.planned > 0 } }
        .filter { it.second.size >= 2 }.mapNotNull { (dow, days) -> rateOf(days)?.let { Triple(dow, it, days) } }
    if (byDay.size < 3) return emptyList()
    val hi = byDay.maxByOrNull { it.second } ?: return emptyList()
    val lo = byDay.minByOrNull { it.second } ?: return emptyList()
    if (hi.second - lo.second < 0.2f) return emptyList()
    fun name(d: DayOfWeek) = d.getDisplayName(JTextStyle.FULL, Locale.getDefault()).replaceFirstChar { it.titlecase(Locale.getDefault()) }
    val loPlanned = lo.third.sumOf { it.planned }
    val more = ceil((hi.second - lo.second) * loPlanned / lo.third.size).toInt().coerceAtLeast(1)
    val gain = (hi.second - lo.second) * loPlanned / planned * 0.6f
    return listOf(
        Advice(
            Lang.fill(lang, "Make it count: {1}", name(lo.first)),
            Lang.fill(lang, "{1}: {2}, {3}: {4}. Do {5} more on that day to close the gap.", name(lo.first), pct(lo.second), name(hi.first), pct(hi.second), "$more"),
            points(gain), gain + 0.03f
        )
    )
}

private fun dayPartAdvice(tallies: List<TaskTally>, planned: Int, lang: String): List<Advice> {
    val parts = tallies.filter { it.task.time != null }
        .groupBy { x -> (x.task.time?.hour ?: 0).let { h -> if (h < 12) 0 else if (h < 17) 1 else 2 } }
        .mapValues { (_, l) -> l.sumOf { it.done }.toFloat() / l.sumOf { it.total } to l.sumOf { it.total } }
        .filter { it.value.second >= 6 }
    if (parts.size < 2 || planned == 0) return emptyList()
    val best = parts.maxByOrNull { it.value.first } ?: return emptyList()
    val worst = parts.minByOrNull { it.value.first } ?: return emptyList()
    val gap = best.value.first - worst.value.first
    if (gap < 0.2f) return emptyList()
    val gain = gap * worst.value.second / planned * 0.5f
    val title = listOf("Push harder in the morning", "Push harder in the afternoon", "Push harder in the evening")[worst.key]
    return listOf(
        Advice(
            Lang.fill(lang, title),
            Lang.fill(lang, "{1} done then, {2} at your best time of day. Start the first one right away.", pct(worst.value.first), pct(best.value.first)),
            points(gain), gain + 0.02f
        )
    )
}

@Composable
fun AdviceList(advice: List<Advice>) {
    val cs = MaterialTheme.colorScheme
    advice.forEachIndexed { i, ad ->
        Spacer(Modifier.height(if (i == 0) 12.dp else 16.dp))
        Row(verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(26.dp).clip(CircleShape).glassBox(CircleShape, cs.primary.copy(alpha = if (isDarkUi()) 0.2f else 0.1f), accent = true),
                contentAlignment = Alignment.Center
            ) { Text("${i + 1}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = cs.primary) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(ad.title, fontSize = 16.sp, fontWeight = FontWeight.Medium, lineHeight = 21.sp)
                Spacer(Modifier.height(2.dp))
                Text(ad.detail, fontSize = 13.sp, lineHeight = 18.sp, color = cs.onSurfaceVariant)
            }
            if (ad.gain > 0) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "+${ad.gain}%", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = GREEN,
                    modifier = Modifier.clip(RShape(10.dp)).glassBox(RShape(10.dp), GREEN.copy(alpha = 0.13f), accent = true).padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@Composable
fun InsightsScreen(state: AppState, onClose: () -> Unit, onSwipeHintSeen: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val today = rememberToday()
    var range by remember { mutableStateOf(30) }
    var pickedId by remember { mutableStateOf<String?>(null) }
    val all = remember(state) { computeStats(state, today, 365) }
    val lang = LocalLang.current
    val a = remember(state, range, lang) { analyze(state, all, range, today, lang) }
    val backdrop = rememberBackdrop()
    val details by produceState(emptyMap<String, TaskDetail>(), state, today) {
        value = withContext(Dispatchers.Default) {
            state.shownTasks.filter { it.repeating && it.isTask }.associate { it.id to taskDetail(state, it, today) }
        }
    }
    val streak = state.streak(today)
    val week = state.rateBetween(weekStart(today, state.weekStartDay), today)
    val ranges = listOf(7, 30, 90)
    val swipeRange = Modifier.pointerInput(Unit) {
        var total = 0f
        var fired = false
        detectHorizontalDragGestures(
            onDragStart = { total = 0f; fired = false },
            onHorizontalDrag = { change, dx ->
                change.consume()
                total += dx
                if (!fired && abs(total) > 48.dp.toPx()) {
                    fired = true
                    val i = ranges.indexOf(range).coerceAtLeast(0)
                    range = ranges[(if (total < 0) i + 1 else i - 1).coerceIn(0, ranges.size - 1)]
                }
            }
        )
    }
    val pager = rememberPagerState(initialPage = 0) { 2 }
    val scope = rememberCoroutineScope()

    var showHint by remember { mutableStateOf(false) }
    val needHint = !state.seenInsightsSwipe
    LaunchedEffect(needHint) {
        if (needHint) {
            delay(900)
            showHint = true
            delay(5000)
            showHint = false
            onSwipeHintSeen()
        }
    }
    LaunchedEffect(pager.isScrollInProgress) {
        if (pager.isScrollInProgress && needHint) { showHint = false; onSwipeHintSeen() }
    }

    val haptics = rememberHaptics()
    var jumping by remember { mutableStateOf(false) }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.drop(1).collect { if (!jumping) haptics.step() } }
    val openPage: (Int) -> Unit = { i ->
        if (needHint) { showHint = false; onSwipeHintSeen() }
        scope.launch {
            jumping = true
            try { pager.animateScrollToPage(i) } finally { jumping = false }
        }
    }
    LargeTitleScaffold(tx("Insights"), modifier, onBack = onClose) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().backdropSource(backdrop).rubberBand(vertical = false), beyondViewportPageCount = 1) { page ->
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp).padding(top = 6.dp)
                        .padding(bottom = bottomSpace(100.dp))
                ) {
                    if (page == 0) {
                        MinimalOverview(a, range, ranges, { range = it }, streak, week, swipeRange) { openPage(1) }
                    } else {
                        val tasks = state.shownTasks.filter { it.repeating && it.isTask }
                        if (tasks.isEmpty()) {
                            Text(
                                "Add a repeating task first. Its stats will show up here.",
                                color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 24.dp)
                            )
                        } else {
                            val task = tasks.find { it.id == pickedId } ?: tasks.first()
                            TaskSelector(details, tasks, task) { pickedId = it.id }
                            Spacer(Modifier.height(12.dp))
                            TaskStatsContent(state, task, today, details[task.id])
                        }
                    }
                }
            }
            SwipeHint(showHint, tx("Swipe to switch"), Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 76.dp))
            AutoHidePill(
                labels = listOf(tx("Overview"), tx("Per task")), pager = pager, springy = LocalSpringy.current,
                onSelect = openPage, forceVisible = showHint, startVisible = true, backdrop = backdrop,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 14.dp)
            )
        }
    }
}

@Composable
private fun TaskSelector(details: Map<String, TaskDetail>, tasks: List<Task>, task: Task, onPick: (Task) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, fluid(0.4f, 0.2f), label = "taskArrow")
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val pull = remember { Animatable(0f) }
    val list by rememberUpdatedState(tasks)
    val shown by rememberUpdatedState(task)
    val pick by rememberUpdatedState(onPick)
    val swipe = Modifier.pointerInput(Unit) {
        var total = 0f
        fun finish() {
            val step = when { total < -48.dp.toPx() -> 1; total > 48.dp.toPx() -> -1; else -> 0 }
            val next = list.getOrNull(list.indexOfFirst { it.id == shown.id } + step)
            if (step != 0 && next != null) { haptics.confirm(); pick(next) }
            scope.launch { pull.animateTo(0f, fluid(0.4f, 0.12f)) }
        }
        detectHorizontalDragGestures(
            onDragStart = { total = 0f }, onDragEnd = { finish() }, onDragCancel = { total = 0f; finish() },
            onHorizontalDrag = { change, dx ->
                change.consume()
                total += dx
                scope.launch { pull.snapTo(total * 0.4f) }
            }
        )
    }
    val springy = LocalSpringy.current
    val accent = taskColor(task) ?: cs.primary
    val percent = details[task.id]?.stats?.percent ?: 0
    Column(
        Modifier.fillMaxWidth().dropShadow(CardShape, cardColor()).clip(CardShape).glassBox(CardShape, cardColor())
    ) {
        Row(
            Modifier.fillMaxWidth().then(swipe).springClick(CardShape, 0.98f) { haptics.tick(); open = !open }
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ProgressRing(percent / 100f, accent, Modifier.size(46.dp), stroke = 5.dp) {
                Text("$percent", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, style = TextStyle(fontFeatureSettings = "tnum"))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(tx("Selected task"), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(1.dp))
                AnimatedContent(
                    targetState = task, contentKey = { it.id }, label = "selectedTask",
                    modifier = Modifier.graphicsLayer { translationX = pull.value },
                    transitionSpec = {
                        val dir = if (tasks.indexOfFirst { it.id == targetState.id } >= tasks.indexOfFirst { it.id == initialState.id }) 1 else -1
                        (slideInHorizontally(fluidOffset(0.44f, 0.1f)) { it * dir / 3 } + fadeIn(fluid(0.3f))) togetherWith
                            (slideOutHorizontally(fluidOffset(0.4f)) { -it * dir / 3 } + fadeOut(fluid(0.18f))) using
                            SizeTransform(clip = false) { _, _ -> fluidSize(0.4f) }
                    }
                ) { t ->
                    Column(Modifier.fillMaxWidth()) {
                        Text(t.title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(t.repeatLabel(), fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Chevron(Modifier.graphicsLayer { rotationZ = turn }, color = cs.onSurfaceVariant, down = true)
        }
        AnimatedVisibility(
            visible = open,
            enter = if (springy) expandVertically(fluidSize(0.36f), expandFrom = Alignment.Top) + fadeIn(fluid(0.26f)) else fadeIn(tween(120)),
            exit = if (springy) shrinkVertically(fluidSize(0.32f), shrinkTowards = Alignment.Top) + fadeOut(fluid(0.16f)) else fadeOut(tween(120))
        ) {
            Column(Modifier.padding(bottom = 10.dp)) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(0.6.dp).background(cs.outline))
                Spacer(Modifier.height(8.dp))
                tasks.forEach { other ->
                    TaskOption(other, details[other.id]?.stats?.percent ?: 0, other.id == task.id) { haptics.tick(); onPick(other); open = false }
                }
            }
        }
    }
}

@Composable
private fun TaskOption(task: Task, percent: Int, on: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val accent = taskColor(task) ?: cs.primary
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp)
            .then(if (on) Modifier.softShadow(shape, 5.dp) else Modifier)
            .springClick(shape, 0.98f, onClick = onClick)
            .then(if (on) Modifier.glassBox(shape, optionColor(), accent = true) else Modifier)
            .heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ProgressRing(percent / 100f, accent, Modifier.size(38.dp), stroke = 4.dp) {
            Text("$percent", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, style = TextStyle(fontFeatureSettings = "tnum"))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                task.title, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurface,
                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium
            )
            Spacer(Modifier.height(1.dp))
            Text(task.repeatLabel(), fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (on) {
            Spacer(Modifier.width(10.dp))
            Icon(Icons.Default.Check, null, tint = cs.primary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun optionColor(): Color {
    val cs = MaterialTheme.colorScheme
    return if (isDarkUi()) cs.onSurface.copy(alpha = 0.1f).compositeOver(cs.surface) else cs.surface
}

@Composable
fun DayBars(rates: List<Float?>, modifier: Modifier, minimal: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    val grid = cs.outline.copy(alpha = 0.35f)
    val stub = cs.outline.copy(alpha = 0.5f)
    val partial = cs.onBackground.copy(alpha = 0.75f)
    val look = glassLook()
    val springy = LocalSpringy.current
    val grow = remember { Animatable(0f) }
    LaunchedEffect(rates) {
        grow.snapTo(if (springy) 0f else 1f)
        grow.animateTo(1f, if (springy) spring(dampingRatio = 0.7f, stiffness = 260f) else snap())
    }
    Canvas(modifier) {
        val n = rates.size.coerceAtLeast(1)
        val gap = 2.dp.toPx()
        val bw = (size.width - gap * (n - 1)) / n
        if (!minimal) listOf(0f, 0.5f, 1f).forEach { f ->
            val y = size.height * (1f - f)
            drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        }
        val lastIndex = rates.indexOfLast { it != null }
        val win = (rates.size / 8).coerceIn(2, 10)
        val pts = mutableListOf<Offset>()
        rates.forEachIndexed { i, _ ->
            val w = rates.subList(max(0, i - win + 1), i + 1).filterNotNull()
            if (w.isNotEmpty()) pts += Offset(i * (bw + gap) + bw / 2f, size.height * (1f - w.average().toFloat() * grow.value))
        }
        rates.forEachIndexed { i, r ->
            val x = i * (bw + gap)
            if (r == null) {
                drawRoundRect(stub, Offset(x, size.height - 3.dp.toPx()), Size(bw, 3.dp.toPx()), CornerRadius(bw / 2f))
            } else {
                val h = max(r * size.height * grow.value, 3.dp.toPx())
                val c = if (minimal) {
                    if (i == lastIndex) cs.primary else cs.onSurface.copy(alpha = 0.1f + 0.38f * r)
                } else when { r >= 0.999f -> GREEN; r > 0f -> partial; else -> RED.copy(alpha = 0.8f) }
                val corner = min(bw / 2f, 4.dp.toPx())
                if (minimal) drawGlass(look, c, Offset(x, size.height - h), Size(bw, h), corner, accent = i == lastIndex)
                else drawRoundRect(c, Offset(x, size.height - h), Size(bw, h), CornerRadius(corner))
            }
        }
        if (!minimal && pts.size >= 2) {
            val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) } }
            drawPath(path, cs.onBackground, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier) {
    Text(
        text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier
    )
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            Eyebrow(label)
            Spacer(Modifier.height(4.dp))
            Spacer(Modifier.height(4.dp))
            SwapText(value, fontSize = 40.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun MinimalOverview(
    a: Analysis, range: Int, ranges: List<Int>, onRange: (Int) -> Unit,
    streak: Int, week: Float?, swipe: Modifier, onPerTask: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Segmented(ranges.map { "$it ${tx("days")}" }, ranges.indexOf(range).coerceAtLeast(0), { onRange(ranges[it]) }, live = true)

        Spacer(Modifier.height(12.dp))
        Card(swipe) {
            Column(Modifier.padding(20.dp)) {
                Eyebrow(tx("Completion"))
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    SwapText(pct(a.rate), fontSize = 40.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${tx("last")} $range ${tx("days")}", fontSize = 13.sp, color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                Spacer(Modifier.height(18.dp))
                Eyebrow(tx("Daily completion"))
                Spacer(Modifier.height(10.dp))
                DayBars(a.dayRates, Modifier.fillMaxWidth().height(88.dp), minimal = true)
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard(tx("Streak"), "$streak", Modifier.weight(1f))
            StatCard(tx("This week"), pct(week), Modifier.weight(1f))
        }

        Spacer(Modifier.height(12.dp))
        Card {
            Column(Modifier.padding(20.dp)) {
                Eyebrow(tx("To improve"))
                AdviceList(a.advice)
            }
        }

    }
}

// ═══════════════ TaskDetailScreen ═══════════════

@Composable
fun TaskDetailScreen(state: AppState, taskId: String, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val today = LocalDate.now()
    val task = state.tasks.find { it.id == taskId }
    LargeTitleScaffold(
        task?.title ?: "", modifier,
        subtitle = task?.let { "${it.repeatLabel()} · since ${fmtDate(it.date)}" } ?: "",
        onBack = onClose
    ) {
        if (task != null) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp).padding(top = 6.dp)
                    .navigationBarsPadding().padding(bottom = 28.dp)
            ) { TaskStatsContent(state, task, today) }
        }
    }
}

private const val HEAT_WEEKS = 20

class TaskDetail(val stats: TaskStats, val cells: IntArray, val note: String)

private fun taskDetail(state: AppState, task: Task, today: LocalDate): TaskDetail {
    val stats = state.taskStats(task, today)
    return TaskDetail(stats, heatCells(state, task, today), taskNote(state, task, today, stats))
}

private fun heatCells(state: AppState, task: Task, today: LocalDate): IntArray {
    val start = weekStart(today, state.weekStartDay).minusWeeks((HEAT_WEEKS - 1).toLong())
    return IntArray(HEAT_WEEKS * 7) { idx ->
        val day = start.plusDays(idx.toLong())
        when {
            day.isAfter(today) -> 0
            !task.occursOn(day) -> 0
            state.isSkipped(task, day) -> 1
            state.isDone(task, day) -> 2
            day == today -> 4
            else -> 3
        }
    }
}

@Composable
private fun RollNumber(value: Int, suffix: String = "", fontSize: TextUnit = 40.sp) {
    val springy = LocalSpringy.current
    val shown by animateIntAsState(value, if (springy) spring(dampingRatio = 1f, stiffness = 400f) else snap(), label = "roll")
    Text("$shown$suffix", fontSize = fontSize, fontWeight = FontWeight.SemiBold, style = TextStyle(fontFeatureSettings = "tnum"))
}

@Composable
private fun RollCard(label: String, value: Int, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            Eyebrow(label)
            Spacer(Modifier.height(8.dp))
            RollNumber(value)
        }
    }
}

@Composable
fun TaskStatsContent(state: AppState, task: Task, today: LocalDate, ready: TaskDetail? = null) {
    val cs = MaterialTheme.colorScheme
    val detail = ready ?: remember(state, task, today) { taskDetail(state, task, today) }
    val st = detail.stats
    val accent = taskColor(task) ?: cs.primary
    Column {
        Card {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Eyebrow(tx("Completion"))
                    RollNumber(st.percent, "%", 56.sp)
                    Text("${st.done} ${tx("out of")} ${st.total} ${tx("days")}", fontSize = 13.sp, color = cs.onSurfaceVariant)
                }
                ProgressRing(st.percent / 100f, accent, Modifier.size(84.dp), stroke = 9.dp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RollCard(tx("Streak"), st.current, Modifier.weight(1f))
            RollCard(tx("Finished"), st.done, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Card {
            Column(Modifier.padding(20.dp)) {
                Eyebrow(tx("Last 20 weeks"))
                Spacer(Modifier.height(14.dp))
                Heatmap(detail.cells, Modifier.fillMaxWidth().aspectRatio(20f / 7f))
            }
        }
        Spacer(Modifier.height(12.dp))
        Card {
            AnimatedContent(
                targetState = task to detail, contentKey = { it.first.id }, label = "taskNote",
                transitionSpec = {
                    (fadeIn(fluid(0.4f)) + slideInVertically(fluidOffset(0.44f)) { it / 8 }) togetherWith fadeOut(fluid(0.16f)) using
                        SizeTransform(clip = true) { _, _ -> fluidSize(0.44f) }
                }
            ) { (t, info) ->
                Column(Modifier.fillMaxWidth().padding(20.dp)) {
                    Eyebrow(tx("Notes"))
                    Spacer(Modifier.height(8.dp))
                    Text(info.note, fontSize = 16.sp, lineHeight = 23.sp)
                    if (t.description.isNotBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Text(t.description, fontSize = 15.sp, lineHeight = 21.sp, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun taskNote(state: AppState, task: Task, today: LocalDate, st: TaskStats): String {
    if (st.total < 3) return "Not enough days yet to see a pattern. Keep going!"
    val misses = IntArray(7)
    var missed = 0
    var d = maxOf(task.date, today.minusDays(1095))
    while (d.isBefore(today)) {
        if (task.occursOn(d) && !state.isSkipped(task, d) && !state.isDone(task, d)) {
            misses[d.dayOfWeek.value - 1]++
            missed++
        }
        d = d.plusDays(1)
    }
    if (missed >= 3) {
        val worst = misses.indices.maxByOrNull { misses[it] } ?: 0
        if (misses[worst] * 100 / missed >= 40) {
            return "You miss this one most often on ${DayOfWeek.of(worst + 1).getDisplayName(JTextStyle.FULL, Locale.getDefault())}s."
        }
    }
    return when {
        st.percent >= 90 -> "Rock solid. This habit is well established."
        st.percent >= 60 -> "Going well, with a few misses along the way."
        else -> "This one needs attention: it's slipping more often than not."
    }
}

@Composable
private fun Heatmap(cells: IntArray, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val springy = LocalSpringy.current
    val look = glassLook()
    val faint = cs.onSurface.copy(alpha = 0.06f)
    val zero = cs.onSurfaceVariant.copy(alpha = 0.4f)
    val ring = cs.primary
    var before by remember { mutableStateOf(cells) }
    var after by remember { mutableStateOf(cells) }
    val wave = remember { Animatable(1f) }
    LaunchedEffect(cells) {
        if (cells === after) return@LaunchedEffect
        before = after
        after = cells
        if (springy) {
            wave.snapTo(0f)
            wave.animateTo(1f, tween(620, easing = LinearOutSlowInEasing))
        } else wave.snapTo(1f)
    }
    fun paint(kind: Int) = when (kind) { 2 -> GREEN; 3 -> zero; else -> faint }
    Canvas(modifier) {
        val gap = 3.dp.toPx()
        val cell = (size.width - gap * (HEAT_WEEKS - 1)) / HEAT_WEEKS
        val radius = cell * 0.28f
        for (c in 0 until HEAT_WEEKS) {
            val t = ((wave.value * 1.6f) - 0.6f * c / HEAT_WEEKS).coerceIn(0f, 1f)
            for (r in 0 until 7) {
                val i = c * 7 + r
                val changed = before[i] != after[i] && t < 1f
                val dip = if (changed) 1f - 0.35f * (1f - abs(2f * t - 1f)) else 1f
                val side = cell * dip
                val at = Offset(c * (cell + gap) + (cell - side) / 2f, r * (cell + gap) + (cell - side) / 2f)
                val color = if (changed) lerp(paint(before[i]), paint(after[i]), t) else paint(after[i])
                if (after[i] == 2 && !changed) drawGlass(look, color, at, Size(side, side), radius, accent = true)
                else drawRoundRect(color, at, Size(side, side), CornerRadius(radius))
                if (after[i] == 4) drawRoundRect(ring.copy(alpha = t), at, Size(side, side), CornerRadius(radius), style = Stroke(1.5.dp.toPx()))
            }
        }
    }
}

// ═══════════════ SettingsScreen ═══════════════

@Composable
fun SettingsPage(
    state: AppState, tick: Int, vm: TrackerViewModel,
    onImport: () -> Unit, onExport: () -> Unit,
    onRepeating: () -> Unit,
    onLanguage: () -> Unit, onHolidays: () -> Unit, onCalendars: () -> Unit, modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    var confirmReset by remember { mutableStateOf(false) }
    val exact = remember(tick) { Reminders.canExact(ctx) }
    val themeNames = listOf(tx("System"), tx("Light"), tx("Dark"), tx("Black"))
    val langCode = Lang.resolve(state.language)
    val version = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""
    }

    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(bottom = bottomSpace(32.dp))
    ) {
        GroupLabel(tx("Appearance"), Modifier.padding(top = 0.dp))
        CardGroup {
            Column(Modifier.padding(16.dp)) {
                Text(tx("Theme"), fontSize = 16.sp)
                Spacer(Modifier.height(12.dp))
                Segmented(themeNames, state.theme, { vm.setTheme(it) })
            }
            Column(Modifier.padding(16.dp)) {
                Text(tx("Accent color"), fontSize = 16.sp)
                SwapText(if (state.accent == 0) tx("Follows your phone") else " ", fontSize = 13.sp, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                AccentPicker(state.accent) { vm.setAccent(it) }
            }
            SettingRow(tx("Animations"), tx("Springy, fluid motion")) {
                SSwitch(checked = state.springy, onCheckedChange = { vm.setSpringy(it) })
            }
            GlassPicker(state.glass) { vm.setGlass(it) }
        }

        GroupLabel(tx("Language & holidays"))
        CardGroup {
            SettingRow(tx("Language"), tx("Language of the app"), onClick = onLanguage) {
                Value(if (state.language.isEmpty()) tx("Device") + " · " + Lang.nativeName(langCode) else Lang.nativeName(langCode))
            }
            SettingRow(tx("Holidays"), tx("Country of the public holidays"), onClick = onHolidays) {
                Value(if (state.country == "AUTO") tx("Automatic") else Holidays.countryName(state.country))
            }
            SettingRow(tx("Show holidays"), tx("Mark them in the calendar")) {
                SSwitch(checked = state.showHolidays, onCheckedChange = { vm.setShowHolidays(it) })
            }
        }

        GroupLabel(tx("Tasks"))
        CardGroup {
            SettingRow(
                tx("Repeating tasks"), "${state.tasks.count { it.repeating && it.isTask }} · ${tx("Review and fix schedules")}",
                onClick = onRepeating
            ) { Value("") }
        }

        GroupLabel(tx("Notifications"))
        CardGroup {
            SettingRow(
                tx("Exact reminders"), if (exact) tx("On · alarms arrive on time") else tx("Off · tap to allow"),
                onClick = {
                    if (Build.VERSION.SDK_INT >= 31) {
                        ctx.startActivity(
                            Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))
                        )
                    }
                }
            ) { Value("") }
            SettingRow(tx("Evening nudge"), tx("A reminder at 19:00–20:00 if tasks are left")) {
                SSwitch(checked = state.nudgeOn, onCheckedChange = { vm.setNudge(it) })
            }
            SettingRow(tx("Weekly review"), tx("A short summary every week")) {
                SSwitch(checked = state.reviewOn, onCheckedChange = { vm.setReview(it) })
            }
        }

        GroupLabel(tx("Calendar"))
        CardGroup {
            SettingRow(tx("Calendars"), tx("Show, hide, add, remove and back up"), onClick = onCalendars) {
                Value("${state.calendars.count { it.visible }} / ${state.calendars.size}")
            }
            Column(Modifier.padding(16.dp)) {
                Text(tx("Week starts on"), fontSize = 16.sp)
                Spacer(Modifier.height(2.dp))
                Text(tx("First day in calendar and charts"), fontSize = 13.sp, color = cs.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Segmented(
                    DayOfWeek.values().map { it.getDisplayName(JTextStyle.SHORT, Locale.getDefault()).trimEnd('.') },
                    state.weekStartDay - 1, { vm.setWeekStart(it + 1) }
                )
            }
        }

        GroupLabel(tx("Data"))
        CardGroup {
            SettingRow(tx("Import"), tx("Add tasks from a backup file"), onClick = onImport) { Value("") }
            SettingRow(tx("Export"), tx("Save tasks, history and settings"), onClick = onExport) { Value("") }
        }
        Spacer(Modifier.height(12.dp))
        Card(onClick = { confirmReset = true }) {
            Text(
                tx("Reset all data"), color = RED, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
            )
        }
        Text(
            "Tasker $version", fontSize = 12.sp, color = cs.onSurfaceVariant.copy(alpha = 0.7f), textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 20.dp)
        )
    }

    if (confirmReset) {
        CDialog(
            title = tx("Reset all data?"),
            text = tx("All tasks and your finished history will be deleted. Export first if you want a copy."),
            confirm = tx("Reset"), destructive = true,
            onConfirm = { vm.resetData(); confirmReset = false }, onDismiss = { confirmReset = false }
        )
    }
}

@Composable
private fun AccentPicker(selected: Int, onPick: (Int) -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val dark = cs.background.luminance() < 0.5f
    val haptics = rememberHaptics()
    var hover by remember { mutableIntStateOf(-1) }
    val pick by rememberUpdatedState(onPick)
    LaunchedEffect(selected) { hover = -1 }
    Row(
        Modifier.fillMaxWidth().slideSelect(
            Unit, onHold = {},
            onMove = { x ->
                val i = (x / size.width * ACCENT_COUNT).toInt().coerceIn(0, ACCENT_COUNT - 1)
                if (i != hover) { hover = i; haptics.step() }
            },
            onEnd = { if (hover >= 0) pick(hover) }
        ),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        (0 until ACCENT_COUNT).forEach { i ->
            val c = accentColor(ctx, i, dark)
            val on = i == if (hover >= 0) hover else selected
            val ring by animateDpAsState(if (on) 2.dp else 0.dp, spring(dampingRatio = 0.8f, stiffness = 600f), label = "accentRing")
            Box(
                Modifier.size(38.dp).then(if (ring > 0.dp) Modifier.border(ring, c, CircleShape) else Modifier).padding(4.dp)
                    .springClick(CircleShape, 0.85f) { onPick(i) }
                    .then(
                        if (i == 0) Modifier.background(Brush.sweepGradient(listOf(c, Color(0xFF1FB8B0), Color(0xFFFF8A34), Color(0xFFF0386B), c)))
                            .glassBox(CircleShape, Color.White.copy(alpha = 0.02f), accent = true)
                        else Modifier.glassBox(CircleShape, c, accent = true)
                    ),
                contentAlignment = Alignment.Center
            ) {
                val k by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 600f), label = "accentCheck")
                if (k > 0.01f) {
                    Icon(
                        Icons.Default.Check, null, tint = onColor(c),
                        modifier = Modifier.size(16.dp).graphicsLayer { scaleX = k; scaleY = k; alpha = k.coerceIn(0f, 1f) }
                    )
                }
            }
        }
    }
}

@Composable
fun MenuItem(label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    DropdownMenuItem(
        modifier = Modifier.menuPick(selected),
        text = { Text(label, color = if (selected) cs.primary else cs.onSurface, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal) },
        trailingIcon = if (selected) ({ Icon(Icons.Default.Check, null, tint = cs.primary, modifier = Modifier.size(18.dp)) }) else null,
        onClick = onClick
    )
}

@Composable
fun SettingsScreen(
    state: AppState, tick: Int, vm: TrackerViewModel, onClose: () -> Unit,
    onImport: () -> Unit, onExport: () -> Unit, onRepeating: () -> Unit,
    onLanguage: () -> Unit, onHolidays: () -> Unit, onCalendars: () -> Unit, modifier: Modifier = Modifier
) {
    LargeTitleScaffold(tx("Settings"), modifier, onBack = onClose) {
        SettingsPage(
            state, tick, vm, onImport, onExport, onRepeating, onLanguage, onHolidays, onCalendars,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun Value(text: String, down: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (text.isNotEmpty()) {
            Text(text, fontSize = 14.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
            Spacer(Modifier.width(4.dp))
        }
        Chevron(down = down)
    }
}

@Composable
fun SectionLabel(text: String) = GroupLabel(text)

@Composable
fun SettingRow(title: String, subtitle: String, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val press = pressProgress(src)
    CompositionLocalProvider(LocalIconPress provides press) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.springClick(RectangleShape, 1f, source = src, onClick = onClick) else Modifier)
            .padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, fontSize = 16.sp)
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                SwapText(subtitle, fontSize = 13.sp, color = cs.onSurfaceVariant)
            }
        }
        trailing()
    }
    }
}

// ═══════════════ CalendarsScreen ═══════════════

@Composable
fun CalendarsScreen(
    state: AppState, vm: TrackerViewModel, onClose: () -> Unit, onBackup: (CalendarInfo) -> Unit,
    onBackupAll: () -> Unit, onRestore: () -> Unit, onDelete: (CalendarInfo, Boolean) -> Unit, modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    var editing by remember { mutableStateOf<CalendarInfo?>(null) }
    var deleting by remember { mutableStateOf<CalendarInfo?>(null) }
    val counts = remember(state) { state.tasks.groupingBy { state.calendarOf(it).id }.eachCount() }
    LargeTitleScaffold(tx("Calendars"), modifier, subtitle = tx("Tap one to show or hide it"), onBack = onClose) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(bottom = bottomSpace(32.dp))
        ) {
            GroupLabel(tx("My calendars"), Modifier.padding(top = 0.dp))
            CardGroup(inset = 56.dp) {
                state.calendars.forEach { c ->
                    key(c.id) {
                        CalendarRow(
                            calendarName(c), calendarColor(c), "${tx("Items")}: ${counts[c.id] ?: 0}", c.visible,
                            onToggle = { haptics.toggle(!c.visible); vm.toggleCalendar(c.id) }
                        ) { close ->
                            MenuItem(tx("Edit"), false) { close(); editing = c }
                            MenuItem(tx("Back up"), false) { close(); onBackup(c) }
                            if (!c.builtIn) DropdownMenuItem(
                                text = { Text(tx("Delete"), color = RED) }, onClick = { close(); deleting = c }
                            )
                        }
                    }
                }
                CalendarRow(
                    tx("Holidays"), RED, if (state.country == "AUTO") tx("Automatic") else Holidays.countryName(state.country),
                    state.showHolidays, onToggle = { haptics.toggle(!state.showHolidays); vm.setShowHolidays(!state.showHolidays) }
                )
            }
            Spacer(Modifier.height(12.dp))
            Card(onClick = { editing = CalendarInfo(java.util.UUID.randomUUID().toString(), color = nextCalendarColor(state)) }) {
                Text(
                    tx("New calendar"), color = cs.primary, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
                )
            }
            GroupLabel(tx("Backup"))
            CardGroup {
                SettingRow(tx("Back up everything"), tx("Save tasks, history and settings"), onClick = onBackupAll) { Value("") }
                SettingRow(tx("Restore from a file"), tx("Adds the calendars and items from a backup"), onClick = onRestore) { Value("") }
            }
            Text(
                tx("Hidden calendars don't count toward your score. Their reminders still arrive."), fontSize = 13.sp, lineHeight = 18.sp,
                color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
            )
        }
    }
    editing?.let { c ->
        CalendarEditDialog(c, isNew = state.calendars.none { it.id == c.id }, onDismiss = { editing = null }) { vm.saveCalendar(it); editing = null }
    }
    deleting?.let { c ->
        val n = counts[c.id] ?: 0
        if (n == 0) CDialog(
            title = tx("Delete calendar?"), text = "“${calendarName(c)}”", confirm = tx("Delete"), destructive = true,
            onConfirm = { deleting = null; onDelete(c, true) }, onDismiss = { deleting = null }
        ) else CDialog(
            title = tx("Delete calendar?"), text = "“${calendarName(c)}” · ${tx("Items")}: $n\n${tx("Keep the items in Personal, or delete them too?")}",
            confirm = tx("Delete all"), destructive = true, dismiss = tx("Keep items"),
            onConfirm = { deleting = null; onDelete(c, false) },
            onDismissButton = { deleting = null; onDelete(c, true) }, onDismiss = { deleting = null }
        )
    }
}

private fun nextCalendarColor(state: AppState): Int {
    val used = state.calendars.mapNotNull { it.color }.toSet()
    return (TASK_COLORS.dropLast(1).reversed().firstOrNull { it.toArgb() !in used } ?: TASK_COLORS.first()).toArgb()
}

@Composable
private fun CalendarRow(
    name: String, color: Color, sub: String, on: Boolean, onToggle: () -> Unit,
    menu: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().springClick(RectangleShape, 0.99f, onClick = onToggle).heightIn(min = 60.dp)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SCheck(on, color)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (on) cs.onSurface else cs.onSurfaceVariant)
            Text(sub, fontSize = 13.sp, color = cs.onSurfaceVariant)
        }
        if (menu != null) Box {
            SIconButton(onClick = { open = true }) { MoreIcon(cs.onSurfaceVariant) }
            SMenu(open, { open = false }) { menu { open = false } }
        }
    }
}

@Composable
private fun CalendarEditDialog(c: CalendarInfo, isNew: Boolean, onDismiss: () -> Unit, onSave: (CalendarInfo) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val shownName = if (isNew) "" else calendarName(c)
    var name by remember { mutableStateOf(shownName) }
    var color by remember { mutableStateOf(c.color) }
    var custom by remember { mutableStateOf(false) }
    val presets = TASK_COLORS.map { it.toArgb() }
    PopDialog(onDismiss) { closeThen ->
        DialogTitle(if (isNew) tx("New calendar") else tx("Edit calendar"))
        Spacer(Modifier.height(18.dp))
        BasicTextField(
            value = name, onValueChange = { name = it.take(40) }, singleLine = true,
            textStyle = TextStyle(color = cs.onSurface, fontSize = 17.sp), cursorBrush = SolidColor(cs.primary),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RShape(24.dp)).background(cs.onSurface.copy(alpha = 0.06f))
                .padding(horizontal = 18.dp, vertical = 14.dp),
            decorationBox = { inner ->
                Box {
                    if (name.isEmpty()) Text(tx("Calendar name"), fontSize = 17.sp, color = cs.onSurfaceVariant)
                    inner()
                }
            }
        )
        Spacer(Modifier.height(16.dp))
        (listOf<Color?>(null) + TASK_COLORS).chunked(5).forEachIndexed { i, row ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { x -> ColorDot(x, if (x == null) color == null else color == x.toArgb()) { color = x?.toArgb() } }
                if (i == 1) CustomColorDot(color, color != null && color !in presets) { custom = true }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DialogButton(tx("Cancel"), cs.onSurface.copy(alpha = 0.06f), cs.onSurface, Modifier.weight(1f)) { closeThen(onDismiss) }
            val ready = name.isNotBlank()
            DialogButton(
                if (isNew) tx("Add") else tx("Save"), cs.primary.copy(alpha = if (ready) 1f else 0.35f), cs.onPrimary, Modifier.weight(1f)
            ) {
                if (ready) closeThen {
                    val kept = if (name.trim() == shownName) c.name else name.trim()
                    onSave(c.copy(name = kept, color = color))
                }
            }
        }
        if (custom) ColorPickerDialog(color?.let { Color(it) }, { custom = false }) { color = it; custom = false }
    }
}

// ═══════════════ PickerScreens ═══════════════

@Composable
fun Modifier.groupItem(index: Int, count: Int): Modifier {
    val top = if (index == 0) 20.dp else 0.dp
    val bottom = if (index == count - 1) 20.dp else 0.dp
    val line = MaterialTheme.colorScheme.outline
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    return this.clip(shape).glassBox(RoundedCornerShape(20.dp), cardColor(), openTop = index > 0, openBottom = index < count - 1).drawWithContent {
        drawContent()
        if (index > 0) {
            val x = 16.dp.toPx()
            drawLine(line, Offset(x, 0f), Offset(size.width - x, 0f), 0.6.dp.toPx().coerceAtLeast(1f))
        }
    }
}

@Composable
fun PickRow(
    title: String, sub: String?, selected: Boolean, onClick: () -> Unit,
    modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}
) {
    val cs = MaterialTheme.colorScheme
    val fg by animateColorAsState(if (selected) cs.primary else cs.onSurface, label = "pickFg")
    Row(
        modifier.fillMaxWidth().springClick(RectangleShape, 1f, onClick = onClick).menuPick(selected)
            .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontSize = 16.sp, color = fg, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal)
            if (sub != null) Text(sub, fontSize = 13.sp, color = cs.onSurfaceVariant)
        }
        trailing()
        AnimatedVisibility(
            visible = selected,
            enter = scaleIn(spring(dampingRatio = 0.6f, stiffness = 600f)) + fadeIn(),
            exit = scaleOut() + fadeOut()
        ) { Icon(Icons.Default.Check, null, tint = cs.primary, modifier = Modifier.padding(start = 8.dp).size(20.dp)) }
    }
}

// ───────────── language ─────────────

@Composable
fun LanguageList(state: AppState, vm: TrackerViewModel, modifier: Modifier = Modifier, onPicked: () -> Unit = {}) {
    val deviceCode = if (Lang.deviceLocale.language in Lang.codes) Lang.deviceLocale.language else "en"
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        item(key = "device") {
            PickRow(
                tx("Device language"), Lang.nativeName(deviceCode), state.language.isEmpty(),
                onClick = { vm.setLanguage(""); onPicked() }, modifier = Modifier.groupItem(0, 1)
            )
        }
        item(key = "label") { GroupLabel(tx("Built in · works offline")) }
        itemsIndexed(Lang.all, key = { _, it -> it.first }) { i, (code, name) ->
            PickRow(
                name, null, state.language == code, onClick = { vm.setLanguage(code); onPicked() },
                modifier = Modifier.groupItem(i, Lang.all.size)
            )
        }
        item(key = "end") { Spacer(Modifier.height(bottomSpace(24.dp))) }
    }
}

@Composable
fun LanguageScreen(state: AppState, vm: TrackerViewModel, onClose: () -> Unit, modifier: Modifier = Modifier) {
    LargeTitleScaffold(tx("Language"), modifier, subtitle = tx("Pick the language of the app"), onBack = onClose) {
        LanguageList(state, vm, Modifier.weight(1f).fillMaxWidth(), onPicked = onClose)
    }
}

// ───────────── holidays ─────────────

@Composable
fun HolidaysList(state: AppState, vm: TrackerViewModel, modifier: Modifier = Modifier, onPicked: () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    val lang = LocalLang.current
    var query by remember { mutableStateOf("") }
    val all = remember(lang) { Holidays.allCountries() }
    val deviceCode = Lang.deviceLocale.country.uppercase()
    val q = query.trim().lowercase()
    val shown = remember(all, q) {
        all.filter { q.isEmpty() || it.second.lowercase().contains(q) || it.first.lowercase() == q }
    }

    LazyColumn(modifier.imePadding(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        item(key = "search") {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp).height(44.dp).clip(RShape(22.dp))
                    .background(cs.onSurface.copy(alpha = 0.06f), RShape(22.dp)).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Search, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                BasicTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp),
                    cursorBrush = SolidColor(cs.primary),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        Box {
                            if (query.isEmpty()) Text(tx("Search countries"), fontSize = 16.sp, color = cs.onSurfaceVariant)
                            inner()
                        }
                    }
                )
                if (query.isNotEmpty()) {
                    SIconButton(onClick = { query = "" }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, "Clear", tint = cs.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        item(key = "auto") {
            val sub = tx("Follows your phone") + if (deviceCode.isEmpty()) "" else " · " + Holidays.countryName(deviceCode)
            PickRow(
                tx("Automatic"), sub, state.country == "AUTO", onClick = { vm.setCountry("AUTO"); onPicked() },
                modifier = Modifier.groupItem(0, 1)
            )
        }
        item(key = "labelAll") { GroupLabel("${tx("All countries")} · ${shown.size}") }
        itemsIndexed(shown, key = { _, it -> it.first }) { i, (code, name) ->
            PickRow(
                name, null, state.country == code, onClick = { vm.setCountry(code); onPicked() },
                modifier = Modifier.groupItem(i, shown.size)
            )
        }
        item(key = "end") { Spacer(Modifier.height(bottomSpace(24.dp))) }
    }
}

@Composable
fun HolidaysScreen(state: AppState, vm: TrackerViewModel, onClose: () -> Unit, modifier: Modifier = Modifier) {
    LargeTitleScaffold(tx("Holidays"), modifier, subtitle = tx("Names are in the language of the country"), onBack = onClose) {
        HolidaysList(state, vm, Modifier.weight(1f).fillMaxWidth(), onPicked = onClose)
    }
}

// ═══════════════ WidgetConfigActivity ═══════════════

class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }

        val cls = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider?.className ?: ""
        val kind = when {
            cls.endsWith("TasksClockWidget") -> 1
            cls.endsWith("CalendarWidget") -> 2
            cls.endsWith("InsightsWidget") -> 3
            else -> 0
        }
        val tasks = Store.get(this).tasks.filter { it.repeating && it.isTask }
        val lang = Lang.resolve(Store.get(this).language)
        val ctx = this
        enableEdgeToEdge()
        setContent {
            CompositionLocalProvider(LocalLang provides lang, LocalLayoutDirection provides LayoutDirection.Ltr) {
                TrackerTheme(dark = isSystemInDarkTheme(), oled = false, springy = true, accent = Store.get(ctx).accent) {
                    val cs = MaterialTheme.colorScheme
                    Surface(Modifier.fillMaxSize(), color = cs.background, contentColor = cs.onBackground) {
                        var look by remember { mutableStateOf(WidgetPrefs.look(ctx, id)) }
                        Column(Modifier.fillMaxSize().systemBarsPadding()) {
                            WidgetPreviewPanel(kind, look)
                            Column(
                                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
                            ) {
                                SectionLabel(tx("Appearance"))
                                CardGroup {
                                SettingRow(tx("Widget background"), tx("Light, dark, black or see-through")) {
                                    MenuButton(tx(WidgetStyle.names[look.bg])) { close ->
                                        WidgetStyle.names.forEachIndexed { i, n ->
                                            DropdownMenuItem(text = { Text(tx(n)) }, onClick = { look = look.copy(bg = i); close() })
                                        }
                                    }
                                }
                                if (look.bg >= WidgetStyle.TRANSPARENT) {
                                    val names = listOf(tx("System"), tx("Light"), tx("Dark"))
                                    SettingRow(tx("Widget text color"), tx("For the see-through background")) {
                                        MenuButton(names[look.textMode.coerceIn(0, 2)]) { close ->
                                            names.forEachIndexed { i, n ->
                                                DropdownMenuItem(text = { Text(n) }, onClick = { look = look.copy(textMode = i); close() })
                                            }
                                        }
                                    }
                                }
                                SliderRow(
                                    tx("Font size"), "%.1f×".format(look.fontScale), look.fontScale, 0.6f, 2.0f, 0.1f
                                ) { look = look.copy(fontScale = (it * 10f).roundToInt() / 10f) }
                                if (kind != 3) {
                                    SliderRow(
                                        tx("Icon size"), "%.1f×".format(look.iconScale), look.iconScale, 0.6f, 1.6f, 0.1f
                                    ) { look = look.copy(iconScale = (it * 10f).roundToInt() / 10f) }
                                }
                                if (kind == 1) {
                                    SliderRow(
                                        tx("Clock size"), "${look.clockSize}", look.clockSize.toFloat(), 40f, 120f, 5f
                                    ) { look = look.copy(clockSize = it.roundToInt()) }
                                }
                                if (kind == 3) {
                                    SettingRow(tx("Weeks shown"), tx("How far back the squares go")) {
                                        MenuButton("${look.weeks} ${tx("weeks")}") { close ->
                                            listOf(4, 8, 12, 16, 20, 26).forEach { v ->
                                                DropdownMenuItem(text = { Text("$v ${tx("weeks")}") }, onClick = { look = look.copy(weeks = v); close() })
                                            }
                                        }
                                    }
                                    val shown = if (look.source == "overview") tx("Overview") else tasks.find { it.id == look.source }?.title ?: tx("Overview")
                                    SettingRow(tx("Show"), tx("All tasks or one repeating task")) {
                                        MenuButton(shown) { close ->
                                            DropdownMenuItem(text = { Text(tx("Overview")) }, onClick = { look = look.copy(source = "overview"); close() })
                                            tasks.forEach { t ->
                                                DropdownMenuItem(text = { Text(t.title) }, onClick = { look = look.copy(source = t.id); close() })
                                            }
                                        }
                                    }
                                }
                                }
                                Spacer(Modifier.height(16.dp))
                            }
                            SButton(
                                onClick = {
                                    WidgetPrefs.save(ctx, id, look)
                                    TasksWidget.refresh(ctx)
                                    setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                                    finish()
                                },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).height(52.dp)
                            ) { Text(tx("Save widget"), fontSize = 16.sp) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SliderRow(
    title: String, valueText: String, value: Float, from: Float, to: Float, step: Float, onChange: (Float) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 14.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), fontSize = 16.sp)
            Text(valueText, color = cs.onSurfaceVariant, fontSize = 14.sp, style = TextStyle(fontFeatureSettings = "tnum"))
        }
        SSlider(value, onChange, from, to, step = step)
    }
}

@Suppress("UnusedBoxWithConstraintsScope")
@Composable
private fun WidgetPreviewPanel(kind: Int, look: WidgetLook) {
    val shape = RShape(24.dp)
    val w = if (kind == 2) 240 else 320
    val h = when (kind) { 2 -> 240; 3 -> 140; else -> 180 }
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(16.dp).clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFF4C6EF5), Color(0xFFB197FC), Color(0xFFFFA8A8))))
    ) {
        val maxW = maxWidth - 36.dp
        val maxH = if (kind == 2) 330.dp else 260.dp
        val scale = minOf(maxW.value / w, maxH.value / h)
        Box(Modifier.fillMaxWidth().height((h * scale).dp + 36.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.align(Alignment.TopStart).padding(start = 24.dp, top = 18.dp).size(80.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.35f)))
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 14.dp).size(110.dp).clip(CircleShape).background(Color(0xFFFFD43B).copy(alpha = 0.55f)))
            Box(Modifier.size((w * scale).dp, (h * scale).dp), contentAlignment = Alignment.Center) {
                Box(Modifier.requiredSize(w.dp, h.dp).graphicsLayer { scaleX = scale; scaleY = scale }) {
                    if (kind <= 1) TasksPreview(kind == 1, look, w, h) else BitmapPreview(kind, look, w, h)
                }
            }
        }
    }
}

@Composable
private fun TasksPreview(clock: Boolean, look: WidgetLook, w: Int, h: Int) {
    val ctx = LocalContext.current
    val p = WidgetStyle.palette(ctx, look)
    val accent = Color(WidgetStyle.accent(ctx, p))
    val fs = look.fontScale
    val ring = (22 * look.iconScale).dp
    val rows = listOf(
        Triple(tx("Morning run"), 0xFFFF6B6B.toInt(), true),
        Triple(tx("Read 20 pages"), accent.toArgb(), true),
        Triple(tx("Plan tomorrow"), p.ring, false)
    )
    val radius = WidgetBitmaps.cornerDp(ctx).dp
    Column(
        Modifier.size(w.dp, h.dp).clip(RoundedCornerShape(radius)).background(Color(p.bgColor))
            .padding(start = 18.dp, end = 16.dp, top = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (clock) Text("12:40", color = Color(p.text), fontWeight = FontWeight.Medium, fontSize = (look.clockSize * 0.7f).sp)
                else Text(tx("Today"), color = accent, fontWeight = FontWeight.Medium, fontSize = (13 * fs).sp)
                Text(
                    LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault()))
                        .replaceFirstChar { it.titlecase(Locale.getDefault()) },
                    color = Color(if (clock) p.secondary else p.text), fontWeight = FontWeight.Bold,
                    fontSize = ((if (clock) 14 else 19) * fs).sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            val ringBmp = remember(look, p.bgColor) {
                WidgetBitmaps.progressRing(ctx, p, accent.toArgb(), 2, 3, 44f * look.iconScale.coerceIn(0.7f, 1.4f), fs).asImageBitmap()
            }
            Image(ringBmp, null, Modifier.padding(start = 10.dp).size((44f * look.iconScale.coerceIn(0.7f, 1.4f)).dp))
        }
        Spacer(Modifier.height(4.dp))
        rows.forEach { (title, c, done) ->
            Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(ring).clip(CircleShape).then(if (done) Modifier.background(Color(c)) else Modifier.border(1.8.dp, Color(c), CircleShape)),
                    contentAlignment = Alignment.Center
                ) { if (done) Text("✓", color = onColor(Color(c)), fontSize = (12 * look.iconScale).sp, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.width(12.dp))
                Text(
                    title, color = Color(if (done) p.secondary else p.text), fontSize = (16 * fs).sp, maxLines = 1,
                    textDecoration = if (done) TextDecoration.LineThrough else null
                )
            }
        }
    }
}

@Composable
private fun BitmapPreview(kind: Int, look: WidgetLook, w: Int, h: Int) {
    val ctx = LocalContext.current
    val bmp = remember(kind, look) {
        if (kind == 2) WidgetBitmaps.calendar(ctx, look, w, h) else WidgetBitmaps.heatmap(ctx, look, w, h)
    }
    Image(bmp.asImageBitmap(), null, Modifier.size(w.dp, h.dp), contentScale = ContentScale.FillBounds)
}
