package com.app.docthongbaochuyenkhoan.ui.dialog

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.widget.RadioButton
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.net.toUri
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.app.docthongbaochuyenkhoan.R
import com.app.docthongbaochuyenkhoan.controller.SharedPreferencesManager
import com.app.docthongbaochuyenkhoan.databinding.DialogChangeNotificationContentBinding
import com.app.docthongbaochuyenkhoan.databinding.DialogContactInfoBinding
import com.app.docthongbaochuyenkhoan.databinding.DialogAppTtsSettingsBinding
import com.app.docthongbaochuyenkhoan.databinding.DialogQrCodeBinding
import com.app.docthongbaochuyenkhoan.databinding.DialogSettingBinding
import com.app.docthongbaochuyenkhoan.databinding.DialogSupportMeBinding
import com.app.docthongbaochuyenkhoan.databinding.DialogTtsHelperBinding
import com.app.docthongbaochuyenkhoan.model.database.AppDatabase
import com.app.docthongbaochuyenkhoan.service.MyNotificationListenerService
import com.app.docthongbaochuyenkhoan.ui.activity.MainActivity
import com.app.docthongbaochuyenkhoan.utils.AppUtils.Companion.addClickAnimation
import com.app.docthongbaochuyenkhoan.utils.AppUtils.Companion.applyCustomStyle
import com.app.docthongbaochuyenkhoan.utils.AppUtils.Companion.getAppVersionInfo
import com.app.docthongbaochuyenkhoan.utils.MediaPlayerUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


class SettingDialogFragment : DialogFragment() {

    private data class PreviewRequest(
        val speechRate: Float,
        val pitch: Float,
        val voiceName: String
    )

    interface SettingDialogListener {
        fun onTvNotificationSoundClicked(): View.OnClickListener
        fun onAppEnabledChanged(isEnabled: Boolean)
    }

    private lateinit var binding: DialogSettingBinding
    private lateinit var listener: SettingDialogListener
    private var notificationSoundUri: Uri? = null
    private val volumePreviewHandler = Handler(Looper.getMainLooper())
    private val volumePreviewRunnable = Runnable {
        MediaPlayerUtils.playMedia(requireContext(), notificationSoundUri)
    }
    private var dialogChangeNotificationContent: AlertDialog? = null
    private var previewTextToSpeech: TextToSpeech? = null
    private var previewTtsGeneration = 0
    private var previewTtsEnginePackage: String? = null
    private var isPreviewTtsReady = false
    private var pendingPreviewRequest: PreviewRequest? = null
    private var languageCheckTextToSpeech: TextToSpeech? = null
    private var languageCheckGeneration = 0
    private var suppressSwitchEvent = false
    private val myEmail = "ducnhuu0298@gmail.com"
    private val myZaloPhoneNumber = "0972800125"

    companion object {
        fun newInstance(
            listener: SettingDialogListener
        ): SettingDialogFragment {
            val fragment = SettingDialogFragment()
            fragment.listener = listener
            return fragment
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        binding = DialogSettingBinding.inflate(layoutInflater)
        val builder = AlertDialog.Builder(requireContext(), R.style.CustomDialogTheme)
        builder.setView(binding.root)

        setupUI(binding)

        val dialog = builder.create()
        dialog.applyCustomStyle()

        return dialog
    }

    override fun onAttach(context: Context) {
        super.onAttach(context)
        activity?.let {
            if (it is MainActivity)
                listener = it
            else
                Log.e("SettingDialogFragment", "$it must implement SettingDialogListener")
        }
    }

    override fun onResume() {
        super.onResume()
        loadNotificationSoundNameAsync()
    }

    private fun setupUI(binding: DialogSettingBinding) {
        // Bật / Tắt toàn bộ ứng dụng
        MyNotificationListenerService.isNotificationListenerEnabled =
            SharedPreferencesManager.isNotificationListenerEnabled()
        binding.switchAppEnabled.isChecked =
            MyNotificationListenerService.isNotificationListenerEnabled

        binding.switchAppEnabled.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitchEvent) return@setOnCheckedChangeListener
            if (!isChecked) {
                suppressSwitchEvent = true
                binding.switchAppEnabled.isChecked = true
                suppressSwitchEvent = false
                showTurnOffConfirmationDialog(binding)
            } else {
                applyAppEnabledChange(true)
            }
        }

        binding.switchNightMode.isChecked =
            AppCompatDelegate.getDefaultNightMode() == AppCompatDelegate.MODE_NIGHT_YES

        binding.switchNightMode.setOnCheckedChangeListener { _, isChecked ->
            CoroutineScope(Dispatchers.Main).launch {
                delay(250)  // Delay 220ms for animation
                AppCompatDelegate.setDefaultNightMode(
                    if (isChecked) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
                )
                SharedPreferencesManager.saveNightModeEnabled(isChecked)
            }
        }

        binding.btnCheckPermission.setOnClickListener { openDialogRequestPermissions(false) }

