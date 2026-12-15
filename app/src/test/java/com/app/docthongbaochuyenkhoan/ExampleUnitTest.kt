package com.app.docthongbaochuyenkhoan

import com.app.docthongbaochuyenkhoan.controller.NotificationMessageParser
import com.app.docthongbaochuyenkhoan.model.Bank
import com.app.docthongbaochuyenkhoan.utils.NotificationDeduplicator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
class ExampleUnitTest {
    @Test
    fun legacyCurrencyExtraction_hasPriorityOverBalanceChangePhrase() {
        val content = """
                Số dư tài khoản vừa tăng 10.000 vào 15:05 ngày 03/12/2026

                Số dư hiện tại: 128.151 VND

                Mô tả: SON CHANH DA chuyển tiền qua MoMo

                Số tài khoản: xxxxxxxxx0142

                +128.151 ₫

                15:05:44-03/12/2026
            """.trimIndent()
        assertEquals(128_151L, parse(content).amount)
    }

    @Test
    fun balanceDecreaseNotification_returnsNegativeTransactionAmount() {
        val content = "Số dư tài khoản vừa giảm 25.000 lúc 16:00"

        assertEquals(-25_000L, parse(content).amount)
    }

    @Test
    fun notificationWithoutBalanceChangePhrase_keepsExistingAmountExtraction() {
        val content = "Số dư hiện tại: 128.151 VND"

        assertEquals(128_151L, parse(content).amount)
    }

    @Test
    fun balanceChangePhrase_isUsedWhenLegacyCurrencyExtractionCannotFindAnAmount() {
        val content = "Số dư tài khoản vừa tăng 10.000 lúc 15:05"

        assertEquals(10_000L, parse(content).amount)
    }

    @Test
    fun balanceChangePhrase_requiresAmountImmediatelyAfterIncreaseOrDecrease() {
        val content = "Số dư tài khoản vừa tăng lên 10.000 lúc 15:05"

        assertNull(parseOrNull(content))
    }

    @Test
    fun sacombankBalanceNotification_extractsIncomingAmount() {
        val transaction = NotificationMessageParser.extractTransactionFromRawNotificationMessage(
            packageName = "com.sacombank.ewallet",
            title = "Thông báo giao dịch",
            content = "PS: +2,000 VND. Số dư khả dụng: 128,151 VND"
        )

        assertEquals(Bank.SACOMBANK, transaction?.bank)
        assertEquals(2_000L, transaction?.amount)
    }

    @Test
    fun notificationDeduplicator_skipsOnlyRepeatedNotificationEventWithinRetentionWindow() {
        var currentTime = 1_000L
        val deduplicator = NotificationDeduplicator(retentionMs = 5_000L) { currentTime }

        assertEquals(false, deduplicator.isDuplicate("same-notification"))
        assertEquals(true, deduplicator.isDuplicate("same-notification"))
        assertEquals(false, deduplicator.isDuplicate("different-notification"))

        currentTime += 5_001L
        assertEquals(false, deduplicator.isDuplicate("same-notification"))
    }

    private fun parse(content: String) = requireNotNull(parseOrNull(content))

    private fun parseOrNull(content: String) =
        NotificationMessageParser.extractTransactionFromRawNotificationMessage(
            packageName = "com.android.shell",
            title = "Tin nhắn Timo",
            content = content
        )
}
