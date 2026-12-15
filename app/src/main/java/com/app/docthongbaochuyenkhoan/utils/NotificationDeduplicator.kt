package com.app.docthongbaochuyenkhoan.utils

/** Prevents repeated callbacks for the same notification update from being saved twice. */
class NotificationDeduplicator(
    private val retentionMs: Long = RETENTION_MS,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val processedEvents = mutableMapOf<String, Long>()

    @Synchronized
    fun isDuplicate(eventKey: String): Boolean {
        val currentTime = now()
        processedEvents.entries.removeAll { currentTime - it.value > retentionMs }
        return processedEvents.put(eventKey, currentTime) != null
    }

    companion object {
        private const val RETENTION_MS = 5 * 60 * 1000L
    }
}
