package com.kirillshybaiev.dailytracker

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import java.io.File
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.StateFlow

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
