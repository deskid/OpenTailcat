package com.tailcat.vpn

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.tailcat.vpn.ui.MainActivity
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppSearchInstrumentedTest {
    @Test
    @SdkSuppress(minSdkVersion = 34)
    fun appNameSearchIgnoresSurroundingSpacesAndReportsNoMatches() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val app = context.applicationContext as TailcatApplication
        val previousIncludedApps = app.preferencesStore.splitTunnelIncludedApps
        val automation = instrumentation.uiAutomation
        val previousFlags = automation.serviceInfo.flags
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        val packageName = "com.android.shell"
        @Suppress("DEPRECATION")
        val appName = context.packageManager.getApplicationInfo(packageName, 0)
            .loadLabel(context.packageManager).toString()

        fun setQuery(query: String) {
            val arguments = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query)
            }
            assertTrue(
                "Search field did not accept the query",
                find(automation) { it.isEditable }
                    ?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments) == true
            )
            await("Search field did not display the query") {
                find(automation) { it.isEditable && it.text?.toString() == query } != null
            }
        }

        fun resultVisible(): Boolean {
            var row = find(automation) {
                !it.isEditable && it.text?.toString() == packageName
            } ?: return false
            while (!row.isClickable) row = row.parent ?: return false
            return aboveKeyboard(automation, row)
        }

        app.preferencesStore.splitTunnelIncludedApps = emptySet()
        try {
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            ActivityScenario.launch<MainActivity>(intent).use {
                click(automation) { it.contentDescription?.toString() == "设置" }
                click(automation) {
                    it.text?.toString()?.startsWith("应用（") == true ||
                        it.contentDescription?.toString()?.startsWith("应用（") == true
                }
                click(automation) { it.isEditable }
                await("Search must open the on-screen keyboard") {
                    automation.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
                }

                for (query in listOf(packageName, " $appName ", "\u3000$appName\u3000")) {
                    setQuery(query)
                    await("Matching app must remain visible above the keyboard for <$query>") { resultVisible() }
                }

                setQuery("不存在的应用名称回归检查")
                await("An unknown app name must show the empty result message") {
                    find(automation) { it.text?.toString() == "未找到匹配的应用" }
                        ?.let { aboveKeyboard(automation, it) } == true
                }
                assertNull(find(automation) { !it.isEditable && it.text?.toString() == packageName })

                setQuery(packageName)
                await("Matching app must return after changing the query") { resultVisible() }
            }
        } finally {
            app.preferencesStore.splitTunnelIncludedApps = previousIncludedApps
            automation.serviceInfo = automation.serviceInfo.apply { flags = previousFlags }
        }
    }

    private fun find(
        automation: UiAutomation,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        automation.clearCache()
        fun visit(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (predicate(node)) return node
            for (index in 0 until node.childCount) {
                val child = node.getChild(index) ?: continue
                visit(child)?.let { return it }
            }
            return null
        }
        val root = automation.windows.asSequence().mapNotNull { it.root }
            .firstOrNull { it.packageName?.toString() == "com.tailcat.vpn" } ?: return null
        return visit(root)
    }

    private fun click(automation: UiAutomation, predicate: (AccessibilityNodeInfo) -> Boolean) {
        await("Requested control was not available") { find(automation, predicate) != null }
        var node = requireNotNull(find(automation, predicate))
        while (!node.isClickable) node = requireNotNull(node.parent)
        assertTrue("Requested control did not accept a click", node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun aboveKeyboard(automation: UiAutomation, node: AccessibilityNodeInfo): Boolean {
        val keyboard = automation.windows.firstOrNull {
            it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD
        } ?: return false
        val keyboardBounds = Rect().also(keyboard::getBoundsInScreen)
        val bounds = Rect().also(node::getBoundsInScreen)
        return node.isVisibleToUser && !bounds.isEmpty && bounds.bottom <= keyboardBounds.top
    }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 15_000
        while (!condition() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
        assertTrue(message, condition())
    }
}
