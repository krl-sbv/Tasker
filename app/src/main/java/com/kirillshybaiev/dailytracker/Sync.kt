package com.kirillshybaiev.dailytracker

import android.Manifest
import android.app.PendingIntent
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.RemoteRefUpdate
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import org.json.JSONObject

// ═══════════════ Change marks and merge ═══════════════

fun doneKey(r: DoneRecord) = "${r.taskId}|${r.date}"

fun stamped(old: AppState, new: AppState, now: Long = System.currentTimeMillis()): AppState {
    if (old.tasks === new.tasks && old.history === new.history) return new
    val marks = new.marks.toMutableMap()
    var gone = new.gone
    if (old.tasks !== new.tasks) {
        val before = old.tasks.associateBy { it.id }
        val after = new.tasks.associateBy { it.id }
        after.forEach { (id, t) -> if (before[id] != t) marks["t:$id"] = now }
        val removed = before.keys - after.keys
        removed.forEach { marks["t:$it"] = now }
        gone = gone + removed - after.keys
    }
    if (old.history !== new.history) {
        val a = old.history.mapTo(HashSet()) { doneKey(it) }
        val b = new.history.mapTo(HashSet()) { doneKey(it) }
        (a - b).forEach { marks["d:$it"] = now }
        (b - a).forEach { marks["d:$it"] = now }
    }
    if (marks == new.marks && gone == new.gone) return new
    return new.copy(marks = marks, gone = gone)
}

fun mergeStates(local: AppState, remote: AppState): AppState {
    fun mark(s: AppState, k: String) = s.marks[k] ?: 0L
    val lt = local.tasks.associateBy { it.id }
    val rt = remote.tasks.associateBy { it.id }
    val tasks = (lt.keys + rt.keys).mapNotNull { id ->
        val k = "t:$id"
        if (mark(remote, k) > mark(local, k)) rt[id] ?: lt[id]?.takeIf { id !in remote.gone }
        else lt[id] ?: rt[id]?.takeIf { id !in local.gone }
    }
    val kept = tasks.mapTo(HashSet()) { it.id }
    val lh = local.history.associateBy { doneKey(it) }
    val rh = remote.history.associateBy { doneKey(it) }
    val history = (lh.keys + rh.keys).mapNotNull { k ->
        val l = mark(local, "d:$k")
        val r = mark(remote, "d:$k")
        when {
            r > l -> rh[k]
            l > r -> lh[k]
            else -> lh[k] ?: rh[k]
        }
    }
    val marks = HashMap(local.marks).apply { remote.marks.forEach { (k, v) -> merge(k, v) { a, b -> maxOf(a, b) } } }
    return local.copy(
        tasks = tasks, history = history, skips = local.skips + remote.skips,
        calendars = withBuiltIns((local.calendars + remote.calendars.filterNot { isGoogleCalendar(it.id) }).distinctBy { it.id }),
        marks = marks, gone = (local.gone + remote.gone) - kept
    )
}

fun syncPayload(s: AppState): String = Store.toJson(
    s.copy(
        tasks = s.tasks.filterNot { isGoogleCalendar(it.calendar) },
        calendars = s.calendars.filterNot { isGoogleCalendar(it.id) },
        links = emptyMap()
    ),
    export = true, settings = false
)

fun sameData(a: AppState, b: AppState): Boolean =
    a.tasks.filterNot { isGoogleCalendar(it.calendar) }.sortedBy { it.id } == b.tasks.filterNot { isGoogleCalendar(it.calendar) }.sortedBy { it.id } &&
        a.history.toSet() == b.history.toSet() && a.skips == b.skips && a.marks == b.marks && a.gone == b.gone &&
        a.calendars.filterNot { isGoogleCalendar(it.id) }.toSet() == b.calendars.filterNot { isGoogleCalendar(it.id) }.toSet()

// ═══════════════ Calendar rules ═══════════════

private const val GCAL = "gcal:"
private val RULE_DAYS = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")

fun isGoogleCalendar(id: String) = id.startsWith(GCAL)
fun googleCalendarId(id: String): Long? = if (isGoogleCalendar(id)) id.removePrefix(GCAL).toLongOrNull() else null

data class Rule(val repeating: Boolean, val interval: Int = 1, val weekdays: Int = 0, val unit: Int = 0)

