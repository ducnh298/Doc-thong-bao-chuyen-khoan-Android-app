package com.app.docthongbaochuyenkhoan.service

import android.app.Notification
import android.content.ComponentName
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.app.docthongbaochuyenkhoan.controller.NotificationMessageParser
import com.app.docthongbaochuyenkhoan.controller.NotificationReader
import com.app.docthongbaochuyenkhoan.controller.SharedPreferencesManager
import com.app.docthongbaochuyenkhoan.flow.TransactionFlowManager
import com.app.docthongbaochuyenkhoan.model.Bank
import com.app.docthongbaochuyenkhoan.model.Transaction
import com.app.docthongbaochuyenkhoan.model.database.AppDatabase
import com.app.docthongbaochuyenkhoan.model.database.TransactionDao
import com.app.docthongbaochuyenkhoan.utils.DiagnosticLogger
import com.app.docthongbaochuyenkhoan.utils.NotificationDeduplicator
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MyNotificationListenerService : NotificationListenerService() {

    private lateinit var notificationReader: NotificationReader
    private lateinit var transactionDao: TransactionDao
    private val job = SupervisorJob()
    // CoroutineExceptionHandler: log lỗi từ coroutine thay vì để crash app
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Unhandled coroutine exception", throwable)
        DiagnosticLogger.error(TAG, "Coroutine lỗi: ${throwable.javaClass.simpleName}")
    }
    private val coroutineScope = CoroutineScope(Dispatchers.IO + job + exceptionHandler)
    private val notificationDeduplicator = NotificationDeduplicator()

    override fun onCreate() {
        super.onCreate()
        SharedPreferencesManager.init(applicationContext)
        transactionDao = AppDatabase.getDatabase(applicationContext).transactionDao()
        notificationReader = NotificationReader(applicationContext)
        Log.i(TAG, "Service created")
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        isNotificationListenerEnabled = SharedPreferencesManager.isNotificationListenerEnabled()
        isNotificationReceivedEnabled = SharedPreferencesManager.isNotificationReceivedEnabled()
        isNotificationSentEnabled = SharedPreferencesManager.isNotificationSentEnabled()
        // Đảm bảo foreground service chạy để ROM không kill process giữa chừng
        KeepAliveService.start(applicationContext)
        Log.i(TAG, "Listener connected — enabled=$isNotificationListenerEnabled received=$isNotificationReceivedEnabled sent=$isNotificationSentEnabled")
        DiagnosticLogger.info(
            TAG,
            "Listener kết nối: app=$isNotificationListenerEnabled, nhận=$isNotificationReceivedEnabled, chuyển=$isNotificationSentEnabled"
        )
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!isNotificationListenerEnabled) return

        // Đọc dữ liệu ngay trước khi launch coroutine — sbn có thể bị recycle sau callback
        val packageName = sbn.packageName ?: return
        val notificationKey = sbn.key
        val detectedBank = Bank.fromPackageName(packageName)
        val extras = sbn.notification?.extras ?: run {
            if (detectedBank != Bank.UNKNOWN) {
                DiagnosticLogger.warning(TAG, "Bỏ qua $packageName: notification không có extras")
            }
            return
        }
        val title = listOfNotNull(
            extras.getCharSequence(Notification.EXTRA_TITLE),
            extras.getCharSequence(Notification.EXTRA_TITLE_BIG)
        ).firstOrNull { it.isNotBlank() }?.toString()
        val allContentCandidates = listOfNotNull(
            extras.getCharSequence(Notification.EXTRA_TEXT),
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT),
            extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n")
        ).map { it.toString() }.filter { it.isNotBlank() }.distinct()
        val contentCandidates = if (detectedBank != Bank.UNKNOWN) {
            // Ưu tiên TEXT như logic cũ, sau đó thử BIG_TEXT và TEXT_LINES nếu chưa tách được.
            allContentCandidates
        } else {
            // Giữ hành vi cũ cho app chưa nhận diện: ưu tiên TEXT để hạn chế nhận nhầm.
            listOfNotNull(
                extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
                extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
                extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n")
            ).firstOrNull { it.isNotBlank() }?.let(::listOf).orEmpty()
        }

        if (packageName.isBlank() || title.isNullOrBlank() || contentCandidates.isEmpty()) {
            if (detectedBank != Bank.UNKNOWN) {
                DiagnosticLogger.warning(TAG, "Bỏ qua $packageName: thiếu tiêu đề hoặc nội dung notification")
            }
            return
        }

        if (contentCandidates.all(::isSensitiveContentHidden)) {
            DiagnosticLogger.warning(
                TAG,
                "$packageName: tất cả nội dung notification đều bị ẩn vì nhạy cảm"
            )
        }

        Log.d(TAG, "onNotificationPosted pkg=$packageName")
        if (detectedBank != Bank.UNKNOWN) {
            DiagnosticLogger.info(
                TAG, "Nhận notification: $packageName | Tiêu đề: $title | " +
                        "Nội dung: ${contentCandidates.joinToString(" | ")}"
            )
        }
        coroutineScope.launch {
            processNotification(notificationKey, packageName, title, contentCandidates)
        }
    }

    private fun processNotification(
        notificationKey: String,
        packageName: String,
        title: String,
        contentCandidates: List<String>
    ) {
        try {
            val detectedBank = Bank.fromPackageName(packageName)
            if (
                detectedBank == Bank.UNKNOWN &&
                !SharedPreferencesManager.isAutoDetectTransferNotificationsEnabled()
            ) {
                Log.d(TAG, "Unknown app skipped because automatic transfer detection is disabled: $packageName")
                return
            }

            val parsedTransaction = contentCandidates.asSequence()
                .mapNotNull { content ->
                    NotificationMessageParser.extractTransactionFromRawNotificationMessage(
                        packageName,
                        title,
                        content
                    )?.let { transaction -> transaction to content }
                }
                .firstOrNull()

            if (parsedTransaction != null) {
                val (transaction, parsedContent) = parsedTransaction
                val eventKey = "$notificationKey|${transaction.amount}|${parsedContent.hashCode()}"
                if (notificationDeduplicator.isDuplicate(eventKey)) {
                    DiagnosticLogger.warning(TAG, "Bỏ qua notification trùng từ $packageName")
                    return
                }

                Log.i(TAG, "Transaction parsed: bank=${transaction.bank} amount=${transaction.amount}")
                DiagnosticLogger.info(
                    TAG,
                    "Đã tách giao dịch: ${transaction.bank}, ${transaction.amount} | Nội dung: $parsedContent"
                )

                val isBankEnabled = SharedPreferencesManager.isBankEnabled(transaction.bank)
                if (transaction.bank == Bank.UNKNOWN && !isBankEnabled) {
                    DiagnosticLogger.warning(
                        TAG,
                        "Bỏ qua giao dịch chưa nhận diện: Bank Unknown đang tắt"
                    )
                    return
                }

                coroutineScope.launch {
                    val transactionId = transactionDao.insert(transaction).toInt()
                    TransactionFlowManager.emitTransaction(transaction.copy(id = transactionId))
                    Log.d(TAG, "Transaction saved to DB")
                    val shouldRead = (transaction.amount > 0 && isNotificationReceivedEnabled) ||
                            (transaction.amount < 0 && isNotificationSentEnabled)
                    if (shouldRead && isBankEnabled) {
                        notificationReader.addNotification(transaction)
                    } else {
                        Log.d(TAG, "TTS skipped — shouldRead=$shouldRead isBankEnabled=$isBankEnabled")
                        DiagnosticLogger.warning(
                            TAG,
                            "Không đọc: loại giao dịch=$shouldRead, bank bật=$isBankEnabled"
                        )
                    }
                }
            } else {
                Log.d(TAG, "No transaction extracted from pkg=$packageName")
                if (detectedBank != Bank.UNKNOWN) {
                    DiagnosticLogger.warning(TAG, "Không tách được giao dịch từ $packageName")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error processing notification from $packageName", e)
            DiagnosticLogger.error(TAG, "Lỗi xử lý notification: ${e.javaClass.simpleName}")
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        Log.w(TAG, "Listener disconnected — requesting rebind")
        DiagnosticLogger.warning(TAG, "Listener ngắt kết nối, đang yêu cầu kết nối lại")
        requestRebind(ComponentName(this, MyNotificationListenerService::class.java))
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.i(TAG, "Service destroyed")
        instance = null
        job.cancel()
        if (::notificationReader.isInitialized) notificationReader.onDestroy()
        // Dừng KeepAlive khi NLS bị destroy (user revoke permission hoặc hệ thống kill).
        // onListenerConnected sẽ start lại khi hệ thống rebind.
        stopService(Intent(this, KeepAliveService::class.java))
    }

    companion object {
        private const val TAG = "NotifService"
        private const val SENSITIVE_CONTENT_HIDDEN_TEXT = "đã ẩn nội dung thông báo nhạy cảm"

        private fun isSensitiveContentHidden(content: String): Boolean =
            content.contains(SENSITIVE_CONTENT_HIDDEN_TEXT, ignoreCase = true)

        var instance: MyNotificationListenerService? = null
        var isNotificationListenerEnabled: Boolean = true
        var isNotificationReceivedEnabled: Boolean = true
        var isNotificationSentEnabled: Boolean = true
    }
}
