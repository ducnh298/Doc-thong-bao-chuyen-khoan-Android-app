package com.app.docthongbaochuyenkhoan.controller

import android.content.Context
import android.content.SharedPreferences
import com.app.docthongbaochuyenkhoan.R
import com.app.docthongbaochuyenkhoan.model.Bank

object SharedPreferencesManager {
    private const val PREFS_NAME = "app_prefs"
    private const val TTS_ENGINE = "tts_engine"
    private const val TTS_SPEECH_RATE = "tts_speech_rate"
    private const val TTS_PITCH = "tts_pitch"
    private const val TTS_VOICE = "tts_voice"
    private const val APP_NOTIFICATION_VOLUME = "app_notification_volume"
    private const val AUTO_DETECT_TRANSFER_NOTIFICATIONS = "auto_detect_transfer_notifications"
    private const val DIAGNOSTIC_LOGS = "diagnostic_logs"
    private const val MAX_DIAGNOSTIC_LOG_ENTRIES = 200
    private const val DIAGNOSTIC_LOG_WINDOW_MS = 24 * 60 * 60 * 1000L
    private lateinit var appContext: Context
    private lateinit var sharedPreferences: SharedPreferences
    private lateinit var editor: SharedPreferences.Editor

    fun init(context: Context) {
        appContext = context.applicationContext
        sharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        editor = sharedPreferences.edit()
    }

    private fun getDataString(key: String, defaultValue: String): String {
        return sharedPreferences.getString(key, defaultValue) ?: defaultValue
    }

    private fun saveDataString(key: String, value: String) {
        editor.putString(key, value)
        editor.apply()
    }

    fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        sharedPreferences.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unRegisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        sharedPreferences.unregisterOnSharedPreferenceChangeListener(listener)
    }

    fun isNightModeEnabled(): Boolean {
        return getDataString(appContext.getString(R.string.night_mode_enabled), "false") == "true"
    }

    fun saveNightModeEnabled(isEnabled: Boolean) {
        saveDataString(appContext.getString(R.string.night_mode_enabled), isEnabled.toString())
    }

    fun isNotificationListenerEnabled(): Boolean {
        return getDataString(appContext.getString(R.string.notification_enabled), "true") == "true"
    }

    fun saveNotificationListenerEnabled(isEnabled: Boolean) {
        saveDataString(appContext.getString(R.string.notification_enabled), isEnabled.toString())
    }

    fun isNotificationReceivedEnabled(): Boolean {
        return getDataString(appContext.getString(R.string.notification_received_enabled), "true") == "true"
    }

    fun saveNotificationReceivedEnabled(isEnabled: Boolean) {
        saveDataString(appContext.getString(R.string.notification_received_enabled), isEnabled.toString())
    }

    fun isNotificationSentEnabled(): Boolean {
        return getDataString(appContext.getString(R.string.notification_sent_enabled), "false") == "true"
    }

    fun saveNotificationSentEnabled(isEnabled: Boolean) {
        saveDataString(appContext.getString(R.string.notification_sent_enabled), isEnabled.toString())
    }

    fun getNotificationContentReceived(): String {
        return getDataString(
            appContext.getString(R.string.notification_content_received),
            appContext.getString(R.string.notification_content_received_default)
        )
    }

    fun saveNotificationContentReceived(content: String) {
        saveDataString(appContext.getString(R.string.notification_content_received), content)
    }

    fun getNotificationContentSent(): String {
        return getDataString(
            appContext.getString(R.string.notification_content_sent),
            appContext.getString(R.string.notification_content_sent_default)
        )
    }

    fun saveNotificationContentSent(content: String) {
        saveDataString(appContext.getString(R.string.notification_content_sent), content)
    }

    fun getNotificationSound(): String {
        return getDataString(
            appContext.getString(R.string.notification_sound),
            ""
        )
    }

    fun saveNotificationSound(sound: String) {
        saveDataString(appContext.getString(R.string.notification_sound), sound)
    }

    fun removeNotificationSound() {
        editor.remove(appContext.getString(R.string.notification_sound))
        editor.commit()
    }

    fun saveNotShowAgainDialogSettingHelper(show: Boolean){
        saveDataString(appContext.getString(R.string.not_show_again_dialog_tts_helper), show.toString())
    }

    fun getNotShowAgainDialogSettingHelper(): Boolean{
        return getDataString(appContext.getString(R.string.not_show_again_dialog_tts_helper), "true") == "true"
    }

    /** Empty value means use the TTS engine selected in Android system settings. */
    fun getTtsEngine(): String = getDataString(TTS_ENGINE, "")

    fun saveTtsEngine(enginePackageName: String) {
        saveDataString(TTS_ENGINE, enginePackageName)
    }

    fun getTtsSpeechRate(): Float =
        getDataString(TTS_SPEECH_RATE, "1.0").toFloatOrNull()?.coerceIn(0.5f, 2.0f) ?: 1.0f

    fun saveTtsSpeechRate(rate: Float) {
        saveDataString(TTS_SPEECH_RATE, rate.coerceIn(0.5f, 2.0f).toString())
    }

    fun getTtsPitch(): Float =
        getDataString(TTS_PITCH, "1.0").toFloatOrNull()?.coerceIn(0.5f, 2.0f) ?: 1.0f

    fun saveTtsPitch(pitch: Float) {
        saveDataString(TTS_PITCH, pitch.coerceIn(0.5f, 2.0f).toString())
    }

    /** Empty value means use the engine's default Vietnamese voice. */
    fun getTtsVoice(): String = getDataString(TTS_VOICE, "")

    fun saveTtsVoice(voiceName: String) {
        saveDataString(TTS_VOICE, voiceName)
    }

    fun saveTtsSettings(enginePackageName: String, voiceName: String, speechRate: Float, pitch: Float) {
        sharedPreferences.edit()
            .putString(TTS_ENGINE, enginePackageName)
            .putString(TTS_VOICE, voiceName)
            .putString(TTS_SPEECH_RATE, speechRate.coerceIn(0.5f, 2.0f).toString())
            .putString(TTS_PITCH, pitch.coerceIn(0.5f, 2.0f).toString())
            .apply()
    }

    /** Per-app gain for the notification chime and speech; does not change other apps' volume. */
    fun getAppNotificationVolume(): Float =
        getDataString(APP_NOTIFICATION_VOLUME, "1.0").toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f

    fun saveAppNotificationVolume(volume: Float) {
        saveDataString(APP_NOTIFICATION_VOLUME, volume.coerceIn(0f, 1f).toString())
    }

    fun isBankEnabled(bank: Bank): Boolean {
        return sharedPreferences.getBoolean("bank_enabled_${bank.name}", true)
    }

    fun saveBankEnabled(bank: Bank, isEnabled: Boolean) {
        editor.putBoolean("bank_enabled_${bank.name}", isEnabled)
        editor.apply()
    }

    /** Allows parsing transfer notifications from apps whose bank is not yet recognised. */
    fun isAutoDetectTransferNotificationsEnabled(): Boolean {
        return sharedPreferences.getBoolean(AUTO_DETECT_TRANSFER_NOTIFICATIONS, true)
    }

    fun saveAutoDetectTransferNotificationsEnabled(isEnabled: Boolean) {
        editor.putBoolean(AUTO_DETECT_TRANSFER_NOTIFICATIONS, isEnabled)
        editor.apply()
    }

    @Synchronized
    fun appendDiagnosticLog(entry: String) {
        val now = System.currentTimeMillis()
        val entries = validDiagnosticLogEntries(now).toMutableList()
        entries += "$now|${entry.replace('\n', ' ').take(500)}"
        sharedPreferences.edit()
            .putString(DIAGNOSTIC_LOGS, entries.takeLast(MAX_DIAGNOSTIC_LOG_ENTRIES).joinToString("\n"))
            .apply()
    }

    @Synchronized
    fun getDiagnosticLogs(): String {
        val entries = validDiagnosticLogEntries(System.currentTimeMillis())
        sharedPreferences.edit().putString(DIAGNOSTIC_LOGS, entries.joinToString("\n")).apply()
        return entries.joinToString("\n") { it.substringAfter('|') }
    }

    fun clearDiagnosticLogs() {
        sharedPreferences.edit().remove(DIAGNOSTIC_LOGS).apply()
    }

    private fun validDiagnosticLogEntries(now: Long): List<String> {
        return getDataString(DIAGNOSTIC_LOGS, "")
            .lineSequence()
            .mapNotNull { entry ->
                val separatorIndex = entry.indexOf('|')
                if (separatorIndex <= 0) return@mapNotNull null

                val timestamp = entry.substring(0, separatorIndex).toLongOrNull()
                if (timestamp != null && now - timestamp in 0..DIAGNOSTIC_LOG_WINDOW_MS) entry else null
            }
            .toList()
    }

    fun restoreSetting() {
        editor.remove(appContext.getString(R.string.night_mode_enabled))
        editor.remove(appContext.getString(R.string.notification_received_enabled))
        editor.remove(appContext.getString(R.string.notification_sent_enabled))
        editor.remove(appContext.getString(R.string.notification_content_received))
        editor.remove(appContext.getString(R.string.notification_content_sent))
        editor.remove(appContext.getString(R.string.notification_sound))
        editor.remove(appContext.getString(R.string.not_show_again_dialog_tts_helper))
        editor.remove(TTS_ENGINE)
        editor.remove(TTS_SPEECH_RATE)
        editor.remove(TTS_PITCH)
        editor.remove(TTS_VOICE)
        editor.remove(APP_NOTIFICATION_VOLUME)
        editor.remove(AUTO_DETECT_TRANSFER_NOTIFICATIONS)
        editor.remove(DIAGNOSTIC_LOGS)

        editor.commit()
    }
}