fun Task.rrule(): String? = when {
    !repeating -> null
    weekdays != 0 -> "FREQ=WEEKLY;BYDAY=" + RULE_DAYS.filterIndexed { i, _ -> weekdays and (1 shl i) != 0 }.joinToString(",")
    unit == 1 -> "FREQ=MONTHLY;INTERVAL=$interval"
    unit == 2 -> "FREQ=YEARLY;INTERVAL=$interval"
    else -> "FREQ=DAILY;INTERVAL=$interval"
}

fun parseRule(rule: String?, start: LocalDate): Rule {
    if (rule.isNullOrBlank()) return Rule(false)
    val parts = rule.split(';').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].uppercase() to it[1].uppercase() } }.toMap()
    val interval = parts["INTERVAL"]?.toIntOrNull()?.coerceIn(1, 999) ?: 1
    return when (parts["FREQ"]) {
        "DAILY" -> Rule(true, interval)
        "WEEKLY" -> {
            val days = parts["BYDAY"]?.split(',')?.map { it.takeLast(2) }?.mapNotNull { d -> RULE_DAYS.indexOf(d).takeIf { it >= 0 } }
                ?: listOf(start.dayOfWeek.value - 1)
            val mask = days.fold(0) { m, i -> m or (1 shl i) }
            if (interval == 1) Rule(true, 1, mask) else if (days.size == 1) Rule(true, interval * 7) else Rule(true, 1, mask)
        }
        "MONTHLY" -> Rule(true, interval, unit = 1)
        "YEARLY" -> Rule(true, interval, unit = 2)
        else -> Rule(false)
    }
}

fun Task.syncKey(): String = listOf(
    title, description, location, date, time, endTime, spanDays, repeating, interval, weekdays, unit, calendar
).joinToString("\u0001")

fun parseDuration(d: String?): Long {
    if (d.isNullOrBlank()) return 0L
    val m = Regex("""P(?:(\d+)W)?(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?""").find(d.trim().removePrefix("+")) ?: return 0L
    val (w, dd, h, mi, s) = m.destructured
    fun n(x: String) = x.toLongOrNull() ?: 0L
    return (((n(w) * 7 + n(dd)) * 24 + n(h)) * 60 + n(mi)) * 60_000L + n(s) * 1000L
}

data class GEvent(
    val id: Long, val cal: Long, val title: String, val description: String, val location: String,
    val start: Long, val end: Long?, val duration: String?, val allDay: Boolean, val rule: String?
) {
    fun toTask(base: Task?, zone: ZoneId = ZoneId.systemDefault()): Task {
        val z = if (allDay) ZoneOffset.UTC else zone
        val endMs = (end ?: (start + parseDuration(duration))).coerceAtLeast(start)
        val s = Instant.ofEpochMilli(start).atZone(z)
        val e = Instant.ofEpochMilli(endMs).atZone(z)
        val date = s.toLocalDate()
        val days = ChronoUnit.DAYS.between(date, e.toLocalDate()).toInt()
        val r = parseRule(rule, date)
        val t = base ?: Task(id = "g$id", title = title, repeating = false, date = date, kind = Kind.EVENT, alerts = emptyList())
        return t.copy(
            title = title.ifBlank { "(no title)" }, description = description, location = location, date = date,
            time = if (allDay) null else s.toLocalTime().withSecond(0).withNano(0),
            endTime = if (allDay) null else e.toLocalTime().withSecond(0).withNano(0),
            spanDays = (if (allDay) days - 1 else days).coerceIn(0, 60),
            repeating = r.repeating, interval = r.interval, weekdays = r.weekdays, unit = r.unit,
            calendar = GCAL + cal
        )
    }

    fun key(): String = toTask(null).syncKey()
}

