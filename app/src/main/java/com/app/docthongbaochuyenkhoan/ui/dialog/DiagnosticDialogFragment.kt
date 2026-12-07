package com.app.docthongbaochuyenkhoan.ui.dialog

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.app.NotificationManagerCompat
import androidx.fragment.app.DialogFragment
import androidx.core.net.toUri
import com.app.docthongbaochuyenkhoan.R
import com.app.docthongbaochuyenkhoan.controller.SharedPreferencesManager
import com.app.docthongbaochuyenkhoan.databinding.DialogDiagnosticsBinding
import com.app.docthongbaochuyenkhoan.model.Bank
import com.app.docthongbaochuyenkhoan.utils.AppUtils.Companion.addClickAnimation
import com.app.docthongbaochuyenkhoan.utils.AppUtils.Companion.applyCustomStyle
import com.app.docthongbaochuyenkhoan.utils.AppUtils.Companion.getAppVersionInfo

class DiagnosticDialogFragment : DialogFragment() {

    companion object {
        private const val SUPPORT_EMAIL = "ducnhuu0298@gmail.com"

        fun newInstance() = DiagnosticDialogFragment()
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val binding = DialogDiagnosticsBinding.inflate(layoutInflater)
        val dialog = AlertDialog.Builder(requireContext(), R.style.CustomDialogTheme)
            .setView(binding.root)
            .create()

        fun render() {
            binding.tvDiagnostics.text = buildDiagnosticReport()
        }

        binding.btnRefresh.setOnClickListener { render() }
        binding.btnCopy.setOnClickListener {
            val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Chẩn đoán ứng dụng", binding.tvDiagnostics.text))
            Toast.makeText(requireContext(), "Đã sao chép thông tin chẩn đoán", Toast.LENGTH_SHORT).show()
        }
        binding.btnClear.setOnClickListener {
            SharedPreferencesManager.clearDiagnosticLogs()
            render()
        }
        binding.btnSendReport.setOnClickListener {
            try {
                val intent = Intent(Intent.ACTION_SENDTO).apply {
                    data = "mailto:".toUri()
                    putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
                    putExtra(Intent.EXTRA_SUBJECT, "Báo lỗi Đọc chuyển khoản v${requireContext().getAppVersionInfo().first}")
                    putExtra(Intent.EXTRA_TEXT, binding.tvDiagnostics.text.toString())
                }
                startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(requireContext(), "Không tìm thấy ứng dụng email", Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnShareZalo.setOnClickListener {
            try {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    setPackage("com.zing.zalo")
                    putExtra(Intent.EXTRA_TEXT, binding.tvDiagnostics.text.toString())
                }
                startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(requireContext(), "Không tìm thấy ứng dụng Zalo", Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnCloseIcon.setOnClickListener { dismiss() }
        binding.btnClose.setOnClickListener { dismiss() }

        binding.btnRefresh.addClickAnimation()
        binding.btnCopy.addClickAnimation()
        binding.btnClear.addClickAnimation()
        binding.btnSendReport.addClickAnimation()
        binding.btnShareZalo.addClickAnimation()
        binding.btnCloseIcon.addClickAnimation()
        binding.btnClose.addClickAnimation()

        render()
        dialog.applyCustomStyle()
        return dialog
    }

    private fun buildDiagnosticReport(): String {
        val context = requireContext()
        val (versionName, versionCode) = context.getAppVersionInfo()
        val enabledBanks = Bank.entries
            .filter { it != Bank.UNKNOWN && SharedPreferencesManager.isBankEnabled(it) }
            .joinToString(", ") { it.speakName }
            .ifBlank { "Không có" }
        val notificationAccess = NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)
        val ttsEngine = SharedPreferencesManager.getTtsEngine().ifBlank { "Mặc định hệ thống" }
        val ttsVoice = SharedPreferencesManager.getTtsVoice().ifBlank { "Mặc định" }
        val logs = SharedPreferencesManager.getDiagnosticLogs().ifBlank { "Chưa có nhật ký trong phiên này." }

        return buildString {
            appendLine("THÔNG TIN ỨNG DỤNG")
            appendLine("Phiên bản: $versionName ($versionCode)")
            appendLine("Quyền đọc notification: ${if (notificationAccess) "Đã cấp" else "CHƯA CẤP"}")
            appendLine("Ứng dụng: ${onOff(SharedPreferencesManager.isNotificationListenerEnabled())}")
            appendLine("Đọc tiền đến: ${onOff(SharedPreferencesManager.isNotificationReceivedEnabled())}")
            appendLine("Đọc tiền đi: ${onOff(SharedPreferencesManager.isNotificationSentEnabled())}")
            appendLine("Tự động nhận dạng: ${onOff(SharedPreferencesManager.isAutoDetectTransferNotificationsEnabled())}")
            appendLine("Ngân hàng đang bật: $enabledBanks")
            appendLine()
            appendLine("TTS")
            appendLine("Bộ đọc: $ttsEngine")
            appendLine("Giọng: $ttsVoice")
            appendLine("Tốc độ: ${SharedPreferencesManager.getTtsSpeechRate()}x")
            appendLine("Cao độ: ${SharedPreferencesManager.getTtsPitch()}x")
            appendLine("Âm lượng app: ${(SharedPreferencesManager.getAppNotificationVolume() * 100).toInt()}%")
            appendLine()
            appendLine("NHẬT KÝ 24 GIỜ GẦN NHẤT")
            append(logs)
        }
    }

    private fun onOff(enabled: Boolean) = if (enabled) "Bật" else "Tắt"

}
