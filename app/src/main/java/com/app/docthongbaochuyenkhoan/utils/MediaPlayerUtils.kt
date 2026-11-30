package com.app.docthongbaochuyenkhoan.utils

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.app.docthongbaochuyenkhoan.R
import com.app.docthongbaochuyenkhoan.controller.SharedPreferencesManager

class MediaPlayerUtils {
    companion object {

        private var currentMediaPlayer: MediaPlayer? = null

        /**
         * Keep the transaction chime and speech on TalkBack's independent volume channel.
         * Android 7 and older do not expose this stream, so they retain notification audio.
         */
        fun accessibilityStream(): Int =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) AudioManager.STREAM_ACCESSIBILITY
            else AudioManager.STREAM_NOTIFICATION

        fun playMedia(
            context: Context,
            soundUri: Uri?,
            onComplete: (() -> Unit)? = null
        ) {
            try {
                safeStopAndRelease(currentMediaPlayer)
                currentMediaPlayer = null

                val audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()

                // Try custom sound first, fall back to bundled default if it fails or is null
                val mediaPlayer: MediaPlayer? = if (soundUri != null) {
                    val mp = try {
                        MediaPlayer.create(context, soundUri, null, audioAttributes, AudioManager.AUDIO_SESSION_ID_GENERATE)
                    } catch (e: Exception) {
                        Log.e("playMedia", "Custom sound failed: ${e.message}")
                        null
                    }
                    if (mp == null) {
                        SharedPreferencesManager.removeNotificationSound()
                        Handler(Looper.getMainLooper()).post {
                            Toast.makeText(context, "Âm thanh thông báo không hợp lệ, đã đặt lại về mặc định.", Toast.LENGTH_SHORT).show()
                        }
                        createRawMediaPlayer(context, audioAttributes)
                    } else mp
                } else {
                    createRawMediaPlayer(context, audioAttributes)
                }

                if (mediaPlayer == null) {
                    Log.e("playMedia", "MediaPlayer creation failed, skipping sound")
                    onComplete?.invoke()
                    return
                }

                currentMediaPlayer = mediaPlayer
                val appVolume = SharedPreferencesManager.getAppNotificationVolume()
                mediaPlayer.setVolume(appVolume, appVolume)

                var completed = false
                fun fireComplete() {
                    if (!completed) {
                        completed = true
                        onComplete?.invoke()
                    }
                }

                mediaPlayer.setOnCompletionListener {
                    safeStopAndRelease(it)
                    currentMediaPlayer = null
                    fireComplete()
                }
                mediaPlayer.setOnErrorListener { mp, what, extra ->
                    Log.e("MediaPlayer Error", "Error: what=$what, extra=$extra")
                    safeStopAndRelease(mp)
                    currentMediaPlayer = null
                    fireComplete()
                    true
                }

                mediaPlayer.start()

                val duration = try { mediaPlayer.duration } catch (e: Exception) { -1 }
                // Trigger TTS ~500ms before sound ends so reading starts as bell fades out.
                // Safety net fires at duration + 200ms in case onCompletion doesn't fire.
                val earlyTriggerMs = if (duration > 500) (duration - 500L) else 0L
                val safetyNetMs = if (duration > 0) (duration + 200L) else 1000L

                if (earlyTriggerMs > 0) {
                    Handler(Looper.getMainLooper()).postDelayed({
                        if (!completed) {
                            completed = true
                            onComplete?.invoke()
                        }
                    }, earlyTriggerMs)
                }

                Handler(Looper.getMainLooper()).postDelayed({
                    if (!completed) {
                        safeStopAndRelease(mediaPlayer)
                        currentMediaPlayer = null
                        fireComplete()
                    }
                }, safetyNetMs)

            } catch (e: Exception) {
                Log.e("playMedia", "Unexpected error: ${e.message}")
                onComplete?.invoke()
            }
        }

        private fun createRawMediaPlayer(context: Context, audioAttributes: AudioAttributes): MediaPlayer? {
            return try {
                val mp = MediaPlayer()
                mp.setAudioAttributes(audioAttributes)
                val afd = context.resources.openRawResourceFd(R.raw.ting)
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                mp.prepare()
                mp
            } catch (e: Exception) {
                Log.e("playMedia", "Raw sound creation failed: ${e.message}")
                null
            }
        }

        private fun safeStopAndRelease(mediaPlayer: MediaPlayer?) {
            try {
                mediaPlayer?.let {
                    if (it.isPlaying) { // Check status
                        it.stop()
                    }
                    it.release()
                }
            } catch (e: IllegalStateException) {
                Log.e("MediaPlayer", "MediaPlayer is in an invalid state: ${e.message}")
            } catch (e: Exception) {
                Log.e("MediaPlayer", "Unexpected error: ${e.message}")
            }
        }
    }
}