fun Task.eventValues(cal: Long, zone: ZoneId = ZoneId.systemDefault()): ContentValues {
    val v = ContentValues()
    v.put(CalendarContract.Events.CALENDAR_ID, cal)
    v.put(CalendarContract.Events.TITLE, title)
    v.put(CalendarContract.Events.DESCRIPTION, description)
    v.put(CalendarContract.Events.EVENT_LOCATION, location)
    val t = time
    val start: Long
    val end: Long
    if (t == null) {
        start = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        end = date.plusDays(spanDays + 1L).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        v.put(CalendarContract.Events.ALL_DAY, 1)
        v.put(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
    } else {
        start = date.atTime(t).atZone(zone).toInstant().toEpochMilli()
        val e = date.plusDays(spanDays.toLong()).atTime(endTime ?: t.plusHours(1)).atZone(zone).toInstant().toEpochMilli()
        end = if (e > start) e else start + 3_600_000L
        v.put(CalendarContract.Events.ALL_DAY, 0)
        v.put(CalendarContract.Events.EVENT_TIMEZONE, zone.id)
    }
    v.put(CalendarContract.Events.DTSTART, start)
    val rule = rrule()
    if (rule == null) {
        v.put(CalendarContract.Events.DTEND, end)
        v.putNull(CalendarContract.Events.DURATION)
        v.putNull(CalendarContract.Events.RRULE)
    } else {
        v.putNull(CalendarContract.Events.DTEND)
        v.put(CalendarContract.Events.DURATION, if (t == null) "P${(end - start) / 86_400_000L}D" else "P${(end - start) / 1000L}S")
        v.put(CalendarContract.Events.RRULE, rule)
    }
    return v
}

private fun link(eventId: Long, providerKey: String, taskKey: String) = "$eventId|${providerKey.hashCode()}|${taskKey.hashCode()}"

private fun parseLink(s: String): Triple<Long, Int, Int>? {
    val p = s.split('|')
    if (p.size != 3) return null
    return Triple(p[0].toLongOrNull() ?: return null, p[1].toIntOrNull() ?: return null, p[2].toIntOrNull() ?: return null)
}

// ═══════════════ Google Calendar ═══════════════

data class GoogleCalendar(val id: Long, val name: String, val account: String, val color: Int)

object CalendarLink {
    private val EVENT_COLUMNS = arrayOf(
        CalendarContract.Events._ID, CalendarContract.Events.CALENDAR_ID, CalendarContract.Events.TITLE,
        CalendarContract.Events.DESCRIPTION, CalendarContract.Events.EVENT_LOCATION, CalendarContract.Events.DTSTART,
        CalendarContract.Events.DTEND, CalendarContract.Events.DURATION, CalendarContract.Events.ALL_DAY,
        CalendarContract.Events.RRULE
    )

    fun allowed(ctx: Context) = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        .all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

    fun calendars(ctx: Context): List<GoogleCalendar> {
        if (!allowed(ctx)) return emptyList()
        val out = mutableListOf<GoogleCalendar>()
        runCatching {
            ctx.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(
                    CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                    CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.CALENDAR_COLOR
                ),
                "${CalendarContract.Calendars.ACCOUNT_TYPE} = ? AND ${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
                arrayOf("com.google", CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()), null
            )?.use { c ->
                while (c.moveToNext()) out += GoogleCalendar(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getInt(3))
            }
        }
        return out.sortedWith(compareBy({ it.account }, { it.name }))
    }

    private fun read(cr: ContentResolver, selection: String, args: Array<String>): List<GEvent> {
        val out = mutableListOf<GEvent>()
        cr.query(CalendarContract.Events.CONTENT_URI, EVENT_COLUMNS, selection, args, null)?.use { c ->
            while (c.moveToNext()) {
                out += GEvent(
                    c.getLong(0), c.getLong(1), c.getString(2) ?: "", c.getString(3) ?: "", c.getString(4) ?: "",
                    c.getLong(5), if (c.isNull(6)) null else c.getLong(6), c.getString(7), c.getInt(8) == 1, c.getString(9)
                )
            }
        }
        return out
    }

    private fun events(cr: ContentResolver, cals: Set<Long>): Map<Long, GEvent> = read(
        cr,
        "${CalendarContract.Events.CALENDAR_ID} IN (${cals.joinToString(",")}) AND ${CalendarContract.Events.DELETED} = 0 AND ${CalendarContract.Events.ORIGINAL_ID} IS NULL",
        emptyArray()
    ).associateBy { it.id }

    private fun event(cr: ContentResolver, id: Long): GEvent? = read(cr, "${CalendarContract.Events._ID} = ?", arrayOf(id.toString())).firstOrNull()

    private fun insert(cr: ContentResolver, t: Task, cal: Long): GEvent? {
        val uri = cr.insert(CalendarContract.Events.CONTENT_URI, t.eventValues(cal)) ?: return null
        return event(cr, ContentUris.parseId(uri))
    }

    private fun delete(cr: ContentResolver, id: Long) {
        runCatching { cr.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id), null, null) }
    }

    fun run(ctx: Context) {
        val snapshot = Store.get(ctx)
        val linked = snapshot.sync.gcal.toSet()
        if (linked.isEmpty() || !allowed(ctx)) return
        val cr = ctx.contentResolver
        val infos = calendars(ctx).filter { it.id in linked }
        val events = events(cr, linked)
        val tasks = snapshot.tasks.associateBy { it.id }
        val upserts = HashMap<String, Task>()
        val removed = HashSet<String>()
        val links = snapshot.links.toMutableMap()
        val seen = HashSet<Long>()
        for ((tid, raw) in snapshot.links) {
            val parsed = parseLink(raw)
            if (parsed == null) { links.remove(tid); continue }
            val (eid, pHash, tHash) = parsed
            val t = tasks[tid]
            val ev = events[eid]
            seen += eid
            val cal = t?.let { googleCalendarId(it.calendar) }
            when {
                t == null && ev == null -> links.remove(tid)
                t == null -> { delete(cr, eid); links.remove(tid) }
                ev == null -> { removed += tid; links.remove(tid) }
                cal == null || cal !in linked -> { delete(cr, eid); links.remove(tid) }
                cal != ev.cal -> {
                    delete(cr, eid)
                    val back = insert(cr, t, cal)
                    if (back != null) { seen += back.id; links[tid] = link(back.id, back.key(), t.syncKey()) } else links.remove(tid)
                }
                ev.key().hashCode() != pHash -> {
                    val nt = ev.toTask(t)
                    upserts[tid] = nt
                    links[tid] = link(eid, ev.key(), nt.syncKey())
                }
                t.syncKey().hashCode() != tHash -> {
                    runCatching { cr.update(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eid), t.eventValues(ev.cal), null, null) }
                    val back = event(cr, eid) ?: ev
                    links[tid] = link(eid, back.key(), t.syncKey())
                }
            }
        }
        events.values.filter { it.id !in seen }.forEach { ev ->
            val t = ev.toTask(null)
            upserts[t.id] = t
            links[t.id] = link(ev.id, ev.key(), t.syncKey())
        }
        snapshot.tasks.filter { t -> googleCalendarId(t.calendar)?.let { it in linked } == true && t.id !in links }.forEach { t ->
            val back = insert(cr, t, googleCalendarId(t.calendar)!!) ?: return@forEach
            links[t.id] = link(back.id, back.key(), t.syncKey())
        }
        Store.update(ctx, raw = true) { cur ->
            val kept = cur.tasks.filter { it.id !in removed }.map { upserts[it.id] ?: it }
            val added = upserts.values.filter { u -> kept.none { it.id == u.id } }
            val cals = cur.calendars.filterNot { isGoogleCalendar(it.id) && googleCalendarId(it.id) !in linked } +
                infos.filter { i -> cur.calendars.none { it.id == GCAL + i.id } }.map { CalendarInfo(GCAL + it.id, it.name, it.color) }
            cur.copy(tasks = kept + added, links = links, calendars = withBuiltIns(cals))
        }
    }

    fun unlink(s: AppState, keep: Set<Long>): AppState {
        val drop = { id: String -> googleCalendarId(id)?.let { it !in keep } == true }
        val ids = s.tasks.filter { drop(it.calendar) }.mapTo(HashSet()) { it.id }
        return s.copy(
            tasks = s.tasks.filterNot { it.id in ids }, links = s.links - ids,
            calendars = s.calendars.filterNot { drop(it.id) }, sync = s.sync.copy(gcal = keep.toList())
        )
    }
}

