package com.balancesentinel.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.balancesentinel.app.data.api.ProviderType
import com.balancesentinel.app.data.model.BalanceInfo
import com.balancesentinel.app.data.model.BalanceResponse
import com.balancesentinel.app.ui.theme.DeepSeekBalanceTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import android.view.View
import com.balancesentinel.app.data.model.AccountInfo
import org.robolectric.shadows.ShadowDialog

private fun screenshotsDir(): File =
    File(System.getProperty("screenshot.out") ?: "build/screenshots").apply { mkdirs() }

private fun singleFiatBalance(): BalanceResponse = BalanceResponse(
    isAvailable = true,
    balanceInfos = listOf(
        BalanceInfo(
            currency = "CNY",
            totalBalance = "128.50",
            grantedBalance = "0.00",
            toppedUpBalance = "128.50"
        )
    )
)

private fun ComponentActivity.renderCard(dark: Boolean, label: String) {
    setContent {
        DeepSeekBalanceTheme(darkTheme = dark, dynamicColor = false) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(12.dp)
            ) {
                AccountBalanceCard(
                    accountLabel = label,
                    accountId = "account-1",
                    providerType = ProviderType.DEEPSEEK,
                    balance = singleFiatBalance(),
                    now = 1_700_000_000_000L,
                    onLongPress = {},
                    onEdit = {},
                    onDelete = {}
                )
            }
        }
    }
}

private fun ComponentActivity.saveDecorScreenshot(fileName: String) {
    val view = window.decorView
    val width = view.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
    val height = view.height.takeIf { it > 0 } ?: view.measuredHeight
    if (width <= 0 || height <= 0) {
        throw AssertionError("Decor view has no size: ${width}x$height")
    }
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    view.draw(Canvas(bitmap))
    FileOutputStream(File(screenshotsDir(), fileName)).use { stream ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w411dp-h891dp-xhdpi")
class ConversionCardScreenshotZhTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun light() {
        rule.activity.renderCard(dark = false, label = "DeepSeek 主账户")
        rule.waitForIdle()
        rule.activity.saveDecorScreenshot("card_zh_light.png")
    }

    @Test
    fun dark() {
        rule.activity.renderCard(dark = true, label = "DeepSeek 主账户")
        rule.waitForIdle()
        rule.activity.saveDecorScreenshot("card_zh_dark.png")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
class ConversionCardScreenshotEnTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun light() {
        rule.activity.renderCard(dark = false, label = "DeepSeek Main")
        rule.waitForIdle()
        rule.activity.saveDecorScreenshot("card_en_light.png")
    }

    @Test
    fun dark() {
        rule.activity.renderCard(dark = true, label = "DeepSeek Main")
        rule.waitForIdle()
        rule.activity.saveDecorScreenshot("card_en_dark.png")
    }
}

private fun captureView(view: android.view.View, fileName: String) {
    if (view.width <= 0 || view.height <= 0) {
        val dm = view.resources.displayMetrics
        view.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(dm.widthPixels, android.view.View.MeasureSpec.AT_MOST),
            android.view.View.MeasureSpec.makeMeasureSpec(600, android.view.View.MeasureSpec.AT_MOST)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }
    val w = view.width
    val h = view.height
    if (w <= 0 || h <= 0) throw AssertionError("view has no size: ${w}x$h")
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(android.graphics.Color.TRANSPARENT)
    view.draw(canvas)
    FileOutputStream(File(screenshotsDir(), fileName)).use { stream ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
    }
}

private fun ComponentActivity.renderConversionRow(dark: Boolean, enabled: Boolean) {
    setContent {
        DeepSeekBalanceTheme(darkTheme = dark, dynamicColor = false) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(16.dp)
            ) {
                ConversionToggleRow(
                    conversionEnabled = enabled,
                    conversionSource = "CNY",
                    conversionTarget = "USD",
                    onToggle = {}
                )
            }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w411dp-h891dp-xhdpi")
class ConversionRowScreenshotZhTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun lightOff() {
        rule.activity.renderConversionRow(dark = false, enabled = false)
        rule.waitForIdle()
        rule.activity.saveDecorScreenshot("row_zh_light.png")
    }

    @Test
    fun darkOff() {
        rule.activity.renderConversionRow(dark = true, enabled = false)
        rule.waitForIdle()
        rule.activity.saveDecorScreenshot("row_zh_dark.png")
    }

    @Test
    fun lightOn() {
        rule.activity.renderConversionRow(dark = false, enabled = true)
        rule.waitForIdle()
        rule.activity.saveDecorScreenshot("row_zh_light_on.png")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
class ConversionRowScreenshotEnTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun lightOff() {
        rule.activity.renderConversionRow(dark = false, enabled = false)
        rule.waitForIdle()
        rule.activity.saveDecorScreenshot("row_en_light.png")
    }

    @Test
    fun darkOff() {
        rule.activity.renderConversionRow(dark = true, enabled = false)
        rule.waitForIdle()
        rule.activity.saveDecorScreenshot("row_en_dark.png")
    }
}
