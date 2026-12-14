package com.kirillshybaiev.dailytracker

import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    private val today = LocalDate.of(2026, 11, 22)
    private val work = CalendarInfo("work", "Work", 0xFF123456.toInt())

    private fun daily(id: String, calendar: String = CAL_MAIN, from: LocalDate = today.minusDays(40)) =
        Task(id, "Task $id", repeating = true, date = from, calendar = calendar)

    private fun state(vararg tasks: Task, calendars: List<CalendarInfo> = withBuiltIns(listOf(work))) =
        AppState(tasks = tasks.toList(), calendars = calendars)

    @Test
    fun hiddenCalendarIsLeftOutOfTheDay() {
        val shown = state(daily("a"), daily("b", "work"))
        val hidden = shown.copy(calendars = withBuiltIns(listOf(work.copy(visible = false))))
        assertEquals(listOf("a", "b"), shown.tasksOn(today).map { it.id })
        assertEquals(listOf("a"), hidden.tasksOn(today).map { it.id })
    }

    @Test
    fun unknownCalendarFallsBackToTheMainOne() {
        val s = state(daily("a", "gone"))
        assertEquals(CAL_MAIN, s.calendarOf(s.tasks.first()).id)
        assertEquals(1, s.tasksOn(today).size)
    }

    @Test
    fun calendarColorIsUsedOnlyWithoutAnOwnColor() {
        val s = state(daily("a", "work"), daily("b", "work").copy(color = 7))
        assertEquals(work.color, s.colorOf(s.tasks[0]))
        assertEquals(7, s.colorOf(s.tasks[1]))
    }

    @Test
    fun builtInCalendarsAreAlwaysThereOnce() {
        val list = withBuiltIns(listOf(work, work, CalendarInfo(CAL_MAIN, "Home")))
        assertEquals(listOf(CAL_MAIN, CAL_BIRTHDAYS, "work"), list.map { it.id })
        assertEquals("Home", list.first().name)
    }

    @Test
    fun nextOccurrencesFollowsTheSchedule() {
        val weekly = daily("a", from = today).copy(interval = 7)
        assertEquals(listOf(today, today.plusDays(7), today.plusDays(14)), weekly.nextOccurrences(today, 3))
    }

    @Test
    fun movingPastTheDeadlineDropsIt() {
        val t = Task("a", "A", repeating = false, date = today, deadline = today.plusDays(2))
        assertEquals(today.plusDays(2), t.movedTo(today.plusDays(1)).deadline)
        assertNull(t.movedTo(today.plusDays(2)).deadline)
    }

    @Test
    fun jsonKeepsCalendarsAndGlass() {
        val glass = Glass(on = false, angle = 10, frost = 99)
        val before = state(daily("a", "work")).copy(glass = glass)
        val after = Store.parse(Store.toJson(before, export = false))
        assertNotNull(after)
        assertEquals(before.calendars, after?.calendars)
        assertEquals("work", after?.tasks?.first()?.calendar)
        assertEquals(glass, after?.glass)
    }

    @Test
    fun oldSavesPutBirthdaysInTheirCalendar() {
        val old = """{"name":"A","theme":3,"blurMode":2,"tasks":[
            {"id":"b","title":"Ann","daily":true,"date":"2000-01-01","unit":2,"kind":"BIRTHDAY","alerts":"0"},
            {"id":"t","title":"Run","daily":true,"date":"2026-01-01","alerts":""}]}"""
        val s = Store.parse(old)
        assertEquals(listOf(CAL_BIRTHDAYS, CAL_MAIN), s?.tasks?.map { it.calendar })
        assertEquals(BUILT_IN_CALENDARS, s?.calendars)
        assertEquals(Glass(), s?.glass)
    }

    @Test
    fun calendarBackupHoldsOnlyItsOwnItems() {
        val s = state(daily("a"), daily("b", "work")).let { it.setDone(it.tasks[0], today, true).setDone(it.tasks[1], today, true) }
        val json = Store.calendarJson(s, work)
        val back = Store.parse(json)
        assertEquals(listOf("b"), back?.tasks?.map { it.id })
        assertEquals(listOf("b"), back?.history?.map { it.taskId })
        assertTrue(back?.calendars?.contains(work) == true)
        assertFalse(Store.hasSettings(json))
    }

    @Test
    fun adviceNeverTellsToDoLess() {
        val tasks = (1..6).map { daily("$it") }.toTypedArray()
        var s = state(*tasks)
        for (i in 1..20) s = s.setDone(tasks[0], today.minusDays(i.toLong()), true)
        val all = computeStats(s, today, 365)
        val advice = analyze(s, all, 30, today, "en").advice
        assertTrue(advice.isNotEmpty())
        val words = advice.joinToString(" ") { "${it.title} ${it.detail}" }.lowercase()
        listOf("remove", "fewer", "drop", "less", "every other day", "{").forEach { assertFalse(it, it in words) }
        assertTrue(advice.any { "start" in it.title.lowercase() })
    }

    private fun ask(text: String, locale: Locale = Locale.ENGLISH) =
        parseDateQuery(text, today, locale, mapOf("tomorrow" to today.plusDays(1)))?.let { it.from to it.to }

    private fun one(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).let { it to it }

    @Test
    fun dateSearchUnderstandsWaysToWriteADay() {
        listOf("2026-12-05", "05.12.2026", "5.12", "5/12/26", "5 dec", "Dec 5", "december 5, 2026", "5 December").forEach {
            assertEquals(it, one(2026, 12, 5), ask(it))
        }
        assertEquals(one(2026, 11, 23), ask(" Tomorrow "))
        assertEquals(one(2027, 1, 3), ask("3 jan"))
        assertEquals(one(2026, 12, 31), ask("12/31"))
        assertEquals(one(2026, 12, 5), ask("5 декабря", Locale.forLanguageTag("ru")))
        assertEquals(one(2026, 12, 5), ask("5 grudnia", Locale.forLanguageTag("pl")))
    }

    @Test
    fun dateSearchUnderstandsMonthsYearsAndWeekdays() {
        assertEquals(LocalDate.of(2026, 12, 1) to LocalDate.of(2026, 12, 31), ask("december"))
        assertEquals(LocalDate.of(2027, 2, 1) to LocalDate.of(2027, 2, 28), ask("feb 2027"))
        assertEquals(LocalDate.of(2027, 2, 1) to LocalDate.of(2027, 2, 28), ask("2027-02"))
        assertEquals(LocalDate.of(2025, 1, 1) to LocalDate.of(2025, 12, 31), ask("2025"))
        assertEquals(one(2026, 11, 27), ask("friday"))
        assertEquals(one(2026, 11, 22), ask("sunday"))
    }

    @Test
    fun dateSearchLeavesOtherTextAlone() {
        listOf("", "run", "long swim", "32.13", "5", "30 feb 2026", "ma", "gym 2026 plan").forEach { assertNull(it, ask(it)) }
    }

    @Test
    fun everyGlassLookCanBePickedAndSaved() {
        GLASS_LOOKS.forEach { (name, _) ->
            val mine = Glass(on = false, clear = 3, tilt = false, style = BACKDROP_AURORA, ambient = 90).withOs(name)
            assertTrue(mine.on)
            assertEquals(name, mine.osName)
            assertFalse(mine.tilt)
            assertEquals(Glass().style, mine.style)
            assertEquals(Glass().ambient, mine.ambient)
            assertEquals(mine, Store.parse(Store.toJson(AppState(glass = mine), export = false))?.glass)
        }
        assertEquals(GLASS_OFF, Glass().withOs(GLASS_OFF).osName)
        assertEquals(GLASS_CUSTOM, Glass(frost = 77).osName)
        assertEquals(GLASS_LOOKS.size, GLASS_LOOKS.map { it.second }.distinct().size)
    }

    @Test
    fun windowsLookHasNoLiquidLens() {
        val w = Glass().withOs("Windows")
        assertEquals(0, w.refraction)
        assertEquals(0, w.dispersion)
        assertEquals(0, w.depth)
    }

    @Test
    fun oldGlassSavesGetTheSmoothBackdrop() {
        val old = """{"name":"A","theme":1,"tasks":[],"glass":{"on":true,"light":52,"refraction":14,"depth":24,"dispersion":0,
            "frost":48,"splay":72,"tint":26,"clear":80,"shine":9,"style":2,"styleBlack":2,"ambient":90,"shadow":false,"coloros":true}}"""
        val g = Store.parse(old)?.glass
        assertEquals(BACKDROP_OFF, g?.style)
        assertEquals(BACKDROP_OFF, g?.styleBlack)
        assertEquals(Glass().ambient, g?.ambient)
        assertEquals("ColorOS", g?.osName)
    }

    @Test
    fun lastVersionLooksMoveToTheNewPresets() {
        val old = """{"name":"A","tasks":[],"glass":{"on":true,"light":70,"refraction":75,"depth":60,"dispersion":40,
            "frost":5,"splay":35,"tint":12,"clear":50,"shine":50,"style":2,"styleBlack":2,"ambient":90,"tilt":false,"coloros":false,"v":2}}"""
        val g = Store.parse(old)?.glass
        assertEquals("iOS", g?.osName)
        assertEquals(false, g?.tilt)
        assertEquals(BACKDROP_OFF, g?.style)
    }

    @Test
    fun lastReleaseKeepsItsLookButLosesTheColorWash() {
        val old = """{"name":"A","tasks":[],"glass":{"on":true,"light":62,"refraction":25,"depth":30,"dispersion":2,
            "frost":72,"splay":68,"tint":26,"clear":40,"style":1,"styleBlack":2,"ambient":45,"v":3}}"""
        val g = Store.parse(old)?.glass
        assertEquals("HyperOS", g?.osName)
        assertEquals(BACKDROP_OFF, g?.style)
        assertEquals(BACKDROP_OFF, g?.styleBlack)
    }

    @Test
    fun oldGlassThatWasOffStaysOff() {
        val old = """{"name":"A","tasks":[],"glass":{"on":false,"light":52,"refraction":14,"depth":24,"dispersion":0,
            "frost":48,"splay":72,"tint":26,"clear":25,"v":2}}"""
        assertEquals(GLASS_OFF, Store.parse(old)?.glass?.osName)
    }

    @Test
    fun oldCustomGlassKeepsItsValues() {
        val old = """{"name":"A","tasks":[],"glass":{"on":true,"light":11,"refraction":22,"depth":33,"dispersion":44,
            "frost":55,"splay":66,"tint":77,"clear":88,"v":2}}"""
        val g = Store.parse(old)?.glass
        assertEquals(GLASS_CUSTOM, g?.osName)
        assertEquals(22, g?.refraction)
    }

    @Test
    fun tiltMovesLightAndShadowBothWays() {
        fun lean(x: Float, y: Float, z: Float) {
            GlassMotion.reset()
            repeat(40) { GlassMotion.gravity(0f, 6.9f, 6.9f, 0L) }
            repeat(40) { GlassMotion.gravity(x, y, z, 0L) }
        }
        lean(3.4f, 6.5f, 6.5f)
        val right = GlassMotion.turn
        assertTrue("$right", right < -30)
        assertTrue(GlassMotion.shift.x > 0.5f)
        lean(-3.4f, 6.5f, 6.5f)
        assertTrue("${GlassMotion.turn}", GlassMotion.turn > 30)
        assertTrue(GlassMotion.shift.x < -0.5f)
        lean(0f, 6.9f, 6.9f)
        assertEquals(0, GlassMotion.turn)
        GlassMotion.reset()
    }

    @Test
    fun lightTurnStaysSmallAndNeighboursDiffer() {
        val turns = (1..60).map { lightTurn(it) }
        assertTrue(turns.all { kotlin.math.abs(it) in 1..15 })
        turns.zipWithNext().forEach { (a, b) -> assertTrue("$a $b", kotlin.math.abs(a - b) >= 8) }
        assertEquals(0, lightTurn(0))
    }

    @Test
    fun swipeNeedsMomentumNotDistance() {
        val w = 1000f
        assertFalse(swipeActs(333f, w, 150f))
        assertFalse(swipeActs(-333f, w, -150f))
        assertTrue(swipeActs(250f, w, 1300f))
        assertTrue(swipeActs(-250f, w, -1300f))
        assertFalse(swipeActs(90f, w, 4000f))
        assertFalse(swipeActs(400f, w, -1500f))
        assertTrue(swipeActs(560f, w, 0f))
    }

    @Test
    fun swipeFeelsHeavy() {
        val w = 1000f
        assertEquals(0f, swipeShown(0f, w, 70f), 0.001f)
        assertTrue(swipeShown(40f, w, 70f) < 12f)
        assertTrue(swipeShown(333f, w, 70f) < 220f)
        assertEquals(-swipeShown(300f, w, 70f), swipeShown(-300f, w, 70f), 0.001f)
        assertTrue(swipeShown(1000f, w, 70f) < 500f)
    }

    @Test
    fun fillReplacesThePlaceholders() {
        assertEquals("Aim for 80%", Lang.fill("en", "Aim for {1}", "80%"))
        assertEquals("“{2}” x", Lang.fill("en", "“{1}” {2}", "{2}", "x"))
    }

    private fun done(id: String, d: LocalDate = today) = DoneRecord(id, "Task $id", d, true)

    @Test
    fun editsAndDeletesGetMarks() {
        val a = state(daily("a"), daily("b"))
        val edited = stamped(a, a.copy(tasks = listOf(daily("a").copy(title = "New"))), now = 5L)
        assertEquals(5L, edited.marks["t:a"])
        assertEquals(5L, edited.marks["t:b"])
        assertTrue("b" in edited.gone)
        val ticked = stamped(edited, edited.copy(history = listOf(done("a"))), now = 6L)
        assertEquals(6L, ticked.marks["d:a|$today"])
    }

    @Test
    fun newerEditWinsAndDeletesSpread() {
        val base = state(daily("a"), daily("b"))
        val mine = stamped(base, base.copy(tasks = listOf(daily("a").copy(title = "Mine"), daily("b"))), now = 10L)
        val theirs = stamped(base, base.copy(tasks = listOf(daily("a").copy(title = "Theirs"))), now = 20L)
        val merged = mergeStates(mine, theirs)
        assertEquals(listOf("a"), merged.tasks.map { it.id })
        assertEquals("Theirs", merged.tasks.single().title)
        assertTrue("b" in merged.gone)
        val back = mergeStates(theirs, mine)
        assertEquals("Theirs", back.tasks.single().title)
    }

    @Test
    fun untickSpreadsAndOldDataIsKept() {
        val base = state(daily("a")).copy(history = listOf(done("a")))
        val unticked = stamped(base, base.copy(history = emptyList()), now = 30L)
        assertTrue(mergeStates(base, unticked).history.isEmpty())
        assertTrue(mergeStates(unticked, base).history.isEmpty())
        val other = state(daily("z")).copy(history = listOf(done("z")))
        val both = mergeStates(base, other)
        assertEquals(setOf("a", "z"), both.tasks.map { it.id }.toSet())
        assertEquals(2, both.history.size)
    }

    @Test
    fun syncFileRoundTripsAndLeavesGoogleEventsOut() {
        val g = daily("g1", calendar = "gcal:7")
        val s = stamped(state(daily("a")), state(daily("a"), g), now = 3L)
        val back = Store.parse(syncPayload(s))
        assertNotNull(back)
        assertEquals(listOf("a"), back!!.tasks.map { it.id })
        assertEquals(s.marks - "t:g1", back.marks - "t:g1")
        assertTrue(sameData(back, back))
    }

    @Test
    fun repeatRulesRoundTrip() {
        val start = LocalDate.of(2026, 12, 14)
        listOf(
            Rule(true, 1, 0b10101), Rule(true, 3), Rule(true, 2, unit = 1), Rule(true, 1, unit = 2)
        ).forEach { r ->
            val t = Task("x", "x", repeating = true, date = start, interval = r.interval, weekdays = r.weekdays, unit = r.unit)
            assertEquals(r, parseRule(t.rrule(), start))
        }
        assertEquals(Rule(true, 1, 1 shl 0), parseRule("FREQ=WEEKLY", start))
        assertEquals(Rule(true, 14), parseRule("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO", start))
        assertEquals(Rule(false), parseRule("FREQ=HOURLY", start))
        assertNull(Task("x", "x", repeating = false, date = start).rrule())
    }

    @Test
    fun googleEventsBecomeTasks() {
        val zone = java.time.ZoneId.of("Europe/Warsaw")
        val start = LocalDate.of(2026, 12, 14).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val timed = GEvent(5, 7, "Meet", "", "Room", start, start + 45 * 60_000L, null, false, null).toTask(null, zone)
        assertEquals("g5", timed.id)
        assertEquals("gcal:7", timed.calendar)
        assertEquals(java.time.LocalTime.of(10, 45), timed.endTime)
        assertEquals(Kind.EVENT, timed.kind)
        val day = LocalDate.of(2026, 12, 24).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val allDay = GEvent(6, 7, "Trip", "", "", day, null, "P2D", true, "FREQ=YEARLY").toTask(null, zone)
        assertNull(allDay.time)
        assertEquals(1, allDay.spanDays)
        assertEquals(LocalDate.of(2026, 12, 24), allDay.date)
        assertEquals(2, allDay.unit)
        assertEquals(3_600_000L + 90_000L, parseDuration("PT1H1M30S"))
        assertEquals("pl/x", githubRepo("https://github.com/pl/x.git"))
    }
}
