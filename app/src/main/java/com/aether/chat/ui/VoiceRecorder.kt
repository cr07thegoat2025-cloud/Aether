package com.aether.chat.ui

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.io.File

/** Thin wrapper around [MediaRecorder] for one-shot voice notes. */
class VoiceRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    val isRecording: Boolean
        get() = recorder != null

    fun elapsedMs(): Long =
        if (recorder != null) SystemClock.elapsedRealtime() - startedAt else 0L

    fun start(): Boolean {
        if (recorder != null) return false
        return try {
            val target = File(context.filesDir, "voice/voice_${System.currentTimeMillis()}.m4a")
            val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(96_000)
            r.setAudioSamplingRate(44_100)
            r.setOutputFile(target.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            file = target
            startedAt = SystemClock.elapsedRealtime()
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /** Stops recording and returns the file with its duration, or null on failure. */
    fun stop(): Pair<File, Long>? {
        val r = recorder ?: return null
        val f = file ?: return null
        val duration = SystemClock.elapsedRealtime() - startedAt
        recorder = null
        file = null
        return try {
            r.stop()
            r.release()
            f to duration
        } catch (e: Exception) {
            r.release()
            f.delete()
            null
        }
    }

    /** Aborts recording and deletes the partial file. */
    fun cancel() {
        val r = recorder ?: return
        val f = file
        recorder = null
        file = null
        try {
            r.stop()
        } catch (e: Exception) {
            // ignored – file is deleted below anyway
        }
        r.release()
        f?.delete()
    }
}
