package ru.fhnb.coffeetime

import android.app.Service
import android.content.*
import android.os.*
import android.util.Log
import androidx.core.content.ContextCompat

class CoffeeService : Service() {
    private var lock: PowerManager.WakeLock? = null
    private var heldUntil = 0L
    internal val held get() = lock?.isHeld == true

    private val display = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            coffee.dispatch(if (intent.action == Intent.ACTION_SCREEN_OFF) Action.SCREEN_OFF else Action.REFRESH)
        }
    }

    override fun onCreate() {
        super.onCreate()
        ContextCompat.registerReceiver(this, display, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        coffee.service = this
        try {
            val session = coffee.state.value
            if (session.running) render(session) else {
                startForeground(ONGOING, notification(session))
                finishSession()
            }
        } catch (e: RuntimeException) {
            Log.e("Coffee", "Foreground start failed", e)
            coffee.fail(R.string.start_denied)
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    internal fun render(session: Session) {
        val power = getSystemService(PowerManager::class.java)!!
        startForeground(ONGOING, notification(session))
        if (!session.holding || !power.isInteractive) {
            release()
        } else if (!held || heldUntil != session.deadline) {
            // FLAG_KEEP_SCREEN_ON stops working as soon as our Activity loses visibility.
            val previous = lock
            lock = power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "CoffeeTime:Display").apply {
                setReferenceCounted(false)
                if (session.finite) acquire((session.deadline - SystemClock.elapsedRealtime()).coerceAtLeast(1))
                else acquire()
            }
            heldUntil = session.deadline
            if (previous?.isHeld == true) previous.release()
        }
    }

    private fun release() {
        lock?.let { if (it.isHeld) it.release() }
        lock = null
    }

    internal fun finishSession() {
        release()
        if (coffee.service === this) coffee.service = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        unregisterReceiver(display)
        release()
        if (coffee.service === this) {
            coffee.service = null
            coffee.dispatch(Action.STOP)
        }
        super.onDestroy()
    }
}