// ═══════════════ Remotes ═══════════════

class SignInNeeded(val intent: PendingIntent?) : IOException("Sign in needed")

private interface Remote {
    fun read(): String?
    fun write(text: String)
}

private const val SYNC_FILE = "tasker.json"
private const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.appdata"

private fun http(method: String, url: String, headers: Map<String, String>, body: ByteArray? = null): Pair<Int, ByteArray> {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.requestMethod = method
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null) {
            c.doOutput = true
            c.outputStream.use { it.write(body) }
        }
        val code = c.responseCode
        val bytes = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes() } ?: ByteArray(0)
        return code to bytes
    } finally {
        c.disconnect()
    }
}

private fun failed(code: Int, body: ByteArray): IOException {
    val msg = runCatching { JSONObject(String(body)).let { o -> o.optJSONObject("error")?.optString("message") ?: o.optString("message") } }.getOrNull()
    return IOException(if (msg.isNullOrBlank()) "HTTP $code" else "HTTP $code · $msg")
}

private class GitHubRemote(repo: String, private val token: String) : Remote {
    private val api = "https://api.github.com/repos/${githubRepo(repo)}/contents/$SYNC_FILE"
    private val headers = mapOf(
        "Authorization" to "Bearer $token", "Accept" to "application/vnd.github+json",
        "X-GitHub-Api-Version" to "2022-11-28", "User-Agent" to "Tasker"
    )
    private var sha: String? = null

