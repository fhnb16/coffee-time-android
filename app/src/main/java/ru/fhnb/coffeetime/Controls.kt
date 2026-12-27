package ru.fhnb.coffeetime

import android.annotation.SuppressLint
import android.app.*
import android.appwidget.*
import android.content.*
import android.os.Build
import android.os.SystemClock
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.text.format.DateFormat
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import java.util.Date

const val ONGOING = 100
private const val IDLE = 101
private const val CHANNEL = "display"

internal fun Context.command(action: Action): PendingIntent = PendingIntent.getBroadcast(
    this, action.ordinal, Intent(this, Commands::class.java).setAction(action.name),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

internal fun Context.createChannel() {
    getSystemService(NotificationManager::class.java)!!.createNotificationChannel(
        NotificationChannel(CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW)
    )
}

internal fun Context.status(s: Session): String = when {
    s.problem != null -> getString(s.problem)
    !s.running -> getString(R.string.idle)
    !s.unlocked -> getString(R.string.locked)
    s.scheduled != null && s.deadline != s.manual?.until -> getString(R.string.by_schedule)
    !s.finite -> getString(R.string.forever)
    else -> getString(R.string.awake)
}

internal fun Context.notification(s: Session): Notification {
    val tap = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val builder = NotificationCompat.Builder(this, CHANNEL)
        .setContentTitle(getString(R.string.app_name))
        .setContentText(status(s))
        .setSmallIcon(R.drawable.ic_cup)
        .setContentIntent(tap)
        .setOnlyAlertOnce(true)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setSilent(true)
        .setOngoing(s.running || s.options.pinned)
        .setShowWhen(false)
        .addAction(R.drawable.ic_cup, getString(if (s.running) R.string.stop else R.string.start),
            command(if (s.running) Action.STOP else if (s.problem != null) Action.REFRESH else Action.START))
    if (s.finite) {
        builder.setShowWhen(true)
            .setWhen(System.currentTimeMillis() + s.deadline - SystemClock.elapsedRealtime())
            .setUsesChronometer(true).setChronometerCountDown(true)
            .addAction(R.drawable.ic_cup, getString(R.string.extend), command(Action.EXTEND))
    }
    return builder.build()
}

@SuppressLint("MissingPermission")
internal fun Context.publish(s: Session) {
    val manager = getSystemService(NotificationManager::class.java)!!
    if (!s.running && (s.options.pinned || s.problem != null) && manager.areNotificationsEnabled()) {
        manager.notify(IDLE, notification(s))
    } else manager.cancel(IDLE)
    updateWidgets(s)
    // Some OEM builds have a launcher but no Quick Settings panel.
    runCatching { TileService.requestListeningState(this, ComponentName(this, CoffeeTile::class.java)) }
}

internal val Session.tileState get() = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE

class CoffeeTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        if (coffee.state.value.loaded) showState() else coffee.dispatch(finished = ::showState)
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { toggle() } else toggle()
    }

    private fun toggle() = coffee.dispatch(Action.TOGGLE, ::showState)

    private fun showState() {
        val s = coffee.state.value
        qsTile?.apply {
            state = s.tileState
            label = getString(R.string.app_name)
            contentDescription = status(s)
            if (Build.VERSION.SDK_INT >= 29) {
                subtitle = if (s.finite) {
                    val end = Date(System.currentTimeMillis() + s.deadline - SystemClock.elapsedRealtime())
                    getString(R.string.until, DateFormat.getTimeFormat(this@CoffeeTile).format(end))
                } else status(s)
            }
            updateTile()
        }
    }
}

open class CupWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        context.coffee.dispatch(finished = pending::finish)
    }
}
class TimerWidget : CupWidget()

internal fun Context.widget(s: Session, wide: Boolean): RemoteViews {
    return RemoteViews(packageName, if (wide) R.layout.timer else R.layout.cup).apply {
        setInt(R.id.widget, "setBackgroundResource", if (s.running) R.drawable.widget_on else R.drawable.widget_off)
        setContentDescription(R.id.widget, getString(if (s.running) R.string.stop else R.string.start))
        setOnClickPendingIntent(R.id.widget, command(if (s.problem != null) Action.REFRESH else Action.TOGGLE))
        if (wide) {
            setViewVisibility(R.id.clock, if (s.finite) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.caption, if (s.finite) View.GONE else View.VISIBLE)
            setTextViewText(R.id.caption, status(s))
            setChronometerCountDown(R.id.clock, true)
            setChronometer(R.id.clock, s.deadline, null, s.finite)
        }
    }
}

private fun Context.updateWidgets(s: Session) {
    val manager = AppWidgetManager.getInstance(this) ?: return
    for (provider in listOf(CupWidget::class.java, TimerWidget::class.java)) {
        val ids = manager.getAppWidgetIds(ComponentName(this, provider))
        if (ids.isNotEmpty()) manager.updateAppWidget(ids, widget(s, provider == TimerWidget::class.java))
    }
}
