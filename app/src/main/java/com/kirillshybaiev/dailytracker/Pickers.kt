package com.kirillshybaiev.dailytracker

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.TextStyle as JTextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// ═══════════════ Pickers ═══════════════

private class DateAsk(val start: LocalDate, val min: LocalDate?, val backdrop: Backdrop?, val onPick: (LocalDate) -> Unit)

private class TimeAsk(val start: LocalTime, val backdrop: Backdrop?, val onPick: (LocalTime) -> Unit)

private var dateAsk by mutableStateOf<DateAsk?>(null)
private var timeAsk by mutableStateOf<TimeAsk?>(null)

fun askDate(start: LocalDate, min: LocalDate? = null, backdrop: Backdrop? = null, onPick: (LocalDate) -> Unit) {
    dateAsk = DateAsk(start, min, backdrop, onPick)
}

fun askTime(start: LocalTime, backdrop: Backdrop? = null, onPick: (LocalTime) -> Unit) {
    timeAsk = TimeAsk(start, backdrop, onPick)
}

@Composable
fun PickerHost(state: AppState) {
    DisposableEffect(Unit) { onDispose { dateAsk = null; timeAsk = null } }
    dateAsk?.let { ask ->
        CompositionLocalProvider(LocalBackdrop provides (ask.backdrop ?: LocalBackdrop.current)) {
            DatePick(state, ask.start, ask.min, { dateAsk = null }) { d -> dateAsk = null; ask.onPick(d) }
        }
    }
    timeAsk?.let { ask ->
        CompositionLocalProvider(LocalBackdrop provides (ask.backdrop ?: LocalBackdrop.current)) {
            TimePick(ask.start, { timeAsk = null }) { t -> timeAsk = null; ask.onPick(t) }
        }
    }
}

private val WHEEL_ROW = 44.dp
private const val FIRST_YEAR = 1900
private const val YEARS = 201

@Composable
private fun Wheel(count: Int, index: Int, onIndex: (Int) -> Unit, modifier: Modifier = Modifier, label: (Int) -> String) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val list = rememberLazyListState(index)
    val rowPx = with(LocalDensity.current) { WHEEL_ROW.toPx() }
    val change by rememberUpdatedState(onIndex)
    LaunchedEffect(list) {
        var first = true
        snapshotFlow { list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset > rowPx / 2f) 1 else 0 }.collect { i ->
            if (first) first = false else { haptics.fine(); change(i.coerceIn(0, count - 1)) }
        }
    }
    LazyColumn(
        state = list, flingBehavior = rememberSnapFlingBehavior(list), modifier = modifier.height(WHEEL_ROW * 5),
        contentPadding = PaddingValues(vertical = WHEEL_ROW * 2), horizontalAlignment = Alignment.CenterHorizontally
    ) {
        items(count) { i ->
            Box(
                Modifier.fillMaxWidth().height(WHEEL_ROW).graphicsLayer {
                    val away = abs((i - list.firstVisibleItemIndex) * rowPx - list.firstVisibleItemScrollOffset) / rowPx
                    alpha = (1f - 0.34f * away).coerceIn(0.1f, 1f)
                    val sc = (1f - 0.09f * away).coerceAtLeast(0.7f)
                    scaleX = sc
                    scaleY = sc
                },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label(i), fontSize = 21.sp, fontWeight = FontWeight.Medium, color = cs.onSurface, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }
    }
}

@Composable
private fun WheelBox(modifier: Modifier = Modifier, wheels: @Composable RowScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    val shape = RShape(22.dp)
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(WHEEL_ROW).background(cs.onSurface.copy(alpha = 0.07f), shape))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = wheels)
    }
}

@Composable
private fun PickButtons(closeThen: (() -> Unit) -> Unit, onDismiss: () -> Unit, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        DialogButton(tx("Cancel"), cs.onSurface.copy(alpha = 0.06f), cs.onSurface, Modifier.weight(1f)) { closeThen(onDismiss) }
        DialogButton(tx("Done"), cs.primary, cs.onPrimary, Modifier.weight(1f)) { closeThen(onDone) }
    }
}