    override fun read(): String? {
        val (code, body) = http("GET", api, headers)
        if (code == 404) return null
        if (code != 200) throw failed(code, body)
        val o = JSONObject(String(body))
        sha = o.optString("sha").ifBlank { null }
        val content = o.optString("content")
        if (content.isNotBlank()) return String(Base64.decode(content, Base64.DEFAULT))
        val (rc, raw) = http("GET", api, headers + ("Accept" to "application/vnd.github.raw+json"))
        if (rc != 200) throw failed(rc, raw)
        return String(raw)
    }

    override fun write(text: String) {
        val o = JSONObject()
            .put("message", "Tasker sync")
            .put("content", Base64.encodeToString(text.toByteArray(), Base64.NO_WRAP))
        sha?.let { o.put("sha", it) }
        val (code, body) = http("PUT", api, headers + ("Content-Type" to "application/json"), o.toString().toByteArray())
        if (code != 200 && code != 201) throw failed(code, body)
    }
}

fun githubRepo(input: String): String = input.trim()
    .removePrefix("https://").removePrefix("http://").removePrefix("github.com/")
    .removeSuffix("/").removeSuffix(".git")

private class DriveRemote(token: String) : Remote {
    private val auth = mapOf("Authorization" to "Bearer $token")
    private var id: String? = null

    override fun read(): String? {
        val q = URLEncoder.encode("name='$SYNC_FILE'", "UTF-8")
        val (code, body) = http("GET", "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&fields=files(id)&q=$q", auth)
        if (code != 200) throw failed(code, body)
        val files = JSONObject(String(body)).optJSONArray("files")
        id = files?.optJSONObject(0)?.optString("id")?.ifBlank { null }
        val f = id ?: return null
        val (rc, raw) = http("GET", "https://www.googleapis.com/drive/v3/files/$f?alt=media", auth)
        if (rc != 200) throw failed(rc, raw)
        return String(raw)
    }

    override fun write(text: String) {
        val f = id
        val (code, body) = if (f != null) {
            http(
                "POST", "https://www.googleapis.com/upload/drive/v3/files/$f?uploadType=media",
                auth + mapOf("X-HTTP-Method-Override" to "PATCH", "Content-Type" to "application/json"), text.toByteArray()
            )
        } else {
            val b = "tasker${System.nanoTime()}"
            val meta = JSONObject().put("name", SYNC_FILE).put("parents", org.json.JSONArray().put("appDataFolder"))
            val payload = "--$b\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$b\r\nContent-Type: application/json\r\n\r\n$text\r\n--$b--\r\n"
            http(
                "POST", "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart",
                auth + ("Content-Type" to "multipart/related; boundary=$b"), payload.toByteArray()
            )
        }
        if (code != 200) throw failed(code, body)
    }
}

private class GitRemote(ctx: Context, private val url: String, user: String, token: String) : Remote {
    private val dir = File(ctx.filesDir, "gitsync")
    private val creds = UsernamePasswordCredentialsProvider(user.ifBlank { "git" }, token)
    private var git: Git? = null

    init { System.setProperty("user.home", ctx.filesDir.absolutePath) }

    private fun open(): Git {
        git?.let { return it }
        val marker = File(dir, ".tasker-url")
        val g = if (File(dir, ".git").exists() && marker.takeIf { it.exists() }?.readText() == url) Git.open(dir) else {
            dir.deleteRecursively()
            Git.cloneRepository().setURI(url).setDirectory(dir).setCredentialsProvider(creds).call().also { marker.writeText(url) }
        }
        git = g
        return g
    }

    private fun branch(g: Git) = g.repository.branch ?: "main"

