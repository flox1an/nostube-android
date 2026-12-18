package be.nostu.android.clip

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import be.nostu.android.util.ignoringErrors
import java.io.File

/** Records a voiceover take to an M4A (AAC) file. */
class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startedAtMs: Long = 0L

    val isRecording: Boolean get() = recorder != null

    fun start(): File {
        stop()
        val file = File(ClipMedia.cacheDir(context), "voice-${System.nanoTime()}.m4a")
        val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        rec.setAudioSource(MediaRecorder.AudioSource.MIC)
        rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        rec.setAudioSamplingRate(44100)
        rec.setAudioEncodingBitRate(128_000)
        rec.setOutputFile(file.absolutePath)
        rec.prepare()
        rec.start()
        recorder = rec
        outputFile = file
        startedAtMs = System.currentTimeMillis()
        return file
    }

    /** Stops recording and returns (file, durationSeconds) or null if nothing was recorded. */
    fun stop(): Pair<File, Double>? {
        val rec = recorder ?: return null
        val file = outputFile
        val elapsed = (System.currentTimeMillis() - startedAtMs) / 1000.0
        recorder = null
        outputFile = null
        ignoringErrors { rec.stop() }
        ignoringErrors { rec.release() }
        if (file == null || !file.exists() || file.length() == 0L || elapsed < MIN_CLIP) {
            file?.delete()
            return null
        }
        return file to elapsed
    }
}
