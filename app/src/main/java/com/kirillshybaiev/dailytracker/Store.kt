package com.kirillshybaiev.dailytracker

import android.content.Context
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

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
