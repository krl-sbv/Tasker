package com.kirillshybaiev.dailytracker

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// ═══════════════ TodayScreen ═══════════════

fun todayLine(d: LocalDate): String =
    d.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault()))
        .replaceFirstChar { it.titlecase(Locale.getDefault()) }

@Composable
fun TodayPage(
    state: AppState, onToggle: (Task, LocalDate) -> Unit, onOpen: (Task) -> Unit,
    onAdd: (Kind) -> Unit, onInsights: () -> Unit, onMenu: () -> Unit, springy: Boolean,
    onReorder: (String, String) -> Unit, onDismissAll: (List<Task>) -> Unit,
    coach: Int = 0, onBusy: (Boolean) -> Unit = {}
) {
    val cs = MaterialTheme.colorScheme
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = LocalDateTime.now() } }
    val today = now.toLocalDate()
    val tasks = remember(state, today) { state.tasksOn(today) }
    val overdue = remember(state, today) { state.overdue(today) }
    val events = remember(state, today) { state.eventsOn(today) }
    val carried = remember(state, today) { state.carried(today) }
    var showOverdue by remember { mutableStateOf(false) }
    val doneCount = tasks.count { state.isDone(it, today) }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val reorder by rememberUpdatedState(onReorder)
    val taskIds by rememberUpdatedState(tasks.map { it.id }.toSet())
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragDy by remember { mutableStateOf(0f) }

    fun swapIfNeeded(id: String) {
        val infos = listState.layoutInfo.visibleItemsInfo
        val cur = infos.firstOrNull { it.key == id } ?: return
        val center = cur.offset + cur.size / 2f + dragDy
        val target = infos.firstOrNull { info ->
            val k = info.key as? String
            k != null && k != id && k in taskIds && center >= info.offset && center <= info.offset + info.size
        } ?: return
        reorder(id, target.key as String)
        haptics.step()
        val newOffset = if (target.offset > cur.offset) target.offset + target.size - cur.size else target.offset
        dragDy -= (newOffset - cur.offset)
    }

    fun finishDrag() {
        val start = dragDy
        haptics.confirm()
        scope.launch {
            Animatable(start).animateTo(0f, fluid(0.36f, 0.12f)) { dragDy = value }
            draggingId = null
            dragDy = 0f
        }
    }

    val anim: @Composable LazyItemScope.() -> Modifier = { if (springy) Modifier.animateItem() else Modifier }
    val nothing = tasks.isEmpty() && overdue.isEmpty() && events.isEmpty() && carried.isEmpty()

    val backdrop = rememberBackdrop()
    Box(Modifier.fillMaxSize()) {
        LargeTitleScaffold(
            title = tx("Today"), subtitle = todayLine(today), modifier = Modifier.backdropSource(backdrop),
            nav = {
                Box(Modifier.coachRing(coach == 1, CircleShape)) {
                    SIconButton(onClick = onMenu) { MenuIcon() }
                }
            }
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomSpace(130.dp))
            ) {
                item(key = "progress") {
                    ProgressCard(doneCount, tasks.size, coach == 2, onInsights, anim().padding(bottom = 8.dp))
                }
                if (nothing) {
                    item(key = "empty") {
                        Column(
                            anim().fillMaxWidth().padding(top = 56.dp, start = 24.dp, end = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(Modifier.size(64.dp).clip(CircleShape).glassBox(CircleShape, cs.primaryContainer, accent = true), contentAlignment = Alignment.Center) {
                                LineIcon("task", 28.dp, cs.primary)
                            }
                            Spacer(Modifier.height(14.dp))
                            Text(tx("No tasks yet. Tap + to add one."), color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
                        }
                    }
                }
                if (overdue.isNotEmpty()) {
                    item(key = "overdue_header") {
                        OverdueHeader(overdue.size, showOverdue, { showOverdue = !showOverdue }, anim())
                    }
                    if (showOverdue) {
                        itemsIndexed(overdue, key = { _, it -> "od_" + it.id }) { i, t ->
                            SwipeRow(t, t.date, anim()) {
                                TaskRow(
                                    t, false, springy,
                                    onToggle = { onToggle(t, t.date) }, onOpen = { onOpen(t) },
                                    overdueText = "Was due ${fmtDate(t.date)}", order = i + 1
                                )
                            }
                        }
                        item(key = "od_dismiss") {
                            Row(anim().fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                STextButton(onClick = { onDismissAll(overdue) }) { Text(tx("Dismiss all")) }
                            }
                        }
                    }
                }
                itemsIndexed(events, key = { _, it -> "ev_" + it.first.id }) { i, (t, s) ->
                    SwipeRow(t, s, anim()) { EventRow(t, s, today, onOpen = { onOpen(t) }, order = i + 1) }
                }
                if (!nothing && tasks.isEmpty() && events.isEmpty()) {
                    item(key = "nothing_today") {
                        Box(anim().fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                            Text(tx("Nothing planned for today."), color = cs.onSurfaceVariant)
                        }
                    }
                }
                itemsIndexed(tasks, key = { _, it -> it.id }) { i, t ->
                    val dragging = draggingId == t.id
                    SwipeRow(
                        t, today,
                        (if (springy && !dragging) Modifier.animateItem() else Modifier)
                            .zIndex(if (dragging) 1f else 0f)
                            .graphicsLayer {
                                translationY = if (dragging) dragDy else 0f
                                val sc = if (dragging) 1.03f else 1f
                                scaleX = sc
                                scaleY = sc
                            }
                            .pointerInput(t.id) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        haptics.lift()
                                        draggingId = t.id
                                        dragDy = 0f
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragDy += amount.y
                                        swapIfNeeded(t.id)
                                    },
                                    onDragEnd = { finishDrag() },
                                    onDragCancel = { finishDrag() }
                                )
                            }
                    ) {
                        TaskRow(
                            t, state.isDone(t, today), springy,
                            onToggle = { onToggle(t, today) }, onOpen = { onOpen(t) }, lifted = dragging, order = events.size + i + 1
                        )
                    }
                }
                if (carried.isNotEmpty()) {
                    item(key = "carried_header") { GroupLabel(tx("Due soon"), anim().padding(top = 4.dp)) }
                    itemsIndexed(carried, key = { _, it -> "cr_" + it.id }) { i, t ->
                        SwipeRow(t, t.date, anim()) {
                            TaskRow(
                                t, false, springy,
                                onToggle = { onToggle(t, t.date) }, onOpen = { onOpen(t) },
                                note = "${tx("Deadline")}: ${fmtDate(t.deadline ?: t.date)}", order = i + 1
                            )
                        }
                    }
                }
            }
        }
        AddMenuFab(onPick = onAdd, backdrop = backdrop, onOpen = onBusy)
    }
}

