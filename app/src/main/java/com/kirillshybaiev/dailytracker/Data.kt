package com.kirillshybaiev.dailytracker

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.TextStyle as JTextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ═══════════════ Models ═══════════════

enum class Kind { TASK, EVENT, BIRTHDAY }

data class Task(
    val id: String,
    val title: String,
    val description: String = "",
    val repeating: Boolean,
    val date: LocalDate,
    val time: LocalTime? = null,
    val color: Int? = null,
    val interval: Int = 1,
    val weekdays: Int = 0,
    val shifts: List<Pair<LocalDate, Int>> = emptyList(),
    val kind: Kind = Kind.TASK,
    val endTime: LocalTime? = null,
    val spanDays: Int = 0,
    val unit: Int = 0,
    val location: String = "",
    val alerts: List<Int> = emptyList(),
    val deadline: LocalDate? = null,
    val calendar: String = CAL_MAIN
)

const val CAL_MAIN = ""
const val CAL_BIRTHDAYS = "birthdays"

data class CalendarInfo(val id: String, val name: String = "", val color: Int? = null, val visible: Boolean = true) {
    val builtIn: Boolean get() = id == CAL_MAIN || id == CAL_BIRTHDAYS
}

val BUILT_IN_CALENDARS = listOf(CalendarInfo(CAL_MAIN), CalendarInfo(CAL_BIRTHDAYS, color = 0xFFFF7EB6.toInt()))

fun withBuiltIns(list: List<CalendarInfo>): List<CalendarInfo> =
    BUILT_IN_CALENDARS.map { b -> list.find { it.id == b.id } ?: b } + list.filter { !it.builtIn }.distinctBy { it.id }

data class Glass(
    val on: Boolean = true,
    val angle: Int = 315,
    val light: Int = 72,
    val refraction: Int = 75,
    val depth: Int = 50,
    val dispersion: Int = 10,
    val frost: Int = 20,
    val splay: Int = 25,
    val tint: Int = 18,
    val clear: Int = 40,
    val ambient: Int = 45,
    val tilt: Boolean = true,
    val style: Int = BACKDROP_OFF,
    val styleBlack: Int = BACKDROP_OFF
) {
    val osName: String get() = if (!on) GLASS_OFF else GLASS_LOOKS.firstOrNull { it.second.sameLook(this) }?.first ?: GLASS_CUSTOM

    fun sameLook(o: Glass): Boolean = o.withLook(this) == o
    fun withLook(o: Glass): Glass = copy(
        angle = o.angle, light = o.light, refraction = o.refraction, depth = o.depth, dispersion = o.dispersion,
        frost = o.frost, splay = o.splay, tint = o.tint, clear = o.clear
    )

    fun withOs(name: String): Glass {
        val look = GLASS_LOOKS.firstOrNull { it.first == name }?.second ?: return copy(on = false)
        val d = Glass()
        return withLook(look).copy(on = true, ambient = d.ambient, style = d.style, styleBlack = d.styleBlack)
    }
}

const val BACKDROP_OFF = 0
const val BACKDROP_SOFT = 1
const val BACKDROP_AURORA = 2

const val GLASS_OFF = "Off"
const val GLASS_CUSTOM = "Custom"

val GLASS_LOOKS = listOf(
    "ColorOS" to Glass(light = 60, refraction = 8, depth = 18, dispersion = 0, frost = 55, splay = 55, tint = 30, clear = 30),
    "iOS" to Glass(),
    "HyperOS" to Glass(light = 62, refraction = 25, depth = 30, dispersion = 2, frost = 72, splay = 68, tint = 26, clear = 40),
    "One UI" to Glass(light = 22, refraction = 2, depth = 8, dispersion = 0, frost = 80, splay = 80, tint = 44, clear = 28),
    "OriginOS" to Glass(light = 75, refraction = 50, depth = 45, dispersion = 6, frost = 30, splay = 55, tint = 20, clear = 55),
    "HarmonyOS" to Glass(light = 70, refraction = 15, depth = 20, dispersion = 0, frost = 55, splay = 65, tint = 20, clear = 45),
    "Windows" to Glass(light = 10, refraction = 0, depth = 0, dispersion = 0, frost = 92, splay = 15, tint = 75, clear = 15)
)

