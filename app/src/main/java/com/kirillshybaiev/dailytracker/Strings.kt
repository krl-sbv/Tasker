package com.kirillshybaiev.dailytracker

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import java.time.LocalDate
import java.util.Locale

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
