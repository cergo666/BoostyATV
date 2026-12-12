package ru.boostyatv.client

import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class OverlayFocusTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val actions = LinkedBlockingQueue<String>()
    private val notes = "# Boosty ATV\n" + (1..80).joinToString("\n") { "- **Post** $it" }
    private val release = AppRelease("9.0.0", notes, "", "")
    private val offer = UpdateController.UiState(false, false, -1, "", release)
    private var originalTouchMode: Boolean? = null

    @After
    fun restoreInputMode() {
        originalTouchMode?.let { instrumentation.setInTouchMode(it) }
    }

    @Test
    fun updateStartsOnLater() = checkUpdate("later", KeyEvent.KEYCODE_DPAD_CENTER)

    @Test
    fun backDismissesUpdate() = checkUpdate("later", KeyEvent.KEYCODE_BACK)

    @Test
    fun updateCanBeAcceptedAfterScrolling() = checkUpdate(
        "install",
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER,
    )

    @Test
    fun downloadCanBeCancelled() = checkDialog(label(R.string.cancel), "cancel", KeyEvent.KEYCODE_DPAD_CENTER) {
        UpdateDialogs(
            state = UpdateController.UiState(true, true, 42, "", null),
            onAccept = { actions.add("install") },
            onDismissOffer = { actions.add("later") },
            onCancelDownload = { actions.add("cancel") },
        )
    }

    @Test
    fun destructiveConfirmationStartsOnCancel() = checkDialog(label(R.string.cancel), "cancel", KeyEvent.KEYCODE_DPAD_CENTER) {
        BoostyConfirmDialog(
            title = "Confirm",
            message = "Delete?",
            confirmLabel = "Delete",
            onConfirm = { actions.add("delete") },
            onDismiss = { actions.add("cancel") },
            danger = true,
        )
    }

    @Test
    fun optionListStartsOnFirstItem() = checkDialog("First", "second", KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER) {
        BoostyOverlaySheet(title = "Options", onDismiss = { actions.add("close") }) {
            BoostySheetOption(label = "First", onClick = { actions.add("first") })
            BoostySheetOption(label = "Second", onClick = { actions.add("second") })
        }
    }

    private fun checkUpdate(expected: String, vararg keys: Int) = checkDialog(label(R.string.update_install_later), expected, *keys) {
        UpdateDialogs(
            state = offer,
            onAccept = { actions.add("install") },
            onDismissOffer = { actions.add("later") },
            onCancelDownload = { actions.add("cancel") },
        )
    }

    private fun label(id: Int) = instrumentation.targetContext.getString(id)

    private fun AccessibilityNodeInfo.hasLabel(label: String, requireFocus: Boolean = true): Boolean {
        val needsFocus = requireFocus && !isFocused
        if (!needsFocus && text?.toString() == label) return true
        return (0 until childCount).any { getChild(it)?.hasLabel(label, needsFocus) == true }
    }

    private fun awaitWindow(description: String, condition: (AccessibilityNodeInfo) -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5000
        while (true) {
            instrumentation.waitForIdleSync()
            if (instrumentation.uiAutomation.rootInActiveWindow?.let(condition) == true) return
            if (SystemClock.uptimeMillis() >= deadline) fail(description)
            SystemClock.sleep(50)
        }
    }

    private fun checkDialog(initial: String, expected: String, vararg keys: Int, content: @Composable () -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            // The CI emulator is a phone. A TV theme alone does not switch Android to D-pad input.
            scenario.onActivity { originalTouchMode = it.window.decorView.isInTouchMode }
            instrumentation.setInTouchMode(false)
            scenario.onActivity { activity ->
                activity.setContent {
                    BoostyAppTheme(oled = false, isTv = true, artwork = null, content = content)
                }
            }
            awaitWindow("Expected focus on $initial") { it.hasLabel(initial) }
            if (expected == "install") {
                awaitWindow("Missing release notes") {
                    it.hasLabel("Boosty ATV", requireFocus = false)
                }
            }
            for ((index, key) in keys.withIndex()) {
                instrumentation.sendKeyDownUpSync(key)
                instrumentation.waitForIdleSync()
                if (expected == "install" && index == 1) {
                    awaitWindow("Release notes did not scroll") {
                        !it.hasLabel("Boosty ATV", requireFocus = false)
                    }
                }
            }
            assertEquals(expected, actions.poll(2, TimeUnit.SECONDS))
        }
    }
}
