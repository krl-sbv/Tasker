package com.kirillshybaiev.dailytracker

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle as JTextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// ═══════════════ CalendarScreen ═══════════════

@Composable
fun dayTitle(d: LocalDate, today: LocalDate): String = when (d) {
    today -> tx("Today")
    today.plusDays(1) -> tx("Tomorrow")
    today.minusDays(1) -> tx("Yesterday")
    else -> "${d.dayOfWeek.getDisplayName(JTextStyle.SHORT, Locale.getDefault())}, " +
        "${d.dayOfMonth} ${d.month.getDisplayName(JTextStyle.FULL, Locale.getDefault())}"
}

const val MONTH_PAGES = 2400

@Suppress("UnusedBoxWithConstraintsScope")
@Composable
fun CalendarPage(
    state: AppState, onClose: () -> Unit, onOpen: (Task) -> Unit,
    onToggle: (Task, LocalDate) -> Unit, onMenu: () -> Unit, onSelect: (LocalDate) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val springy = LocalSpringy.current
    val today = rememberToday()
    val active by rememberUpdatedState(LocalScreenActive.current)
    val base = remember { YearMonth.from(today) }
    val pager = rememberPagerState(initialPage = MONTH_PAGES / 2) { MONTH_PAGES }
    val month by remember { derivedStateOf { base.plusMonths((pager.currentPage - MONTH_PAGES / 2).toLong()) } }
    var selected by remember { mutableStateOf(today) }
    val scope = rememberCoroutineScope()
    var jumping by remember { mutableStateOf(false) }
    fun showMonth(m: YearMonth) {
        val page = MONTH_PAGES / 2 + ChronoUnit.MONTHS.between(base, m).toInt()
        scope.launch {
            jumping = true
            try { pager.animateScrollToPage(page, animationSpec = if (springy) fluid(0.5f) else tween(250)) } finally { jumping = false }
        }
    }
    LaunchedEffect(today) { if (month != YearMonth.from(today)) showMonth(YearMonth.from(today)); selected = today }
    val haptics = rememberHaptics()
    LaunchedEffect(selected) { onSelect(selected) }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.drop(1).collect { if (active && !jumping) haptics.step() } }
    val holidays = remember(selected.year, state.showHolidays, state.country) {
        if (state.showHolidays) Holidays.forYear(state.holidayCountry(), selected.year) else emptyMap<LocalDate, String>()
    }

    val slideSpec: FiniteAnimationSpec<IntOffset> =
        if (springy) fluidOffset(0.42f, 0.1f) else snap()
    val fadeSpec: FiniteAnimationSpec<Float> = if (springy) fluid(0.28f) else tween(120)
    val sizeSpec: FiniteAnimationSpec<IntSize> =
        if (springy) fluidSize(0.42f, 0.1f) else snap()
    val monthTransition: AnimatedContentTransitionScope<YearMonth>.() -> ContentTransform = {
        val dir = if (targetState > initialState) 1 else -1
        (slideInHorizontally(slideSpec) { it * dir } + fadeIn(fadeSpec)) togetherWith
            (slideOutHorizontally(slideSpec) { -it * dir } + fadeOut(fadeSpec)) using SizeTransform(clip = true) { _, _ -> sizeSpec }
    }

    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.getTop(density)
    val dayDrag = remember { Animatable(0f) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val totalPx = constraints.maxHeight.toFloat()
        var gridPx by remember { mutableIntStateOf(0) }
        val keepPx = statusTop + with(density) { 64.dp.toPx() }
        fun maxExtraNow() = (gridPx - keepPx).coerceAtLeast(0f)
        val extra = remember { Animatable(0f) }
        val dragPanel = Modifier.pointerInput(Unit) {
            var last = 0f
            detectVerticalDragGestures(
                onDragStart = { last = 0f; haptics.tick() },
                onVerticalDrag = { change, dy ->
                    change.consume()
                    last = dy
                    scope.launch { extra.snapTo((extra.value - dy).coerceIn(0f, maxExtraNow())) }
                },
                onDragEnd = {
                    scope.launch {
                        val maxExtra = maxExtraNow()
                        val target = when { last < -1f -> maxExtra; last > 1f -> 0f; extra.value > maxExtra / 2f -> maxExtra; else -> 0f }
                        extra.animateTo(target, fluid(0.42f, 0.12f))
                    }
                },
                onDragCancel = { scope.launch { extra.animateTo(0f, fluid(0.42f, 0.12f)) } }
            )
        }
        val backdrop = rememberBackdrop()
        Column(Modifier.align(Alignment.TopCenter).backdropSource(backdrop).onSizeChanged { gridPx = it.height }.statusBarsPadding().padding(horizontal = 14.dp).padding(top = 8.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SIconButton(onClick = onMenu) { MenuIcon() }
                Row(
                    Modifier.weight(1f).springClick(RShape(12.dp), 0.97f) {
                        val d0 = if (YearMonth.from(selected) == month) selected else month.atDay(1)
                        askDate(d0) { pick -> selected = pick; showMonth(YearMonth.from(pick)) }
                    }.padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AnimatedContent(targetState = month, transitionSpec = monthTransition, label = "title") { m ->
                        val name = m.month.getDisplayName(JTextStyle.FULL_STANDALONE, Locale.getDefault())
                            .replaceFirstChar { it.titlecase(Locale.getDefault()) }
                        Text(name + if (m.year != today.year) " ${m.year}" else "", fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("▾", color = cs.onSurfaceVariant)
                }
                SIconButton(onClick = { showMonth(YearMonth.from(today)); selected = today }) { TodayIcon(today.dayOfMonth, cs.onBackground) }
                SIconButton(onClick = onClose) { CloseIcon(cs.onBackground) }
            }
            Row(Modifier.fillMaxWidth()) {
                val order = DayOfWeek.values().let { v -> v.drop(state.weekStartDay - 1) + v.take(state.weekStartDay - 1) }
                order.forEach { d ->
                    Text(
                        d.getDisplayName(JTextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f),
                        textAlign = TextAlign.Center, color = cs.onSurfaceVariant, fontSize = 12.sp
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            HorizontalPager(
                state = pager, beyondViewportPageCount = 1, key = { it },
                modifier = Modifier.fillMaxWidth().clipToBounds().layout { measurable, constraints ->
                    val pl = measurable.measure(constraints)
                    val f = pager.currentPageOffsetFraction
                    val here = monthRows(base.plusMonths((pager.currentPage - MONTH_PAGES / 2).toLong()), state.weekStartDay)
                    val next = monthRows(base.plusMonths((pager.currentPage - MONTH_PAGES / 2 + if (f >= 0f) 1 else -1).toLong()), state.weekStartDay)
                    val rows = here + (next - here) * abs(f)
                    val h = (pl.height * rows / 6f).roundToInt()
                    layout(pl.width, h) { pl.place(0, 0) }
                }
            ) { page ->
                MonthGrid(state, base.plusMonths((page - MONTH_PAGES / 2).toLong()), today, selected) { selected = it }
            }
            Spacer(Modifier.height(8.dp))
        }

        val panelShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().layout { measurable, constraints ->
                val g = gridPx
                val collapsed = if (g == 0) totalPx * 0.55f else (totalPx - g).coerceAtLeast(0f)
                val h = (collapsed + extra.value.coerceIn(0f, maxExtraNow())).coerceAtMost(totalPx).roundToInt()
                val pl = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(constraints.maxWidth, h))
                layout(constraints.maxWidth, h) { pl.place(0, 0) }
            }
                .then(if (isDarkUi()) Modifier else Modifier.softShadow(panelShape, 18.dp))
                .glass(panelShape, cs.background, backdrop, panel = true, overhang = 2.dp, airy = true, edge = GlassEdge.TOP, shift = { extra.value; Offset.Zero })
                .then(if (LocalGlass.current.on) Modifier else Modifier.fadingEdge(top = true, radius = 28.dp))
        ) {
            Column(Modifier.fillMaxSize()) {
                Box(
                    Modifier.fillMaxWidth().then(dragPanel).springClick(RShape(12.dp), 1f) {
                        scope.launch { val maxExtra = maxExtraNow(); extra.animateTo(if (extra.value > maxExtra / 2f) 0f else maxExtra, fluid(0.42f, 0.12f)) }
                    }.padding(top = 10.dp, bottom = 2.dp),
                    contentAlignment = Alignment.Center
                ) { Box(Modifier.size(36.dp, 4.dp).clip(RShape(2.dp)).background(cs.onSurfaceVariant.copy(alpha = 0.35f))) }
                val swipeDay = Modifier.pointerInput(Unit) {
                    var total = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = {
                            val step = when { total < -64.dp.toPx() -> 1; total > 64.dp.toPx() -> -1; else -> 0 }
                            if (step != 0) {
                                haptics.step()
                                val nd = selected.plusDays(step.toLong())
                                selected = nd
                                if (YearMonth.from(nd) != month) showMonth(YearMonth.from(nd))
                            }
                            scope.launch { dayDrag.animateTo(0f, fluid(0.36f)) }
                        },
                        onDragCancel = { scope.launch { dayDrag.animateTo(0f, fluid(0.36f)) } },
                        onHorizontalDrag = { change, dx ->
                            change.consume()
                            total += dx
                            scope.launch { dayDrag.snapTo(total * 0.35f) }
                        }
                    )
                }
                Column(Modifier.weight(1f).fillMaxWidth().then(swipeDay).graphicsLayer {
                    translationX = dayDrag.value
                    alpha = 1f - (abs(dayDrag.value) / size.width.coerceAtLeast(1f)) * 1.2f
                }) {
                    Row(
                        Modifier.then(dragPanel).padding(start = 24.dp, end = 18.dp, top = 12.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            SwapText(dayTitle(selected, today), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            val holiday = holidays[selected]
                            SwapText(holiday ?: "", fontSize = 13.sp, color = cs.onSurfaceVariant)
                        }
                    }
                    AnimatedContent(
                        targetState = selected, label = "dayList", modifier = Modifier.weight(1f).fillMaxWidth(),
                        transitionSpec = {
                            val dir = if (targetState > initialState) 1 else -1
                            if (springy) {
                                (slideInHorizontally(fluidOffset(0.4f)) { it * dir / 4 } + fadeIn(fluid(0.26f))) togetherWith
                                    (slideOutHorizontally(fluidOffset(0.4f)) { -it * dir / 4 } + fadeOut(fluid(0.16f)))
                            } else fadeIn(tween(120)) togetherWith fadeOut(tween(120))
                        }
                    ) { d ->
                        DayList(state, d, today, onOpen, onToggle, Modifier.fillMaxSize().rubberBand(), holidays[d])
                    }
                }
            }
        }
    }
}

@Composable
fun DayList(
    state: AppState, date: LocalDate, today: LocalDate, onOpen: (Task) -> Unit,
    onToggle: (Task, LocalDate) -> Unit, modifier: Modifier, holiday: String? = null
) {
    val cs = MaterialTheme.colorScheme
    val springy = LocalSpringy.current
    val tasks = state.tasksOn(date, includeSkipped = true)
    val events = state.eventsOn(date)
    val deadlines = state.deadlinesOn(date)
    CompositionLocalProvider(LocalCardColor provides cs.surface) {
    LazyColumn(modifier, contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = bottomSpace(90.dp))) {
        if (holiday != null) {
            item(key = "holiday") {
                val shape = RShape(16.dp)
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(8.dp).clip(RShape(3.dp)).background(cs.onSurfaceVariant.copy(alpha = 0.55f)))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(holiday, fontWeight = FontWeight.SemiBold)
                        Text(tx("Public holiday"), fontSize = 12.sp, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
        itemsIndexed(events, key = { _, it -> "ev_" + it.first.id }) { i, (t, s) ->
            SwipeRow(t, s, if (springy) Modifier.animateItem() else Modifier) { EventRow(t, s, date, onOpen = { onOpen(t) }, order = i + 1) }
        }
        if (tasks.isEmpty() && events.isEmpty() && deadlines.isEmpty()) {
            item(key = "empty") {
                Box(Modifier.fillMaxWidth().padding(vertical = 26.dp), contentAlignment = Alignment.Center) {
                    Text(tx("Nothing on this day"), color = cs.onSurfaceVariant)
                }
            }
        }
        itemsIndexed(tasks, key = { _, it -> it.id }) { i, t ->
            SwipeRow(t, date, if (springy) Modifier.animateItem() else Modifier) {
                TaskRow(
                    t, state.isDone(t, date), springy,
                    onToggle = { onToggle(t, date) }, onOpen = { onOpen(t) },
                    skipped = state.isSkipped(t, date),
                    toggleEnabled = !date.isAfter(today), order = events.size + i + 1
                )
            }
        }
        itemsIndexed(deadlines, key = { _, it -> "dl_" + it.id }) { i, t ->
            SwipeRow(t, t.date, if (springy) Modifier.animateItem() else Modifier) { DeadlineRow(t, onOpen = { onOpen(t) }, order = events.size + tasks.size + i + 1) }
        }
    }
    }
}

fun monthRows(m: YearMonth, weekStart: Int): Int {
    val offset = (m.atDay(1).dayOfWeek.value - weekStart + 7) % 7
    return (offset + m.lengthOfMonth() + 6) / 7
}

@Composable
fun MonthGrid(
    state: AppState, m: YearMonth, today: LocalDate, selected: LocalDate, min: LocalDate? = null, onSelect: (LocalDate) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val look = glassLook()
    val springy = LocalSpringy.current
    val haptics = rememberHaptics()
    val holidays = remember(m.year, state.showHolidays, state.country) {
        if (state.showHolidays) Holidays.forYear(state.holidayCountry(), m.year) else emptyMap<LocalDate, String>()
    }
    val offset = (m.atDay(1).dayOfWeek.value - state.weekStartDay + 7) % 7
    val len = m.lengthOfMonth()
    val measurer = rememberTextMeasurer(cacheSize = 80)
    val normal = TextStyle(fontSize = 15.sp, fontFeatureSettings = "tnum")
    val bold = normal.copy(fontWeight = FontWeight.SemiBold)
    val selIndex = if (YearMonth.from(selected) == m) offset + selected.dayOfMonth - 1 else -1
    val col = remember { Animatable(if (selIndex >= 0) (selIndex % 7).toFloat() else 0f) }
    val row = remember { Animatable(if (selIndex >= 0) (selIndex / 7).toFloat() else 0f) }
    val show = remember { Animatable(if (selIndex >= 0) 1f else 0f) }
    LaunchedEffect(selIndex) {
        if (selIndex < 0) { show.animateTo(0f, if (springy) fluid(0.2f) else snap()); return@LaunchedEffect }
        val c = (selIndex % 7).toFloat()
        val r = (selIndex / 7).toFloat()
        if (show.value < 0.05f || !springy) {
            col.snapTo(c); row.snapTo(r)
            show.snapTo(0f)
            show.animateTo(1f, if (springy) fluid(0.36f, 0.3f) else snap())
        } else {
            launch { col.animateTo(c, fluid(0.34f, 0.12f)) }
            launch { row.animateTo(r, fluid(0.34f, 0.12f)) }
        }
    }
    val pick by rememberUpdatedState(onSelect)
    Canvas(
        Modifier.fillMaxWidth().aspectRatio(7f * 1.15f / 6f).pointerInput(m, offset) {
            detectTapGestures { pos ->
                val cw = size.width / 7f
                val ch = size.height / 6f
                val day = (pos.y / ch).toInt() * 7 + (pos.x / cw).toInt() - offset + 1
                if (day in 1..len && (min == null || !m.atDay(day).isBefore(min))) { haptics.tick(); pick(m.atDay(day)) }
            }
        }
    ) {
        val cw = size.width / 7f
        val ch = size.height / 6f
        val radius = minOf(20.dp.toPx(), cw / 2f, ch / 2f)
        val q = show.value
        if (q > 0.01f) {
            val spot = Offset(cw * (col.value + 0.5f), ch * (row.value + 0.5f))
            val rr = radius * (0.55f + 0.45f * q)
            drawHalo(look, cs.primary.copy(alpha = q.coerceIn(0f, 1f)), spot - Offset(rr, rr), Size(rr * 2f, rr * 2f), rr, 9.dp.toPx())
            drawGlassCircle(look, cs.primary.copy(alpha = q.coerceIn(0f, 1f)), rr, spot)
        }
        for (day in 1..len) {
            val idx = offset + day - 1
            val date = m.atDay(day)
            val isSel = idx == selIndex
            val holiday = date in holidays
            val color = when {
                min != null && date.isBefore(min) -> cs.onSurface.copy(alpha = 0.25f)
                isSel && q > 0.5f -> cs.onPrimary
                date == today -> cs.primary
                holiday -> RED
                date.dayOfWeek == DayOfWeek.SUNDAY -> RED.copy(alpha = 0.85f)
                else -> cs.onBackground
            }
            val layout = measurer.measure("$day", if (date == today || isSel || holiday) bold else normal)
            val cx = cw * (idx % 7 + 0.5f)
            val cy = ch * (idx / 7 + 0.5f)
            drawText(layout, color, Offset(cx - layout.size.width / 2f, cy - layout.size.height / 2f))
            if (holiday && !isSel) drawCircle(RED, 2.4.dp.toPx(), Offset(cx, cy + radius - 7.dp.toPx()))
        }
    }
}

@Composable
fun DayCell(
    date: LocalDate, isToday: Boolean, selected: Boolean, holiday: Boolean,
    onClick: () -> Unit, modifier: Modifier
) {
    val cs = MaterialTheme.colorScheme
    val springy = LocalSpringy.current
    val fgTarget = when {
        selected -> cs.onPrimary
        isToday -> cs.primary
        holiday -> RED
        date.dayOfWeek == DayOfWeek.SUNDAY -> RED.copy(alpha = 0.85f)
        else -> cs.onBackground
    }
    val fg by animateColorAsState(fgTarget, if (springy) fluid(0.26f) else tween(120), label = "dayFg")
    val sel by animateFloatAsState(if (selected) 1f else 0f, if (springy) fluid(0.42f, 0.22f) else tween(120), label = "daySel")
    Box(modifier.aspectRatio(1.15f), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(40.dp)
                .springClick(CircleShape, 0.88f, onClick = onClick)
                .drawBehind {
                    if (sel > 0.001f) drawCircle(cs.primary.copy(alpha = sel.coerceIn(0f, 1f)), size.minDimension / 2f * (0.55f + 0.45f * sel))
                    val dotA = (1f - sel).coerceIn(0f, 1f)
                    if (holiday && dotA > 0.01f) {
                        drawCircle(RED.copy(alpha = dotA), 2.4.dp.toPx(), Offset(size.width / 2f, size.height - 7.dp.toPx()))
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                "${date.dayOfMonth}", fontSize = 15.sp, color = fg,
                fontWeight = if (isToday || selected || holiday) FontWeight.SemiBold else FontWeight.Normal
            )
        }
    }
}
