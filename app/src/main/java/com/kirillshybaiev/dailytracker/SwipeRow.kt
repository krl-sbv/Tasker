package com.kirillshybaiev.dailytracker

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.coroutines.launch

// ═══════════════ SwipeRow ═══════════════

class RowActions(val delete: (Task) -> Unit, val manage: (Task, LocalDate) -> Unit)

val LocalRowActions = compositionLocalOf<RowActions?> { null }

private const val SWIPE_GOAL = 0.5f
private const val SWIPE_LEAST = 0.14f
private const val SWIPE_REACH_S = 0.24f
private const val SWIPE_FOLLOW_S = 0.05f

fun swipeProjection(pull: Float, width: Float, velocity: Float): Float =
    if (width <= 0f) 0f else (pull + velocity * SWIPE_REACH_S) / width

fun swipeActs(pull: Float, width: Float, velocity: Float): Boolean {
    if (width <= 0f || abs(pull) / width < SWIPE_LEAST) return false
    val goal = swipeProjection(pull, width, velocity)
    return (goal > 0f) == (pull > 0f) && abs(goal) >= SWIPE_GOAL
}

fun swipeShown(pull: Float, width: Float, stickPx: Float): Float {
    if (width <= 0f) return 0f
    val a = abs(pull)
    val free = if (a < stickPx) a * a / (2f * stickPx) else a - stickPx / 2f
    val v = width * 0.6f * (1f - kotlin.math.exp(-1.25f * free / width))
    return if (pull < 0f) -v else v
}

private class SwipeState(private val scope: kotlinx.coroutines.CoroutineScope) {
    var x by mutableFloatStateOf(0f)
    var armed by mutableStateOf(false)
    var goal = 0f
    private var job: kotlinx.coroutines.Job? = null

    fun follow() {
        job?.cancel()
        job = scope.launch {
            var last = 0L
            while (true) {
                withFrameNanos { now ->
                    val dt = if (last == 0L) 0.008f else ((now - last) / 1e9f).coerceIn(0f, 0.05f)
                    last = now
                    x += (goal - x) * (1f - kotlin.math.exp(-dt / SWIPE_FOLLOW_S))
                }
            }
        }
    }

    fun settle(velocity: Float, springy: Boolean, throwTo: Float?, act: () -> Unit) {
        armed = false
        job?.cancel()
        job = scope.launch {
            if (throwTo != null) {
                animate(x, throwTo, velocity, if (springy) fluid(0.24f) else tween(90)) { v, _ -> x = v }
                act()
            }
            animate(x, 0f, if (throwTo == null) velocity else 0f, if (springy) spring(dampingRatio = 0.8f, stiffness = 420f) else tween(180)) { v, _ -> x = v }
            x = 0f
        }
    }
}

@Composable
fun SwipeRow(
    task: Task, date: LocalDate, modifier: Modifier = Modifier, shape: RoundedCornerShape = CardShape,
    inset: Dp = 4.dp, content: @Composable () -> Unit
) {
    val actions = LocalRowActions.current
    if (actions == null) { Box(modifier) { content() }; return }
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val springy = LocalSpringy.current
    val canManage = task.kind != Kind.BIRTHDAY
    val swipe = remember { SwipeState(scope) }
    val right by remember { derivedStateOf { swipe.x > 0.5f } }
    val left by remember { derivedStateOf { swipe.x < -0.5f } }
    val pop by animateFloatAsState(if (swipe.armed) 1f else 0f, fluid(0.3f, 0.3f), label = "swipeArmed")
    val current by rememberUpdatedState(task)
    val day by rememberUpdatedState(date)
    val act by rememberUpdatedState(actions)
    val lively by rememberUpdatedState(springy)
    val deleteWord = tx("Delete")
    val moveWord = tx("Move, skip or pause")
    Box(
        modifier.semantics {
            customActions = listOfNotNull(
                CustomAccessibilityAction(deleteWord) { act.delete(current); true },
                if (canManage) CustomAccessibilityAction(moveWord) { act.manage(current, day); true } else null
            )
        }.pointerInput(canManage) {
            val stick = 26.dp.toPx()
            fun allowed(v: Float) = v > 0f || canManage
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                var pull = 0f
                val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                    if (change.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) {
                        change.consume()
                        pull = over
                    }
                } ?: return@awaitEachGesture
                tracker.addPosition(start.uptimeMillis, start.position)
                val w = size.width.toFloat()
                var finished = false
                fun shownAt(p: Float) = swipeShown(if (allowed(p)) p else p * 0.2f, w, stick)
                swipe.goal = shownAt(pull)
                swipe.follow()
                try {
                    finished = horizontalDrag(start.id) { change ->
                        pull += change.positionChange().x
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        swipe.goal = shownAt(pull)
                        val ready = allowed(pull) && swipeActs(pull, w, tracker.calculateVelocity().x * 0.5f)
                        if (ready != swipe.armed) {
                            swipe.armed = ready
                            if (ready) haptics.lift() else haptics.tick()
                        }
                    }
                } finally {
                    val v = if (finished) tracker.calculateVelocity().x else 0f
                    val go = finished && allowed(pull) && swipeActs(pull, w, v)
                    if (go) haptics.confirm()
                    val toRight = pull > 0f
                    swipe.settle(
                        v.coerceIn(-3500f, 3500f) * 0.4f, lively, if (go) (if (toRight) w else -w) * 0.36f else null
                    ) { if (toRight) act.delete(current) else act.manage(current, day) }
                }
            }
        }
    ) {
        if (right || left) {
            val tone = if (right) RED else cs.primary
            Row(
                Modifier.matchParentSize().padding(vertical = inset).clip(shape)
                    .glassBox(shape, tone.copy(alpha = 0.18f).compositeOver(cs.background), accent = true).padding(horizontal = 24.dp),
                horizontalArrangement = if (right) Arrangement.Start else Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.graphicsLayer {
                    val k = (abs(swipe.x) / 64.dp.toPx()).coerceIn(0f, 1f)
                    val sc = 0.55f + 0.3f * k + 0.4f * pop
                    scaleX = sc
                    scaleY = sc
                    alpha = k * (0.55f + 0.45f * pop)
                }) { LineIcon(if (right) "trash" else "move", 22.dp, tone) }
            }
        }
        Box(Modifier.graphicsLayer { translationX = swipe.x }) { content() }
    }
}
