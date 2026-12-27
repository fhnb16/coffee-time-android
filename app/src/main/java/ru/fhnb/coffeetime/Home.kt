package ru.fhnb.coffeetime

import android.Manifest
import android.app.NotificationManager
import android.os.Build
import android.os.SystemClock
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.*

@Composable
internal fun Home(app: CoffeeApp, s: Session) {
    var custom by rememberSaveable { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(s.deadline) {
        while (s.finite) {
            now = SystemClock.elapsedRealtime()
            delay(500)
        }
    }
    val haptic = LocalHapticFeedback.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        app.dispatch()
    }
    val toggle = {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        app.dispatch(Action.TOGGLE)
        if (!s.running && Build.VERSION.SDK_INT >= 33 && !s.options.notificationAsked &&
            !app.getSystemService(NotificationManager::class.java)!!.areNotificationsEnabled()) {
            app.dispatch { it.copy(notificationAsked = true) }
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val choose: (Int) -> Unit = { minutes ->
        app.dispatch(if (s.manual != null) Action.START else Action.REFRESH) { it.copy(minutes = minutes) }
    }
    val action = stringResource(if (s.running) R.string.stop else R.string.start)
    val hero: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val total = if (s.deadline == s.manual?.until) s.deadline - s.start
                else s.scheduled?.let { it.end - it.start } ?: 1L
            val fraction = if (s.finite) ((s.deadline - now).toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f) else 1f
            Mug(s.running, fraction, action, toggle)
            val status = when {
                s.scheduled != null && s.deadline != s.manual?.until && s.unlocked && s.finite -> {
                    val end = java.util.Date(System.currentTimeMillis() + s.deadline - now)
                    stringResource(R.string.scheduled_until, android.text.format.DateFormat.getTimeFormat(app).format(end))
                }
                else -> app.status(s)
            }
            Text(status, style = MaterialTheme.typography.titleMedium,
                color = if (s.problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            if (s.finite) {
                Text(DateUtils.formatElapsedTime(((s.deadline - now + 999) / 1000).coerceAtLeast(0)),
                    style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            }
        }
    }
    val controls: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Panel {
                Heading(stringResource(R.string.duration))
                val presets = listOf(5, 10, 15, 30, 60, 120, 0)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (m in presets) {
                        FilterChip(selected = s.options.minutes == m, onClick = { choose(m) },
                            label = { Text(duration(m)) }, modifier = Modifier.testTag("duration$m"))
                    }
                    val special = s.options.minutes !in presets
                    FilterChip(selected = special, onClick = { custom = true }, modifier = Modifier.testTag("custom"),
                        label = { Text(if (special) duration(s.options.minutes) else stringResource(R.string.custom)) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = toggle, modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("toggle")) {
                    Text(action, style = MaterialTheme.typography.titleMedium)
                }
                if (s.finite) FilledTonalButton(onClick = { app.dispatch(Action.EXTEND) },
                    modifier = Modifier.heightIn(min = 56.dp).testTag("extend")) {
                    Text(stringResource(R.string.extend))
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth > 640.dp && maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { hero() }
                Box(Modifier.weight(1f)) { controls() }
            }
        } else {
            Column(Modifier.widthIn(max = 550.dp).fillMaxSize().align(Alignment.TopCenter)
                .verticalScroll(rememberScrollState()).padding(18.dp, 8.dp, 18.dp, 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically)) {
                hero()
                controls()
            }
        }
    }
    if (custom) DurationDialog(s.options.minutes, { custom = false }) {
        choose(it)
        custom = false
    }
}

@Composable
internal fun duration(m: Int): String = when {
    m == 0 -> stringResource(R.string.forever)
    m % 60 == 0 -> stringResource(R.string.hours, m / 60)
    m > 60 -> stringResource(R.string.hours, m / 60) + " " + stringResource(R.string.minutes, m % 60)
    else -> stringResource(R.string.minutes, m)
}

@Composable
private fun DurationDialog(initial: Int, dismiss: () -> Unit, save: (Int) -> Unit) {
    var h by rememberSaveable { mutableStateOf((initial / 60).toString()) }
    var m by rememberSaveable { mutableStateOf((initial % 60).toString()) }
    val minutes = (h.toIntOrNull() ?: 0) * 60 + (m.toIntOrNull() ?: 0)
    AlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(R.string.duration)) },
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(h, { if (it.length <= 2 && it.all(Char::isDigit)) h = it },
                    Modifier.weight(1f).testTag("hours"), singleLine = true,
                    label = { Text(stringResource(R.string.hour_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(m, { if (it.length <= 2 && it.all(Char::isDigit)) m = it },
                    Modifier.weight(1f).testTag("minutes"), singleLine = true,
                    label = { Text(stringResource(R.string.minute_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
        }, confirmButton = {
            TextButton(onClick = { save(minutes) }, enabled = minutes > 0 && (m.toIntOrNull() ?: 0) < 60,
                modifier = Modifier.testTag("saveDuration")) { Text(stringResource(R.string.save)) }
        }, dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun Mug(active: Boolean, fraction: Float, label: String, click: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val field by animateColorAsState(if (active) colors.primaryContainer else colors.surfaceContainerHigh, label = "field")
    val ink by animateColorAsState(if (active) colors.primary else colors.onSurfaceVariant, label = "ink")
    val phase = if (active) {
        val motion = rememberInfiniteTransition(label = "steam")
        val t by motion.animateFloat(0f, 1f, infiniteRepeatable(tween(3000, easing = LinearEasing)), label = "rise")
        t
    } else 0f
    Canvas(Modifier.size(244.dp).clip(CircleShape).clickable(role = Role.Button, onClick = click)
        .semantics { contentDescription = label }.testTag("mug")) {
        val unit = size.minDimension / 240f
        scale(unit, unit, Offset.Zero) {
            val flower = Path()
            for (i in 0..360) {
                val angle = i * PI / 180
                val radius = 104 + 4 * cos(12 * angle)
                val x = (120 + radius * cos(angle)).toFloat()
                val y = (120 + radius * sin(angle)).toFloat()
                if (i == 0) flower.moveTo(x, y) else flower.lineTo(x, y)
            }
            flower.close()
            drawPath(flower, field)
            if (active) drawArc(ink, -90f, fraction * 360f, false, Offset(5f, 5f), Size(230f, 230f),
                style = Stroke(6f, cap = StrokeCap.Round))
            drawOval(ink.copy(alpha = .14f), Offset(53f, 158f), Size(131f, 23f))
            drawOval(ink, Offset(141f, 102f), Size(41f, 40f), style = Stroke(11f))
            drawPath(Path().apply {
                moveTo(64f, 100f)
                cubicTo(66f, 154f, 83f, 168f, 112f, 168f)
                cubicTo(141f, 168f, 158f, 154f, 160f, 100f)
                close()
            }, ink)
            drawOval(ink, Offset(64f, 86f), Size(96f, 29f))
            drawOval(field, Offset(70f, 91f), Size(84f, 19f))
            drawOval(ink, Offset(76f, 97f), Size(72f, 11f))
            drawArc(field.copy(alpha = .73f), 117f, 42f, false, Offset(77f, 101f),
                Size(63f, 54f), style = Stroke(5f, cap = StrokeCap.Round))
            if (active) repeat(3) { i ->
                val t = (phase + i * .29f) % 1f
                val x = 94f + i * 19f
                val y = 90f - t * 26f
                drawPath(Path().apply {
                    moveTo(x, y)
                    cubicTo(x - 11f, y - 10f, x + 11f, y - 16f, x, y - 27f)
                }, ink.copy(alpha = sin(PI * t).toFloat().coerceIn(0f, 1f)),
                    style = Stroke(5f, cap = StrokeCap.Round))
            }
        }
    }
}