    override fun read(): String? {
        val g = open()
        g.fetch().setCredentialsProvider(creds).call()
        g.repository.findRef("refs/remotes/origin/${branch(g)}")?.let {
            g.reset().setMode(ResetCommand.ResetType.HARD).setRef(it.name).call()
        }
        return File(dir, SYNC_FILE).takeIf { it.exists() }?.readText()
    }

    override fun write(text: String) {
        val g = open()
        File(dir, SYNC_FILE).writeText(text)
        g.add().addFilepattern(SYNC_FILE).call()
        val me = PersonIdent("Tasker", "tasker@localhost")
        g.commit().setMessage("Tasker sync").setAuthor(me).setCommitter(me).call()
        val results = g.push().setCredentialsProvider(creds).setRefSpecs(RefSpec("HEAD:refs/heads/${branch(g)}")).call()
        results.forEach { r ->
            r.remoteUpdates.forEach { u ->
                if (u.status != RemoteRefUpdate.Status.OK && u.status != RemoteRefUpdate.Status.UP_TO_DATE) throw IOException(u.status.name)
            }
        }
    }
}

private fun driveRequest() = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_SCOPE))).build()

fun driveAccess(ctx: Context, onPrompt: (PendingIntent) -> Unit, onReady: () -> Unit, onError: (String) -> Unit) {
    runCatching {
        Identity.getAuthorizationClient(ctx).authorize(driveRequest())
            .addOnSuccessListener { r -> val p = r.pendingIntent; if (r.hasResolution() && p != null) onPrompt(p) else onReady() }
            .addOnFailureListener { e -> onError(driveError(e)) }
    }.onFailure { onError(driveError(it)) }
}

fun driveError(e: Throwable): String {
    val code = (e as? com.google.android.gms.common.api.ApiException)?.statusCode
    return when (code) {
        10 -> "Google Drive is not set up for this app yet (code 10)"
        12501, 16 -> "Google Drive sign-in was cancelled"
        7 -> "No internet connection"
        else -> (e.message ?: "Google sign-in failed").take(160)
    }
}

private fun driveToken(ctx: Context): String {
    val res = Tasks.await(Identity.getAuthorizationClient(ctx).authorize(driveRequest()), 30, TimeUnit.SECONDS)
    if (res.hasResolution()) throw SignInNeeded(res.pendingIntent)
    return res.accessToken ?: throw SignInNeeded(null)
}

// ═══════════════ Sync engine ═══════════════

object Sync {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val queued = AtomicBoolean(false)
    private val full = AtomicBoolean(false)
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> get() = _running
    private val _signIn = MutableStateFlow<PendingIntent?>(null)
    val signIn: StateFlow<PendingIntent?> get() = _signIn
    private var observer: ContentObserver? = null
    private val kick = Runnable { }

    fun changed(ctx: Context) = request(ctx, 4000L)

    fun request(ctx: Context, delay: Long = 0L, calendarOnly: Boolean = false) {
        val app = ctx.applicationContext
        if (!calendarOnly) full.set(true)
        main.removeCallbacksAndMessages(kick)
        main.postAtTime({ start(app) }, kick, android.os.SystemClock.uptimeMillis() + delay)
    }

    fun clearSignIn() { _signIn.value = null }