internal val OLD_LOOKS = listOf(
    "ColorOS" to Glass(light = 52, refraction = 14, depth = 24, dispersion = 0, frost = 48, splay = 72, tint = 26, clear = 25),
    "iOS" to Glass(light = 70, refraction = 75, depth = 60, dispersion = 40, frost = 5, splay = 35, tint = 12, clear = 50),
    "HyperOS" to Glass(light = 58, refraction = 30, depth = 34, dispersion = 6, frost = 62, splay = 60, tint = 20, clear = 45),
    "One UI" to Glass(light = 38, refraction = 10, depth = 18, dispersion = 0, frost = 70, splay = 80, tint = 38, clear = 35),
    "OriginOS" to Glass(light = 75, refraction = 52, depth = 48, dispersion = 18, frost = 22, splay = 55, tint = 16, clear = 55),
    "HarmonyOS" to Glass(light = 88, refraction = 40, depth = 40, dispersion = 10, frost = 34, splay = 45, tint = 14, clear = 50),
    "Windows" to Glass(light = 25, refraction = 0, depth = 8, dispersion = 0, frost = 85, splay = 90, tint = 55, clear = 25)
)

internal const val GLASS_VERSION = 4
internal const val GLASS_PRESETS_VERSION = 3

data class DoneRecord(val taskId: String, val title: String, val date: LocalDate, val repeating: Boolean)

data class SyncSettings(
    val mode: Int = SYNC_OFF, val repo: String = "", val url: String = "", val user: String = "", val token: String = "",
    val gcal: List<Long> = emptyList(), val last: Long = 0L, val error: String = ""
)

const val SYNC_OFF = 0
const val SYNC_DRIVE = 1
const val SYNC_GITHUB = 2
const val SYNC_GIT = 3

data class AppState(
    val tasks: List<Task> = emptyList(),
    val history: List<DoneRecord> = emptyList(),
    val skips: Set<String> = emptySet(),
    val name: String = "Friend",
    val theme: Int = 0,
    val springy: Boolean = true,
    val showQuote: Boolean = true,
    val weekStartDay: Int = 1,
    val country: String = "AUTO",
    val language: String = "",
    val onboarded: Boolean = false,
    val tipsDone: Boolean = false,
    val showHolidays: Boolean = true,
    val nudgeOn: Boolean = true,
    val reviewOn: Boolean = true,
    val hintSeen: Boolean = false,
    val seenMainSwipe: Boolean = false,
    val seenInsightsSwipe: Boolean = false,
    val pfpVersion: Long = 0L,
    val calView: Int = 30,
    val accent: Int = 1,
    val calendars: List<CalendarInfo> = BUILT_IN_CALENDARS,
    val glass: Glass = Glass(),
    val marks: Map<String, Long> = emptyMap(),
    val gone: Set<String> = emptySet(),
    val links: Map<String, String> = emptyMap(),
    val sync: SyncSettings = SyncSettings()
) {
    private val doneKeys: Set<String> by lazy { history.map { "${it.taskId}|${it.date}" }.toSet() }
    fun isDone(task: Task, date: LocalDate) = "${task.id}|$date" in doneKeys
    fun isSkipped(task: Task, date: LocalDate) = "${task.id}|$date" in skips

    private val calendarById: Map<String, CalendarInfo> by lazy { calendars.associateBy { it.id } }
    val shownTasks: List<Task> by lazy { tasks.filter { calendarOf(it).visible } }
    fun calendarOf(t: Task): CalendarInfo = calendarById[t.calendar] ?: calendarById[CAL_MAIN] ?: BUILT_IN_CALENDARS.first()
    fun colorOf(t: Task): Int? = t.color ?: calendarOf(t).color

    fun holidayCountry(): String =
        if (country == "AUTO") Lang.deviceLocale.country.uppercase() else country
}

// ───────────── schedule ─────────────

fun Task.occursOn(d: LocalDate): Boolean {
    if (!repeating) return date == d
    return occursShifted(d, shifts.size)
}

