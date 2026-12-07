package com.app.docthongbaochuyenkhoan.controller

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.util.Log
import com.app.docthongbaochuyenkhoan.R
import com.app.docthongbaochuyenkhoan.model.Transaction
import com.app.docthongbaochuyenkhoan.utils.AppUtils
import com.app.docthongbaochuyenkhoan.utils.DiagnosticLogger
import com.app.docthongbaochuyenkhoan.utils.MediaPlayerUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import androidx.core.net.toUri
import kotlin.time.Duration.Companion.milliseconds

class NotificationReader(private var context: Context) {

    companion object {
        private const val TAG = "NotifReader"
    }

    private lateinit var textToSpeech: TextToSpeech
    private var ttsGeneration = 0
    private var preferenceListenerRegistered = false
    private val ttsAudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private var vibrator: Vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    private val job = Job()
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO + job)
    // @Volatile: được đọc từ IO coroutine, ghi từ main thread qua preferenceChangeListener
    @Volatile private var notificationSoundUri: Uri? = null

    // PARTIAL_WAKE_LOCK: giữ CPU tỉnh từ lúc nhận thông báo đến khi TTS đọc xong.
    // Không có wake lock → device ngủ giữa chừng → TTS không nói được trên máy cũ.
    private val wakeLock: PowerManager.WakeLock by lazy {
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DocChuyenKhoan:TtsWakeLock")
            .apply { setReferenceCounted(false) }
    }

    // ConcurrentLinkedQueue thread-safe, không cần synchronized khi add/poll
    private val notificationQueue = ConcurrentLinkedQueue<String>()
    // AtomicBoolean để compareAndSet — tránh race condition khi nhiều thread gọi đồng thời
    private val isProcessing = AtomicBoolean(false)
    @Volatile private var isSuccessFullyInit = false

    init {
        initializeTextToSpeech()
    }

    private fun initializeTextToSpeech(useSystemDefault: Boolean = false) {
        val generation = ++ttsGeneration
        val enginePackage = SharedPreferencesManager.getTtsEngine()
        val selectedEngine = if (useSystemDefault) "" else enginePackage
        val engineLabel = if (selectedEngine.isBlank()) "system default" else selectedEngine
        isSuccessFullyInit = false
        textToSpeech = if (selectedEngine.isBlank()) {
            TextToSpeech(context) { status -> onTtsInit(status, generation, engineLabel, useSystemDefault) }
        } else {
            TextToSpeech(context, { status -> onTtsInit(status, generation, engineLabel, false) }, selectedEngine)
        }
    }

    private fun onTtsInit(status: Int, generation: Int, engineLabel: String, isFallback: Boolean) {
        if (generation != ttsGeneration) return
        Log.i(TAG, "TTS onInit: engine=$engineLabel status=${if (status == TextToSpeech.SUCCESS) "SUCCESS" else "FAILED($status)"}")

        if (status == TextToSpeech.SUCCESS) {
            textToSpeech.setAudioAttributes(ttsAudioAttributes)
            val langResult = textToSpeech.setLanguage(Locale("vi"))
            Log.i(TAG, "TTS setLanguage(vi): result=$langResult engine=$engineLabel")

            textToSpeech.setSpeechRate(SharedPreferencesManager.getTtsSpeechRate())
            textToSpeech.setPitch(SharedPreferencesManager.getTtsPitch())
            applySelectedVoice()

            if (langResult >= TextToSpeech.LANG_AVAILABLE) {
                isSuccessFullyInit = true
                Log.i(TAG, "TTS ready with $engineLabel (Vietnamese supported)")
            } else {
                Log.w(TAG, "Vietnamese not available on $engineLabel (langResult=$langResult)")
                DiagnosticLogger.warning(TAG, "TTS không hỗ trợ tiếng Việt (mã=$langResult)")
                if (!isFallback && SharedPreferencesManager.getTtsEngine().isNotBlank()) {
                    fallbackToSystemDefault()
                } else {
                    Log.e(TAG, "Selected TTS engine does not support Vietnamese")
                    DiagnosticLogger.error(TAG, "Bộ TTS đã chọn không hỗ trợ tiếng Việt")
                    isSuccessFullyInit = true
                }
            }
        } else {
            if (!isFallback && SharedPreferencesManager.getTtsEngine().isNotBlank()) {
                Log.w(TAG, "Selected TTS engine unavailable, falling back to system default")
                DiagnosticLogger.warning(TAG, "Bộ TTS đã chọn không khả dụng, dùng bộ mặc định")
                fallbackToSystemDefault()
            } else {
                Log.e(TAG, "System TTS engine failed to initialize")
                DiagnosticLogger.error(TAG, "Không thể khởi tạo bộ TTS mặc định")
                isSuccessFullyInit = true
            }
        }

        // Chỉ đăng ký 1 lần dù onInit có thể được gọi nhiều lần khi retry
        if (!preferenceListenerRegistered) {
            notificationSoundUri = savedSoundUri()
            SharedPreferencesManager.registerOnSharedPreferenceChangeListener(preferenceChangeListener)
            preferenceListenerRegistered = true
        }
    }

    private fun fallbackToSystemDefault() {
        textToSpeech.shutdown()
        initializeTextToSpeech(useSystemDefault = true)
    }

    private fun savedSoundUri(): Uri? {
        val path = SharedPreferencesManager.getNotificationSound()
        return if (path.isBlank()) null else path.toUri()
    }

    private val preferenceChangeListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                context.getString(R.string.notification_sound) -> notificationSoundUri = savedSoundUri()
                "tts_engine" -> {
                    textToSpeech.stop()
                    textToSpeech.shutdown()
                    initializeTextToSpeech()
                }
                "tts_speech_rate" -> textToSpeech.setSpeechRate(SharedPreferencesManager.getTtsSpeechRate())
                "tts_pitch" -> textToSpeech.setPitch(SharedPreferencesManager.getTtsPitch())
                "tts_voice" -> {
                    textToSpeech.stop()
                    applySelectedVoice()
                }
            }
        }

    private fun applySelectedVoice() {
        val voiceName = SharedPreferencesManager.getTtsVoice()
        if (voiceName.isBlank()) return
        val voice = textToSpeech.voices.orEmpty().firstOrNull {
            it.name == voiceName && it.locale.language.equals("vi", ignoreCase = true)
        }
        if (voice != null) {
            val result = textToSpeech.setVoice(voice)
            Log.i(TAG, "TTS setVoice($voiceName): result=$result")
        } else {
            Log.w(TAG, "Saved Vietnamese voice is no longer available: $voiceName")
        }
    }

    fun addNotification(transaction: Transaction) {
        Log.d(TAG, "addNotification: bank=${transaction.bank} amount=${transaction.amount} queueSize=${notificationQueue.size}")
        val notification = StringBuilder(transaction.bank.speakName)

        if (transaction.amount > 0) {
            val notificationContent = SharedPreferencesManager.getNotificationContentReceived()
            notification.append(" $notificationContent")
            notification.append(" ${AppUtils.formatCurrency(transaction.amount)}")
        } else {
            val notificationContent = SharedPreferencesManager.getNotificationContentSent()
            notification.append(" $notificationContent")
            notification.append(" ${AppUtils.formatCurrency(-transaction.amount)}")
        }

        notificationQueue.offer(notification.toString())
        startProcessingIfIdle()
    }

    private fun startProcessingIfIdle() {
        // compareAndSet đảm bảo chỉ 1 coroutine xử lý queue tại một thời điểm
        if (!isProcessing.compareAndSet(false, true)) return

        scope.launch(Dispatchers.IO) {
            try {
                wakeLock.acquire(60_000L) // tối đa 60s, Android yêu cầu luôn có timeout
                // Timeout 10s: safety net nếu TTS không bao giờ gọi onInit (thiết bị thiếu engine)
                val ready = withTimeoutOrNull(10_000) {
                    while (!isSuccessFullyInit) delay(100.milliseconds)
                }
                if (ready == null) {
                    Log.e(TAG, "TTS init timeout after 10s, proceeding without TTS")
                    DiagnosticLogger.error(TAG, "TTS khởi tạo quá 10 giây")
                }

                var msg = notificationQueue.poll()
                while (msg != null) {
                    readNotification(msg)
                    // Chờ MediaPlayer + TTS xong trước khi đọc thông báo tiếp theo
                    delay(300.milliseconds)
                    while (textToSpeech.isSpeaking) delay(100.milliseconds)
                    msg = notificationQueue.poll()
                }
            } finally {
                isProcessing.set(false)
                if (wakeLock.isHeld) wakeLock.release()
                // Nếu có item mới được thêm vào trong lúc coroutine đang dừng, khởi động lại
                if (notificationQueue.isNotEmpty()) startProcessingIfIdle()
            }
        }
    }

    private fun readNotification(notification: String?) {
        Log.d(TAG, "readNotification: \"$notification\"")
        DiagnosticLogger.info(TAG, "Bắt đầu đọc thông báo")
        makeVibration()
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, SharedPreferencesManager.getAppNotificationVolume())
        }
        // TTS không phụ thuộc vào callback hoàn tất nhạc chuông. Một số máy không gọi callback
        // này ổn định khiến giao dịch vẫn được lưu nhưng không có lời đọc.
        MediaPlayerUtils.playMedia(context, notificationSoundUri)
        val result = textToSpeech.speak(notification, TextToSpeech.QUEUE_FLUSH, params, null)
        if (result != TextToSpeech.SUCCESS) {
            Log.e(TAG, "TTS speak request failed: $result")
            DiagnosticLogger.error(TAG, "TTS từ chối yêu cầu đọc (mã=$result)")
        }
    }

    private fun makeVibration() {
        if (vibrator.hasVibrator()) {
            vibrator.vibrate(longArrayOf(0, 200, 100, 200), -1)
        }
    }

    fun onDestroy() {
        job.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        textToSpeech.stop()
        textToSpeech.shutdown()
        SharedPreferencesManager.unRegisterOnSharedPreferenceChangeListener(preferenceChangeListener)
    }
}
