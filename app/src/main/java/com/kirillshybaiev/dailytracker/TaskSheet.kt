package com.kirillshybaiev.dailytracker

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle as JTextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// ═══════════════ TaskSheet ═══════════════

enum class Mode { ONCE, INTERVAL, WEEKDAYS, MONTHLY, YEARLY }

fun defaultAlerts(kind: Kind, allDay: Boolean): List<Int> = when (kind) {
    Kind.TASK -> if (allDay) emptyList() else listOf(0)
    Kind.EVENT -> if (allDay) emptyList() else listOf(30)
    Kind.BIRTHDAY -> listOf(0)
}

fun fmtLong(d: LocalDate) =
    "${d.dayOfWeek.getDisplayName(JTextStyle.SHORT, Locale.getDefault())}, " +
        "${d.dayOfMonth} ${d.month.getDisplayName(JTextStyle.SHORT, Locale.getDefault())} ${d.year}"

@Composable
fun alertLabel(min: Int, allDay: Boolean): String {
    if (allDay) {
        when (min) {
            0 -> return tx("On the day at 09:00")
            1440 -> return tx("1 day before at 09:00")
            10080 -> return tx("1 week before at 09:00")
        }
    } else {
        when (min) {
            0 -> return tx("At start")
            5 -> return tx("5 minutes before")
            10 -> return tx("10 minutes before")
            15 -> return tx("15 minutes before")
            30 -> return tx("30 minutes before")
            60 -> return tx("1 hour before")
            1440 -> return tx("1 day before")
        }
    }
    return when {
        min % 1440 == 0 -> "${min / 1440} ${tx("days before")}"
        min % 60 == 0 -> "${min / 60} ${tx("hours before")}"
        else -> "$min ${tx("minutes before")}"
    }
}

@Composable
private fun EditRow(
    icon: (@Composable () -> Unit)?, onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.springClick(RectangleShape, 0.99f, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(40.dp), contentAlignment = Alignment.CenterStart) { icon?.invoke() }
        content()
    }
}

@Composable
private fun PickText(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Text(
        text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = TextStyle(fontFeatureSettings = "tnum"),
        modifier = modifier.springClick(RShape(10.dp), 0.95f, onClick = onClick).padding(horizontal = 6.dp, vertical = 10.dp)
    )
}

class SheetMotion(private val scope: kotlinx.coroutines.CoroutineScope, private val springy: Boolean) {
    var open by mutableFloatStateOf(0f)
    var drag by mutableFloatStateOf(0f)
    var height by mutableIntStateOf(0)
    private var job: kotlinx.coroutines.Job? = null
    private var closing = false
    val shown: Float get() = if (height <= 0) 0f else (open * (1f - drag / height)).coerceIn(0f, 1f)

    private suspend fun run(from: Float, to: Float, velocity: Float, seconds: Float, set: (Float) -> Unit) =
        animate(from, to, velocity, if (springy) fluid(seconds) else tween(180)) { v, _ -> set(v); GlassMotion.hold(200L) }

    fun start() {
        job = scope.launch { run(open, 1f, 0f, 0.4f) { open = it } }
    }

    fun dragBy(delta: Float): Float {
        if (closing) return 0f
        job?.cancel()
        open = 1f
        val old = drag
        drag = (drag + delta).coerceAtLeast(0f)
        return drag - old
    }

    fun release(velocity: Float, onDismiss: () -> Unit) {
        if (closing) return
        if (drag > height * 0.32f || velocity > 1500f) onDismiss()
        else job = scope.launch { run(drag, 0f, velocity, 0.32f) { drag = it.coerceAtLeast(0f) } }
    }

    fun close(done: () -> Unit) {
        if (closing) return
        closing = true
        job?.cancel()
        job = scope.launch {
            try {
                run(drag, height.toFloat(), 0f, 0.3f) { drag = it.coerceAtLeast(0f) }
            } finally {
                done()
            }
        }
    }
}