    fun watch(ctx: Context) {
        val app = ctx.applicationContext
        if (observer != null || !CalendarLink.allowed(app) || Store.get(app).sync.gcal.isEmpty()) return
        val o = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = request(app, 1500L, calendarOnly = true)
        }
        runCatching { app.contentResolver.registerContentObserver(CalendarContract.Events.CONTENT_URI, true, o); observer = o }
    }

    private fun start(app: Context) {
        if (queued.getAndSet(true)) return
        io.execute {
            queued.set(false)
            val everything = full.getAndSet(false)
            _running.value = true
            try {
                runCatching { CalendarLink.run(app) }
                if (everything) backend(app)
            } finally {
                _running.value = false
                Reminders.scheduleAll(app, Store.get(app))
                TasksWidget.refresh(app)
            }
        }
    }

    private fun backend(app: Context) {
        val cfg = Store.get(app).sync
        if (cfg.mode == SYNC_OFF) return
        val error = try {
            val remote: Remote = when (cfg.mode) {
                SYNC_DRIVE -> DriveRemote(driveToken(app))
                SYNC_GITHUB -> {
                    if (cfg.repo.isBlank() || cfg.token.isBlank()) throw IOException("Repository and token needed")
                    GitHubRemote(cfg.repo, cfg.token)
                }
                else -> {
                    if (cfg.url.isBlank()) throw IOException("Repository URL needed")
                    GitRemote(app, cfg.url.trim(), cfg.user.trim(), cfg.token)
                }
            }
            val text = remote.read()
            val theirs = text?.let { Store.parse(it) }
            if (text != null && theirs == null) throw IOException("The file in the repository is not a Tasker file")
            val merged = if (theirs == null) Store.get(app) else Store.update(app, raw = true) { mergeStates(it, theirs) }
            if (theirs == null || !sameData(merged, theirs)) remote.write(syncPayload(merged))
            _signIn.value = null
            ""
        } catch (e: SignInNeeded) {
            "Sign in to Google Drive: tap Backup & sync, then Done"
        } catch (e: com.google.android.gms.common.api.ApiException) {
            driveError(e)
        } catch (e: java.util.concurrent.ExecutionException) {
            driveError(e.cause ?: e)
        } catch (e: Exception) {
            (e.message ?: e.javaClass.simpleName).take(160)
        }
        Store.update(app, raw = true) { it.copy(sync = it.sync.copy(last = if (error.isEmpty()) System.currentTimeMillis() else it.sync.last, error = error)) }
    }

    fun configure(ctx: Context, f: (SyncSettings) -> SyncSettings) {
        Store.update(ctx, raw = true) { it.copy(sync = f(it.sync)) }
    }
}

// ═══════════════ Sync settings ═══════════════

@Composable
fun SyncGroup(state: AppState) {
    val ctx = LocalContext.current
    var calendarsOpen by remember { mutableStateOf(false) }
    var backupOpen by remember { mutableStateOf(false) }
    val askCalendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (CalendarLink.allowed(ctx)) calendarsOpen = true
    }
    val modes = syncModes()
    val signIn = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        Sync.clearSignIn()
        val result = runCatching { Identity.getAuthorizationClient(ctx).getAuthorizationResultFromIntent(r.data) }
        val error = result.exceptionOrNull()
        when {
            error != null -> Sync.configure(ctx) { it.copy(error = driveError(error)) }
            result.getOrNull()?.accessToken.isNullOrEmpty() -> Sync.configure(ctx) { it.copy(error = "Google Drive sign-in was not finished") }
            else -> Sync.request(ctx, 0L)
        }
    }
    fun launch(p: PendingIntent) = runCatching { signIn.launch(IntentSenderRequest.Builder(p.intentSender).build()) }
    val onDrive = {
        Sync.configure(ctx) { it.copy(error = "") }
        driveAccess(ctx, { launch(it) }, { Sync.request(ctx, 0L) }) { msg -> Sync.configure(ctx) { it.copy(error = msg) } }
    }
    GroupLabel(tx("Sync"))
    CardGroup {
        SettingRow("Google Calendar", "", onClick = {
            if (CalendarLink.allowed(ctx)) calendarsOpen = true
            else askCalendar.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
        }) { Value(if (state.sync.gcal.isEmpty()) tx("Off") else "${state.sync.gcal.size}") }
        SettingRow(tx("Backup & sync"), syncStatus(state.sync), onClick = { backupOpen = true }) { Value(modes[state.sync.mode]) }
    }
    if (calendarsOpen) GoogleCalendarsDialog(state) { calendarsOpen = false }
    if (backupOpen) BackupSyncDialog(state, onDrive) { backupOpen = false }
}

@Composable
private fun syncModes() = listOf(tx("Off"), "Drive", "GitHub", "Git")

@Composable
private fun syncStatus(s: SyncSettings): String {
    val running by Sync.running.collectAsState()
    return when {
        s.mode == SYNC_OFF -> ""
        running -> tx("Syncing…")
        s.error.isNotEmpty() -> tx("Sync failed")
        s.last == 0L -> tx("Not synced yet")
        else -> tx("Synced") + " " + Instant.ofEpochMilli(s.last).atZone(ZoneId.systemDefault()).let {
            if (it.toLocalDate() == LocalDate.now()) it.format(DateTimeFormatter.ofPattern("HH:mm")) else it.format(DateTimeFormatter.ofPattern("d MMM"))
        }
    }
}

