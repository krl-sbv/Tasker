package com.kirillshybaiev.dailytracker

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.AndroidViewModel
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JTextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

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

private val OLD_LOOKS = listOf(
    "ColorOS" to Glass(light = 52, refraction = 14, depth = 24, dispersion = 0, frost = 48, splay = 72, tint = 26, clear = 25),
    "iOS" to Glass(light = 70, refraction = 75, depth = 60, dispersion = 40, frost = 5, splay = 35, tint = 12, clear = 50),
    "HyperOS" to Glass(light = 58, refraction = 30, depth = 34, dispersion = 6, frost = 62, splay = 60, tint = 20, clear = 45),
    "One UI" to Glass(light = 38, refraction = 10, depth = 18, dispersion = 0, frost = 70, splay = 80, tint = 38, clear = 35),
    "OriginOS" to Glass(light = 75, refraction = 52, depth = 48, dispersion = 18, frost = 22, splay = 55, tint = 16, clear = 55),
    "HarmonyOS" to Glass(light = 88, refraction = 40, depth = 40, dispersion = 10, frost = 34, splay = 45, tint = 14, clear = 50),
    "Windows" to Glass(light = 25, refraction = 0, depth = 8, dispersion = 0, frost = 85, splay = 90, tint = 55, clear = 25)
)

private const val GLASS_VERSION = 4
private const val GLASS_PRESETS_VERSION = 3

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

// ═══════════════ Store ═══════════════

object Store {
    private val lock = Any()
    private val _flow = MutableStateFlow(AppState())
    val flow: StateFlow<AppState> get() = _flow
    @Volatile private var loaded = false
    private val io = Executors.newSingleThreadExecutor()
    private val scheduled = AtomicBoolean(false)

    fun init(ctx: Context) {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            val app = ctx.applicationContext
            Holidays.attach(app)
            Lang.load(app)
            _flow.value = read(app)
            Lang.applyLocale(_flow.value.language)
            loaded = true
        }
    }

    fun get(ctx: Context): AppState {
        init(ctx)
        return _flow.value
    }

    fun update(ctx: Context, raw: Boolean = false, f: (AppState) -> AppState): AppState {
        val app = ctx.applicationContext
        init(app)
        synchronized(lock) {
            val current = _flow.value
            val next = f(current).let { if (raw) it else stamped(current, it) }
            if (next != current) {
                _flow.value = next
                persist(app)
                if (!raw && next.marks !== current.marks && (next.sync.mode != SYNC_OFF || next.sync.gcal.isNotEmpty())) Sync.changed(app)
            }
            return next
        }
    }

    private fun persist(app: Context) {
        if (scheduled.getAndSet(true)) return
        io.execute {
            scheduled.set(false)
            try {
                val tmp = File(app.filesDir, "state.json.tmp")
                tmp.writeText(toJson(_flow.value, export = false))
                tmp.renameTo(File(app.filesDir, "state.json"))
            } catch (e: Exception) {
            }
        }
    }

    private fun read(app: Context): AppState {
        val f = File(app.filesDir, "state.json")
        if (f.exists()) parse(runCatching { f.readText() }.getOrNull())?.let { return it }
        val old = app.getSharedPreferences("tracker", Context.MODE_PRIVATE).getString("state", null)
        return parse(old) ?: AppState()
    }

    fun exportJson(ctx: Context, s: AppState = get(ctx)): String {
        val photo = runCatching {
            val f = File(ctx.applicationContext.filesDir, "pfp.jpg")
            if (f.exists()) android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP) else null
        }.getOrNull()
        return toJson(s, export = true, photo = photo)
    }

    fun hasSettings(json: String?): Boolean =
        runCatching { JSONObject(json ?: "").let { it.has("name") && it.has("theme") } }.getOrDefault(false)

    fun parsePhoto(json: String?): ByteArray? = runCatching {
        val b64 = JSONObject(json ?: "").optString("photo", "")
        if (b64.isBlank()) null else android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
    }.getOrNull()

    fun calendarJson(s: AppState, c: CalendarInfo): String {
        val own = s.tasks.filter { s.calendarOf(it).id == c.id }
        val ids = own.map { it.id }.toSet()
        val part = AppState(
            tasks = own, history = s.history.filter { it.taskId in ids },
            skips = s.skips.filter { it.substringBefore('|') in ids }.toSet(), calendars = listOf(c)
        )
        return toJson(part, export = true, settings = false)
    }

    private fun glassJson(g: Glass) = JSONObject().apply {
        put("on", g.on)
        put("angle", g.angle)
        put("light", g.light)
        put("refraction", g.refraction)
        put("depth", g.depth)
        put("dispersion", g.dispersion)
        put("frost", g.frost)
        put("splay", g.splay)
        put("tint", g.tint)
        put("clear", g.clear)
        put("ambient", g.ambient)
        put("tilt", g.tilt)
        put("style", g.style)
        put("styleBlack", g.styleBlack)
        put("v", GLASS_VERSION)
    }

    private fun parseGlass(o: JSONObject?): Glass {
        val d = Glass()
        if (o == null) return d
        val current = o.optInt("v", 1) >= GLASS_VERSION
        fun part(key: String, fallback: Int) = o.optInt(key, fallback).coerceIn(0, 100)
        val saved = Glass(
            on = o.optBoolean("on", d.on), angle = o.optInt("angle", d.angle).coerceIn(0, 359),
            light = part("light", d.light), refraction = part("refraction", d.refraction), depth = part("depth", d.depth),
            dispersion = part("dispersion", d.dispersion), frost = part("frost", d.frost),
            splay = part("splay", d.splay), tint = part("tint", d.tint),
            clear = part("clear", d.clear),
            ambient = if (current) part("ambient", d.ambient) else d.ambient, tilt = o.optBoolean("tilt", d.tilt),
            style = if (current) o.optInt("style", d.style).coerceIn(BACKDROP_OFF, BACKDROP_AURORA) else d.style,
            styleBlack = if (current) o.optInt("styleBlack", d.styleBlack).coerceIn(BACKDROP_OFF, BACKDROP_AURORA) else d.styleBlack
        )
        if (current || !saved.on || o.optInt("v", 1) >= GLASS_PRESETS_VERSION) return saved
        val name = OLD_LOOKS.firstOrNull { (_, l) -> l.copy(clear = saved.clear).sameLook(saved) }?.first ?: return saved
        return saved.withOs(name)
    }

    private fun parseCalendars(arr: JSONArray?): List<CalendarInfo> {
        val out = mutableListOf<CalendarInfo>()
        if (arr != null) for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out += CalendarInfo(
                o.optString("id", CAL_MAIN), o.optString("name", ""),
                if (o.has("color")) o.optInt("color") else null, o.optBoolean("visible", true)
            )
        }
        return withBuiltIns(out)
    }

    fun toJson(s: AppState, export: Boolean, photo: String? = null, settings: Boolean = true): String {
        val root = JSONObject()
        root.put("app", "DailyTracker")
        root.put("version", 2)
        if (settings) {
            root.put("name", s.name)
            root.put("theme", s.theme)
            root.put("springy", s.springy)
            root.put("showQuote", s.showQuote)
            root.put("weekStartDay", s.weekStartDay)
            root.put("country", s.country)
            root.put("showHolidays", s.showHolidays)
            root.put("nudgeOn", s.nudgeOn)
            root.put("reviewOn", s.reviewOn)
            root.put("pfp", s.pfpVersion)
            root.put("language", s.language)
            root.put("calView", s.calView)
            root.put("accent", s.accent)
            root.put("glass", glassJson(s.glass))
        }
        root.put("calendars", JSONArray().also { arr ->
            s.calendars.forEach { c ->
                arr.put(JSONObject().apply {
                    put("id", c.id)
                    put("name", c.name)
                    c.color?.let { put("color", it) }
                    put("visible", c.visible)
                })
            }
        })
        if (photo != null) root.put("photo", photo)
        if (!export) {
            root.put("onboarded", s.onboarded)
            root.put("tipsDone", s.tipsDone)
            root.put("hintSeen", s.hintSeen)
            root.put("seenMainSwipe", s.seenMainSwipe)
            root.put("seenInsightsSwipe", s.seenInsightsSwipe)
            root.put("links", JSONObject(s.links))
            root.put("sync", JSONObject().apply {
                put("mode", s.sync.mode); put("repo", s.sync.repo); put("url", s.sync.url); put("user", s.sync.user)
                put("token", s.sync.token); put("gcal", JSONArray(s.sync.gcal)); put("last", s.sync.last); put("error", s.sync.error)
            })
        }
        if (!export || !settings) {
            root.put("marks", JSONObject(s.marks))
            root.put("gone", JSONArray(s.gone.toList()))
        }
        root.put("tasks", JSONArray().also { arr ->
            s.tasks.forEach { t ->
                arr.put(JSONObject().apply {
                    put("id", t.id)
                    put("title", t.title)
                    put("description", t.description)
                    put("daily", t.repeating)
                    put("date", t.date.toString())
                    t.time?.let { put("time", it.toString()) }
                    t.color?.let { put("color", it) }
                    put("interval", t.interval)
                    put("weekdays", t.weekdays)
                    if (t.shifts.isNotEmpty()) put("shifts", t.shifts.joinToString(";") { "${it.first}:${it.second}" })
                    if (t.kind != Kind.TASK) put("kind", t.kind.name)
                    t.endTime?.let { put("end", it.toString()) }
                    if (t.spanDays > 0) put("span", t.spanDays)
                    if (t.unit != 0) put("unit", t.unit)
                    if (t.location.isNotBlank()) put("location", t.location)
                    put("alerts", t.alerts.joinToString(","))
                    t.deadline?.let { put("deadline", it.toString()) }
                    if (t.calendar != CAL_MAIN) put("calendar", t.calendar)
                })
            }
        })
        root.put("history", JSONArray().also { arr ->
            s.history.forEach { r ->
                arr.put(JSONObject().apply {
                    put("taskId", r.taskId)
                    put("title", r.title)
                    put("date", r.date.toString())
                    put("daily", r.repeating)
                })
            }
        })
        root.put("skips", JSONArray(s.skips.toList()))
        return if (export) root.toString(2) else root.toString()
    }

    fun parse(json: String?): AppState? {
        if (json.isNullOrBlank()) return null
        return try {
            val root = JSONObject(json)
            val tasks = mutableListOf<Task>()
            val arr = root.getJSONArray("tasks")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val kind = runCatching { Kind.valueOf(o.optString("kind", "TASK")) }.getOrDefault(Kind.TASK)
                val time = if (o.has("time")) LocalTime.parse(o.getString("time")) else null
                tasks += Task(
                    id = o.getString("id"),
                    title = o.getString("title"),
                    description = o.optString("description", ""),
                    repeating = o.optBoolean("daily", false),
                    date = LocalDate.parse(o.getString("date")),
                    time = time,
                    color = if (o.has("color")) o.getInt("color") else null,
                    interval = o.optInt("interval", 1).coerceAtLeast(1),
                    weekdays = o.optInt("weekdays", 0),
                    shifts = o.optString("shifts", "").split(';').filter { it.contains(':') }.mapNotNull {
                        runCatching { LocalDate.parse(it.substringBefore(':')) to it.substringAfter(':').toInt() }.getOrNull()
                    },
                    kind = kind,
                    endTime = if (o.has("end")) runCatching { LocalTime.parse(o.getString("end")) }.getOrNull() else null,
                    spanDays = o.optInt("span", 0).coerceIn(0, 60),
                    unit = o.optInt("unit", 0).coerceIn(0, 2),
                    location = o.optString("location", ""),
                    alerts = if (o.has("alerts")) o.getString("alerts").split(',').mapNotNull { it.trim().toIntOrNull() }
                        else if (time != null) listOf(0) else emptyList(),
                    deadline = if (o.has("deadline")) runCatching { LocalDate.parse(o.getString("deadline")) }.getOrNull() else null,
                    calendar = o.optString("calendar", if (kind == Kind.BIRTHDAY && !root.has("calendars")) CAL_BIRTHDAYS else CAL_MAIN)
                )
            }
            val history = mutableListOf<DoneRecord>()
            val h = root.optJSONArray("history")
            if (h != null) for (i in 0 until h.length()) {
                val o = h.getJSONObject(i)
                history += DoneRecord(o.getString("taskId"), o.getString("title"), LocalDate.parse(o.getString("date")), o.optBoolean("daily", false))
            }
            val skips = mutableSetOf<String>()
            val sk = root.optJSONArray("skips")
            if (sk != null) for (i in 0 until sk.length()) skips += sk.getString(i)

            val theme = if (root.has("theme")) root.getInt("theme") else {
                val oled = root.optBoolean("oled", false)
                when {
                    oled -> 3
                    !root.has("dark") -> 0
                    root.getBoolean("dark") -> 2
                    else -> 1
                }
            }
            AppState(
                tasks = tasks, history = history, skips = skips,
                name = root.optString("name", "Friend").ifBlank { "Friend" },
                theme = theme.coerceIn(0, 3),
                springy = root.optBoolean("springy", true),
                showQuote = root.optBoolean("showQuote", true),
                weekStartDay = root.optInt("weekStartDay", if (root.optBoolean("weekStartSunday", false)) 7 else 1).coerceIn(1, 7),
                country = root.optString("country", "AUTO").ifBlank { "AUTO" },
                language = root.optString("language", ""),
                tipsDone = root.optBoolean("tipsDone", root.optBoolean("onboarded", root.optBoolean("hintSeen", false))),
                onboarded = root.optBoolean("onboarded", root.optBoolean("hintSeen", false)),
                showHolidays = root.optBoolean("showHolidays", true),
                nudgeOn = root.optBoolean("nudgeOn", true),
                reviewOn = root.optBoolean("reviewOn", true),
                hintSeen = root.optBoolean("hintSeen", false),
                seenMainSwipe = root.optBoolean("seenMainSwipe", false),
                seenInsightsSwipe = root.optBoolean("seenInsightsSwipe", false),
                pfpVersion = root.optLong("pfp", 0L),
                calView = root.optInt("calView", 30).takeIf { it in setOf(0, 1, 3, 7, 30) } ?: 30,
                accent = root.optInt("accent", 1).coerceIn(0, ACCENT_COUNT - 1),
                calendars = parseCalendars(root.optJSONArray("calendars")),
                glass = parseGlass(root.optJSONObject("glass")),
                marks = root.optJSONObject("marks")?.let { m -> m.keys().asSequence().associateWith { m.optLong(it) } } ?: emptyMap(),
                gone = root.optJSONArray("gone")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet(),
                links = root.optJSONObject("links")?.let { m -> m.keys().asSequence().associateWith { m.optString(it) } } ?: emptyMap(),
                sync = root.optJSONObject("sync")?.let { o ->
                    SyncSettings(
                        o.optInt("mode", SYNC_OFF).coerceIn(SYNC_OFF, SYNC_GIT), o.optString("repo"), o.optString("url"),
                        o.optString("user"), o.optString("token"),
                        o.optJSONArray("gcal")?.let { a -> (0 until a.length()).map { a.optLong(it) } } ?: emptyList(),
                        o.optLong("last"), o.optString("error")
                    )
                } ?: SyncSettings()
            )
        } catch (e: Exception) {
            null
        }
    }
}

