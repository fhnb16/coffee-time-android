package ru.fhnb.coffeetime

import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.math.max

data class Rule(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val days: Set<Int> = (1..5).toSet(),
    val start: Int = 540,
    val end: Int = 1080,
    val enabled: Boolean = true,
) {
    init {
        require(days.isNotEmpty() && days.all { it in 1..7 })
        require(start in 0..1439 && end in 0..1439 && start != end)
    }
}

enum class Theme { SYSTEM, LIGHT, DARK }

data class Options(
    val minutes: Int = 0,
    val pinned: Boolean = false,
    val theme: Theme = Theme.SYSTEM,
    val dynamic: Boolean = true,
    val rules: List<Rule> = emptyList(),
    val skipUntil: Long = 0,
    val notificationAsked: Boolean = false,
)

data class Window(val start: Long, val end: Long) {
    operator fun contains(now: Long) = now >= start && now < end
}

// Local calendar days, including 23/25-hour days. Adjacent shifts form a single interval.
fun windows(rules: List<Rule>, now: Long, zone: ZoneId): List<Window> {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val shifts = rules.filter { it.enabled }.flatMap { rule ->
        (-8L..15L).mapNotNull { offset ->
            val day = today.plusDays(offset)
            if (day.dayOfWeek.value !in rule.days) return@mapNotNull null
            val last = if (rule.end < rule.start) day.plusDays(1) else day
            val from = day.atStartOfDay().plusMinutes(rule.start.toLong()).atZone(zone)
            val until = last.atStartOfDay().plusMinutes(rule.end.toLong()).atZone(zone)
            Window(from.toInstant().toEpochMilli(), until.toInstant().toEpochMilli())
                .takeIf { it.end > it.start }
        }
    }.sortedBy { it.start }
    val merged = mutableListOf<Window>()
    for (shift in shifts) {
        val prev = merged.lastOrNull()
        if (prev != null && shift.start <= prev.end) {
            merged[merged.lastIndex] = prev.copy(end = max(prev.end, shift.end))
        } else merged += shift
    }
    return merged.filter { it.end > now }
}

data class Manual(val start: Long, val until: Long) {
    companion object {
        fun begin(elapsed: Long, minutes: Int) =
            Manual(elapsed, if (minutes == 0) Long.MAX_VALUE else elapsed + minutes * 60_000L)
    }
}

enum class Action { REFRESH, TOGGLE, START, STOP, EXTEND, SCREEN_OFF, REBOOT }

data class Session(
    val options: Options = Options(),
    val manual: Manual? = null,
    val scheduled: Window? = null,
    val nextAlarm: Long? = null,
    val deadline: Long = 0,
    val unlocked: Boolean = true,
    val exact: Boolean = true,
    val problem: Int? = null,
    val loaded: Boolean = false,
) {
    val running get() = deadline > 0 && problem == null
    val finite get() = running && deadline != Long.MAX_VALUE
    val holding get() = running && unlocked
    val start get() = manual?.start ?: 0L
}

fun reconcile(
    options: Options,
    previous: Manual?,
    action: Action,
    wall: Long,
    elapsed: Long,
    zone: ZoneId,
    unlocked: Boolean,
    exact: Boolean,
): Session {
    val upcoming = windows(options.rules, wall, zone)
    val current = upcoming.firstOrNull()?.takeIf { wall in it }
    var skip = if (current != null && wall < options.skipUntil) current.end else 0L
    var manual = previous?.takeIf { it.until > elapsed && unlocked }
    val active = manual != null || (current != null && skip == 0L)
    val command = if (action == Action.TOGGLE) {
        if (active) Action.STOP else Action.START
    } else action
    when (command) {
        Action.START -> if (unlocked) {
            manual = Manual.begin(elapsed, options.minutes)
            skip = 0L
        }
        Action.STOP -> {
            manual = null
            skip = current?.end ?: 0L
        }
        Action.EXTEND -> if (active && unlocked && manual?.until != Long.MAX_VALUE) {
            val end = max(manual?.until ?: elapsed, elapsed + ((current?.end ?: wall) - wall))
            manual = Manual(manual?.start ?: elapsed, end + 5 * 60_000L)
        }
        Action.REBOOT, Action.SCREEN_OFF -> manual = null
        else -> Unit
    }
    val scheduled = current?.takeIf { skip == 0L }
    val until = scheduled?.let { elapsed + (it.end - wall) } ?: 0L
    return Session(
        options.copy(skipUntil = skip), manual, scheduled,
        current?.end ?: upcoming.firstOrNull()?.start,
        max(manual?.until ?: 0L, until), unlocked && action != Action.SCREEN_OFF,
        exact, loaded = true,
    )
}