@Composable
private fun GoogleCalendarsDialog(state: AppState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val all = remember { CalendarLink.calendars(ctx) }
    var picked by remember { mutableStateOf(state.sync.gcal.toSet()) }
    PopDialog(onClose) { closeThen ->
        DialogTitle("Google Calendar")
        Spacer(Modifier.height(14.dp))
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            if (all.isEmpty()) {
                Text(
                    tx("No Google calendars on this phone"), fontSize = 14.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                )
            }
            all.forEach { c ->
                val on = c.id in picked
                Row(
                    Modifier.fillMaxWidth().springClick(RShape(14.dp), 0.98f) {
                        haptics.tick(); picked = if (on) picked - c.id else picked + c.id
                    }.padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(24.dp).background(if (on) Color(c.color) else Color(c.color).copy(alpha = 0.18f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) { if (on) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = Color.White) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.name, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(c.account, fontSize = 12.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.padding(horizontal = 16.dp)) {
            DialogButton(tx("Done"), cs.primary, cs.onPrimary, Modifier.weight(1f)) {
                closeThen {
                    onClose()
                    Store.update(ctx, raw = true) { CalendarLink.unlink(it, picked) }
                    Sync.watch(ctx)
                    Sync.request(ctx, 0L, calendarOnly = true)
                }
            }
        }
    }
}

@Composable
private fun BackupSyncDialog(state: AppState, onDrive: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val cfg = state.sync
    var mode by remember { mutableIntStateOf(cfg.mode) }
    var repo by remember { mutableStateOf(cfg.repo) }
    var url by remember { mutableStateOf(cfg.url) }
    var user by remember { mutableStateOf(cfg.user) }
    var token by remember { mutableStateOf(cfg.token) }
    val running by Sync.running.collectAsState()
    fun save() = Sync.configure(ctx) {
        it.copy(mode = mode, repo = repo.trim(), url = url.trim(), user = user.trim(), token = token.trim(), error = if (mode != it.mode) "" else it.error)
    }
    val field = Modifier.fillMaxWidth().padding(top = 8.dp)
    PopDialog({ save(); onClose() }) { closeThen ->
        DialogTitle(tx("Backup & sync"))
        Spacer(Modifier.height(16.dp))
        Column(Modifier.padding(horizontal = 16.dp)) {
            Segmented(syncModes(), mode, { mode = it })
            when (mode) {
                SYNC_GITHUB -> {
                    OutlinedTextField(repo, { repo = it }, field, label = { Text(tx("Repository")) }, placeholder = { Text("user/tasker-data") }, singleLine = true, shape = RoundedCornerShape(16.dp))
                    OutlinedTextField(
                        token, { token = it }, field, label = { Text(tx("Token")) }, singleLine = true, shape = RoundedCornerShape(16.dp),
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                }
                SYNC_GIT -> {
                    OutlinedTextField(url, { url = it }, field, label = { Text(tx("Repository URL")) }, placeholder = { Text("https://…/tasker.git") }, singleLine = true, shape = RoundedCornerShape(16.dp))
                    OutlinedTextField(user, { user = it }, field, label = { Text(tx("User name")) }, singleLine = true, shape = RoundedCornerShape(16.dp))
                    OutlinedTextField(
                        token, { token = it }, field, label = { Text(tx("Token or password")) }, singleLine = true, shape = RoundedCornerShape(16.dp),
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                }
            }
            if (mode != SYNC_OFF) {
                val same = mode == cfg.mode
                val status = syncStatus(cfg.copy(mode = mode, error = if (same) cfg.error else "", last = if (same) cfg.last else 0L))
                val detail = if (cfg.error.isNotEmpty() && !running && mode == cfg.mode) cfg.error else ""
                Text(
                    listOf(status, detail).filter { it.isNotEmpty() }.joinToString("\n"), fontSize = 13.sp, color = if (detail.isNotEmpty()) RED else cs.onSurfaceVariant,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (mode != SYNC_OFF) {
                DialogButton(tx("Sync now"), cs.onSurface.copy(alpha = 0.06f), cs.onSurface, Modifier.weight(1f)) {
                    save(); Sync.clearSignIn(); if (mode == SYNC_DRIVE) onDrive() else Sync.request(ctx, 0L)
                }
            }
            DialogButton(tx("Done"), cs.primary, cs.onPrimary, Modifier.weight(1f)) {
                closeThen { onClose(); save(); if (mode == SYNC_DRIVE) onDrive() else if (mode != SYNC_OFF) Sync.request(ctx, 0L) }
            }
        }
    }
}