        binding.btnAppTtsSettings.setOnClickListener { openAppTtsSettingsDialog() }

        val notificationReceivedEnabled = SharedPreferencesManager.isNotificationReceivedEnabled()
        binding.checkBoxReceivedNotification.isChecked = notificationReceivedEnabled
        binding.checkBoxReceivedNotification.setOnCheckedChangeListener { _, isChecked ->
            SharedPreferencesManager.saveNotificationReceivedEnabled(isChecked)
            MyNotificationListenerService.isNotificationReceivedEnabled = isChecked
            makeToast(
                "Đã ${if (isChecked) "bật" else "tắt"} đọc khi nhận tiền vào.",
                false
            )
        }

        val notificationSentEnabled = SharedPreferencesManager.isNotificationSentEnabled()
        binding.checkBoxSentNotification.isChecked = notificationSentEnabled
        binding.checkBoxSentNotification.setOnCheckedChangeListener { _, isChecked ->
            SharedPreferencesManager.saveNotificationSentEnabled(isChecked)
            MyNotificationListenerService.isNotificationSentEnabled = isChecked
            makeToast(
                "Đã ${if (isChecked) "bật" else "tắt"} đọc khi chuyển tiền đi.",
                false
            )
        }
        val notificationContentReceived = SharedPreferencesManager.getNotificationContentReceived()
        binding.tvNotificationContentReceived.text = notificationContentReceived
        binding.tvNotificationContentReceived.setOnClickListener {
            openChangeNotificationContentDialog(true)
        }

        val notificationContentSent = SharedPreferencesManager.getNotificationContentSent()
        binding.tvNotificationContentSent.text = notificationContentSent
        binding.tvNotificationContentSent.setOnClickListener {
            openChangeNotificationContentDialog(false)
        }

        binding.tvNotificationSound.setOnClickListener(listener.onTvNotificationSoundClicked())
        binding.btnResetNotificationSound.setOnClickListener {
            val defaultUri = "android.resource://${requireContext().packageName}/${R.raw.ting}"
            SharedPreferencesManager.saveNotificationSound(defaultUri)
            getNotificationSound()
            binding.tvNotificationSound.text = requireContext().getString(R.string.notification_sound_default_name)
        }

        fun updateVolumeLabel(volume: Int) {
            binding.tvChangeVolume.text = "Âm lượng ứng dụng: $volume%"
        }

