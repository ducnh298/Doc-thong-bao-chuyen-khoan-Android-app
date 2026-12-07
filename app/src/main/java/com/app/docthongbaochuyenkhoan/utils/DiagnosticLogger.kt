package com.app.docthongbaochuyenkhoan.utils

import com.app.docthongbaochuyenkhoan.controller.SharedPreferencesManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Stores a small, privacy-conscious in-app diagnostic trail for support. */
object DiagnosticLogger {
    fun info(source: String, message: String) = record("I", source, message)

    fun warning(source: String, message: String) = record("W", source, message)

    fun error(source: String, message: String) = record("E", source, message)

    private fun record(level: String, source: String, message: String) {
        runCatching {
            val timestamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
            SharedPreferencesManager.appendDiagnosticLog("$timestamp $level/$source: $message")
        }
    }
}