private fun Task.baseOccursOn(d: LocalDate): Boolean {
    if (d.isBefore(date)) return false
    if (weekdays != 0) return ((weekdays shr (d.dayOfWeek.value - 1)) and 1) == 1
    return when (unit) {
        1 -> ChronoUnit.MONTHS.between(YearMonth.from(date), YearMonth.from(d)) % interval == 0L &&
            d.dayOfMonth == min(date.dayOfMonth, d.lengthOfMonth())
        2 -> (d.year - date.year) % interval == 0 && d.monthValue == date.monthValue &&
            d.dayOfMonth == min(date.dayOfMonth, d.lengthOfMonth())
        else -> ChronoUnit.DAYS.between(date, d) % interval == 0L
    }
}

private fun Task.occursShifted(d: LocalDate, n: Int): Boolean {
    if (n == 0) return baseOccursOn(d)
    val (from, days) = shifts[n - 1]
    return (d.isBefore(from) && occursShifted(d, n - 1)) ||
        (!d.isBefore(from.plusDays(days.toLong())) && occursShifted(d.minusDays(days.toLong()), n - 1))
}

fun intervalLabel(n: Int): String = when (n) {
    1 -> "Every day"
    2 -> "Every other day"
    7 -> "Every week"
    else -> "Every $n days"
}

fun unitLabel(unit: Int, n: Int): String = when (unit) {
    1 -> if (n == 1) "Every month" else "Every $n months"
    2 -> if (n == 1) "Every year" else "Every $n years"
    else -> intervalLabel(n)
}

val Task.isTask: Boolean get() = kind == Kind.TASK

fun Task.startCovering(d: LocalDate): LocalDate? {
    for (k in 0..spanDays.coerceIn(0, 60)) {
        val s = d.minusDays(k.toLong())
        if (occursOn(s)) return s
    }
    return null
}

fun Task.durationMinutes(): Long = when {
    time == null -> 0L
    endTime == null -> if (isTask) 30L else 60L
    else -> (ChronoUnit.MINUTES.between(time, endTime) + spanDays * 1440L).coerceAtLeast(15L)
}

fun Task.timeRange(): String? {
    val t = time ?: return null
    if (isTask || endTime == null) return t.toString()
    return "$t–$endTime"
}

fun Task.repeatLabel(): String = when {
    !repeating -> "One time"
    weekdays == 127 -> "Every day"
    weekdays != 0 -> DayOfWeek.values()
        .filter { ((weekdays shr (it.value - 1)) and 1) == 1 }
        .joinToString(", ") { it.getDisplayName(JTextStyle.SHORT, Locale.getDefault()) }
    else -> unitLabel(unit, interval)
}

fun Task.nextOccurrence(from: LocalDate): LocalDate? {
    for (i in 0L..800L) {
        val d = from.plusDays(i)
        if (occursOn(d)) return d
    }
    return null
}

fun Task.nextOccurrences(from: LocalDate, count: Int): List<LocalDate> {
    val out = mutableListOf<LocalDate>()
    var next = nextOccurrence(from)
    while (next != null && out.size < count) {
        out += next
        next = nextOccurrence(next.plusDays(1))
    }
    return out
}

fun Task.movedTo(to: LocalDate): Task = copy(date = to, deadline = deadline?.takeIf { it.isAfter(to) })

fun AppState.tasksOn(d: LocalDate, includeSkipped: Boolean = false): List<Task> =
    shownTasks.filter { it.isTask && it.occursOn(d) && (includeSkipped || !isSkipped(it, d)) }

fun AppState.eventsOn(d: LocalDate): List<Pair<Task, LocalDate>> =
    shownTasks.asSequence().filter { !it.isTask }.mapNotNull { t -> t.startCovering(d)?.let { t to it } }
        .filter { (t, s) -> !isSkipped(t, s) }
        .sortedWith(compareBy({ it.first.time != null }, { it.first.time }))
        .toList()

fun AppState.deadlinesOn(d: LocalDate): List<Task> =
    shownTasks.filter { it.isTask && !it.repeating && it.deadline == d && it.date != d && !isDone(it, it.date) && !isSkipped(it, it.date) }

