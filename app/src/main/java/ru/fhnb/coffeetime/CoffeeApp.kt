package ru.fhnb.coffeetime

import android.app.*
import android.content.*
import android.os.*
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId

val Context.coffee get() = applicationContext as CoffeeApp

class CoffeeApp : Application() {
    private val scope = MainScope()
    private val mutex = Mutex()
    private val mutable = MutableStateFlow(Session())
    val state = mutable.asStateFlow()
    internal var service: CoffeeService? = null
    private var timeout: Job? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    fun dispatch(
        action: Action = Action.REFRESH,
        finished: () -> Unit = {},
        change: (Options) -> Options = { it },
    ) {
        scope.launch {
            try {
                mutex.withLock {
                    val old = state.value
                    val original = if (old.loaded) old.options else readOptions()
                    val settings = change(original)
                    val power = getSystemService(PowerManager::class.java)!!
                    val alarms = getSystemService(AlarmManager::class.java)!!
                    val unlocked = power.isInteractive && !getSystemService(KeyguardManager::class.java)!!.isKeyguardLocked
                    val exact = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
                    val next = reconcile(settings, old.manual, action,
                        System.currentTimeMillis(), SystemClock.elapsedRealtime(),
                        ZoneId.systemDefault(), unlocked, exact)
                    if (next.options != original) saveOptions(next.options)
                    arm(alarms, next)
                    applySession(next, power)
                }
            } catch (e: Exception) {
                Log.e("Coffee", "Cannot update session", e)
                fail(R.string.session_error)
            } finally {
                finished()
            }
        }
    }

    private fun arm(alarms: AlarmManager, next: Session) {
        val alarm = command(Action.REFRESH)
        val time = next.nextAlarm
        if (time == null) {
            alarms.cancel(alarm)
        } else if (Build.VERSION.SDK_INT >= 31 && !alarms.canScheduleExactAlarms()) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, alarm)
        } else {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, alarm)
        }
    }

    @Suppress("DEPRECATION")
    private fun applySession(next: Session, power: PowerManager) {
        timeout?.cancel()
        mutable.value = next
        if (next.running && !power.isWakeLockLevelSupported(PowerManager.SCREEN_BRIGHT_WAKE_LOCK)) {
            fail(R.string.unsupported)
            return
        }
        val current = service
        if (next.running) {
            if (current == null) {
                try {
                    startForegroundService(Intent(this, CoffeeService::class.java))
                } catch (e: RuntimeException) {
                    Log.w("Coffee", "Background start refused", e)
                    fail(R.string.start_denied)
                    return
                }
            } else current.render(next)
            // An earlier manual timer may expire while a longer schedule is active.
            val expiry = minOf(next.manual?.until ?: Long.MAX_VALUE, next.deadline)
            if (expiry < Long.MAX_VALUE) timeout = scope.launch {
                delay((expiry - SystemClock.elapsedRealtime()).coerceAtLeast(1))
                dispatch()
            }
        } else current?.finishSession()
        publish(next)
    }

    internal fun fail(message: Int) {
        timeout?.cancel()
        service?.finishSession()
        mutable.value = state.value.copy(manual = null, deadline = 0, problem = message)
        publish(state.value)
    }
}

class Commands : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = Action.entries.firstOrNull { it.name == intent.action } ?: return
        val pending = goAsync()
        context.coffee.dispatch(action, pending::finish)
    }
}

class SystemEvents : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val action = if (intent.action == Intent.ACTION_BOOT_COMPLETED) Action.REBOOT else Action.REFRESH
        context.coffee.dispatch(action, pending::finish)
    }
}
