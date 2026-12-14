package com.kirillshybaiev.dailytracker

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle as JTextStyle
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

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
        val lang = Lang.resolve(Store.get(c).language)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, Lang.tr(lang, "Task reminders"), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_SUMMARY, Lang.tr(lang, "Evening nudge & weekly review"), NotificationManager.IMPORTANCE_DEFAULT))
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
            Icon.createWithResource(c, R.drawable.ic_stat_snooze), Lang.tr(lang, "Snooze 10 min"),
            pending(c, ACTION_SNOOZE, task.id, task.id, occ = occ)
        ).build()
        val day = if (occ == LocalDate.now()) Lang.tr(lang, "Today")
            else "${occ.dayOfWeek.getDisplayName(JTextStyle.SHORT, Locale.getDefault())} ${occ.dayOfMonth} " +
                occ.month.getDisplayName(JTextStyle.SHORT, Locale.getDefault())
        val text = when (task.kind) {
            Kind.TASK -> task.description.ifBlank { Lang.tr(lang, if (task.repeating) "Repeating task – not done yet" else "Task reminder") }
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
                    Icon.createWithResource(c, R.drawable.ic_stat_check), Lang.tr(lang, "Done"),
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
        return Lang.fill(Lang.resolve(s.language), "Left today ({1}): {2}", "${left.size}", names)
    }

    internal fun reviewText(s: AppState, today: LocalDate): String? {
        val start = weekStart(today, s.weekStartDay)
        val rate = s.rateBetween(start, today) ?: return null
        val last = s.rateBetween(start.minusDays(7), start.minusDays(1))
        val lang = Lang.resolve(s.language)
        val pct = (rate * 100).roundToInt()
        val trend = last?.let {
            val d = ((rate - it) * 100).roundToInt()
            " " + when {
                d >= 3 -> Lang.fill(lang, "That's up {1} points from last week.", "$d")
                d <= -3 -> Lang.fill(lang, "That's down {1} points from last week.", "${-d}")
                else -> Lang.tr(lang, "About the same as last week.")
            }
        } ?: ""
        return Lang.fill(lang, "You finished {1} of your tasks this week.", "$pct%") + trend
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
                Reminders.nudgeText(s, today)?.let { Reminders.notifySummary(c, 9001, Lang.tr(Lang.resolve(s.language), "Evening check-in"), it) }
                Reminders.scheduleNudge(c, s)
            }
            Reminders.ACTION_REVIEW -> {
                val s = Store.get(c)
                Reminders.reviewText(s, today)?.let { Reminders.notifySummary(c, 9002, Lang.tr(Lang.resolve(s.language), "Your week in review"), it) }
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
