package ru.fhnb.coffeetime

import android.app.NotificationManager
import android.content.res.Configuration
import android.os.PowerManager
import android.os.SystemClock
import android.service.quicksettings.Tile
import android.widget.FrameLayout
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.Rule as JunitRule
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class CoffeeTest {
    @get:JunitRule val ui = createAndroidComposeRule<MainActivity>()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.coffee
    private fun node(tag: String) = ui.onNodeWithTag(tag)

    private fun reset() {
        val done = CountDownLatch(1)
        app.dispatch(Action.STOP, done::countDown) { Options() }
        assertTrue(done.await(10, TimeUnit.SECONDS))
        ui.waitForIdle()
    }

    @Before fun prepare() = reset()
    @After fun cleanup() = reset()

    @Test fun localizedActionsAndNotification() {
        fun localized(language: String) = app.createConfigurationContext(
            Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
        )
        val english = localized("en")
        val russian = localized("ru")
        assertEquals("Turn on", english.getString(R.string.start))
        assertEquals("Включить", russian.getString(R.string.start))
        val active = Session(deadline = Long.MAX_VALUE)
        assertEquals("Turn off", english.notification(active).actions.first().title.toString())
        assertEquals("Выключить", russian.notification(active).actions.first().title.toString())
    }

    @Test fun customTimerCanBeExtendedAndStopped() {
        node("custom").performScrollTo().performClick()
        node("minutes").performTextReplacement("7")
        node("saveDuration").performClick()
        ui.waitUntil(5000) { app.state.value.options.minutes == 7 }
        node("toggle").performScrollTo().performClick()
        ui.waitUntil(5000) { app.state.value.finite }
        val end = app.state.value.deadline
        node("extend").performScrollTo().performClick()
        ui.waitUntil(5000) { app.state.value.deadline == end + 300000L }
        node("mug").performScrollTo().performClick()
        ui.waitUntil(5000) { !app.state.value.running }
    }

    @Test fun createEditDisableAndDeleteSchedule() {
        node("page1").performClick()
        node("addRule").performScrollTo().performClick()
        node("ruleName").performTextInput("Work")
        node("saveRule").performClick()
        ui.waitUntil(5000) { app.state.value.options.rules.singleOrNull()?.title == "Work" }
        node("enabled").performScrollTo().performClick()
        ui.waitUntil(5000) { !app.state.value.options.rules.single().enabled }
        node("editRule").performScrollTo().performClick()
        node("ruleName").performTextReplacement("Shift")
        node("saveRule").performClick()
        ui.waitUntil(5000) { app.state.value.options.rules.single().title == "Shift" }
        node("editRule").performScrollTo().performClick()
        node("deleteRule").performScrollTo().performClick()
        node("confirmDelete").performClick()
        ui.waitUntil(5000) { app.state.value.options.rules.isEmpty() }
    }

    @Test fun appearancePersistsAndUpdatesPageOpens() {
        node("page2").performClick()
        node("DARK").performScrollTo().performClick()
        ui.waitUntil(5000) { app.state.value.options.theme == Theme.DARK }
        assertEquals(Theme.DARK, runBlocking { app.readOptions().theme })
        node("updates").performScrollTo().performClick()
        node("check").assertExists()
    }

    @Test fun widgetAndNotificationOperateTheSameService() {
        val notifications = app.getSystemService(NotificationManager::class.java)!!
        app.dispatch { it.copy(pinned = true, minutes = 5) }
        ui.waitUntil(5000) { notifications.activeNotifications.any { it.id != ONGOING } }
        ui.runOnIdle {
            val root = FrameLayout(ui.activity)
            val view = app.widget(app.state.value, false).apply(ui.activity, root)
            assertTrue(view.performClick())
        }
        ui.waitUntil(15000) { notifications.activeNotifications.any { it.id == ONGOING } }
        ui.runOnIdle {
            assertTrue(app.service?.held == true)
            assertEquals(Tile.STATE_ACTIVE, app.state.value.tileState)
            val view = app.widget(app.state.value, true).apply(ui.activity, FrameLayout(ui.activity))
            assertEquals(android.view.View.VISIBLE, view.findViewById<android.view.View>(R.id.clock).visibility)
        }
        val actions = notifications.activeNotifications.first { it.id == ONGOING }.notification.actions
        assertEquals(2, actions.size)
        actions[0].actionIntent.send()
        ui.waitUntil(5000) { !app.state.value.running }
        ui.runOnIdle {
            assertNull(app.service)
            assertEquals(Tile.STATE_INACTIVE, app.state.value.tileState)
        }
    }

    private fun shell(command: String): String {
        val fd = instrumentation.uiAutomation.executeShellCommand(command)
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { it.readText().trim() }
    }

    @Test fun staysAwakeOutsideActivityOnEmulator() {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("emulator") == "true")
        val original = shell("settings get system screen_off_timeout")
        val plugged = shell("settings get global stay_on_while_plugged_in")
        try {
            shell("settings put system screen_off_timeout 10000")
            shell("settings put global stay_on_while_plugged_in 0")
            node("toggle").performScrollTo().performClick()
            ui.waitUntil(5000) {
                var held = false
                instrumentation.runOnMainSync { held = app.service?.held == true }
                held
            }
            shell("am start -W -a android.settings.SETTINGS")
            SystemClock.sleep(13000)
            assertTrue(app.getSystemService(PowerManager::class.java)!!.isInteractive)
            instrumentation.runOnMainSync { assertTrue(app.service?.held == true) }
            shell("input keyevent KEYCODE_SLEEP")
            val deadline = SystemClock.elapsedRealtime() + 5000
            while (app.state.value.running && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
            assertFalse(app.state.value.running)
        } finally {
            shell("settings put system screen_off_timeout $original")
            shell("settings put global stay_on_while_plugged_in $plugged")
            shell("input keyevent KEYCODE_WAKEUP")
            shell("wm dismiss-keyguard")
            shell("input keyevent KEYCODE_BACK")
        }
    }
}
