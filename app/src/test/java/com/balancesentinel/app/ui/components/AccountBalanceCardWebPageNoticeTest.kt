package com.balancesentinel.app.ui.components

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.balancesentinel.app.R
import com.balancesentinel.app.data.api.ProviderType
import com.balancesentinel.app.data.model.BalanceInfo
import com.balancesentinel.app.data.model.BalanceResponse
import com.balancesentinel.app.ui.viewmodel.AccountRefreshUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 用户看到的最终效果：接口返回网页（HTML）时，卡片必须给出中文结论和下一步，
 * 而不是把原始英文脚本错误直接摆在红色文字里。
 */
@RunWith(RobolectricTestRunner::class)
class AccountBalanceCardWebPageNoticeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    // Mutation caught: 网页判定丢失时卡片仍显示英文 "Script network request failed"。
    @Test
    fun `web page failure renders the chinese explanation instead of the raw error`() {
        renderCard(webPageResponse = true)

        composeRule.onNodeWithText(context.getString(R.string.home_query_failed_web_page))
            .assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.home_query_failed_web_page_hint))
            .assertIsDisplayed()
        composeRule.onNodeWithText(RAW_ERROR_MESSAGE).assertDoesNotExist()
    }

    // Mutation caught: 把普通网络失败也画成「接口返回了网页」，误导用户去检查接口地址。
    @Test
    fun `ordinary network failure keeps the raw message`() {
        renderCard(webPageResponse = false)

        composeRule.onNodeWithText(RAW_ERROR_MESSAGE).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.home_query_failed_web_page))
            .assertDoesNotExist()
    }

    private fun renderCard(webPageResponse: Boolean) {
        composeRule.setContent {
            MaterialTheme {
                AccountBalanceCard(
                    accountLabel = "A6api",
                    accountId = "acc-a6api",
                    providerType = ProviderType.CUSTOM,
                    balance = BalanceResponse(
                        isAvailable = true,
                        balanceInfos = listOf(
                            BalanceInfo("USD", "0.89", "0", "0")
                        )
                    ),
                    now = NOW,
                    onLongPress = {},
                    onEdit = {},
                    onDelete = {},
                    refreshState = AccountRefreshUiState(
                        isLoading = false,
                        stale = true,
                        errorMessage = RAW_ERROR_MESSAGE,
                        webPageResponse = webPageResponse
                    )
                )
            }
        }
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val RAW_ERROR_MESSAGE = "[A6api] Script network request failed"
    }
}