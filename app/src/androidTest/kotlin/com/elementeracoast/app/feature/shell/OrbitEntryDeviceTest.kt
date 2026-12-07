package com.elementeracoast.app.feature.shell

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.elementeracoast.app.core.local.NativeWorkspace
import com.elementeracoast.app.feature.wolf.WolfStore
import com.elementeracoast.app.ui.theme.CoastThemePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class OrbitEntryDeviceTest {
    @Test fun drawerDeckAndRoomNavigation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        // Use an empty offline emulator workspace, without a server account.
        check(NativeWorkspace.select(context, true))
        NativeWorkspace.initialize(context)
        WolfStore(NativeWorkspace.persistence(context)).setTheme(CoastThemePreset.Orbit)
        val launch = requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        fun control(label: String): UiObject2 {
            val selector = By.descContains(label)
            for (i in 0 until 30) {
                (device.findObject(selector) ?: device.findObject(By.textContains(label)))?.let { return it }
                Thread.sleep(200)
            }
            error("Missing control: " + label)
        }
        val images = File(context.getExternalFilesDir(null), "orbit-acceptance").apply { mkdirs() }
        fun capture(name: String) {
            device.waitForIdle()
            assertTrue(device.takeScreenshot(File(images, name + ".png")))
        }
        val menu = control("打开侧边栏").visibleBounds
        // Tap the middle of the model display between the menu and three action keys.
        val keySlot = (48 * context.resources.displayMetrics.density).toInt()
        val displayCenter = (menu.right + device.displayWidth - 3 * keySlot) / 2
        device.click(displayCenter, menu.centerY())
        control("当前模型 · 推理强度")
        device.pressBack()
        control("打开侧边栏").click()
        val card = control("同轨光碟机")
        assertEquals(1, device.findObjects(By.text("ORBIT  /  EC–0711")).size)
        assertTrue(control("搜索窗口与原文").visibleBounds.centerY() < card.visibleBounds.centerY())
        assertTrue(card.visibleBounds.centerY() < control("纪念日").visibleBounds.centerY())
        capture("drawer")
        control("同轨光碟机").click()
        control("换一张贴纸").click()
        control("点点").click()
        control("灯塔来信").click()
        val disc = control("播放或暂停").visibleBounds
        val channel = control("进入灯塔来信").visibleBounds
        assertTrue("Portrait disc is too small: $disc", disc.width() > device.displayWidth / 2)
        assertTrue("Keypad must be below the disc: $disc / $channel", channel.top >= disc.bottom)
        control("进入灯塔来信")
        capture("sea-mail")
        control("进入灯塔来信").click()
        assertTrue(device.wait(Until.gone(By.desc("进入灯塔来信")), 6000))
        control("打开侧边栏")
        // The single-line LCD exposes the active room as its accessibility state.
        fun hasLighthouseState(node: android.view.accessibility.AccessibilityNodeInfo?): Boolean {
            if (node == null) return false
            if (node.stateDescription?.contains("灯塔来信") == true) return true
            return (0 until node.childCount).any { hasLighthouseState(node.getChild(it)) }
        }
        assertTrue("Active room should be Lighthouse", (0 until 30).any {
            hasLighthouseState(instrumentation.uiAutomation.rootInActiveWindow).also { found ->
                if (!found) Thread.sleep(200)
            }
        })
        capture("native-room")
        control("打开侧边栏").click()
        control("同轨光碟机").click()
        control("进入灯塔来信")
        control("关闭光碟机")
        device.pressBack()
        control("同轨光碟机")
        device.pressBack()
        control("打开侧边栏")
    }
}