        binding.seekBarVolume.max = 100
        binding.seekBarVolume.progress = (SharedPreferencesManager.getAppNotificationVolume() * 100).toInt()
        updateVolumeLabel(binding.seekBarVolume.progress)
        binding.seekBarVolume.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    updateVolumeLabel(progress)
                    if (fromUser) {
                        // Keep TalkBack's accessibility route, but control only this app's output.
                        SharedPreferencesManager.saveAppNotificationVolume(progress / 100f)
                    }
                }

                override fun onStartTrackingTouch(p0: SeekBar?) {
                }

                override fun onStopTrackingTouch(p0: SeekBar?) {
                    if (p0 != null) {
                        volumePreviewHandler.removeCallbacks(volumePreviewRunnable)
                        volumePreviewHandler.postDelayed(volumePreviewRunnable, 600)
                    }
                }
            }
        )

        binding.btnBankFilter.setOnClickListener { openBankFilterDialog() }
        binding.btnSupportMe.setOnClickListener { openSupportMeDialog() }
        binding.btnSupportMe.addClickAnimation()
        binding.btnBackupRestore.setOnClickListener { openDialogBackupRestore() }
        binding.btnRestoreSetting.setOnClickListener { restoreSetting() }
        binding.btnDeleteData.setOnClickListener { confirmDeleteData() }
        binding.btnContactInfo.setOnClickListener { openContactInfoDialog() }
        binding.btnShowTTSHelper.setOnClickListener { openDialogTTSHelper() }
        binding.btnRateApp.setOnClickListener { openPlayStoreForRating() }
        binding.btnClose.setOnClickListener { this.dismiss() }
        val (versionName, versionCode) = requireContext().getAppVersionInfo()
        binding.tvVersion.text = "Có gì mới - V$versionName ($versionCode)"
        binding.tvVersion.setOnClickListener { openVersionHistoryDialog() }
        binding.tvVersion.addClickAnimation()

        binding.btnCheckPermission.addClickAnimation()
        binding.btnBankFilter.addClickAnimation()
        binding.btnBackupRestore.addClickAnimation()
        binding.btnAppTtsSettings.addClickAnimation()
        binding.btnRestoreSetting.addClickAnimation()
        binding.btnDeleteData.addClickAnimation()
        binding.btnRateApp.addClickAnimation()
        binding.btnContactInfo.addClickAnimation()
        binding.btnShowTTSHelper.addClickAnimation()
        binding.btnClose.addClickAnimation()
    }

    private fun applyAppEnabledChange(isEnabled: Boolean) {
        MyNotificationListenerService.isNotificationListenerEnabled = isEnabled
        SharedPreferencesManager.saveNotificationListenerEnabled(isEnabled)
        listener.onAppEnabledChanged(isEnabled)

        val component = ComponentName(requireContext(), MyNotificationListenerService::class.java)
        if (isEnabled) {
            NotificationListenerService.requestRebind(component)
        } else {
            MyNotificationListenerService.instance?.requestUnbind()
        }

        makeToast(if (isEnabled) "Ứng dụng đang hoạt động" else "Ứng dụng đã tắt", false)
    }

    private fun showTurnOffConfirmationDialog(binding: DialogSettingBinding) {
        val dialogBinding = com.app.docthongbaochuyenkhoan.databinding.DialogConfirmTurnOffBinding
            .inflate(layoutInflater)
        val builder = AlertDialog.Builder(requireContext(), R.style.CustomDialogTheme)
        builder.setView(dialogBinding.root)

        val dialog = builder.create()
        dialog.applyCustomStyle()

        dialogBinding.iBtnClose.setOnClickListener { dialog.dismiss() }
        dialogBinding.btnCancel.setOnClickListener { dialog.dismiss() }
        dialogBinding.btnConfirmTurnOff.setOnClickListener {
            suppressSwitchEvent = true
            binding.switchAppEnabled.isChecked = false
            suppressSwitchEvent = false
            applyAppEnabledChange(false)
            dialog.dismiss()
        }

        dialogBinding.iBtnClose.addClickAnimation()
        dialogBinding.btnCancel.addClickAnimation()
        dialogBinding.btnConfirmTurnOff.addClickAnimation()

        dialog.show()
    }

    private fun openDialogRequestPermissions(autoClose: Boolean) {
        val dialog = RequestPermissionsDialogFragment.newInstance(autoClose)
        dialog.show(requireActivity().supportFragmentManager, "RequestPermissionsDialogFragment")
    }

    private fun openBankFilterDialog() {
        BankFilterDialogFragment.newInstance()
            .show(parentFragmentManager, "BankFilterDialogFragment")
    }

    private fun openDialogBackupRestore() {
        val dialog = BackupRestoreDialogFragment.newInstance()
        dialog.show(parentFragmentManager, "BackupRestoreDialogFragment")
    }

    private fun openAppTtsSettingsDialog() {
        val context = requireContext()
        var probe: TextToSpeech? = null
        probe = TextToSpeech(context) {
            // engines is available after initialization; always release this temporary instance.
            val engines = probe?.engines.orEmpty()
            probe?.shutdown()
            if (isAdded) {
                requireActivity().runOnUiThread {
                    showAppTtsSettingsDialog(engines)
                }
            }
        }
    }

    private fun showAppTtsSettingsDialog(engines: List<TextToSpeech.EngineInfo>) {
        val context = requireContext()
        val binding = DialogAppTtsSettingsBinding.inflate(layoutInflater)
        val dialog = AlertDialog.Builder(context, R.style.CustomDialogTheme)
            .setView(binding.root)
            .create()
        dialog.applyCustomStyle()

        val savedEngine = SharedPreferencesManager.getTtsEngine()
        val enginePackages = mutableListOf("")
        binding.radioGroupEngines.addView(RadioButton(context).apply {
            id = View.generateViewId()
            text = "Theo cài đặt TTS của hệ thống"
            isChecked = savedEngine.isBlank()
        })
        engines.forEach { engine ->
            enginePackages += engine.name
            binding.radioGroupEngines.addView(RadioButton(context).apply {
                id = View.generateViewId()
                text = engine.label.ifBlank { engine.name }
                isChecked = engine.name == savedEngine
            })
        }
        if (binding.radioGroupEngines.checkedRadioButtonId == View.NO_ID) {
            // The previously selected engine may have been uninstalled.
            binding.radioGroupEngines.check(binding.radioGroupEngines.getChildAt(0).id)
        }

        fun selectedEnginePackage(): String {
            val selectedButton = binding.radioGroupEngines
                .findViewById<View>(binding.radioGroupEngines.checkedRadioButtonId)
            val selectedIndex = binding.radioGroupEngines.indexOfChild(selectedButton).coerceAtLeast(0)
            return enginePackages[selectedIndex]
        }

        var selectedVoiceName = SharedPreferencesManager.getTtsVoice()
        var vietnameseVoices: List<Voice> = emptyList()
        var isLoadingVietnameseVoices = false

        fun voiceLabel(voiceName: String): String =
            if (voiceName.isBlank()) "Theo giọng tiếng Việt mặc định của bộ đọc"
            else vietnameseVoices.firstOrNull { it.name == voiceName }?.let { voice ->
                buildString {
                    append(voice.name)
                    if (voice.isNetworkConnectionRequired) append(" (cần Internet)")
                }
            } ?: "Giọng đã chọn không còn khả dụng"

        fun updateVoiceView() {
            binding.tvTtsVoice.text = voiceLabel(selectedVoiceName)
            binding.btnSelectTtsVoice.isEnabled = true
        }

        fun updateSystemTtsSettingsVisibility(enginePackage: String) {
            val visibility = if (enginePackage.isBlank()) View.VISIBLE else View.GONE
            binding.btnTtsLanguageSettings.visibility = visibility
            binding.viewTtsButtonSpacer.visibility = visibility
        }

        fun loadVoicesForSelectedEngine(enginePackage: String) {
            vietnameseVoices = emptyList()
            isLoadingVietnameseVoices = true
            binding.tvTtsVoice.text = "Đang tìm giọng tiếng Việt đã cài..."
            binding.btnSelectTtsVoice.isEnabled = true
            loadVietnameseVoices(enginePackage) { voices ->
                if (!isAdded || selectedEnginePackage() != enginePackage) return@loadVietnameseVoices
                vietnameseVoices = voices
                isLoadingVietnameseVoices = false
                if (selectedVoiceName.isNotBlank() && voices.none { it.name == selectedVoiceName }) {
                    selectedVoiceName = ""
                }
                updateVoiceView()
            }
        }

        binding.radioGroupEngines.setOnCheckedChangeListener { group, checkedId ->
            if (checkedId == View.NO_ID) return@setOnCheckedChangeListener
            val selectedIndex = group.indexOfChild(group.findViewById(checkedId)).coerceAtLeast(0)
            val enginePackage = enginePackages[selectedIndex]
            selectedVoiceName = ""
            checkVietnameseSupport(enginePackage)
            warmUpPreviewTts(enginePackage)
            loadVoicesForSelectedEngine(enginePackage)
            updateSystemTtsSettingsVisibility(enginePackage)
        }
        val initialEngineIndex = binding.radioGroupEngines.indexOfChild(
            binding.radioGroupEngines.findViewById(binding.radioGroupEngines.checkedRadioButtonId)
        ).coerceAtLeast(0)
        warmUpPreviewTts(enginePackages[initialEngineIndex])
        loadVoicesForSelectedEngine(enginePackages[initialEngineIndex])
        updateSystemTtsSettingsVisibility(enginePackages[initialEngineIndex])

        fun configureSlider(slider: SeekBar, updateLabel: (Float) -> Unit, initialValue: Float) {
            slider.max = 150 // 0.50x to 2.00x
            slider.progress = ((initialValue * 100).toInt() - 50).coerceIn(0, slider.max)
            updateLabel((slider.progress + 50) / 100f)
            slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    updateLabel((progress + 50) / 100f)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
            })
        }
        configureSlider(binding.seekBarTtsRate, { value ->
            binding.tvTtsRate.text = "Tốc độ đọc: ${"%.2f".format(value)}x"
        }, SharedPreferencesManager.getTtsSpeechRate())
        configureSlider(binding.seekBarTtsPitch, { value ->
            binding.tvTtsPitch.text = "Cao độ: ${"%.2f".format(value)}x"
        }, SharedPreferencesManager.getTtsPitch())

        binding.btnPreviewTts.setOnClickListener {
            previewTextToSpeech(
                enginePackage = selectedEnginePackage(),
                speechRate = (binding.seekBarTtsRate.progress + 50) / 100f,
                pitch = (binding.seekBarTtsPitch.progress + 50) / 100f,
                voiceName = selectedVoiceName
            )
        }
        binding.btnSelectTtsVoice.setOnClickListener {
            if (isLoadingVietnameseVoices) {
                makeToast("Đang kiểm tra giọng tiếng Việt của bộ đọc...", false)
                return@setOnClickListener
            }
            if (vietnameseVoices.isEmpty()) {
                makeToast(
                    "Bộ đọc đã chọn chưa có giọng tiếng Việt. Hãy mở Cài đặt TTS hệ thống để cài thêm.",
                    true
                )
                return@setOnClickListener
            }
            val choices = listOf("Theo giọng tiếng Việt mặc định của bộ đọc") +
                vietnameseVoices.map { voiceLabel(it.name) }
            val checkedItem = vietnameseVoices.indexOfFirst { it.name == selectedVoiceName } + 1
            AlertDialog.Builder(context, R.style.CustomDialogTheme)
                .setTitle("Chọn giọng tiếng Việt")
                .setSingleChoiceItems(choices.toTypedArray(), checkedItem) { voiceDialog, index ->
                    selectedVoiceName = if (index == 0) "" else vietnameseVoices[index - 1].name
                    updateVoiceView()
                    voiceDialog.dismiss()
                }
                .show()
        }
        binding.btnTtsLanguageSettings.setOnClickListener {
            try {
                startActivity(Intent("com.android.settings.TTS_SETTINGS"))
            } catch (_: ActivityNotFoundException) {
                makeToast("Không mở được cài đặt giọng đọc trên thiết bị này.", false)
            }
        }
        binding.btnClose.setOnClickListener { dialog.dismiss() }
        binding.btnCancel.setOnClickListener { dialog.dismiss() }
        binding.btnSave.setOnClickListener {
            SharedPreferencesManager.saveTtsSettings(
                enginePackageName = selectedEnginePackage(),
                voiceName = selectedVoiceName,
                speechRate = (binding.seekBarTtsRate.progress + 50) / 100f,
                pitch = (binding.seekBarTtsPitch.progress + 50) / 100f
            )
            makeToast("Đã lưu cài đặt giọng đọc", false)
            dialog.dismiss()
        }
        binding.btnClose.addClickAnimation()
        binding.btnCancel.addClickAnimation()
        binding.btnSave.addClickAnimation()
        binding.btnPreviewTts.addClickAnimation()
        binding.btnSelectTtsVoice.addClickAnimation()
        binding.btnTtsLanguageSettings.addClickAnimation()
        dialog.setOnDismissListener {
            releasePreviewTts()
            releaseLanguageCheckTts()
        }
        dialog.show()
    }

    private fun checkVietnameseSupport(enginePackage: String) {
        releaseLanguageCheckTts()
        val generation = ++languageCheckGeneration
        var checker: TextToSpeech? = null
        val onInit = TextToSpeech.OnInitListener { status ->
            val currentTts = checker ?: return@OnInitListener
            if (generation != languageCheckGeneration) return@OnInitListener
            val isVietnameseSupported =
                status == TextToSpeech.SUCCESS &&
                    currentTts.isLanguageAvailable(java.util.Locale("vi")) >= TextToSpeech.LANG_AVAILABLE
            if (!isVietnameseSupported && isAdded) {
                makeToast(
                    if (status == TextToSpeech.SUCCESS) {
                        "Bộ đọc này không hỗ trợ tiếng Việt. Chọn bộ khác hoặc mở Cài đặt TTS hệ thống."
                    } else {
                        "Không thể khởi tạo bộ giọng đọc đã chọn."
                    },
                    true
                )
            }
            releaseLanguageCheckTts()
        }
        checker = if (enginePackage.isBlank()) {
            TextToSpeech(requireContext().applicationContext, onInit)
        } else {
            TextToSpeech(requireContext().applicationContext, onInit, enginePackage)
        }
        languageCheckTextToSpeech = checker
    }

    private fun releaseLanguageCheckTts() {
        languageCheckGeneration++
        languageCheckTextToSpeech?.shutdown()
        languageCheckTextToSpeech = null
    }

    private fun previewTextToSpeech(
        enginePackage: String,
        speechRate: Float,
        pitch: Float,
        voiceName: String
    ) {
        pendingPreviewRequest = PreviewRequest(speechRate, pitch, voiceName)
        if (isPreviewTtsReady && previewTtsEnginePackage == enginePackage) {
            speakPreview()
        } else {
            warmUpPreviewTts(enginePackage)
        }
    }

    private fun warmUpPreviewTts(enginePackage: String) {
        if (previewTtsEnginePackage == enginePackage &&
            (isPreviewTtsReady || previewTextToSpeech != null)
        ) return
        releasePreviewTts()
        val generation = ++previewTtsGeneration
        var tts: TextToSpeech? = null
        val onInit = TextToSpeech.OnInitListener { status ->
            val currentTts = tts ?: return@OnInitListener
            if (generation != previewTtsGeneration) return@OnInitListener
            if (status != TextToSpeech.SUCCESS) {
                releasePreviewTts()
                return@OnInitListener
            }
            currentTts.setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            val languageStatus = currentTts.setLanguage(java.util.Locale("vi"))
            if (languageStatus < TextToSpeech.LANG_AVAILABLE) {
                releasePreviewTts()
                return@OnInitListener
            }
            currentTts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String) = Unit
                override fun onDone(utteranceId: String) = Unit
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String) = Unit
            })
            isPreviewTtsReady = true
            if (pendingPreviewRequest != null) speakPreview()
        }
        tts = if (enginePackage.isBlank()) {
            TextToSpeech(requireContext().applicationContext, onInit)
        } else {
            TextToSpeech(requireContext().applicationContext, onInit, enginePackage)
        }
        previewTextToSpeech = tts
        previewTtsEnginePackage = enginePackage
    }

    private fun speakPreview() {
        val request = pendingPreviewRequest ?: return
        val tts = previewTextToSpeech ?: return
        pendingPreviewRequest = null
        tts.setSpeechRate(request.speechRate)
        tts.setPitch(request.pitch)
        applyVoice(tts, request.voiceName)
        tts.speak(
            "Đây là giọng đọc thử của ứng dụng.",
            TextToSpeech.QUEUE_FLUSH,
            Bundle().apply {
                putFloat(
                    TextToSpeech.Engine.KEY_PARAM_VOLUME,
                    SharedPreferencesManager.getAppNotificationVolume()
                )
            },
            "tts_preview"
        )
    }

    private fun loadVietnameseVoices(enginePackage: String, onLoaded: (List<Voice>) -> Unit) {
        var tts: TextToSpeech? = null
        val onInit = TextToSpeech.OnInitListener { status ->
            val currentTts = tts
            val voices = if (status == TextToSpeech.SUCCESS && currentTts != null) {
                currentTts.voices.orEmpty()
                    .filter { it.locale.language.equals("vi", ignoreCase = true) }
                    .sortedBy { it.name }
            } else {
                emptyList()
            }
            currentTts?.shutdown()
            if (isAdded) {
                requireActivity().runOnUiThread { onLoaded(voices) }
            }
        }
        tts = if (enginePackage.isBlank()) {
            TextToSpeech(requireContext().applicationContext, onInit)
        } else {
            TextToSpeech(requireContext().applicationContext, onInit, enginePackage)
        }
    }

    private fun applyVoice(tts: TextToSpeech, voiceName: String) {
        if (voiceName.isBlank()) return
        tts.voices.orEmpty().firstOrNull {
            it.name == voiceName && it.locale.language.equals("vi", ignoreCase = true)
        }?.let { tts.voice = it }
    }

    private fun releasePreviewTts() {
        previewTtsGeneration++
        previewTextToSpeech?.stop()
        previewTextToSpeech?.shutdown()
        previewTextToSpeech = null
        previewTtsEnginePackage = null
        isPreviewTtsReady = false
        pendingPreviewRequest = null
    }

    private fun loadNotificationSoundNameAsync() {
        getNotificationSound()
        val uri = notificationSoundUri
        val defaultName = requireContext().getString(R.string.notification_sound_default_name)
        val defaultRawUri = "android.resource://${requireContext().packageName}/${R.raw.ting}"
        if (uri == null || uri.toString() == defaultRawUri) {
            binding.tvNotificationSound.text = defaultName
            return
        }
        val ctx = requireContext().applicationContext
        lifecycleScope.launch {
            val title = withContext(Dispatchers.IO) {
                runCatching {
                    RingtoneManager.getRingtone(ctx, uri)?.getTitle(ctx)
                }.getOrNull() ?: defaultName
            }
            if (isAdded) binding.tvNotificationSound.text = title
        }
    }

    private fun openChangeNotificationContentDialog(
        isReceivedNotification: Boolean
    ) {
        if (dialogChangeNotificationContent == null || !dialogChangeNotificationContent!!.isShowing) {
            val builder =
                AlertDialog.Builder(
                    requireContext(),
                    R.style.CustomDialogTheme
                )
            val binding =
                DialogChangeNotificationContentBinding.inflate(layoutInflater)
            builder.setView(binding.root)

            dialogChangeNotificationContent = builder.create()
            dialogChangeNotificationContent.let { dialog ->
                if (dialog != null) {
                    dialog.applyCustomStyle()
                    dialog.setOnDismissListener {
                        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
                    }

                    val content =
                        if (isReceivedNotification) SharedPreferencesManager.getNotificationContentReceived() else SharedPreferencesManager.getNotificationContentSent()

                    binding.let { b ->
                        b.etContent.let {
                            it.setText(content)
                            it.requestFocus()
                            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
                        }

                        b.btnConfirm.setOnClickListener {
                            val newContent = b.etContent.text.toString()
                            if (content == newContent) {
                                makeToast("Nội dung không thay đổi", false)
                                return@setOnClickListener
                            }
                            applyNotificationContent(isReceivedNotification, newContent)
                            dialog.dismiss()
                        }

                        b.btnClose.setOnClickListener {
                            dialog.dismiss()
                        }
                        b.btnClose.addClickAnimation()
                    }

                    dialog.show()
                }
            }
        }
    }

    private fun applyNotificationContent(isReceivedNotification: Boolean, newContent: String) {
        if (isReceivedNotification)
            SharedPreferencesManager.saveNotificationContentReceived(newContent)
        else
            SharedPreferencesManager.saveNotificationContentSent(newContent)
        makeToast("Nội dung thông báo đã thay đổi", false)
        notifyNotificationContentChanged()
    }

    private fun openSupportMeDialog() {
        val builder = AlertDialog.Builder(requireContext(), R.style.CustomDialogTheme)
        val b = DialogSupportMeBinding.inflate(layoutInflater)
        builder.setView(b.root)
        val dialog = builder.create()
        dialog.applyCustomStyle()

        fun copyAccount() {
            val clipboard = requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("account", "0972800125"))
            makeToast("Đã sao chép số tài khoản", false)
        }

        fun showQr(titleRes: String, drawableRes: Int) {
            copyAccount()
            val qb = AlertDialog.Builder(requireContext(), R.style.CustomDialogTheme)
            val qrBinding = DialogQrCodeBinding.inflate(layoutInflater)
            qb.setView(qrBinding.root)
            val qrDialog = qb.create()
            qrDialog.applyCustomStyle()
            qrBinding.tvQrTitle.text = titleRes
            qrBinding.ivQrCode.setImageResource(drawableRes)
            qrBinding.iBtnClose.setOnClickListener { qrDialog.dismiss() }
            qrBinding.btnClose.setOnClickListener { qrDialog.dismiss() }
            qrBinding.btnDownloadQr.setOnClickListener { saveQrImage(drawableRes, titleRes) }
            qrBinding.btnDownloadQr.addClickAnimation()
            qrDialog.show()
        }

        fun openApp(packageName: String) {
            try {
                val intent = requireContext().packageManager.getLaunchIntentForPackage(packageName)
                if (intent != null) startActivity(intent)
            } catch (_: Exception) {}
        }

        b.cardBank.setOnClickListener {
            showQr("MB Bank", R.drawable.support_me_mbb)
        }
        b.cardMomo.setOnClickListener {
            copyAccount()
            openApp("com.mservice.momotransfer")
        }
        b.iBtnClose.setOnClickListener { dialog.dismiss() }
        b.btnClose.setOnClickListener { dialog.dismiss() }

        dialog.show()
    }

    private fun saveQrImage(drawableRes: Int, title: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            makeToast("Tính năng tải ảnh yêu cầu Android 10 trở lên.", false)
            return
        }
        val context = requireContext().applicationContext
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                var uri: Uri? = null
                runCatching {
                    val safeTitle = title.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_')
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, "QR_${safeTitle}_${System.currentTimeMillis()}.png")
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Doc thong bao chuyen khoan")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    uri = context.contentResolver.insert(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        values
                    ) ?: error("Không tạo được ảnh QR")
                    val bitmap = BitmapFactory.decodeResource(context.resources, drawableRes)
                        ?: error("Không đọc được ảnh QR")
                    context.contentResolver.openOutputStream(uri!!)?.use { output ->
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                    } ?: error("Không mở được nơi lưu ảnh")
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    context.contentResolver.update(uri!!, values, null, null)
                }.onFailure {
                    uri?.let { context.contentResolver.delete(it, null, null) }
                    Log.e("SettingDialog", "Unable to save QR image", it)
                }.isSuccess
            }
            makeToast(
                if (result) "Đã lưu ảnh QR vào thư viện ảnh." else "Không thể lưu ảnh QR.",
                false
            )
        }
    }

    private fun openContactInfoDialog() {
        val builder = AlertDialog.Builder(requireContext(), R.style.CustomDialogTheme)
        val bindingDialogContactInfo = DialogContactInfoBinding.inflate(layoutInflater)
        builder.setView(bindingDialogContactInfo.root)

        val dialog = builder.create()
        dialog.let {
            dialog.applyCustomStyle()
            dialog.setOnDismissListener {
                dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
            }
            bindingDialogContactInfo.tvEmail.text = myEmail
            bindingDialogContactInfo.emailLayout.setOnClickListener {
                val intent = Intent(Intent.ACTION_SENDTO).apply {
                    data = "mailto:".toUri()
                    putExtra(Intent.EXTRA_EMAIL, arrayOf(myEmail))
                    putExtra(Intent.EXTRA_SUBJECT, "Liên hệ từ ứng dụng Android của bạn")
                }
                startActivity(intent)

                dialog.dismiss() // Đóng dialog sau khi click
            }

            bindingDialogContactInfo.btnZalo.setOnClickListener {
                try {
                    val uri = "https://zalo.me/${myZaloPhoneNumber}".toUri()
                    val intent = Intent(Intent.ACTION_VIEW, uri)
                    startActivity(intent)
                } catch (e: Exception) {
                    makeToast("Không thể mở Zalo. Vui lòng đảm bảo Zalo đã được cài đặt.", false)
                    try {
                        startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                "market://details?id=com.zing.zalo".toUri()
                            )
                        )
                    } catch (err: android.content.ActivityNotFoundException) {
                        startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                "https://play.google.com/store/apps/details?id=com.zing.zalo".toUri()
                            )
                        )
                    }
                }
                dialog.dismiss() // Đóng dialog sau khi click
            }

            bindingDialogContactInfo.btnDiagnosticReport.setOnClickListener {
                dialog.dismiss()
                DiagnosticDialogFragment.newInstance()
                    .show(parentFragmentManager, "DiagnosticDialogFragment")
            }

            bindingDialogContactInfo.iBtnClose.setOnClickListener{
                dialog.dismiss()
            }

            bindingDialogContactInfo.btnClose.setOnClickListener {
                dialog.dismiss()
            }

            bindingDialogContactInfo.btnZalo.addClickAnimation()
            bindingDialogContactInfo.btnDiagnosticReport.addClickAnimation()
            bindingDialogContactInfo.iBtnClose.addClickAnimation()
            bindingDialogContactInfo.btnClose.addClickAnimation()
        }
        dialog.show()
    }

    private fun openDialogTTSHelper() {
        val builder = AlertDialog.Builder(requireContext(), R.style.CustomDialogTheme)
        val dialogBinding = DialogTtsHelperBinding.inflate(layoutInflater)
        builder.setView(dialogBinding.root)

        val dialog = builder.create()
        dialog.applyCustomStyle()

        dialogBinding.btnNotShowAgain.isChecked =
            SharedPreferencesManager.getNotShowAgainDialogSettingHelper()
        dialogBinding.btnNotShowAgain.setOnCheckedChangeListener { _, isChecked ->
            SharedPreferencesManager.saveNotShowAgainDialogSettingHelper(isChecked)
        }

        dialogBinding.iBtnClose.setOnClickListener {
            dialog.dismiss()
        }

        dialogBinding.btnClose.setOnClickListener {
            dialog.dismiss()
        }

        dialogBinding.iBtnClose.addClickAnimation()
        dialogBinding.btnClose.addClickAnimation()
        dialog.show()
    }

    private fun notifyNotificationContentChanged() {
        if (this::binding.isInitialized) {
            binding.tvNotificationContentReceived.text =
                SharedPreferencesManager.getNotificationContentReceived()
            binding.tvNotificationContentSent.text =
                SharedPreferencesManager.getNotificationContentSent()
        }
    }

    private fun getNotificationSound() {
        val notificationSound = SharedPreferencesManager.getNotificationSound()
        notificationSoundUri = if (notificationSound.isNotBlank())
            notificationSound.toUri()
        else null
    }

    private fun confirmDeleteData() {
        AlertDialog.Builder(requireContext(), R.style.CustomDialogTheme)
            .setTitle("Xoá toàn bộ dữ liệu")
            .setMessage("Tất cả giao dịch sẽ bị xoá vĩnh viễn và không thể khôi phục.\n\nBạn có chắc chắn muốn tiếp tục?")
            .setPositiveButton("Xoá") { _, _ ->
                CoroutineScope(Dispatchers.IO).launch {
                    AppDatabase.getDatabase(requireContext()).transactionDao().deleteAll()
                }
                makeToast("Đã xoá toàn bộ dữ liệu giao dịch", false)
            }
            .setNegativeButton("Huỷ", null)
            .show()
    }

    private fun restoreSetting() {
        SharedPreferencesManager.restoreSetting()
        dialog?.dismiss()

        val newDialogFragment = newInstance(listener)
        newDialogFragment.show(requireFragmentManager(), "SettingDialogFragment")
    }

    private fun openPlayStoreForRating() {
        val appPackageName = "com.app.docthongbaochuyenkhoan" // Lấy package name của ứng dụng hiện tại
        try {
            // Cố gắng mở Play Store trực tiếp
            startActivity(Intent(Intent.ACTION_VIEW, "market://details?id=$appPackageName".toUri()))
        } catch (e: ActivityNotFoundException) {
            // Nếu Play Store không có, mở bằng trình duyệt
            startActivity(Intent(Intent.ACTION_VIEW,
                "https://play.google.com/store/apps/details?id=$appPackageName".toUri()))
        }

        // Thông báo cho người dùng, nếu cần
        makeToast( "Đánh giá ứng dụng 5 sao bạn nhé!", false)
    }

    private fun makeToast(msg: String, isLongToast: Boolean) {
        Toast.makeText(
            requireContext(),
            msg,
            if (isLongToast) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
        )
            .show()
    }

    private fun openVersionHistoryDialog() {
        val dialogBinding = com.app.docthongbaochuyenkhoan.databinding.DialogVersionHistoryBinding
            .inflate(layoutInflater)
        val builder = AlertDialog.Builder(requireContext(), R.style.CustomDialogTheme)
        builder.setView(dialogBinding.root)

        val dialog = builder.create()
        dialog.applyCustomStyle()

        val history = runCatching {
            requireContext().assets.open("version_history.txt")
                .bufferedReader()
                .readText()
        }.getOrDefault("Không thể tải lịch sử phiên bản.")
        dialogBinding.tvVersionHistory.text = history

        dialogBinding.iBtnClose.setOnClickListener { dialog.dismiss() }
        dialogBinding.btnClose.setOnClickListener { dialog.dismiss() }
        dialogBinding.iBtnClose.addClickAnimation()
        dialogBinding.btnClose.addClickAnimation()

        dialog.show()
    }

    override fun onDestroy() {
        super.onDestroy()

        binding.btnRestoreSetting.setOnClickListener { null }
        binding.btnSupportMe.setOnClickListener { null }
        binding.btnContactInfo.setOnClickListener { null }
        binding.btnShowTTSHelper.setOnClickListener { null }
        binding.btnRateApp.setOnClickListener { null }
        binding.btnClose.setOnClickListener { null }
    }
}