@Composable
private fun InSheet(
    motion: SheetMotion, color: Color, shape: RoundedCornerShape, back: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val dismiss by rememberUpdatedState(onDismiss)
    val block = remember { MutableInteractionSource() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(motion) {
        snapshotFlow { motion.height }.first { it > 0 }
        withFrameNanos { }
        motion.start()
    }
    DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
    PredictiveBackHandler(enabled = back) { progress ->
        try {
            progress.collect { e -> motion.drag = e.progress * motion.height * 0.12f }
            dismiss()
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            motion.release(0f) {}
            throw e
        }
    }
    val conn = remember(motion) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (available.y < 0f && motion.drag > 0f) Offset(0f, motion.dragBy(available.y)) else Offset.Zero

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                if (available.y > 0f && source == NestedScrollSource.UserInput) Offset(0f, motion.dragBy(available.y)) else Offset.Zero

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (motion.drag <= 0f) return Velocity.Zero
                motion.release(available.y) { dismiss() }
                return available
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = motion.shown }.background(Color.Black.copy(alpha = 0.42f))
                .clickable(interactionSource = block, indication = null) { dismiss() }
        )
        Box(Modifier.fillMaxSize().imePadding()) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .onSizeChanged { motion.height = it.height }
                    .graphicsLayer {
                        val t = motion.open.coerceIn(0f, 1f)
                        translationY = (1f - t) * motion.height + motion.drag
                        alpha = if (motion.height > 0) 1f else 0f
                    }
                    .nestedScroll(conn)
                    .draggable(
                        rememberDraggableState { motion.dragBy(it) }, Orientation.Vertical,
                        onDragStopped = { v -> motion.release(v) { dismiss() } }
                    )
            ) {
                val live = glassLive()
                Box(
                    Modifier.matchParentSize().graphicsLayer { }.then(
                        if (live) Modifier.glass(
                            shape, color, panel = true, overhang = 2.dp, edge = GlassEdge.TOP,
                            shift = { motion.open; motion.drag; Offset.Zero }
                        ) else Modifier.clip(shape).background(color)
                    )
                )
                CompositionLocalProvider(LocalContentColor provides cs.onSurface) {
                    Column(
                        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            Modifier.padding(top = 10.dp, bottom = 2.dp).size(36.dp, 4.dp)
                                .clip(RShape(2.dp)).background(cs.onSurfaceVariant.copy(alpha = 0.35f))
                        )
                        content()
                    }
                }
            }
        }
    }
}