// ═══════════════ Strings ═══════════════

val LocalLang = compositionLocalOf { "en" }

object Lang {
    val all = listOf(
        "en" to "English", "es" to "Español", "de" to "Deutsch", "fr" to "Français", "it" to "Italiano",
        "pt" to "Português", "pl" to "Polski", "ru" to "Русский", "uk" to "Українська", "tr" to "Türkçe"
    )
    val codes = all.map { it.first }

    val deviceLocale: Locale = Locale.getDefault()

    @Volatile private var table: Map<String, List<String>> = emptyMap()

    fun load(ctx: Context) {
        if (table.isNotEmpty()) return
        table = runCatching {
            ctx.assets.open("translations.tsv").bufferedReader().useLines { lines ->
                lines.filter { it.isNotBlank() && !it.startsWith("#") }.associate {
                    val p = it.split('\t')
                    p[0] to p.drop(1)
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun nativeName(code: String) = all.firstOrNull { it.first == code }?.second ?: code

    fun resolve(setting: String): String {
        if (setting in codes) return setting
        return if (deviceLocale.language in codes) deviceLocale.language else "en"
    }

    fun applyLocale(setting: String) {
        Locale.setDefault(if (setting in codes) Locale.forLanguageTag(setting) else deviceLocale)
    }

    fun tr(lang: String, en: String): String {
        if (lang == "en") return en
        val i = codes.indexOf(lang) - 1
        if (i < 0) return en
        return table[en]?.getOrNull(i)?.takeIf { it.isNotBlank() } ?: en
    }

    fun fill(lang: String, en: String, vararg args: String): String =
        PLACEHOLDER.replace(tr(lang, en)) { m -> args.getOrNull(m.groupValues[1].toInt() - 1) ?: m.value }

    private val PLACEHOLDER = Regex("\\{(\\d)\\}")
}

@Composable
fun tx(en: String): String = Lang.tr(LocalLang.current, en)

// ═══════════════ Quotes ═══════════════

val QUOTES = listOf(
    "Small steps, taken daily, beat big plans never started.",
    "Done is better than perfect.",
    "You don't need motivation, just the next tiny action.",
    "Consistency is a quiet superpower.",
    "Today's effort is tomorrow's momentum.",
    "Don't break the chain.",
    "Start where you are. Use what you have.",
    "One checked box at a time.",
    "Discipline is choosing what you want most over what you want now.",
    "Progress, not perfection.",
    "Make today count.",
    "Focus on the next hour, not the whole year.",
    "Your future self is watching. Make them proud.",
    "Energy flows where attention goes.",
    "A little every day adds up to a lot.",
    "Show up first, feel ready later.",
    "Habits are votes for the person you want to become.",
    "The best time to start was yesterday. The next best is now.",
    "Be stubborn about the goal, flexible about the path.",
    "Tiny wins build big confidence.",
    "You are one routine away from a different life.",
    "Do it tired. Do it bored. Do it anyway.",
    "Clarity first, speed second.",
    "Finish the easy thing, then the hard thing feels closer.",
    "What you repeat, you become.",
    "Rest is part of the plan, not a break from it.",
    "Ten minutes is better than zero minutes.",
    "Slow progress is still progress.",
    "Win the morning, win the day.",
    "Your only competition is who you were yesterday.",
    "Plan it, then do it. Not the other way round.",
    "Doing is the best way to stop worrying.",
    "Low motivation days are where habits are built.",
    "Be proud of the streak, not afraid of breaking it.",
    "If it matters, schedule it.",
    "Less thinking about starting, more starting.",
    "Every expert once had day one.",
    "A good day is a day you kept your word to yourself.",
    "Keep the promise, even the small ones.",
    "Make it easy. Make it obvious. Make it happen.",
    "Momentum loves a small first step.",
    "Calm mind, clear list, steady hands.",
    "Don't wait for the perfect moment. Take the moment and make it perfect.",
    "Effort counts twice: once when you try, once when you finish.",
    "Today is a good day to be a little better.",
    "You can do hard things, one at a time.",
    "Your habits are your quiet autobiography.",
    "Start small, stay long.",
    "Be kind to yourself, then get back to it.",
    "Missed a day? Never miss twice.",
    "Focus is saying no to good ideas.",
    "The list gets shorter when you start.",
    "Make a little room for what matters.",
    "Courage is just starting while afraid.",
    "Quiet work, loud results.",
    "Today's tasks, tomorrow's freedom.",
    "Keep going. Future you says thanks.",
    "Build the day you want, one task at a time.",
    "Not all progress is visible. Keep trusting the process.",
    "Good habits don't need drama, just repetition.",
    "Begin before you feel ready."
)

// ═══════════════ Holidays ═══════════════

object Holidays {
    private var app: Context? = null
    private var codes: Set<String>? = null
    private val cache = HashMap<String, Map<Int, Map<LocalDate, String>>>()

    fun attach(c: Context) { app = c.applicationContext }

    private fun available(): Set<String> = codes ?: run {
        val found = app?.assets?.list("holidays")?.map { it.removeSuffix(".tsv") }?.toSet() ?: return emptySet()
        codes = found
        found
    }

    fun countryName(code: String): String {
        val n = Locale("", code).getDisplayCountry(Locale.getDefault())
        return if (n.isBlank()) code else n
    }

    fun allCountries(): List<Pair<String, String>> =
        available().map { it to countryName(it) }.sortedBy { it.second.lowercase() }

    @Synchronized
    fun forYear(code: String, y: Int): Map<LocalDate, String> {
        if (code.isEmpty()) return emptyMap()
        return cache.getOrPut(code) { load(code) }[y] ?: emptyMap()
    }

    private fun load(code: String): Map<Int, Map<LocalDate, String>> {
        val a = app ?: return emptyMap()
        return runCatching {
            a.assets.open("holidays/$code.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                val out = HashMap<Int, MutableMap<LocalDate, String>>()
                lines.forEach { line ->
                    val tab = line.indexOf('\t')
                    if (tab < 10) return@forEach
                    val date = LocalDate.parse(line.substring(0, tab))
                    out.getOrPut(date.year) { LinkedHashMap() }.putIfAbsent(date, line.substring(tab + 1))
                }
                out
            }
        }.getOrDefault(emptyMap())
    }
}

// ═══════════════ Reminders ═══════════════

object Reminders {
    const val CHANNEL = "task_reminders"
    const val CHANNEL_SUMMARY = "daily_summary"
    private const val CHANNEL_LIVE = "live_progress"
    private const val LIVE_ID = 9003
    const val ACTION_FIRE = "com.kirillshybaiev.dailytracker.FIRE"
    const val ACTION_DONE = "com.kirillshybaiev.dailytracker.DONE"
    const val ACTION_SNOOZE = "com.kirillshybaiev.dailytracker.SNOOZE"
    const val ACTION_NUDGE = "com.kirillshybaiev.dailytracker.NUDGE"
    const val ACTION_REVIEW = "com.kirillshybaiev.dailytracker.REVIEW"
    const val ACTION_MIDNIGHT = "com.kirillshybaiev.dailytracker.MIDNIGHT"
    private const val NUDGE_ID = 9001
    private const val REVIEW_ID = 9002

    fun ensureChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Task reminders", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_SUMMARY, "Evening nudge & weekly review", NotificationManager.IMPORTANCE_DEFAULT))
        nm.cancel(LIVE_ID)
        nm.deleteNotificationChannel(CHANNEL_LIVE)
    }

    fun canExact(c: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun pending(
        c: Context, action: String, key: String, id: String? = null, snooze: Boolean = false, occ: LocalDate? = null
    ): PendingIntent {
        val i = Intent(c, ReminderReceiver::class.java).setAction(action)
        if (id != null) i.putExtra("id", id)
        if (snooze) i.putExtra("snooze", true)
        if (occ != null) i.putExtra("occ", occ.toString())
        return PendingIntent.getBroadcast(
            c, (action + key).hashCode(), i,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    internal fun setAlarm(c: Context, millis: Long, pi: PendingIntent) {
        val am = c.getSystemService(AlarmManager::class.java)
        if (canExact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, pi)
    }

    private fun millis(at: LocalDateTime) = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    // ───────── task reminders ─────────

    fun nextFire(task: Task, state: AppState, now: LocalDateTime): Pair<LocalDateTime, LocalDate>? {
        if (task.alerts.isEmpty()) return null
        val at = task.time ?: LocalTime.of(9, 0)
        val maxBefore = task.alerts.maxOrNull()?.toLong() ?: 0L
        val first = now.toLocalDate()
        val last = first.plusDays(400L + maxBefore / 1440L + 1L)
        var best: Pair<LocalDateTime, LocalDate>? = null
        var d = first
        while (!d.isAfter(last)) {
            val start = d.atTime(at)
            val b = best
            if (b != null && start.minusMinutes(maxBefore).isAfter(b.first)) break
            if (task.occursOn(d) && !state.isSkipped(task, d) && !(task.isTask && state.isDone(task, d))) {
                for (a in task.alerts) {
                    val f = start.minusMinutes(a.toLong())
                    val cur = best
                    if (f.isAfter(now) && (cur == null || f.isBefore(cur.first))) best = f to d
                }
            }
            d = d.plusDays(1)
        }
        return best
    }

    fun schedule(c: Context, task: Task) {
        val next = nextFire(task, Store.get(c), LocalDateTime.now()) ?: return
        setAlarm(c, millis(next.first), pending(c, ACTION_FIRE, task.id, task.id, occ = next.second))
    }

    fun cancel(c: Context, task: Task) {
        c.getSystemService(AlarmManager::class.java).cancel(pending(c, ACTION_FIRE, task.id, task.id))
    }

    // ───────── evening nudge + weekly review ─────────

    private fun nudgeAt(d: LocalDate): LocalDateTime {
        val r = kotlin.random.Random(d.toEpochDay() * 7919L + 13L)
        return d.atTime(19, r.nextInt(60), r.nextInt(60))
    }

    fun scheduleNudge(c: Context, s: AppState) {
        val pi = pending(c, ACTION_NUDGE, "nudge")
        if (!s.nudgeOn) { c.getSystemService(AlarmManager::class.java).cancel(pi); return }
        var d = LocalDate.now()
        var at = nudgeAt(d)
        if (!at.isAfter(LocalDateTime.now())) { d = d.plusDays(1); at = nudgeAt(d) }
        setAlarm(c, millis(at), pi)
    }

    fun scheduleReview(c: Context, s: AppState) {
        val pi = pending(c, ACTION_REVIEW, "review")
        if (!s.reviewOn) { c.getSystemService(AlarmManager::class.java).cancel(pi); return }
        val reviewDay = DayOfWeek.of((s.weekStartDay + 5) % 7 + 1)
        var d = LocalDate.now()
        var at = d.atTime(19, 0)
        var guard = 0
        while ((d.dayOfWeek != reviewDay || !at.isAfter(LocalDateTime.now())) && guard < 14) {
            d = d.plusDays(1)
            at = d.atTime(19, 0)
            guard++
        }
        setAlarm(c, millis(at), pi)
    }

    fun scheduleMidnight(c: Context) {
        val at = LocalDate.now().plusDays(1).atTime(0, 0, 10)
        val pi = pending(c, ACTION_MIDNIGHT, "midnight")
        val am = c.getSystemService(AlarmManager::class.java)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis(at), pi)
    }

    fun scheduleAll(c: Context, s: AppState) {
        scheduleMidnight(c)
        s.tasks.forEach { schedule(c, it) }
        scheduleNudge(c, s)
        scheduleReview(c, s)
    }

    // ───────── notifications ─────────

    internal fun notifyTask(c: Context, task: Task, occ: LocalDate) {
        val lang = Lang.resolve(Store.get(c).language)
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val snooze = Notification.Action.Builder(
            Icon.createWithResource(c, R.drawable.ic_stat_snooze), "Snooze 10 min",
            pending(c, ACTION_SNOOZE, task.id, task.id, occ = occ)
        ).build()
        val day = if (occ == LocalDate.now()) Lang.tr(lang, "Today")
            else "${occ.dayOfWeek.getDisplayName(JTextStyle.SHORT, Locale.getDefault())} ${occ.dayOfMonth} " +
                occ.month.getDisplayName(JTextStyle.SHORT, Locale.getDefault())
        val text = when (task.kind) {
            Kind.TASK -> task.description.ifBlank { if (task.repeating) "Repeating task – not done yet" else "Task reminder" }
            Kind.EVENT -> listOfNotNull(day, task.timeRange() ?: Lang.tr(lang, "All day"), task.location.ifBlank { null })
                .joinToString(" · ")
            Kind.BIRTHDAY -> {
                val age = occ.year - task.date.year
                listOfNotNull(Lang.tr(lang, "Birthday"), day, if (age > 0) "$age" else null).joinToString(" · ")
            }
        }
        val b = Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_check)
            .setContentTitle(task.title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
        if (task.isTask) {
            b.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(c, R.drawable.ic_stat_check), "Done",
                    pending(c, ACTION_DONE, task.id, task.id, occ = occ)
                ).build()
            )
        }
        b.addAction(snooze)
        c.getSystemService(NotificationManager::class.java).notify(task.id.hashCode(), b.build())
    }

    internal fun notifySummary(c: Context, id: Int, title: String, text: String) {
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(c, CHANNEL_SUMMARY)
            .setSmallIcon(R.drawable.ic_stat_check)
            .setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).build()
        c.getSystemService(NotificationManager::class.java).notify(id, n)
    }

    internal fun snooze(c: Context, task: Task, occ: LocalDate) {
        setAlarm(
            c, System.currentTimeMillis() + 10 * 60_000L,
            pending(c, ACTION_FIRE, task.id + "snooze", task.id, snooze = true, occ = occ)
        )
    }

    internal fun nudgeText(s: AppState, today: LocalDate): String? {
        val left = s.tasksOn(today).filter { !s.isDone(it, today) }
        if (left.isEmpty()) return null
        val names = left.take(3).joinToString(", ") { it.title } + if (left.size > 3) "…" else ""
        return "${left.size} ${if (left.size == 1) "task" else "tasks"} left today: $names"
    }

    internal fun reviewText(s: AppState, today: LocalDate): String? {
        val start = weekStart(today, s.weekStartDay)
        val rate = s.rateBetween(start, today) ?: return null
        val last = s.rateBetween(start.minusDays(7), start.minusDays(1))
        val pct = (rate * 100).roundToInt()
        val trend = last?.let {
            val d = ((rate - it) * 100).roundToInt()
            when {
                d >= 3 -> " That's up $d points from last week."
                d <= -3 -> " That's down ${-d} points from last week."
                else -> " About the same as last week."
            }
        } ?: ""
        return "You finished $pct% of your tasks this week.$trend"
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val id = intent.getStringExtra("id")
        val today = LocalDate.now()
        val occ = intent.getStringExtra("occ")?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today
        when (intent.action) {
            Reminders.ACTION_FIRE -> {
                val s = Store.get(c)
                val task = s.tasks.find { it.id == id } ?: return
                if (task.occursOn(occ) && !s.isSkipped(task, occ) && !(task.isTask && s.isDone(task, occ))) {
                    Reminders.notifyTask(c, task, occ)
                }
                if (!intent.getBooleanExtra("snooze", false)) Reminders.schedule(c, task)
            }
            Reminders.ACTION_MIDNIGHT -> {
                val s = Store.get(c)
                Reminders.scheduleAll(c, s)
                TasksWidget.refresh(c)
            }
            Reminders.ACTION_DONE -> {
                Store.update(c) { s -> s.tasks.find { it.id == id }?.let { s.setDone(it, occ, true) } ?: s }
                c.getSystemService(NotificationManager::class.java).cancel(id.hashCode())
                TasksWidget.refresh(c)
            }
            Reminders.ACTION_SNOOZE -> {
                val task = Store.get(c).tasks.find { it.id == id } ?: return
                c.getSystemService(NotificationManager::class.java).cancel(id.hashCode())
                Reminders.snooze(c, task, occ)
            }
            Reminders.ACTION_NUDGE -> {
                val s = Store.get(c)
                Reminders.nudgeText(s, today)?.let { Reminders.notifySummary(c, 9001, "Evening check-in", it) }
                Reminders.scheduleNudge(c, s)
            }
            Reminders.ACTION_REVIEW -> {
                val s = Store.get(c)
                Reminders.reviewText(s, today)?.let { Reminders.notifySummary(c, 9002, "Your week in review", it) }
                Reminders.scheduleReview(c, s)
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        Reminders.ensureChannels(c)
        Reminders.scheduleAll(c, Store.get(c))
        TasksWidget.refresh(c)
    }
}

// ═══════════════ TrackerViewModel ═══════════════

class TrackerViewModel(app: Application) : AndroidViewModel(app) {
    init { Store.init(app) }

    val state: StateFlow<AppState> = Store.flow
    private val ctx: Context = app.applicationContext

    private val bg = Executors.newSingleThreadExecutor()
    private val refreshPending = AtomicBoolean(false)

    init {
        bg.execute {
            Reminders.ensureChannels(ctx)
            TasksWidget.refresh(ctx)
        }
    }

    private fun mutate(f: (AppState) -> AppState): AppState {
        val s = Store.update(ctx, f = f)
        if (!refreshPending.getAndSet(true)) {
            bg.execute {
                refreshPending.set(false)
                TasksWidget.refresh(ctx)
                }
        }
        return s
    }

    // ───────── tasks ─────────

    fun toggleDone(task: Task, date: LocalDate): (() -> Unit)? {
        val wasDone = state.value.isDone(task, date)
        mutate { it.setDone(task, date, !wasDone) }
        val undo: () -> Unit = { mutate { s -> s.setDone(task, date, true) } }
        return if (wasDone) undo else null
    }

    fun saveTask(t: Task) {
        mutate { s ->
            val old = s.tasks.find { it.id == t.id }
            s.copy(
                tasks = if (old != null) s.tasks.map { if (it.id == t.id) t else it } else s.tasks + t,
                calendars = if (old?.calendar == t.calendar) s.calendars
                else s.calendars.map { if (it.id == t.calendar) it.copy(visible = true) else it }
            )
        }
        Reminders.cancel(ctx, t)
        Reminders.schedule(ctx, t)
    }

    fun updateTask(t: Task) {
        if (state.value.tasks.none { it.id == t.id }) return
        saveTask(t)
    }

    fun deleteTask(t: Task): () -> Unit {
        val index = state.value.tasks.indexOfFirst { it.id == t.id }
        Reminders.cancel(ctx, t)
        mutate { s -> s.copy(tasks = s.tasks.filter { it.id != t.id }) }
        return {
            mutate { s ->
                if (s.tasks.any { it.id == t.id }) s
                else s.copy(tasks = s.tasks.toMutableList().also { it.add(index.coerceIn(0, it.size), t) })
            }
            Reminders.schedule(ctx, t)
        }
    }

    fun reorder(fromId: String, toId: String) {
        mutate { s ->
            val list = s.tasks.toMutableList()
            val a = list.indexOfFirst { it.id == fromId }
            val b = list.indexOfFirst { it.id == toId }
            if (a < 0 || b < 0 || a == b) s else { list.add(b, list.removeAt(a)); s.copy(tasks = list) }
        }
    }

    // ───────── skip / pause / dismiss ─────────

    fun skip(task: Task, date: LocalDate): () -> Unit {
        val key = "${task.id}|$date"
        val had = key in state.value.skips
        mutate { it.copy(skips = it.skips + key) }
        Reminders.schedule(ctx, task)
        return {
            mutate { s -> s.copy(skips = if (had) s.skips else s.skips - key) }
            Reminders.schedule(ctx, task)
        }
    }

    fun skipDays(task: Task, dates: List<LocalDate>): () -> Unit {
        val before = state.value
        val keys = dates.filter { !before.isDone(task, it) }.map { "${task.id}|$it" }.toSet() - before.skips
        mutate { it.copy(skips = it.skips + keys) }
        Reminders.schedule(ctx, task)
        return {
            mutate { s -> s.copy(skips = s.skips - keys) }
            Reminders.schedule(ctx, task)
        }
    }

    fun moveToTomorrow(task: Task, from: LocalDate): () -> Unit =
        moveTo(task, from, (if (task.repeating) from else maxOf(task.date, LocalDate.now())).plusDays(1))

    fun moveTo(task: Task, from: LocalDate, to: LocalDate): () -> Unit {
        if (!task.repeating) {
            val old = task
            saveTask(task.movedTo(to))
            return { saveTask(old) }
        }
        val copy = task.copy(id = java.util.UUID.randomUUID().toString(), repeating = false, date = to, shifts = emptyList())
        val key = "${task.id}|$from"
        val had = key in state.value.skips
        mutate { it.copy(skips = it.skips + key, tasks = it.tasks + copy) }
        Reminders.schedule(ctx, task); Reminders.schedule(ctx, copy)
        return {
            mutate { s -> s.copy(skips = if (had) s.skips else s.skips - key, tasks = s.tasks.filter { it.id != copy.id }) }
            Reminders.cancel(ctx, copy); Reminders.schedule(ctx, task)
        }
    }

    fun shiftSchedule(task: Task, days: Int = 1): () -> Unit {
        val today = LocalDate.now()
        val from = if (state.value.isDone(task, today)) today.plusDays(1) else today
        val old = task
        saveTask(task.copy(shifts = task.shifts + (from to days)))
        return { saveTask(old) }
    }

    fun dismissOverdue(tasks: List<Task>): () -> Unit {
        val keys = tasks.map { "${it.id}|${it.date}" }.toSet()
        mutate { it.copy(skips = it.skips + keys) }
        return { mutate { s -> s.copy(skips = s.skips - keys) } }
    }

    fun pauseUntil(task: Task, end: LocalDate): () -> Unit {
        val before = state.value
        val keys = mutableSetOf<String>()
        var d = LocalDate.now()
        var n = 0
        while (!d.isAfter(end) && n < 400) {
            if (task.occursOn(d) && !before.isDone(task, d)) keys += "${task.id}|$d"
            d = d.plusDays(1)
            n++
        }
        keys -= before.skips
        mutate { it.copy(skips = it.skips + keys) }
        Reminders.schedule(ctx, task)
        return {
            mutate { s -> s.copy(skips = s.skips - keys) }
            Reminders.schedule(ctx, task)
        }
    }

    fun resume(task: Task): () -> Unit {
        val today = LocalDate.now()
        val removed = state.value.skips
            .filter { it.startsWith(task.id + "|") && !LocalDate.parse(it.substringAfter('|')).isBefore(today) }.toSet()
        mutate { it.copy(skips = it.skips - removed) }
        Reminders.schedule(ctx, task)
        return {
            mutate { s -> s.copy(skips = s.skips + removed) }
            Reminders.schedule(ctx, task)
        }
    }

    // ───────── calendars ─────────

    fun saveCalendar(c: CalendarInfo) {
        mutate { s ->
            s.copy(calendars = if (s.calendars.any { it.id == c.id }) s.calendars.map { if (it.id == c.id) c else it } else s.calendars + c)
        }
    }

    fun toggleCalendar(id: String) {
        mutate { s -> s.copy(calendars = s.calendars.map { if (it.id == id) it.copy(visible = !it.visible) else it }) }
    }

    fun deleteCalendar(c: CalendarInfo, keepItems: Boolean): () -> Unit {
        val own = state.value.tasks.filter { it.calendar == c.id }
        val ids = own.map { it.id }.toSet()
        if (!keepItems) own.forEach { Reminders.cancel(ctx, it) }
        mutate { s ->
            s.copy(
                calendars = s.calendars.filter { it.id != c.id },
                tasks = if (keepItems) s.tasks.map { if (it.id in ids) it.copy(calendar = CAL_MAIN) else it }
                else s.tasks.filter { it.id !in ids }
            )
        }
        return {
            mutate { s ->
                val kept = s.tasks.map { if (it.id in ids) it.copy(calendar = c.id) else it }
                val have = kept.map { it.id }.toSet()
                s.copy(calendars = withBuiltIns(s.calendars + c), tasks = kept + own.filter { it.id !in have })
            }
            own.forEach { Reminders.schedule(ctx, it) }
        }
    }

    // ───────── settings ─────────

    fun setName(name: String) { mutate { it.copy(name = name) } }
    fun bumpPhoto() { mutate { it.copy(pfpVersion = System.currentTimeMillis()) } }
    fun setTheme(theme: Int) { mutate { it.copy(theme = theme) } }
    fun setSpringy(on: Boolean) { mutate { it.copy(springy = on) } }
    fun setAccent(i: Int) { mutate { it.copy(accent = i) } }
    fun setShowQuote(on: Boolean) { mutate { it.copy(showQuote = on) } }
    fun setShowHolidays(on: Boolean) { mutate { it.copy(showHolidays = on) } }
    fun markHintSeen() { mutate { it.copy(hintSeen = true) } }
    fun markMainSwipeSeen() { mutate { it.copy(seenMainSwipe = true) } }
    fun markInsightsSwipeSeen() { mutate { it.copy(seenInsightsSwipe = true) } }

    fun setCountry(code: String) { mutate { it.copy(country = code) } }
    fun setLanguage(code: String) {
        Lang.applyLocale(code)
        mutate { it.copy(language = code) }
        TasksWidget.refresh(ctx)
    }
    fun markTipsDone() { mutate { it.copy(tipsDone = true) } }
    fun markOnboarded() { mutate { it.copy(onboarded = true, hintSeen = true, seenMainSwipe = true) } }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    fun setGlass(g: Glass) { mutate { it.copy(glass = g) } }
    fun setCalView(v: Int) { mutate { it.copy(calView = v) } }

    fun setWeekStart(day: Int) {
        val s = mutate { it.copy(weekStartDay = day) }
        Reminders.scheduleReview(ctx, s)
    }

    fun setNudge(on: Boolean) {
        val s = mutate { it.copy(nudgeOn = on) }
        Reminders.scheduleNudge(ctx, s)
    }

    fun setReview(on: Boolean) {
        val s = mutate { it.copy(reviewOn = on) }
        Reminders.scheduleReview(ctx, s)
    }

    // ───────── data ─────────

    fun importMerge(imported: AppState, withSettings: Boolean = false, photo: ByteArray? = null) {
        val s = mutate { cur ->
            val merged = cur.copy(
                tasks = (cur.tasks + imported.tasks).distinctBy { it.id },
                history = (cur.history + imported.history).distinct(),
                skips = cur.skips + imported.skips,
                calendars = withBuiltIns(cur.calendars + imported.calendars)
            )
            if (!withSettings) merged else merged.copy(
                name = imported.name, theme = imported.theme, springy = imported.springy, showQuote = imported.showQuote,
                weekStartDay = imported.weekStartDay, country = imported.country, language = imported.language,
                glass = imported.glass, showHolidays = imported.showHolidays, accent = imported.accent,
                nudgeOn = imported.nudgeOn, reviewOn = imported.reviewOn
            )
        }
        if (withSettings) {
            Lang.applyLocale(s.language)
            if (photo != null && photo.isNotEmpty()) {
                runCatching { File(ctx.filesDir, "pfp.jpg").writeBytes(photo) }
                mutate { it.copy(pfpVersion = System.currentTimeMillis()) }
            }
        }
        Reminders.scheduleAll(ctx, s)
    }

    fun resetData() {
        state.value.tasks.forEach { Reminders.cancel(ctx, it) }
        mutate { it.copy(tasks = emptyList(), history = emptyList(), skips = emptySet()) }
    }
}

// ═══════════════ BitmapWidgets ═══════════════

open class BitmapWidget(private val kind: Int) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { render(context, manager, it, kind) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: android.os.Bundle) {
        render(context, manager, id, kind)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach { WidgetPrefs.remove(context, it) }
    }

    companion object {
        const val CALENDAR = 0
        const val HEATMAP = 1

        fun render(c: Context, mgr: AppWidgetManager, id: Int, kind: Int) {
            val o = mgr.getAppWidgetOptions(id)
            val landscape = c.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val w = o.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
                .takeIf { it > 0 } ?: 250
            val h = o.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
                .takeIf { it > 0 } ?: 250
            val look = WidgetPrefs.look(c, id)
            val bmp = if (kind == CALENDAR) WidgetBitmaps.calendar(c, look, w, h) else WidgetBitmaps.heatmap(c, look, w, h)
            val views = RemoteViews(c.packageName, R.layout.widget_image)
            views.setImageViewBitmap(R.id.widget_image, bmp)
            views.setOnClickPendingIntent(
                R.id.widget_image,
                PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            )
            mgr.updateAppWidget(id, views)
        }
    }
}

class CalendarWidget : BitmapWidget(CALENDAR)
class InsightsWidget : BitmapWidget(HEATMAP)

object WidgetBitmaps {
    private val GREEN = 0xFF2FC56F.toInt()
    private val RED = 0xFFF2474E.toInt()

    private class Art(val bmp: Bitmap, val cv: Canvas, val sc: Float) {
        val w get() = bmp.width.toFloat()
        val h get() = bmp.height.toFloat()
    }

    fun cornerDp(c: Context): Float {
        if (Build.VERSION.SDK_INT < 31) return 24f
        val px = runCatching { c.resources.getDimension(android.R.dimen.system_app_widget_background_radius) }.getOrNull() ?: return 24f
        return (px / c.resources.displayMetrics.density).coerceIn(14f, 32f)
    }

    private fun art(c: Context, wDp: Int, hDp: Int, bg: Int): Art {
        val sc = min(c.resources.displayMetrics.density, 1100f / max(wDp, hDp))
        val bmp = Bitmap.createBitmap(max(1, (wDp * sc).toInt()), max(1, (hDp * sc).toInt()), Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val r = cornerDp(c) * sc
        val box = RectF(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat())
        cv.drawRoundRect(box, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg })
        if ((bg ushr 24) in 1..254) {
            box.inset(sc * 0.7f, sc * 0.7f)
            cv.drawRoundRect(box, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = sc * 1.4f
                shader = android.graphics.LinearGradient(
                    0f, 0f, box.right, box.bottom, intArrayOf(0xB3FFFFFF.toInt(), 0x1AFFFFFF, 0x73FFFFFF), floatArrayOf(0f, 0.5f, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
            })
        }
        return Art(bmp, cv, sc)
    }

    private fun paint(color: Int, size: Float, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT, medium: Boolean = false) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            textAlign = align
            typeface = when {
                bold -> Typeface.create("sans-serif", Typeface.BOLD)
                medium -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
                else -> Typeface.create("sans-serif", Typeface.NORMAL)
            }
        }

    private fun Canvas.centered(text: String, cx: Float, cy: Float, p: Paint) {
        val fm = p.fontMetrics
        drawText(text, cx, cy - (fm.ascent + fm.descent) / 2f, p)
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private fun ring(color: Int, width: Float, round: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = width
        if (round) strokeCap = Paint.Cap.ROUND
    }

    private fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    private fun mix(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        fun ch(sh: Int) = (((a ushr sh) and 0xFF) + (((b ushr sh) and 0xFF) - ((a ushr sh) and 0xFF)) * k).roundToInt().coerceIn(0, 255)
        return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun zero(p: WidgetPalette) = alpha(p.partial, 0x8C)

    private fun rateColor(p: WidgetPalette, r: Float) = mix(zero(p), GREEN, r)

    fun progressRing(c: Context, p: WidgetPalette, accent: Int, done: Int, total: Int, sizeDp: Float, fs: Float): Bitmap {
        val sc = c.resources.displayMetrics.density
        val px = max(1, (sizeDp * sc).toInt())
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val sw = 4.5f * sc
        val box = RectF(sw / 2f, sw / 2f, px - sw / 2f, px - sw / 2f)
        cv.drawArc(box, 0f, 360f, false, ring(p.faint, sw))
        val f = if (total > 0) done.toFloat() / total else 0f
        val col = if (total > 0 && done >= total) GREEN else accent
        if (f > 0f) cv.drawArc(box, -90f, 360f * f, false, ring(col, sw, round = true))
        cv.centered(if (total > 0 && done >= total) "✓" else "$done", px / 2f, px / 2f, paint(p.text, px * 0.3f * fs.coerceIn(0.8f, 1.3f), bold = true, align = Paint.Align.CENTER))
        return bmp
    }

    fun calendar(c: Context, look: WidgetLook, wDp: Int, hDp: Int): Bitmap {
        val s = Store.get(c)
        val p = WidgetStyle.palette(c, look)
        val accent = WidgetStyle.accent(c, p, s)
        val onAccent = if (android.graphics.Color.luminance(accent) > 0.55f) 0xFF111114.toInt() else 0xFFFFFFFF.toInt()
        val fs = look.fontScale
        val today = LocalDate.now()
        val a = art(c, wDp, hDp, p.bgColor)
        val sc = a.sc
        val pad = 18 * sc
        val ym = YearMonth.from(today)
        val lang = Lang.resolve(s.language)

        val name = ym.month.getDisplayName(JTextStyle.FULL_STANDALONE, Locale.getDefault()).replaceFirstChar { it.titlecase(Locale.getDefault()) }
        val titleP = paint(p.text, 21 * sc * fs, bold = true)
        val base = pad + 20 * sc * fs
        a.cv.drawText(name, pad, base, titleP)
        a.cv.drawText(" ${ym.year}", pad + titleP.measureText(name), base, paint(p.secondary, 21 * sc * fs))

        val streak = s.streak(today)
        if (streak > 0) {
            val label = "$streak ${Lang.tr(lang, "day streak")}"
            val lp = paint(accent, 11 * sc * fs, medium = true, align = Paint.Align.CENTER)
            val tw = lp.measureText(label)
            val ph = 22 * sc * fs
            val pw = tw + 20 * sc
            val r = RectF(a.w - pad - pw, base - ph * 0.78f, a.w - pad, base + ph * 0.22f)
            a.cv.drawRoundRect(r, ph / 2f, ph / 2f, fill(alpha(accent, 0x24)))
            a.cv.centered(label, r.centerX(), r.centerY(), lp)
        }

        val colW = (a.w - 2 * pad) / 7f
        val labelPaint = paint(p.secondary, 11 * sc * fs, medium = true, align = Paint.Align.CENTER)
        val start = s.weekStartDay
        val order = DayOfWeek.values().let { v -> v.drop(start - 1) + v.take(start - 1) }
        val labelsY = pad + 50 * sc * fs
        order.forEachIndexed { i, d ->
            a.cv.centered(d.getDisplayName(JTextStyle.NARROW, Locale.getDefault()), pad + colW * (i + 0.5f), labelsY, labelPaint)
        }

        val top = labelsY + 10 * sc * fs
        val rowH = (a.h - pad * 0.7f - top) / 6f
        val diameter = min(colW, rowH) * 0.82f * look.iconScale.coerceIn(0.5f, 1.15f)
        val numPaint = paint(p.text, diameter * 0.4f, align = Paint.Align.CENTER)
        val pastPaint = paint(p.secondary, diameter * 0.4f, align = Paint.Align.CENTER)
        val todayPaint = paint(onAccent, diameter * 0.42f, bold = true, align = Paint.Align.CENTER)
        val offset = (ym.atDay(1).dayOfWeek.value - start + 7) % 7
        val dot = max(1.6f * sc, diameter * 0.055f)
        for (day in 1..ym.lengthOfMonth()) {
            val date = ym.atDay(day)
            val idx = offset + day - 1
            val cx = pad + colW * (idx % 7 + 0.5f)
            val cy = top + rowH * (idx / 7 + 0.5f)
            if (date == today) {
                a.cv.drawCircle(cx, cy, diameter / 2f, fill(accent))
                a.cv.centered("$day", cx, cy, todayPaint)
                continue
            }
            a.cv.centered("$day", cx, cy - diameter * 0.04f, if (date.isBefore(today)) pastPaint else numPaint)
            val r = s.dayRate(date, today)
            if (r != null) a.cv.drawCircle(cx, cy + diameter * 0.3f, dot, fill(rateColor(p, r)))
        }
        return a.bmp
    }

    fun heatmap(c: Context, look: WidgetLook, wDp: Int, hDp: Int): Bitmap {
        val s = Store.get(c)
        val p = WidgetStyle.palette(c, look)
        val fs = look.fontScale
        val today = LocalDate.now()
        val weeks = look.weeks.coerceIn(1, 52)
        val task = if (look.source == "overview") null else s.tasks.find { it.id == look.source && it.repeating }
        val a = art(c, wDp, hDp, p.bgColor)
        val sc = a.sc
        val pad = 18 * sc
        val lang = Lang.resolve(s.language)

        val first = weekStart(today, s.weekStartDay).minusWeeks((weeks - 1).toLong())
        val rates = Array(weeks * 7) { i ->
            val day = first.plusDays(i.toLong())
            if (task == null) s.dayRate(day, today) else s.taskDayRate(task, day, today)
        }
        val counted = rates.filterNotNull()
        val rate = if (counted.isEmpty()) "–" else "${(counted.average() * 100).roundToInt()}%"

        val titleP = paint(p.text, 17 * sc * fs, bold = true)
        val title = task?.title ?: Lang.tr(lang, "Overview")
        val rateP = paint(p.text, 22 * sc * fs, bold = true, align = Paint.Align.RIGHT)
        val maxTitle = a.w - 2 * pad - rateP.measureText("100%") - 12 * sc
        var shown = title
        while (shown.length > 1 && titleP.measureText(shown) > maxTitle) shown = shown.dropLast(2) + "…"
        a.cv.drawText(shown, pad, pad + 15 * sc * fs, titleP)
        a.cv.drawText("$weeks ${Lang.tr(lang, "weeks")}", pad, pad + 32 * sc * fs, paint(p.secondary, 11.5f * sc * fs))
        a.cv.drawText(rate, a.w - pad, pad + 19 * sc * fs, rateP)

        val lp = paint(p.secondary, 10.5f * sc * fs)
        val legendH = 12 * sc * fs
        val legendGap = 10 * sc

        val areaTop = pad + 42 * sc * fs
        val areaBottom = a.h - pad
        val gap = 3.2f * sc
        val availW = a.w - 2 * pad
        val availH = areaBottom - areaTop - legendGap - legendH
        val cell = max(2 * sc, min((availW - gap * (weeks - 1)) / weeks, (availH - gap * 6) / 7f))
        val gridW = weeks * cell + (weeks - 1) * gap
        val gridH = 7 * cell + 6 * gap
        val blockH = gridH + legendGap + legendH
        val x0 = (a.w - gridW) / 2f
        val y0 = areaTop + (areaBottom - areaTop - blockH) / 2f
        val corner = cell * 0.3f
        for (col in 0 until weeks) {
            for (row in 0 until 7) {
                val i = col * 7 + row
                val day = first.plusDays(i.toLong())
                val color = rates[i]?.let { rateColor(p, it) } ?: p.faint
                val x = x0 + col * (cell + gap)
                val y = y0 + row * (cell + gap)
                val r = RectF(x, y, x + cell, y + cell)
                a.cv.drawRoundRect(r, corner, corner, fill(color))
                if (day == today) {
                    val inset = -max(1.2f * sc, cell * 0.1f)
                    val rr = RectF(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset)
                    a.cv.drawRoundRect(rr, corner * 1.3f, corner * 1.3f, ring(p.text, max(1.2f * sc, cell * 0.09f)))
                }
            }
        }

        var x = x0
        val y = y0 + gridH + legendGap + legendH * 0.8f
        a.cv.drawText("0%", x, y, lp)
        x += lp.measureText("0%") + 6 * sc
        for (k in 0..4) {
            a.cv.drawRoundRect(RectF(x, y - 8.5f * sc * fs, x + 8.5f * sc, y), 2.5f * sc, 2.5f * sc, fill(rateColor(p, k / 4f)))
            x += 11 * sc
        }
        a.cv.drawText("100%", x + 3 * sc, y, lp)
        return a.bmp
    }
}

// ═══════════════ TasksWidget ═══════════════

class WidgetPalette(
    val bgColor: Int, val text: Int, val secondary: Int,
    val divider: Int, val ring: Int, val primary: Int, val onPrimary: Int,
    val faint: Int, val partial: Int
)

data class WidgetLook(
    val bg: Int = 1, val blur: Int = 60, val textMode: Int = 0,
    val fontScale: Float = 1f, val iconScale: Float = 1f,
    val clockSize: Int = 56, val weeks: Int = 12, val source: String = "overview"
)

object WidgetStyle {
    val names = listOf("Light", "Dark", "Black", "Transparent", "Glass")
    const val TRANSPARENT = 3
    const val GLASS = 4

    fun accent(c: Context, p: WidgetPalette, s: AppState = Store.get(c)): Int {
        val darkBg = android.graphics.Color.luminance(p.text) > 0.5f
        return accentColor(c, s.accent, darkBg).toArgb()
    }

    fun isNight(c: Context) =
        (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun lightOnDark(textColor: Boolean) = if (textColor) WidgetPalette(
        0, 0xFFF5F5F7.toInt(), 0xFFC9C9D2.toInt(), 0x40FFFFFF, 0xFFE4E4EA.toInt(), 0xFFFFFFFF.toInt(),
        0xFF111111.toInt(), 0x33FFFFFF, 0xFFB4B4BE.toInt()
    ) else WidgetPalette(
        0, 0xFF111111.toInt(), 0xFF45454D.toInt(), 0x33000000, 0xFF2A2A30.toInt(), 0xFF111111.toInt(),
        0xFFFFFFFF.toInt(), 0x22000000, 0xFF6A6A74.toInt()
    )

    fun palette(c: Context, look: WidgetLook): WidgetPalette = when (look.bg) {
        0 -> WidgetPalette(
            0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFF8A8A93.toInt(), 0xFFE9E9EF.toInt(), 0xFFA9A9B4.toInt(),
            0xFF111111.toInt(), 0xFFFFFFFF.toInt(), 0xFFEDEDF2.toInt(), 0xFFA4A4B0.toInt()
        )
        1 -> WidgetPalette(
            0xFF1A1A1E.toInt(), 0xFFF2F2F5.toInt(), 0xFF8E8E98.toInt(), 0xFF2C2C32.toInt(), 0xFF6A6A74.toInt(),
            0xFFF5F5F7.toInt(), 0xFF111111.toInt(), 0xFF2A2A30.toInt(), 0xFF7A7A86.toInt()
        )
        2 -> WidgetPalette(
            0xFF000000.toInt(), 0xFFF2F2F5.toInt(), 0xFF8E8E98.toInt(), 0xFF222226.toInt(), 0xFF5A5A64.toInt(),
            0xFFF5F5F7.toInt(), 0xFF111111.toInt(), 0xFF1A1A1E.toInt(), 0xFF7A7A86.toInt()
        )
        else -> {
            val light = when (look.textMode) { 1 -> true; 2 -> false; else -> isNight(c) }
            val b = lightOnDark(light)
            val bg = if (look.bg != GLASS) 0x00000000 else if (light) 0x66141820 else 0x80FFFFFF.toInt()
            WidgetPalette(bg, b.text, b.secondary, b.divider, b.ring, b.primary, b.onPrimary, b.faint, b.partial)
        }
    }
}

object WidgetPrefs {
    private fun prefs(c: Context) = c.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    fun look(c: Context, id: Int): WidgetLook {
        val p = prefs(c)
        return WidgetLook(
            bg = p.getInt("theme_$id", 1).coerceIn(0, 3),
            blur = p.getInt("blur_$id", 60),
            textMode = p.getInt("text_$id", 0),
            fontScale = p.getFloat("font_$id", 1f),
            iconScale = p.getFloat("icon_$id", 1f),
            clockSize = p.getInt("clock_$id", 56),
            weeks = p.getInt("weeks_$id", 12).coerceIn(1, 52),
            source = p.getString("source_$id", "overview") ?: "overview"
        )
    }

    fun save(c: Context, id: Int, l: WidgetLook) {
        prefs(c).edit()
            .putInt("theme_$id", l.bg).putInt("blur_$id", l.blur).putInt("text_$id", l.textMode)
            .putFloat("font_$id", l.fontScale).putFloat("icon_$id", l.iconScale)
            .putInt("clock_$id", l.clockSize).putInt("weeks_$id", l.weeks).putString("source_$id", l.source)
            .apply()
    }

    fun remove(c: Context, id: Int) {
        prefs(c).edit().remove("theme_$id").remove("blur_$id").remove("text_$id").remove("font_$id")
            .remove("icon_$id").remove("clock_$id").remove("weeks_$id").remove("source_$id").apply()
    }
}

open class BaseTasksWidget(private val clock: Boolean) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { build(context, manager, it, clock) }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach { WidgetPrefs.remove(context, it) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == TasksWidget.ACTION_TOGGLE) {
            val id = intent.getStringExtra("id") ?: return
            val today = LocalDate.now()
            Store.update(context) { s ->
                val t = s.tasks.find { it.id == id }
                if (t == null) s else s.setDone(t, today, !s.isDone(t, today))
            }
            TasksWidget.refresh(context)
        }
    }

    companion object {
        fun build(c: Context, mgr: AppWidgetManager, id: Int, clock: Boolean) {
            val look = WidgetPrefs.look(c, id)
            val p = WidgetStyle.palette(c, look)
            val fs = look.fontScale
            val today = LocalDate.now()
            val state = Store.get(c)
            val lang = Lang.resolve(state.language)
            val accent = WidgetStyle.accent(c, p, state)
            val views = RemoteViews(c.packageName, R.layout.widget_tasks)

            val seeThrough = (p.bgColor ushr 24) == 0
            views.setViewVisibility(R.id.widget_bg, if (seeThrough) View.GONE else View.VISIBLE)
            val glassy = (p.bgColor ushr 24) in 1..254
            val darkGlass = android.graphics.Color.luminance(p.text) > 0.5f
            views.setImageViewResource(
                R.id.widget_bg,
                if (!glassy) R.drawable.widget_bg else if (darkGlass) R.drawable.widget_glass_dark else R.drawable.widget_glass_light
            )
            if (!seeThrough) views.setInt(R.id.widget_bg, "setColorFilter", if (glassy) 0 else p.bgColor)
            views.setViewVisibility(R.id.widget_title, if (clock) View.GONE else View.VISIBLE)
            views.setViewVisibility(R.id.widget_clock, if (clock) View.VISIBLE else View.GONE)
            views.setTextColor(R.id.widget_title, accent)
            views.setTextColor(R.id.widget_clock, p.text)
            views.setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, 13f * fs)
            if (clock) views.setTextViewTextSize(R.id.widget_clock, TypedValue.COMPLEX_UNIT_SP, look.clockSize.toFloat())
            views.setTextColor(R.id.widget_date, if (clock) p.secondary else p.text)
            views.setTextViewTextSize(R.id.widget_date, TypedValue.COMPLEX_UNIT_SP, (if (clock) 14f else 19f) * fs)
            views.setTextColor(R.id.widget_empty, p.secondary)
            views.setTextViewTextSize(R.id.widget_empty, TypedValue.COMPLEX_UNIT_SP, 15f * fs)
            views.setTextViewText(R.id.widget_title, Lang.tr(lang, "Today"))
            views.setTextViewText(R.id.widget_empty, Lang.tr(lang, "Nothing planned for today"))
            views.setTextViewText(
                R.id.widget_date,
                today.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault()))
                    .replaceFirstChar { it.titlecase(Locale.getDefault()) }
            )
            val dayTasks = state.tasksOn(today)
            if (dayTasks.isEmpty()) views.setViewVisibility(R.id.widget_ring, View.GONE)
            else {
                views.setViewVisibility(R.id.widget_ring, View.VISIBLE)
                val ringDp = 44f * look.iconScale.coerceIn(0.7f, 1.4f)
                views.setImageViewBitmap(
                    R.id.widget_ring,
                    WidgetBitmaps.progressRing(c, p, accent, dayTasks.count { state.isDone(it, today) }, dayTasks.size, ringDp, fs)
                )
            }

            val svc = Intent(c, TasksWidgetService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            views.setRemoteAdapter(R.id.widget_list, svc)
            views.setEmptyView(R.id.widget_list, R.id.widget_empty)

            val receiver = if (clock) TasksClockWidget::class.java else TasksWidget::class.java
            val template = PendingIntent.getBroadcast(
                c, 0, Intent(c, receiver).setAction(TasksWidget.ACTION_TOGGLE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
            views.setPendingIntentTemplate(R.id.widget_list, template)
            views.setOnClickPendingIntent(
                R.id.widget_header,
                PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            )
            mgr.updateAppWidget(id, views)
        }
    }
}

class TasksWidget : BaseTasksWidget(false) {
    companion object {
        const val ACTION_TOGGLE = "com.kirillshybaiev.dailytracker.WIDGET_TOGGLE"

        fun refresh(c: Context) {
            val mgr = AppWidgetManager.getInstance(c)
            listOf(TasksWidget::class.java to false, TasksClockWidget::class.java to true).forEach { (cls, clock) ->
                val ids = mgr.getAppWidgetIds(ComponentName(c, cls))
                if (ids.isNotEmpty()) {
                    ids.forEach { build(c, mgr, it, clock) }
                    mgr.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
                }
            }
            listOf(CalendarWidget::class.java to BitmapWidget.CALENDAR, InsightsWidget::class.java to BitmapWidget.HEATMAP).forEach { (cls, kind) ->
                mgr.getAppWidgetIds(ComponentName(c, cls)).forEach { BitmapWidget.render(c, mgr, it, kind) }
            }
        }
    }
}

class TasksClockWidget : BaseTasksWidget(true)

class TasksWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        Factory(applicationContext, intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1))

    private class Factory(val c: Context, val widgetId: Int) : RemoteViewsFactory {
        private var state = AppState()
        private var items = listOf<Task>()
        private var today = LocalDate.now()
        private var look = WidgetLook()
        private var p = WidgetStyle.palette(c, look)
        private var accent = 0

        override fun onCreate() {}
        override fun onDataSetChanged() {
            state = Store.get(c)
            today = LocalDate.now()
            items = state.tasksOn(today)
            look = WidgetPrefs.look(c, widgetId)
            p = WidgetStyle.palette(c, look)
            accent = WidgetStyle.accent(c, p, state)
        }
        override fun onDestroy() {}
        override fun getCount() = items.size
        override fun getViewAt(position: Int): RemoteViews {
            val t = items[position]
            val done = state.isDone(t, today)
            val rv = RemoteViews(c.packageName, R.layout.widget_item)

            val circleColor = state.colorOf(t) ?: if (done) accent else p.ring
            rv.setImageViewResource(R.id.item_circle, if (done) R.drawable.widget_dot else R.drawable.widget_ring)
            rv.setInt(R.id.item_circle, "setColorFilter", circleColor)
            rv.setViewVisibility(R.id.item_tick, if (done) View.VISIBLE else View.GONE)
            rv.setTextColor(R.id.item_tick, if (android.graphics.Color.luminance(circleColor) > 0.55f) 0xFF111114.toInt() else 0xFFFFFFFF.toInt())

            val fs = look.fontScale
            val sz = look.iconScale
            rv.setTextViewTextSize(R.id.item_title, TypedValue.COMPLEX_UNIT_SP, 16f * fs)
            rv.setTextViewTextSize(R.id.item_time, TypedValue.COMPLEX_UNIT_SP, 12f * fs)
            rv.setTextViewTextSize(R.id.item_tick, TypedValue.COMPLEX_UNIT_SP, 14f * sz)
            if (Build.VERSION.SDK_INT >= 31) {
                listOf(R.id.item_circle_box, R.id.item_circle, R.id.item_tick).forEach {
                    rv.setViewLayoutWidth(it, 22f * sz, TypedValue.COMPLEX_UNIT_DIP)
                    rv.setViewLayoutHeight(it, 22f * sz, TypedValue.COMPLEX_UNIT_DIP)
                }
            }

            rv.setTextViewText(R.id.item_title, t.title)
            rv.setTextColor(R.id.item_title, if (done) p.secondary else p.text)
            rv.setInt(R.id.item_title, "setPaintFlags", Paint.ANTI_ALIAS_FLAG or if (done) Paint.STRIKE_THRU_TEXT_FLAG else 0)

            if (t.time != null) {
                rv.setViewVisibility(R.id.item_time, View.VISIBLE)
                rv.setTextViewText(R.id.item_time, t.time.toString())
                rv.setTextColor(R.id.item_time, p.secondary)
            } else rv.setViewVisibility(R.id.item_time, View.GONE)


            rv.setOnClickFillInIntent(R.id.item_root, Intent().putExtra("id", t.id))
            return rv
        }
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = items[position].id.hashCode().toLong()
        override fun hasStableIds() = true
    }
}
