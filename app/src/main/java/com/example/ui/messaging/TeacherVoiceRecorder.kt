package com.example.ui.messaging

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import com.example.core.model.TeacherMessageAttachment
import java.io.File

/** Records a private AAC/M4A voice note in the app cache. */
class TeacherVoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null

    fun start() {
        check(recorder == null) { "التسجيل الصوتي يعمل بالفعل." }
        val file = File(context.cacheDir, "madar_teacher_voice_${System.currentTimeMillis()}.m4a")
        val mediaRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        try {
            mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mediaRecorder.setAudioSamplingRate(44_100)
            mediaRecorder.setAudioEncodingBitRate(96_000)
            mediaRecorder.setMaxDuration(120_000)
            mediaRecorder.setMaxFileSize(TeacherMessageAttachment.MAX_BYTES.toLong())
            mediaRecorder.setOutputFile(file.absolutePath)
            mediaRecorder.prepare()
            mediaRecorder.start()
            recorder = mediaRecorder
            outputFile = file
        } catch (error: Throwable) {
            runCatching { mediaRecorder.reset() }
            runCatching { mediaRecorder.release() }
            file.delete()
            throw error
        }
    }

    fun stop(): TeacherMessageAttachment? {
        val active = recorder ?: return null
        val file = outputFile
        recorder = null
        outputFile = null
        return try {
            active.stop()
            file?.takeIf { it.exists() && it.length() in 1..TeacherMessageAttachment.MAX_BYTES.toLong() }
                ?.let { audio ->
                    val bytes = audio.readBytes()
                    TeacherMessageAttachment(audio.name, "audio/mp4", bytes)
                        .takeIf { it.isAllowed() }
                }
        } catch (_: RuntimeException) {
            null
        } finally {
            runCatching { active.reset() }
            runCatching { active.release() }
            file?.delete()
        }
    }

    fun cancel() {
        val active = recorder
        val file = outputFile
        recorder = null
        outputFile = null
        if (active != null) {
            runCatching { active.stop() }
            runCatching { active.reset() }
            runCatching { active.release() }
        }
        file?.delete()
    }
}
