package ru.fhnb.coffeetime

import android.app.TimePickerDialog
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

private fun clock(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)
private fun day(number: Int) = DayOfWeek.of(number).getDisplayName(TextStyle.SHORT, Locale.getDefault())

@Composable
internal fun Schedules(app: CoffeeApp, s: Session) {
    val context = LocalContext.current
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    fun requestExact() {
        if (Build.VERSION.SDK_INT >= 31 && !s.exact) {
            context.openSettings(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                "package:${app.packageName}".toUri()))
        }
    }
    fun save(rule: Rule) {
        app.dispatch { o ->
            val exists = o.rules.any { it.id == rule.id }
            val rules = if (exists) o.rules.map { if (it.id == rule.id) rule else it } else o.rules + rule
            o.copy(rules = rules, skipUntil = 0)
        }
        editing = null
        if (rule.enabled) requestExact()
    }

    Page {
        if (!s.exact && s.options.rules.any { it.enabled }) Panel {
            Hint(stringResource(R.string.exact_hint))
            TextButton(onClick = ::requestExact) { Text(stringResource(R.string.allow_exact)) }
        }
        if (s.options.rules.isEmpty()) Panel {
            Heading(stringResource(R.string.no_schedules))
            Hint(stringResource(R.string.schedule_hint))
        }
        s.options.rules.forEach { rule ->
            key(rule.id) {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Heading(rule.title.ifBlank { stringResource(R.string.schedule) })
                            Text(clock(rule.start) + " – " + clock(rule.end),
                                style = MaterialTheme.typography.headlineSmall)
                            Hint(rule.days.sorted().joinToString(" · ") { day(it) })
                            if (rule.end < rule.start) Hint(stringResource(R.string.overnight))
                        }
                        Switch(checked = rule.enabled, onCheckedChange = { save(rule.copy(enabled = it)) },
                            modifier = Modifier.testTag("enabled"))
                    }
                    TextButton(onClick = { editing = rule.id }, modifier = Modifier.testTag("editRule")) {
                        Text(stringResource(R.string.edit))
                    }
                }
            }
        }
        Button(onClick = { editing = "" }, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("addRule")) {
            Icon(painterResource(R.drawable.ic_plus), null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.add_schedule))
        }
    }
    editing?.let { id ->
        val existing = s.options.rules.find { it.id == id }
        RuleDialog(existing, { editing = null }, ::save) {
            app.dispatch { it.copy(rules = it.rules.filterNot { r -> r.id == id }, skipUntil = 0) }
            editing = null
        }
    }
}

@Composable
private fun RuleDialog(existing: Rule?, dismiss: () -> Unit, save: (Rule) -> Unit, remove: () -> Unit) {
    val rule = remember { existing ?: Rule() }
    var title by rememberSaveable { mutableStateOf(rule.title) }
    var days by rememberSaveable { mutableStateOf(rule.days.sorted()) }
    var start by rememberSaveable { mutableIntStateOf(rule.start) }
    var end by rememberSaveable { mutableIntStateOf(rule.end) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    fun time(value: Int, update: (Int) -> Unit) {
        TimePickerDialog(context, { _, h, m -> update(h * 60 + m) },
            value / 60, value % 60, DateFormat.is24HourFormat(context)).show()
    }

    if (deleting) {
        AlertDialog(onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.confirm_delete)) },
            confirmButton = { TextButton(onClick = remove, modifier = Modifier.testTag("confirmDelete")) {
                Text(stringResource(R.string.delete))
            } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } })
        return
    }
    AlertDialog(onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.schedule)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(title, { title = it.take(60) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("ruleName"),
                    label = { Text(stringResource(R.string.rule_name)) })
                Heading(stringResource(R.string.weekdays))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (n in 1..7) {
                        FilterChip(n in days, { days = if (n in days) days - n else days + n },
                            label = { Text(day(n)) }, modifier = Modifier.testTag("day$n"))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { time(start) { start = it } }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.from, clock(start)))
                    }
                    FilledTonalButton(onClick = { time(end) { end = it } }, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.until, clock(end)))
                    }
                }
                if (start == end) Hint(stringResource(R.string.equal_times))
                if (start > end) Hint(stringResource(R.string.overnight))
                if (existing != null) TextButton(onClick = { deleting = true }, modifier = Modifier.testTag("deleteRule")) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }, confirmButton = {
            TextButton(onClick = { save(rule.copy(title = title.trim(), days = days.toSet(), start = start, end = end)) },
                enabled = days.isNotEmpty() && start != end, modifier = Modifier.testTag("saveRule")) {
                Text(stringResource(R.string.save))
            }
        }, dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } })
}