@Composable
private fun TimePick(start: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    var hour by remember { mutableIntStateOf(start.hour) }
    var minute by remember { mutableIntStateOf(start.minute) }
    PopDialog(onDismiss) { closeThen ->
        Text(
            LocalTime.of(hour, minute).toString(), fontSize = 34.sp, fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
        Spacer(Modifier.height(14.dp))
        WheelBox(Modifier.padding(horizontal = 28.dp)) {
            Wheel(24, hour, { hour = it }, Modifier.weight(1f)) { "%02d".format(it) }
            Wheel(60, minute, { minute = it }, Modifier.weight(1f)) { "%02d".format(it) }
        }
        Spacer(Modifier.height(18.dp))
        PickButtons({ closeThen(it) }, onDismiss) { onPick(LocalTime.of(hour, minute)) }
    }
}

@Composable
private fun DatePick(state: AppState, start: LocalDate, min: LocalDate?, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val springy = LocalSpringy.current
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    val base = YearMonth.of(FIRST_YEAR, 1)
    var selected by remember { mutableStateOf(if (min != null && start.isBefore(min)) min else start) }
    var wheels by remember { mutableStateOf(false) }
    fun pageOf(m: YearMonth) = ChronoUnit.MONTHS.between(base, m).toInt().coerceIn(0, YEARS * 12 - 1)
    val pager = rememberPagerState(initialPage = pageOf(YearMonth.from(selected))) { YEARS * 12 }
    val month by remember { derivedStateOf { base.plusMonths(pager.currentPage.toLong()) } }
    fun go(page: Int) { scope.launch { pager.animateScrollToPage(page.coerceIn(0, YEARS * 12 - 1), animationSpec = if (springy) fluid(0.45f) else tween(200)) } }
    PopDialog(onDismiss) { closeThen ->
        Text(fmtLong(selected), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            val turn by animateFloatAsState(if (wheels) 180f else 0f, fluid(0.4f, 0.2f), label = "yearArrow")
            Row(
                Modifier.weight(1f).springClick(RShape(14.dp), 0.98f) { wheels = !wheels }.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val name = month.month.getDisplayName(JTextStyle.FULL_STANDALONE, Locale.getDefault())
                    .replaceFirstChar { it.titlecase(Locale.getDefault()) }
                SwapText("$name ${month.year}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cs.primary)
                Spacer(Modifier.width(6.dp))
                Chevron(Modifier.graphicsLayer { rotationZ = turn }, color = cs.primary, down = true)
            }
            if (!wheels) {
                SIconButton(onClick = { go(pager.currentPage - 1) }) { Chevron(Modifier.graphicsLayer { rotationZ = 180f }, color = cs.onSurface) }
                SIconButton(onClick = { go(pager.currentPage + 1) }) { Chevron(color = cs.onSurface) }
            }
        }
        AnimatedContent(
            targetState = wheels, label = "yearWheels",
            transitionSpec = {
                (fadeIn(fluid(0.28f)) + scaleIn(fluid(0.36f), initialScale = 0.94f)) togetherWith fadeOut(fluid(0.16f)) using
                    SizeTransform(clip = false) { _, _ -> fluidSize(0.36f) }
            }
        ) { byYear ->
            if (byYear) {
                WheelBox(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Wheel(12, month.monthValue - 1, { i -> scope.launch { pager.scrollToPage(pageOf(YearMonth.of(month.year, i + 1))) } }, Modifier.weight(1.4f)) { i ->
                        java.time.Month.of(i + 1).getDisplayName(JTextStyle.FULL_STANDALONE, Locale.getDefault())
                            .replaceFirstChar { it.titlecase(Locale.getDefault()) }
                    }
                    Wheel(YEARS, month.year - FIRST_YEAR, { i -> scope.launch { pager.scrollToPage(pageOf(YearMonth.of(FIRST_YEAR + i, month.monthValue))) } }, Modifier.weight(1f)) { "${FIRST_YEAR + it}" }
                }
            } else {
                Column(Modifier.padding(horizontal = 14.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        DayOfWeek.values().let { v -> v.drop(state.weekStartDay - 1) + v.take(state.weekStartDay - 1) }.forEach { d ->
                            Text(
                                d.getDisplayName(JTextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f),
                                textAlign = TextAlign.Center, color = cs.onSurfaceVariant, fontSize = 12.sp
                            )
                        }
                    }
                    HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().clipToBounds(), key = { it }) { page ->
                        MonthGrid(state, base.plusMonths(page.toLong()), today, selected, min) { selected = it }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        PickButtons({ closeThen(it) }, onDismiss) {
            val chosen = if (YearMonth.from(selected) == month || !wheels) selected
            else month.atDay(minOf(selected.dayOfMonth, month.lengthOfMonth()))
            onPick(if (min != null && chosen.isBefore(min)) min else chosen)
        }
    }
}