@Composable
fun TaskSheet(
    initial: Task, isNew: Boolean, overdue: Boolean, paused: Boolean,
    onDismiss: () -> Unit, onSave: (Task) -> Unit, onDelete: ((Task) -> Unit)?,
    onStats: ((Task) -> Unit)? = null, onSkipToday: ((Task) -> Unit)? = null,
    onPauseUntil: ((Task, LocalDate) -> Unit)? = null, onResume: ((Task) -> Unit)? = null,
    onDismissOverdue: ((Task) -> Unit)? = null,
    onMoveTomorrow: ((Task) -> Unit)? = null, onShiftAll: ((Task) -> Unit)? = null,
    onProgress: (Float) -> Unit = {}, onAutosave: ((Task) -> Unit)? = null
) {
    val ctx = LocalContext.current
    val sheetScope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val springy = LocalSpringy.current
    val motion = remember { SheetMotion(sheetScope, springy) }
    fun closeThen(action: () -> Unit) = motion.close(action)
    val rootView = LocalView.current
    val progress by rememberUpdatedState(onProgress)
    LaunchedEffect(motion) { snapshotFlow { motion.shown }.collect { progress(it) } }
    val startMode = when {
        !initial.repeating -> Mode.ONCE
        initial.weekdays != 0 -> Mode.WEEKDAYS
        initial.unit == 1 -> Mode.MONTHLY
        initial.unit == 2 -> Mode.YEARLY
        else -> Mode.INTERVAL
    }
    val defaultStart = remember { LocalTime.now().withMinute(0).withSecond(0).withNano(0).plusHours(1) }
    var kind by remember { mutableStateOf(initial.kind) }
    var title by remember { mutableStateOf(initial.title) }
    var desc by remember { mutableStateOf(initial.description) }
    var editDesc by remember { mutableStateOf(false) }
    var savedTask by remember { mutableStateOf(initial) }
    val autosaveTo by rememberUpdatedState(onAutosave)
    var mode by remember { mutableStateOf(startMode) }
    var detailsVisible by remember { mutableStateOf(isNew) }
    var intervalText by remember { mutableStateOf(initial.interval.toString()) }
    val interval = intervalText.toIntOrNull()?.coerceIn(1, 365) ?: 1
    var days by remember { mutableStateOf(initial.weekdays.takeIf { it != 0 } ?: 21) }
    var allDay by remember { mutableStateOf(initial.time == null) }
    var date by remember { mutableStateOf(initial.date) }
    var time by remember { mutableStateOf(initial.time ?: defaultStart) }
    var endDate by remember { mutableStateOf(initial.date.plusDays(initial.spanDays.toLong())) }
    var endTime by remember { mutableStateOf(initial.endTime ?: (initial.time ?: defaultStart).plusHours(1)) }
    var color by remember { mutableStateOf(initial.color) }
    var location by remember { mutableStateOf(initial.location) }
    var alerts by remember { mutableStateOf(initial.alerts) }
    var alertsTouched by remember { mutableStateOf(!isNew) }
    var deadline by remember { mutableStateOf(initial.deadline) }
    var calendar by remember { mutableStateOf(initial.calendar) }
    var paint by remember { mutableIntStateOf(-1) }
    val haptics = rememberHaptics()
    val calendars = LocalCalendars.current
    val sheetBackdrop = rememberBackdrop()
    val sheetLive = glassLive()
    var showPicker by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }

    fun startAt() = date.atTime(if (allDay) LocalTime.MIDNIGHT else time)
    fun endAt() = endDate.atTime(if (allDay) LocalTime.MIDNIGHT else endTime)
    fun setStart(nd: LocalDate, nt: LocalTime) {
        val dur = ChronoUnit.MINUTES.between(startAt(), endAt()).coerceAtLeast(0L)
        date = nd
        time = nt
        val ne = nd.atTime(if (allDay) LocalTime.MIDNIGHT else nt).plusMinutes(dur)
        endDate = ne.toLocalDate()
        if (!allDay) endTime = ne.toLocalTime()
        deadline = deadline?.takeIf { it.isAfter(nd) }
    }
    fun setEnd(nd: LocalDate, nt: LocalTime) {
        var ne = nd.atTime(if (allDay) LocalTime.MIDNIGHT else nt)
        if (ne.isBefore(startAt())) ne = if (allDay) startAt() else startAt().plusHours(1)
        endDate = ne.toLocalDate()
        if (!allDay) endTime = ne.toLocalTime()
    }
    fun refreshAlerts() { if (!alertsTouched) alerts = defaultAlerts(kind, allDay) }
    fun applyKind(k: Kind) {
        val was = kind
        kind = k
        when (k) {
            Kind.BIRTHDAY -> { mode = Mode.YEARLY; intervalText = "1"; allDay = true }
            Kind.EVENT -> { if (was == Kind.BIRTHDAY) mode = Mode.ONCE; allDay = false }
            Kind.TASK -> { if (was == Kind.BIRTHDAY) mode = Mode.ONCE }
        }
        if (k != Kind.EVENT) { endDate = date }
        if (k == Kind.BIRTHDAY && calendar == CAL_MAIN) calendar = CAL_BIRTHDAYS
        else if (k != Kind.BIRTHDAY && calendar == CAL_BIRTHDAYS) calendar = CAL_MAIN
        refreshAlerts()
    }
    fun pickDate(d0: LocalDate, min: LocalDate? = null, onPick: (LocalDate) -> Unit) {
        askDate(d0, min, if (sheetLive) sheetBackdrop else null, onPick)
    }
    fun pickTime(t0: LocalTime, onPick: (LocalTime) -> Unit) {
        askTime(t0, if (sheetLive) sheetBackdrop else null, onPick)
    }
    fun build(): Task {
        val event = kind == Kind.EVENT
        val sameSchedule = mode == startMode && date == initial.date && interval == initial.interval &&
            (mode != Mode.WEEKDAYS || days == initial.weekdays)
        return initial.copy(
            title = title.trim(), description = desc.trim(), kind = kind,
            repeating = mode != Mode.ONCE, date = date,
            time = if (allDay) null else time,
            color = color,
            interval = if (mode == Mode.INTERVAL || mode == Mode.MONTHLY || mode == Mode.YEARLY) interval else 1,
            weekdays = if (mode == Mode.WEEKDAYS) days else 0,
            unit = when (mode) { Mode.MONTHLY -> 1; Mode.YEARLY -> 2; else -> 0 },
            shifts = if (sameSchedule) initial.shifts else emptyList(),
            endTime = if (event && !allDay) endTime else null,
            spanDays = if (event) ChronoUnit.DAYS.between(date, endDate).toInt().coerceIn(0, 60) else 0,
            location = if (event) location.trim() else "",
            alerts = alerts.distinct().sorted(),
            deadline = if (kind == Kind.TASK && mode == Mode.ONCE) deadline?.takeIf { it.isAfter(date) } else null,
            calendar = calendar
        )
    }

    val modeNames = mapOf(
        Mode.ONCE to tx("Does not repeat"), Mode.INTERVAL to tx("Every X days"), Mode.WEEKDAYS to tx("Weekdays"),
        Mode.MONTHLY to tx("Every month"), Mode.YEARLY to tx("Every year")
    )
    val repeatText = when (mode) {
        Mode.ONCE -> tx("Does not repeat")
        Mode.INTERVAL -> when (interval) {
            1 -> tx("Every day")
            7 -> tx("Every week")
            else -> "${tx("Every")} $interval ${tx("days")}"
        }
        Mode.MONTHLY -> if (interval == 1) tx("Every month") else "${tx("Every")} $interval ${tx("months")}"
        Mode.YEARLY -> if (interval == 1) tx("Every year") else "${tx("Every")} $interval ${tx("years")}"
        Mode.WEEKDAYS -> when (days) {
            0 -> tx("Pick days")
            127 -> tx("Every day")
            else -> DayOfWeek.values().filter { ((days shr (it.value - 1)) and 1) == 1 }
                .joinToString(", ") { it.getDisplayName(JTextStyle.SHORT, Locale.getDefault()) }
        }
    }
    val fadeSpec: FiniteAnimationSpec<Float> = if (springy) spring(stiffness = 800f) else tween(120)
    val slideSpec: FiniteAnimationSpec<IntOffset> =
        if (springy) fluidOffset(0.42f, 0.1f) else snap()
    val sizeSpec: FiniteAnimationSpec<IntSize> =
        if (springy) fluidSize(0.42f, 0.1f) else snap()
    val rowIn = if (springy) expandVertically(fluidSize(0.36f), expandFrom = Alignment.Top) + fadeIn(fluid(0.32f)) else fadeIn(tween(120))
    val rowOut = if (springy) shrinkVertically(fluidSize(0.32f), shrinkTowards = Alignment.Top) + fadeOut(fluid(0.18f)) else fadeOut(tween(120))
    val chipIn = if (springy) fadeIn(fluid(0.28f)) + scaleIn(fluid(0.34f, 0.2f), initialScale = 0.8f) else fadeIn(tween(120))
    val chipOut = if (springy) fadeOut(fluid(0.18f)) + scaleOut(fluid(0.26f), targetScale = 0.8f) else fadeOut(tween(120))
    val grow = Modifier.animateContentSize(if (springy) fluidSize(0.36f) else tween(150))
    val iconTint = cs.onSurfaceVariant
    fun valid() = title.isNotBlank() && (mode != Mode.WEEKDAYS || days != 0)
    val canSave = valid()
    fun autosave() {
        val save = autosaveTo ?: return
        if (!valid()) return
        val t = build()
        if (t == savedTask) return
        savedTask = t
        save(t)
    }
    fun current(): Task { autosave(); return savedTask }
    fun pickPauseEnd() {
        val tomorrow = LocalDate.now().plusDays(1)
        pickDate(tomorrow, tomorrow) { d -> val t = current(); closeThen { onPauseUntil?.invoke(t, d) } }
    }
    LaunchedEffect(Unit) {
        if (isNew) return@LaunchedEffect
        snapshotFlow { if (valid()) build() else null }.drop(1).collectLatest { delay(AUTOSAVE_MS); autosave() }
    }
    DisposableEffect(Unit) { onDispose { autosave() } }
    val bellIcon: @Composable () -> Unit = { Icon(Icons.Default.Notifications, null, tint = iconTint, modifier = Modifier.size(22.dp)) }
    fun setAllDay(v: Boolean) {
        allDay = v
        if (!v && !endAt().isAfter(startAt())) {
            val ne = startAt().plusHours(1)
            endDate = ne.toLocalDate()
            endTime = ne.toLocalTime()
        }
        refreshAlerts()
    }

    val sheetDark = isDarkUi()
    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val sheetColor = if (sheetDark) cs.surface else cs.background
    CompositionLocalProvider(
        LocalCardColor provides (if (sheetDark) cs.surfaceContainerHigh else cs.surface), LocalAmbient provides null
    ) {
        InSheet(motion, sheetColor, sheetShape, back = !editDesc, onDismiss = { closeThen { autosave(); onDismiss() } }) {
            val dens = LocalDensity.current
            val handlePx = with(dens) { 16.dp.roundToPx() }
            val statusTop = WindowInsets.statusBars.getTop(dens)
            val bottomInset = maxOf(WindowInsets.ime.getBottom(dens), WindowInsets.navigationBars.getBottom(dens))
            val maxH = with(dens) { (rootView.rootView.height - statusTop - handlePx - bottomInset).coerceAtLeast(0).toDp() - 8.dp }
            CompositionLocalProvider(LocalBackdrop provides if (sheetLive) sheetBackdrop else null) {
            AnimatedContent(
                targetState = editDesc, label = "descPane",
                modifier = Modifier.backdropSource(sheetBackdrop),
                transitionSpec = {
                    val dir = if (targetState) 1 else -1
                    if (springy) {
                        (slideInHorizontally(fluidOffset(0.4f)) { it * dir / 3 } + fadeIn(fluid(0.26f))) togetherWith
                            (slideOutHorizontally(fluidOffset(0.4f)) { -it * dir / 3 } + fadeOut(fluid(0.18f))) using
                            SizeTransform(clip = false) { _, _ -> fluidSize(0.42f) }
                    } else fadeIn(tween(120)) togetherWith fadeOut(tween(120))
                }
            ) { editing ->
            if (editing) {
                DescriptionPane(
                    desc, title, onDone = { desc = it; editDesc = false },
                    modifier = Modifier.fillMaxWidth().height(maxH),
                    onChange = { desc = it }
                )
            } else {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = maxH).verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp).padding(bottom = 16.dp)
                        .navigationBarsPadding().imePadding()
                ) {
                    var menuOpen by remember { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (isNew) STextButton(onClick = { closeThen(onDismiss) }) { Text(tx("Cancel")) }
                        else Spacer(Modifier.width(SHEET_SIDE))
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            SwapText(kindLabel(kind), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (!isNew && initial.isTask) {
                            Box {
                                SIconButton(onClick = { menuOpen = true }) { MoreIcon(cs.onSurface) }
                                SMenu(menuOpen, { menuOpen = false }) {
                                    if (overdue) {
                                        SheetMenuItem(tx("Move to today")) { menuOpen = false; val t = current(); closeThen { onSave(t.copy(date = LocalDate.now())) } }
                                        SheetMenuItem(tx("Dismiss")) { menuOpen = false; val t = current(); closeThen { onDismissOverdue?.invoke(t) } }
                                    }
                                    if (initial.repeating) {
                                        if (paused) SheetMenuItem(tx("Resume")) { menuOpen = false; val t = current(); closeThen { onResume?.invoke(t) } }
                                        else {
                                            SheetMenuItem(tx("Skip today")) { menuOpen = false; val t = current(); closeThen { onSkipToday?.invoke(t) } }
                                            SheetMenuItem(tx("Pause until…")) { menuOpen = false; pickPauseEnd() }
                                        }
                                    }
                                    SheetMenuItem(tx("Move to tomorrow")) { menuOpen = false; val t = current(); closeThen { onMoveTomorrow?.invoke(t) } }
                                    if (initial.repeating) {
                                        SheetMenuItem(tx("Shift all +1 day")) { menuOpen = false; val t = current(); closeThen { onShiftAll?.invoke(t) } }
                                        SheetMenuItem(tx("Stats")) { menuOpen = false; val t = current(); closeThen { onStats?.invoke(t) } }
                                    }
                                }
                            }
                        }
                        STextButton(enabled = canSave, onClick = { val t = build(); savedTask = t; closeThen { onSave(t) } }) {
                            Text(if (isNew) tx("Add") else tx("Save"))
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    Card(grow) {
                        BasicTextField(
                            value = title, onValueChange = { title = it }, singleLine = true,
                            textStyle = TextStyle(color = cs.onSurface, fontSize = 22.sp, fontWeight = FontWeight.Medium),
                            cursorBrush = SolidColor(cs.primary),
                            keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp),
                            decorationBox = { inner ->
                                Box {
                                    if (title.isEmpty()) {
                                        Text(titleHint(kind), fontSize = 22.sp, fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant.copy(alpha = 0.7f))
                                    }
                                    inner()
                                }
                            }
                        )
                        if (isNew) KindChips(kind, { applyKind(it) }, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 16.dp))
                    }

                    Spacer(Modifier.height(12.dp))
                    CardGroup(grow, inset = 56.dp) {
                        AnimatedVisibility(kind != Kind.BIRTHDAY, enter = rowIn, exit = rowOut) {
                            EditRow(icon = { ClockIcon(20.dp, iconTint) }, onClick = { setAllDay(!allDay) }) {
                                Text(tx("All day"), fontSize = 16.sp, modifier = Modifier.weight(1f))
                                SSwitch(allDay) { setAllDay(it) }
                            }
                        }
                        Column(Modifier.fillMaxWidth().padding(start = 50.dp, end = 10.dp, top = 6.dp, bottom = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                PickText(fmtLong(date), { pickDate(date) { setStart(it, time) } }, Modifier.weight(1f, fill = false))
                                AnimatedVisibility(!allDay, enter = chipIn, exit = chipOut) { PickText("$time", { pickTime(time) { setStart(date, it) } }) }
                            }
                            AnimatedVisibility(kind == Kind.EVENT, enter = rowIn, exit = rowOut) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                    PickText(fmtLong(endDate), { pickDate(endDate, date) { setEnd(it, endTime) } }, Modifier.weight(1f, fill = false))
                                    AnimatedVisibility(!allDay, enter = chipIn, exit = chipOut) { PickText("$endTime", { pickTime(endTime) { setEnd(endDate, it) } }) }
                                }
                            }
                        }
                        AnimatedVisibility(kind == Kind.BIRTHDAY, enter = rowIn, exit = rowOut) {
                            EditRow(icon = { Icon(Icons.Default.Refresh, null, tint = iconTint, modifier = Modifier.size(22.dp)) }) {
                                Text(tx("Every year"), fontSize = 16.sp)
                            }
                        }
                        AnimatedVisibility(kind != Kind.BIRTHDAY, enter = rowIn, exit = rowOut) {
                        Column {
                            var repeatOpen by remember { mutableStateOf(false) }
                            Box {
                                EditRow(
                                    icon = { Icon(Icons.Default.Refresh, null, tint = iconTint, modifier = Modifier.size(22.dp)) },
                                    onClick = { if (mode != Mode.ONCE && !detailsVisible) detailsVisible = true else repeatOpen = true }
                                ) {
                                    Text(repeatText, fontSize = 16.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Chevron(down = true)
                                }
                                SMenu(repeatOpen, { repeatOpen = false }) {
                                    Mode.values().forEach { m ->
                                        DropdownMenuItem(
                                            text = { Text(modeNames.getValue(m), color = if (m == mode) cs.primary else cs.onSurface) },
                                            trailingIcon = if (m == mode) ({ Icon(Icons.Default.Check, null, tint = cs.primary, modifier = Modifier.size(18.dp)) }) else null,
                                            modifier = Modifier.menuPick(m == mode),
                                            onClick = {
                                                mode = m
                                                if (m == Mode.MONTHLY || m == Mode.YEARLY) intervalText = "1"
                                                detailsVisible = true
                                                repeatOpen = false
                                            }
                                        )
                                    }
                                }
                            }
                            AnimatedVisibility(
                                visible = mode != Mode.ONCE && detailsVisible,
                                enter = fadeIn(fadeSpec) + expandVertically(),
                                exit = fadeOut(fadeSpec) + shrinkVertically()
                            ) {
                                Box(Modifier.padding(start = 56.dp, end = 16.dp, top = 12.dp, bottom = 14.dp)) {
                                    AnimatedContent(
                                        targetState = mode,
                                        transitionSpec = {
                                            (fadeIn(fadeSpec) + slideInVertically(slideSpec) { it / 4 }) togetherWith
                                                fadeOut(fadeSpec) using SizeTransform(clip = true) { _, _ -> sizeSpec }
                                        },
                                        label = "mode"
                                    ) { m ->
                                        when (m) {
                                            Mode.ONCE -> Spacer(Modifier.height(1.dp))
                                            Mode.WEEKDAYS -> Row(
                                                Modifier.fillMaxWidth().slideSelect(
                                                    Unit, onHold = { on -> paint = if (on) -1 else paint },
                                                    onMove = { x ->
                                                        val bit = 1 shl (x / size.width * 7f).toInt().coerceIn(0, 6)
                                                        val was = days and bit != 0
                                                        if (paint < 0) paint = if (was) 0 else 1
                                                        if (was != (paint == 1)) { days = days xor bit; haptics.step() }
                                                    },
                                                    onEnd = {}
                                                ),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                DayOfWeek.values().forEach { d ->
                                                    val bit = 1 shl (d.value - 1)
                                                    val on = (days and bit) != 0
                                                    val bg by animateColorAsState(if (on) cs.primary else cs.onSurface.copy(alpha = 0.06f), label = "wd")
                                                    val fg by animateColorAsState(if (on) cs.onPrimary else cs.onSurface, label = "wdt")
                                                    Box(
                                                        Modifier.size(36.dp).springClick(RShape(12.dp), 0.85f) { days = days xor bit }.glassBox(RShape(12.dp), bg, accent = on),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(d.getDisplayName(JTextStyle.NARROW, Locale.getDefault()), color = fg, fontWeight = FontWeight.Medium)
                                                    }
                                                }
                                            }
                                            else -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                val unitWord = when (m) {
                                                    Mode.MONTHLY -> if (interval == 1) tx("month") else tx("months")
                                                    Mode.YEARLY -> if (interval == 1) tx("year") else tx("years")
                                                    else -> if (interval == 1) tx("day") else tx("days")
                                                }
                                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                    SOutlinedButton(
                                                        onClick = { intervalText = (interval - 1).coerceAtLeast(1).toString() },
                                                        contentPadding = PaddingValues(0.dp), modifier = Modifier.size(40.dp)
                                                    ) { Text("−", fontSize = 20.sp) }
                                                    SwapText(
                                                        "${tx("Every")} $interval $unitWord",
                                                        Modifier.weight(1f).wrapContentWidth(), fontSize = 16.sp, fontWeight = FontWeight.Medium
                                                    )
                                                    SOutlinedButton(
                                                        onClick = { intervalText = (interval + 1).coerceAtMost(365).toString() },
                                                        contentPadding = PaddingValues(0.dp), modifier = Modifier.size(40.dp)
                                                    ) { Text("+", fontSize = 20.sp) }
                                                }
                                                val upcoming = (0..2).map { i ->
                                                    when (m) {
                                                        Mode.MONTHLY -> date.plusMonths((interval * i).toLong())
                                                        Mode.YEARLY -> date.plusYears((interval * i).toLong())
                                                        else -> date.plusDays((interval * i).toLong())
                                                    }
                                                }
                                                Text(
                                                    tx("Next") + ": " + upcoming.joinToString("  ·  ") { d ->
                                                        "${d.dayOfMonth} ${d.month.getDisplayName(JTextStyle.SHORT, Locale.getDefault())}" +
                                                            if (m == Mode.YEARLY || d.year != LocalDate.now().year) " ${d.year}" else ""
                                                    },
                                                    fontSize = 12.sp, color = cs.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    CardGroup(grow, inset = 56.dp) {
                        AnimatedVisibility(kind == Kind.TASK && mode == Mode.ONCE, enter = rowIn, exit = rowOut) {
                            EditRow(
                                icon = { LineIcon("target", 21.dp, iconTint) },
                                onClick = { pickDate(deadline ?: date.plusDays(1), date.plusDays(1)) { deadline = it } }
                            ) {
                                val dl = deadline
                                Text(
                                    if (dl == null) tx("Add deadline") else "${tx("Deadline")}: ${fmtLong(dl)}",
                                    fontSize = 16.sp, modifier = Modifier.weight(1f),
                                    color = if (dl == null) cs.onSurfaceVariant else cs.onSurface
                                )
                                if (dl != null) {
                                    SIconButton(onClick = { deadline = null }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Default.Close, "Clear", Modifier.size(16.dp), tint = cs.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        AnimatedVisibility(kind == Kind.EVENT, enter = rowIn, exit = rowOut) {
                            EditRow(icon = { Icon(Icons.Default.Place, null, tint = iconTint, modifier = Modifier.size(22.dp)) }) {
                                BasicTextField(
                                    value = location, onValueChange = { location = it }, singleLine = true,
                                    textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp),
                                    cursorBrush = SolidColor(cs.primary),
                                    modifier = Modifier.weight(1f).padding(vertical = 4.dp),
                                    decorationBox = { inner ->
                                        Box {
                                            if (location.isEmpty()) Text(tx("Add location"), fontSize = 16.sp, color = cs.onSurfaceVariant)
                                            inner()
                                        }
                                    }
                                )
                            }
                        }
                        alerts.sorted().forEachIndexed { i, a ->
                            EditRow(icon = if (i == 0) bellIcon else null) {
                                Text(alertLabel(a, allDay), fontSize = 16.sp, modifier = Modifier.weight(1f))
                                SIconButton(onClick = { alertsTouched = true; alerts = alerts - a }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Default.Close, "Remove", Modifier.size(16.dp), tint = cs.onSurfaceVariant)
                                }
                            }
                        }
                        var alertMenu by remember { mutableStateOf(false) }
                        Box {
                            EditRow(
                                icon = if (alerts.isEmpty()) bellIcon else null,
                                onClick = { alertMenu = true }
                            ) { Text(tx("Add notification"), fontSize = 16.sp, color = cs.primary, fontWeight = FontWeight.Medium) }
                            SMenu(alertMenu, { alertMenu = false }) {
                                val options = if (allDay) listOf(0, 1440, 10080) else listOf(0, 5, 10, 15, 30, 60, 1440)
                                options.filter { it !in alerts }.forEach { o ->
                                    DropdownMenuItem(
                                        text = { Text(alertLabel(o, allDay)) },
                                        onClick = { alertsTouched = true; alerts = alerts + o; alertMenu = false }
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    CardGroup(grow, inset = 56.dp) {
                        val cal = calendars.find { it.id == calendar } ?: calendars.first()
                        var calendarMenu by remember { mutableStateOf(false) }
                        Box {
                            EditRow(icon = { LineIcon("layers", 21.dp, calendarColor(cal)) }, onClick = { calendarMenu = true }) {
                                Text(calendarName(cal), fontSize = 16.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Chevron(down = true)
                            }
                            SMenu(calendarMenu, { calendarMenu = false }) {
                                calendars.forEach { c ->
                                    DropdownMenuItem(
                                        leadingIcon = { Box(Modifier.size(12.dp).clip(CircleShape).background(calendarColor(c))) },
                                        text = { Text(calendarName(c), color = if (c.id == cal.id) cs.primary else cs.onSurface) },
                                        trailingIcon = if (c.id == cal.id) ({ Icon(Icons.Default.Check, null, tint = cs.primary, modifier = Modifier.size(18.dp)) }) else null,
                                        modifier = Modifier.menuPick(c.id == cal.id),
                                        onClick = { calendar = c.id; calendarMenu = false }
                                    )
                                }
                            }
                        }
                        var colorMenu by remember { mutableStateOf(false) }
                        Box {
                            EditRow(
                                icon = { Box(Modifier.padding(start = 2.dp).size(18.dp).clip(CircleShape).background(color?.let { Color(it) } ?: calendarColor(cal))) },
                                onClick = { colorMenu = true }
                            ) {
                                Text(if (color == null) tx("Default color") else tx("Color"), fontSize = 16.sp, modifier = Modifier.weight(1f))
                                Chevron(down = true)
                            }
                            SMenu(colorMenu, { colorMenu = false }) {
                                val presets = TASK_COLORS.map { it.toArgb() }
                                (listOf<Color?>(null) + TASK_COLORS).chunked(5).forEachIndexed { index, rowColors ->
                                    Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        rowColors.forEach { c ->
                                            ColorDot(c, if (c == null) color == null else color == c.toArgb()) { color = c?.toArgb(); colorMenu = false }
                                        }
                                        if (index == 1) {
                                            CustomColorDot(color, color != null && color !in presets) { colorMenu = false; showPicker = true }
                                        }
                                    }
                                }
                            }
                        }
                        EditRow(icon = { LineIcon("text", 22.dp, iconTint) }) {
                            BasicTextField(
                                value = desc, onValueChange = { desc = it }, maxLines = 6,
                                textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp),
                                cursorBrush = SolidColor(cs.primary),
                                modifier = Modifier.weight(1f).padding(vertical = 4.dp).animateContentSize(),
                                decorationBox = { inner ->
                                    Box {
                                        if (desc.isEmpty()) Text(tx("Add description"), fontSize = 16.sp, color = cs.onSurfaceVariant)
                                        inner()
                                    }
                                }
                            )
                            SIconButton(onClick = { editDesc = true }, modifier = Modifier.size(32.dp)) { ExpandIcon(16.dp, cs.onSurfaceVariant) }
                        }
                    }

                    if (!isNew && onDelete != null) {
                        Spacer(Modifier.height(12.dp))
                        Card(onClick = { if (initial.repeating) askDelete = true else closeThen { onDelete(initial) } }) {
                            Text(
                                tx("Delete"), color = RED, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
                            )
                        }
                    }
                }
            }
            }
            }
        }
    }

    if (showPicker) {
        ColorPickerDialog(
            initial = color?.let { Color(it) },
            onDismiss = { showPicker = false },
            onPick = { color = it; showPicker = false }
        )
    }
    if (askDelete && onDelete != null) CompositionLocalProvider(LocalBackdrop provides if (sheetLive) sheetBackdrop else null) {
        CDialog(
            title = if (initial.isTask) tx("Delete repeating task?") else tx("Delete all occurrences?"),
            text = if (initial.isTask) "“${initial.title}” disappears from every day. Days you already finished stay in your export history."
            else "“${initial.title}”",
            confirm = tx("Delete"), destructive = true,
            onConfirm = { closeThen { onDelete(initial) } }, onDismiss = { askDelete = false }
        )
    }
}

@Composable
private fun SheetMenuItem(label: String, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, onClick = onClick)
}

@Composable
fun ExpandIcon(size: Dp, color: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(size)) {
        val w = this.size.width
        val l = w * 0.32f
        val sw = w * 0.11f
        val cap = androidx.compose.ui.graphics.StrokeCap.Round
        val p = sw / 2
        drawLine(color, Offset(p, p), Offset(p + l, p), sw, cap); drawLine(color, Offset(p, p), Offset(p, p + l), sw, cap)
        drawLine(color, Offset(w - p, p), Offset(w - p - l, p), sw, cap); drawLine(color, Offset(w - p, p), Offset(w - p, p + l), sw, cap)
        drawLine(color, Offset(p, w - p), Offset(p + l, w - p), sw, cap); drawLine(color, Offset(p, w - p), Offset(p, w - p - l), sw, cap)
        drawLine(color, Offset(w - p, w - p), Offset(w - p - l, w - p), sw, cap); drawLine(color, Offset(w - p, w - p), Offset(w - p, w - p - l), sw, cap)
    }
}

@Composable
fun DescriptionPane(
    initial: String, title: String, onDone: (String) -> Unit, modifier: Modifier = Modifier, onChange: (String) -> Unit = {}
) {
    val cs = MaterialTheme.colorScheme
    var text by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val done by rememberUpdatedState(onDone)
    BackHandler { done(text.text) }
    Column(modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            SIconButton(onClick = { done(text.text) }) { BackIcon() }
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(tx("Description"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                if (title.isNotBlank()) {
                    Text(title, fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(
                Modifier.springClick(RShape(18.dp), 0.94f) { done(text.text) }.glassBox(RShape(18.dp), cs.primary, accent = true)
                    .padding(horizontal = 18.dp, vertical = 9.dp)
            ) { Text(tx("Done"), color = cs.onPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        }
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(bottom = 12.dp).clip(CardShape).glassBox(CardShape, cardColor())
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            BasicTextField(
                value = text, onValueChange = { if (it.text != text.text) onChange(it.text); text = it },
                textStyle = TextStyle(color = cs.onSurface, fontSize = 17.sp, lineHeight = 26.sp),
                cursorBrush = SolidColor(cs.primary),
                keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxSize(),
                decorationBox = { inner ->
                    Box {
                        if (text.text.isEmpty()) Text(tx("Write anything…"), fontSize = 17.sp, color = cs.onSurfaceVariant.copy(alpha = 0.7f))
                        inner()
                    }
                }
            )
        }
    }
}

private const val AUTOSAVE_MS = 400L
private val SHEET_SIDE = 64.dp