@Composable
fun ProgressCard(done: Int, total: Int, coach: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val full = total > 0 && done >= total
    val tint = cs.primary.copy(alpha = if (isDarkUi()) 0.17f else 0.09f).compositeOver(cs.surface)
    val look = glassLook()
    CompositionLocalProvider(LocalCardColor provides tint) {
    Card(modifier.coachRing(coach, CardShape), onClick = onClick) {
        Row(
            Modifier.drawBehind {
                val a = 0.32f * look.shine
                drawCircle(
                    Brush.radialGradient(listOf(cs.primary.copy(alpha = a), Color.Transparent), center = Offset(size.width * 0.85f, size.height * 0.5f), radius = size.height * 1.1f),
                    radius = size.height * 1.1f, center = Offset(size.width * 0.85f, size.height * 0.5f)
                )
            }.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tx("How it's going"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = cs.primary)
                    Spacer(Modifier.width(2.dp))
                    Chevron(color = cs.primary.copy(alpha = 0.8f))
                }
                Spacer(Modifier.height(6.dp))
                if (total > 0) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        SwapText("$done", fontSize = 40.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            " / $total", fontSize = 20.sp, color = cs.onSurfaceVariant, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(bottom = 7.dp)
                        )
                    }
                    val left = total - done
                    SwapText(
                        if (left <= 0) tx("All done") else "$left ${tx("left")}",
                        fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (left <= 0) GREEN else cs.onSurfaceVariant
                    )
                } else {
                    Text(tx("Nothing planned for today."), fontSize = 15.sp, color = cs.onSurface)
                }
            }
            if (total > 0) {
                ProgressRing(done.toFloat() / total, if (full) GREEN else cs.primary, Modifier.size(76.dp), stroke = 8.dp) {
                    SwapText("${done * 100 / total}%", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
    }
}

@Composable
fun OverdueHeader(count: Int, expanded: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val rot by animateFloatAsState(if (expanded) 90f else 0f, fluid(0.36f, 0.12f), label = "overdueArrow")
    Row(
        modifier.fillMaxWidth().padding(vertical = 4.dp).dropShadow(CardShape, cardColor()).springClick(CardShape, 0.98f, onClick = onClick)
            .glassBox(CardShape, RED.copy(alpha = 0.09f).compositeOver(cardColor()))
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(RED))
        Spacer(Modifier.width(12.dp))
        Text(Lang.fill(LocalLang.current, "{1} overdue", "$count"), color = RED, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Chevron(Modifier.graphicsLayer { rotationZ = rot }, color = RED.copy(alpha = 0.8f))
    }
}

@Composable
fun TaskRow(
    task: Task, done: Boolean, springy: Boolean, onToggle: () -> Unit, onOpen: () -> Unit,
    skipped: Boolean = false, overdueText: String? = null, toggleEnabled: Boolean = true, modifier: Modifier = Modifier,
    note: String? = null, lifted: Boolean = false, order: Int = 0
) {
    val cs = MaterialTheme.colorScheme
    val accent = taskColor(task) ?: cs.primary
    val dim by animateFloatAsState(if (done || skipped) 0.45f else 1f, tween(150), label = "dim")
    val lift by animateFloatAsState(if (lifted) 1f else 0f, fluid(0.36f, 0.12f), label = "lift")
    val bump = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(done) {
        if (first) first = false
        else if (springy) {
            bump.snapTo(0.82f)
            bump.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 900f))
        }
    }
    val desc = task.description.takeIf { it.isNotBlank() }
    val second = overdueText ?: note ?: desc ?: if (skipped) tx("Skipped") else null
    Row(
        modifier.fillMaxWidth().padding(vertical = 4.dp)
            .graphicsLayer { shadowElevation = lift * 14.dp.toPx(); shape = CardShape; clip = false }
            .dropShadow(CardShape, cardColor())
            .springClick(CardShape, 0.98f, onClick = onOpen)
            .glassBox(CardShape, cardColor(), order = order)
            .heightIn(min = 64.dp)
            .padding(start = 4.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(52.dp).springClick(CircleShape, 0.8f, enabled = toggleEnabled && !skipped, onClick = onToggle)
                .semantics { role = Role.Checkbox; toggleableState = ToggleableState(done) },
            contentAlignment = Alignment.Center
        ) {
            SCheck(done, accent, Modifier.graphicsLayer { scaleX = bump.value; scaleY = bump.value })
        }
        Column(Modifier.weight(1f).padding(vertical = 12.dp).graphicsLayer { alpha = dim }) {
            StrikeText(task.title, done, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 2)
            if (second != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    second, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (overdueText != null) RED else cs.onSurfaceVariant
                )
            }
        }
        val time = task.time
        if (time != null && overdueText == null) {
            Text(
                "$time", fontSize = 14.sp, color = cs.onSurfaceVariant, style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier.padding(start = 10.dp).graphicsLayer { alpha = dim }
            )
        }
    }
}