fun AppState.carried(today: LocalDate): List<Task> =
    shownTasks.filter {
        val dl = it.deadline
        it.isTask && !it.repeating && dl != null && it.date.isBefore(today) && !dl.isBefore(today) &&
            !isDone(it, it.date) && !isSkipped(it, it.date)
    }.sortedBy { it.deadline }

fun AppState.overdue(today: LocalDate): List<Task> =
    shownTasks.filter {
        it.isTask && !it.repeating && (it.deadline ?: it.date).isBefore(today) && !isDone(it, it.date) && !isSkipped(it, it.date)
    }.sortedBy { it.date }

fun AppState.hasFutureSkips(task: Task, today: LocalDate): Boolean =
    skips.any { it.startsWith(task.id + "|") && !LocalDate.parse(it.substringAfter('|')).isBefore(today) }

// ───────────── changes ─────────────

fun AppState.setDone(task: Task, date: LocalDate, done: Boolean): AppState {
    if (done == isDone(task, date)) return this
    return if (done) copy(history = history + DoneRecord(task.id, task.title, date, task.repeating))
    else copy(history = history.filterNot { it.taskId == task.id && it.date == date })
}

// ───────────── statistics ─────────────

fun AppState.streak(today: LocalDate): Int {
    var n = 0
    for (i in 0 until 365) {
        val d = today.minusDays(i.toLong())
        val t = tasksOn(d)
        if (t.isEmpty()) continue
        if (t.all { isDone(it, d) }) n++
        else if (i > 0) break
    }
    return n
}

data class TaskStats(val done: Int, val total: Int, val current: Int, val best: Int) {
    val percent: Int get() = if (total == 0) 0 else (done * 100f / total).roundToInt()
}

fun AppState.taskStats(task: Task, today: LocalDate): TaskStats {
    var total = 0
    var done = 0
    var run = 0
    var best = 0
    var d = maxOf(task.date, today.minusDays(1095))
    while (!d.isAfter(today)) {
        if (task.occursOn(d) && !isSkipped(task, d)) {
            val ok = isDone(task, d)
            if (d.isBefore(today) || ok) {
                total++
                if (ok) { done++; run++; best = max(best, run) } else run = 0
            }
        }
        d = d.plusDays(1)
    }
    return TaskStats(done, total, run, best)
}

fun AppState.rateBetween(from: LocalDate, to: LocalDate): Float? {
    var planned = 0
    var done = 0
    var d = from
    while (!d.isAfter(to)) {
        val t = tasksOn(d)
        planned += t.size
        done += t.count { isDone(it, d) }
        d = d.plusDays(1)
    }
    return if (planned > 0) done.toFloat() / planned else null
}

fun weekStart(d: LocalDate, startDay: Int): LocalDate =
    d.minusDays(((d.dayOfWeek.value - startDay + 7) % 7).toLong())

fun AppState.dayKind(d: LocalDate, today: LocalDate): Int {
    if (d.isAfter(today)) return 0
    val t = tasksOn(d)
    if (t.isEmpty()) return 0
    val done = t.count { isDone(it, d) }
    return when {
        done == t.size -> 1
        done > 0 -> 2
        d == today -> 4
        else -> 3
    }
}

fun AppState.dayRate(d: LocalDate, today: LocalDate): Float? {
    if (d.isAfter(today)) return null
    val t = tasksOn(d)
    if (t.isEmpty()) return null
    val done = t.count { isDone(it, d) }
    if (d == today && done == 0) return null
    return done.toFloat() / t.size
}

fun AppState.taskDayRate(task: Task, d: LocalDate, today: LocalDate): Float? = when (taskDayKind(task, d, today)) {
    1 -> 1f
    3 -> 0f
    else -> null
}

fun AppState.taskDayKind(task: Task, d: LocalDate, today: LocalDate): Int {
    if (d.isAfter(today) || !task.occursOn(d)) return 0
    return when {
        isSkipped(task, d) -> 2
        isDone(task, d) -> 1
        d == today -> 4
        else -> 3
    }
}
