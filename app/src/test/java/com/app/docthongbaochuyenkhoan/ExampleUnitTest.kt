package com.app.docthongbaochuyenkhoan

import org.junit.Test

import org.junit.Assert.*
import com.app.docthongbaochuyenkhoan.controller.NotificationMessageParser

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun balanceChangeNotification_usesTheTransactionAmountInsteadOfCurrentBalance() {
        val content = """
                Số dư tài khoản vừa tăng 10.000 vào 15:05 ngày 03/12/2026

                Số dư hiện tại: 128.151 VND

                Mô tả: SON CHANH DA chuyển tiền qua MoMo

                Số tài khoản: xxxxxxxxx0142

                +128.151 ₫

                15:05:44-03/12/2026
            """.trimIndent()
        val method = NotificationMessageParser.Companion::class.java
            .getDeclaredMethod("extractAmountFromContent", String::class.java)
            .apply { isAccessible = true }

        assertEquals(10_000L, method.invoke(NotificationMessageParser.Companion, content))
    }

    @Test
    fun balanceDecreaseNotification_returnsNegativeTransactionAmount() {
        val content = "Số dư tài khoản vừa giảm 25.000 lúc 16:00. Số dư hiện tại: 103.151 VND"
        val method = NotificationMessageParser.Companion::class.java
            .getDeclaredMethod("extractAmountFromContent", String::class.java)
            .apply { isAccessible = true }

        assertEquals(-25_000L, method.invoke(NotificationMessageParser.Companion, content))
    }

    @Test
    fun notificationWithoutBalanceChangePhrase_keepsExistingAmountExtraction() {
        val content = "Số dư hiện tại: 128.151 VND"
        val method = NotificationMessageParser.Companion::class.java
            .getDeclaredMethod("extractAmountFromContent", String::class.java)
            .apply { isAccessible = true }

        assertEquals(128_151L, method.invoke(NotificationMessageParser.Companion, content))
    }
}
