package app.tuivoz.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import android.app.Instrumentation
import java.io.File
import java.io.FileInputStream

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun generate() = baselineProfileRule.collect(
        packageName = "app.tuivoz",
        includeInStartupProfile = true
    ) {
        val instrument = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrument)
        device.pressHome()
        startActivityAndWait()
        if (device.wait(Until.hasObject(By.text("Thiết lập TuiVoz")), 5_000)) {
            val hostField = device.findObject(By.clazz("android.widget.EditText"))
                ?: error("First-run host field was not found")
            hostField.click()
            hostField.text = "https://tuivoz.vercel.app"
            device.pressBack()
            val save = device.findObject(By.text("Lưu và tiếp tục"))
                ?: error("First-run save button was not found")
            if (save.isClickable) save.click() else device.click(save.visibleBounds.centerX(), save.visibleBounds.centerY())
        } else if (!device.wait(Until.hasObject(By.text("Diễn đàn")), 10_000)) {
            dumpUi(instrument)
            val hostField = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 10_000)
                ?: error("Neither first-run setup nor Home loaded")
            hostField.click()
            hostField.text = "https://tuivoz.vercel.app"
            device.pressBack()
            requireNotNull(device.findObject(By.text("Lưu và tiếp tục"))) {
                "First-run save button was not found"
            }.click()
        }

        requireTrue("Home failed to load", device.wait(Until.hasObject(By.text("Diễn đàn")), 30_000))
        device.waitForIdle(5_000)
        device.swipe(540, 1600, 540, 620, 12)
        device.waitForIdle(2_000)
        device.swipe(540, 620, 540, 1600, 12)
        device.waitForIdle(2_000)

        requireNotNull(device.findObject(By.text("Đăng nhập"))) { "Login entry was not found on Home" }.click()
        val loginAction = device.wait(
            Until.findObject(By.text("Đăng nhập với voz.vn")),
            10_000
        ) ?: error("Login screen action was not found")
        loginAction.click()
        requireTrue("OAuth WebView did not open", device.wait(Until.hasObject(By.text("Đóng")), 20_000))
        device.waitForIdle(5_000)
        requireNotNull(device.findObject(By.text("Đóng"))) { "OAuth WebView close action was not found" }.click()
        requireTrue("Login screen did not remain after closing WebView", device.wait(Until.hasObject(By.text("Đăng nhập với voz.vn")), 10_000))
        device.pressBack()
        requireTrue("Home did not return after closing login", device.wait(Until.hasObject(By.text("Diễn đàn")), 10_000))

        requireNotNull(device.findObject(By.text("Điểm báo"))) { "Điểm báo forum was not found on Home" }.click()
        val guideThread = device.wait(
            Until.findObject(By.textContains("Hướng dẫn điểm báo")),
            20_000
        ) ?: error("Hướng dẫn điểm báo thread was not found in Điểm báo")
        guideThread.click()
        device.waitForIdle(6_000)
        repeat(8) {
            val viewportBottom = device.displayHeight - 180
            device.swipe(540, viewportBottom - 500, 540, 260, 14)
            device.waitForIdle(1_000)
        }
        val guideNextPage = device.findObject(By.text("Sau ›"))
        if (guideNextPage != null) {
            guideNextPage.click()
            device.waitForIdle(5_000)
        }
        device.pressBack()
        device.waitForIdle(2_000)

        requireNotNull(device.findObject(By.desc("Tìm kiếm"))) { "Search header icon was not found" }.click()
        device.waitForIdle(2_000)
        requireNotNull(device.findObject(By.text("Trang tìm kiếm"))) { "Search menu page action was not found" }.click()
        requireTrue("Search screen did not open", device.wait(Until.hasObject(By.text("Từ khoá")), 10_000))
        device.waitForIdle(3_000)
        device.pressBack()
        device.waitForIdle(2_000)

        device.executeShellCommand(
            "am start -a android.intent.action.VIEW " +
                "-d 'https://voz.vn/t/build-xong-tien-ich-tu-dich-va-long-tieng-cho-youtube.1248275/' " +
                "-p app.tuivoz"
        )
        requireTrue("Deep-link thread did not open", device.wait(Until.hasObject(By.textContains("Build xong tiện ích")), 20_000))
        device.waitForIdle(5_000)
        var embedPrompt = device.findObject(By.text("Bấm để tải embed"))
        var embedScrolls = 0
        while (embedPrompt == null && embedScrolls < 10) {
            device.swipe(540, device.displayHeight - 680, 540, 300, 12)
            device.waitForIdle(1_000)
            embedPrompt = device.findObject(By.text("Bấm để tải embed"))
            embedScrolls++
        }
        requireNotNull(embedPrompt) { "No click-to-load embed was found in the linked thread" }.click()
        device.waitForIdle(8_000)
        device.pressBack()
        device.waitForIdle(2_000)

        device.executeShellCommand(
            "am start -a android.intent.action.VIEW " +
                "-d 'https://voz.vn/t/tong-hop-nhung-addon-chat-cho-firefox-chromium.682181/' " +
                "-p app.tuivoz"
        )
        requireTrue("Second deep-link thread did not open", device.wait(Until.hasObject(By.textContains("Tổng hợp những addon chat")), 20_000))
        device.waitForIdle(5_000)
        var nextPage = device.findObject(By.text("Sau ›"))
        var pageScrolls = 0
        while (nextPage == null && pageScrolls < 20) {
            device.swipe(540, device.displayHeight - 680, 540, 300, 12)
            device.waitForIdle(1_000)
            nextPage = device.findObject(By.text("Sau ›"))
            pageScrolls++
        }
        requireNotNull(nextPage) { "Next page control was not found in the addon chat thread" }.click()
        requireTrue("Thread page 2 did not load", device.wait(Until.hasObject(By.textContains("Trang 2 /")), 20_000))
        device.waitForIdle(5_000)
        device.pressBack()
        device.waitForIdle(2_000)
    }

    private fun requireTrue(message: String, condition: Boolean) {
        check(condition) { message }
    }

    private fun dumpUi(instrumentation: Instrumentation) {
        try {
            val dir = instrumentation.targetContext.getExternalFilesDir(null)
                ?: instrumentation.context.getExternalFilesDir(null)
                ?: instrumentation.targetContext.filesDir
            dir.mkdirs()
            instrumentation.uiAutomation.executeShellCommand("uiautomator dump /sdcard/baseline-ui-dump.xml").close()
            val dump = instrumentation.uiAutomation.executeShellCommand("cat /sdcard/baseline-ui-dump.xml").use { pfd ->
                FileInputStream(pfd.fileDescriptor).bufferedReader().readText()
            }
            File(dir, "baseline-ui-dump.xml").writeText(dump)
            instrumentation.uiAutomation.executeShellCommand("screencap -p /sdcard/baseline-ui.png").close()
            instrumentation.uiAutomation.executeShellCommand("cp /sdcard/baseline-ui.png ${dir.absolutePath}/baseline-ui.png").close()
        } catch (_: Exception) {
        }
    }
}
