package ru.fhnb.coffeetime

import android.Manifest
import android.app.NotificationManager
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon as AndroidIcon
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect

internal fun Context.openSettings(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: RuntimeException) {
        Toast.makeText(this, R.string.open_failed, Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun Option(label: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(tag)
        .toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
internal fun SettingsPage(app: CoffeeApp, s: Session, update: UpdateState, open: () -> Unit) {
    val context = LocalContext.current
    val notifications = app.getSystemService(NotificationManager::class.java)!!
    var allowed by remember { mutableStateOf(notifications.areNotificationsEnabled()) }
    LifecycleResumeEffect(Unit) {
        allowed = notifications.areNotificationsEnabled()
        onPauseOrDispose { }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        app.dispatch()
    }
    Page {
        Panel {
            Heading(stringResource(R.string.appearance))
            val titles = listOf(R.string.system, R.string.light, R.string.dark)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (theme in Theme.entries) {
                    FilterChip(s.options.theme == theme,
                        { app.dispatch { it.copy(theme = theme) } },
                        label = { Text(stringResource(titles[theme.ordinal])) },
                        modifier = Modifier.testTag(theme.name))
                }
            }
            if (Build.VERSION.SDK_INT >= 31) {
                Option(stringResource(R.string.dynamic), s.options.dynamic, "dynamic") { value ->
                    app.dispatch { it.copy(dynamic = value) }
                }
            }
        }
        Panel {
            Heading(stringResource(R.string.controls))
            Option(stringResource(R.string.pinned), s.options.pinned, "pin") { value ->
                app.dispatch { it.copy(pinned = value) }
                if (value && !allowed && Build.VERSION.SDK_INT >= 33)
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            Hint(stringResource(R.string.notify_hint))
            if (!allowed) {
                TextButton(onClick = {
                    context.openSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text(stringResource(R.string.allow_notifications)) }
            }
            HorizontalDivider()
            Hint(stringResource(R.string.tile_hint))
            if (Build.VERSION.SDK_INT >= 33) {
                val tileLabel = stringResource(R.string.app_name)
                FilledTonalButton(onClick = {
                    context.getSystemService(StatusBarManager::class.java)?.requestAddTileService(
                        ComponentName(context, CoffeeTile::class.java), tileLabel,
                        AndroidIcon.createWithResource(context, R.drawable.ic_cup),
                        context.mainExecutor,
                    ) { result ->
                        if (result != StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED &&
                            result != StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
                            Toast.makeText(context, R.string.tile_hint, Toast.LENGTH_LONG).show()
                    }
                }) { Text(stringResource(R.string.add_tile)) }
            }
        }
        Panel {
            Heading(stringResource(R.string.updates))
            Hint(stringResource(R.string.installed, BuildConfig.VERSION_NAME))
            update.release?.let { Text(stringResource(R.string.new_release, it.version)) }
            FilledTonalButton(onClick = open, modifier = Modifier.testTag("updates")) {
                Text(stringResource(R.string.details))
            }
        }
    }
}

@Composable
internal fun UpdatePage(updates: Updates, state: UpdateState) {
    val context = LocalContext.current
    val access = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (context.packageManager.canRequestPackageInstalls()) updates.download()
    }
    LaunchedEffect(state.ready) {
        state.ready?.let { file ->
            val result = runCatching { context.install(file) }
            updates.consumed(result.isFailure)
        }
    }
    Page {
        Panel {
            Heading(stringResource(R.string.installed, BuildConfig.VERSION_NAME))
            if (state.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.checked && state.release == null) Hint(stringResource(R.string.latest))
            state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
            OutlinedButton(onClick = updates::checkNow, enabled = !state.checking && state.progress == null,
                modifier = Modifier.testTag("check")) { Text(stringResource(R.string.check)) }
        }
        state.release?.let { release ->
            Panel {
                Heading(stringResource(R.string.new_release, release.version))
                Hint(release.date)
                if (BuildConfig.DEBUG) {
                    Hint(stringResource(R.string.debug_update))
                } else if (state.progress != null) {
                    LinearProgressIndicator(progress = { state.progress / 100f }, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = updates::cancel) { Text(stringResource(R.string.cancel)) }
                } else {
                    Button(onClick = {
                        if (context.packageManager.canRequestPackageInstalls()) updates.download()
                        else try {
                            access.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                "package:${context.packageName}".toUri()))
                        } catch (_: RuntimeException) {
                            Toast.makeText(context, R.string.open_failed, Toast.LENGTH_LONG).show()
                        }
                    }) { Text(stringResource(R.string.update)) }
                    Hint(stringResource(R.string.install_hint))
                }
                HorizontalDivider()
                Text(release.notes.ifBlank { stringResource(R.string.no_notes) })
            }
        }
    }
}
