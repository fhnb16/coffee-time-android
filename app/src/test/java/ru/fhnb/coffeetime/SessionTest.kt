package ru.fhnb.coffeetime

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class SessionTest {
    private val zone = ZoneOffset.UTC
    private fun time(iso: String) = Instant.parse(iso).toEpochMilli()
    private val monday = time("2026-01-05T10:00:00Z")
    private val office = Rule(days = setOf(1), start = 540, end = 1080)
    private val config = Options(minutes = 5, rules = listOf(office))

    private fun state(
        options: Options = Options(minutes = 5), previous: Manual? = null,
        action: Action = Action.REFRESH, now: Long = monday, tick: Long = 1000L,
        unlocked: Boolean = true,
    ) = reconcile(options, previous, action, now, tick, zone, unlocked, exact = true)

    @Test fun durationUsesMonotonicTime() {
        val s = state(action = Action.TOGGLE)
        assertTrue(s.holding)
        assertEquals(301000L, s.deadline)
        assertTrue(state(previous = s.manual, now = monday + 86400000L, tick = 300999).holding)
        assertFalse(state(previous = s.manual, tick = 301000).running)
    }

    @Test fun indefiniteAndManualLock() {
        val s = state(Options(), action = Action.START)
        assertTrue(s.running)
        assertFalse(s.finite)
        assertFalse(state(previous = s.manual, action = Action.SCREEN_OFF).running)
        assertFalse(state(previous = s.manual, action = Action.REBOOT).running)
        assertFalse(state(previous = s.manual, action = Action.TOGGLE).running)
        assertFalse(state(action = Action.START, unlocked = false).running)
    }

    @Test fun extendsByFiveMinutes() {
        val s = state(action = Action.START)
        assertEquals(s.deadline + 300000L, state(previous = s.manual, action = Action.EXTEND).deadline)
        assertFalse(state(action = Action.EXTEND).running)
    }

    @Test fun overnightBelongsToStartDay() {
        val rule = office.copy(start = 1320, end = 120)
        val night = windows(listOf(rule), time("2026-01-06T01:00:00Z"), zone).first()
        assertEquals(time("2026-01-05T22:00:00Z"), night.start)
        assertEquals(time("2026-01-06T02:00:00Z"), night.end)
        assertFalse(night.end in night)
    }

    @Test fun adjacentAndOverlappingRulesAreOneWindow() {
        val rules = listOf(office, office.copy(start = 1070, end = 1120),
            office.copy(start = 1120, end = 1140), office.copy(enabled = false, end = 1220))
        val s = state(config.copy(rules = rules))
        assertEquals(time("2026-01-05T19:00:00Z"), s.nextAlarm)
        assertEquals(s.nextAlarm, s.scheduled?.end)
    }

    @Test fun stopSuppressesOnlyCurrentWindow() {
        val stopped = state(config, action = Action.STOP)
        assertFalse(stopped.running)
        assertFalse(state(stopped.options, now = monday + 2000).running)
        assertTrue(state(stopped.options, now = monday + 7 * 86400000L).holding)
        assertTrue(state(stopped.options, action = Action.START).running)
        assertFalse(state(config, now = time("2026-01-05T18:00:00Z")).running)
    }

    @Test fun scheduleWaitsForUnlockAndOutlivesTimer() {
        val s = state(config, Manual(10, 5000), Action.SCREEN_OFF, unlocked = false)
        assertFalse(s.holding)
        assertTrue(s.running)
        assertNull(s.manual)
        assertTrue(state(s.options).holding)
        assertTrue(state(config, Manual(10, 200), tick = 5000).holding)
        assertEquals(0L, state(config.copy(rules = emptyList())).deadline)
    }

    @Test fun springGapAndAutumnOverlapFollowWallClock() {
        val sunday = Rule(days = setOf(7), start = 60, end = 240)
        fun hours(date: String): Long {
            val window = windows(listOf(sunday), time(date), ZoneId.of("Europe/Berlin")).first()
            return (window.end - window.start) / 3600000
        }
        assertEquals(2L, hours("2026-03-28T22:00:00Z"))
        assertEquals(4L, hours("2026-10-24T21:00:00Z"))
    }

    @Test fun timezoneChangesNextStart() {
        val rule = office.copy(start = 720)
        val utc = windows(listOf(rule), monday, zone).first()
        val local = windows(listOf(rule), monday, ZoneId.of("Asia/Qyzylorda")).first()
        assertEquals(5 * 3600000L, utc.start - local.start)
    }

    @Test fun invalidRulesRejected() {
        assertThrows(IllegalArgumentException::class.java) { office.copy(days = emptySet()) }
        assertThrows(IllegalArgumentException::class.java) { office.copy(end = office.start) }
    }

    @Test fun settingsRoundTrip() {
        val options = config.copy(pinned = true, theme = Theme.DARK, dynamic = false,
            skipUntil = monday, rules = listOf(office.copy(title = "Кофе ☕")))
        assertEquals(options, decode(options.encode()))
    }
}
