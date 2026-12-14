package com.kirillshybaiev.dailytracker

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.compose.ui.graphics.toArgb
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JTextStyle
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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
