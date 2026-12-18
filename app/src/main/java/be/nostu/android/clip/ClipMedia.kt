package be.nostu.android.clip

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.provider.OpenableColumns
import be.nostu.android.util.ignoringErrors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class Fit { Cover, Contain }

/** A recorded or imported video file. Dimensions are the displayed (rotation applied) size. */
data class ClipSource(
    val id: String,
    val file: File,
    val fit: Fit,
    val mirror: Boolean,
    val hasAudio: Boolean,
    val width: Int,
    val height: Int,
    val duration: Double,
)

data class MusicTrack(
    val id: String,
    val file: File,
    val name: String,
    val duration: Double,
    val peaks: List<Float>,
    val beats: List<Double> = emptyList(),
)

object ClipMedia {
    fun cacheDir(context: Context): File = File(context.cacheDir, "clip").apply { mkdirs() }

    /** Copies a picked document into the app's cache so it stays readable for the whole session. */
    suspend fun copyToCache(context: Context, uri: Uri, prefix: String): Pair<File, String> = withContext(Dispatchers.IO) {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "file"
        val ext = name.substringAfterLast('.', "").take(5).ifEmpty { "bin" }
        val target = File(cacheDir(context), "$prefix-${System.nanoTime()}.$ext")
        context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
            ?: error("Cannot open $uri")
        target to name
    }

    /** Reads what the editor and export need; throws when the file has no video or no duration. */
    suspend fun probe(id: String, file: File, fit: Fit, mirror: Boolean): ClipSource = withContext(Dispatchers.IO) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.absolutePath)
            if (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != "yes") error("No video track")
            val duration = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
            require(duration > 0) { "No duration" }
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val swap = rot == 90 || rot == 270
            ClipSource(
                id, file, fit, mirror,
                hasAudio = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes",
                width = if (swap) h else w, height = if (swap) w else h, duration = duration,
            )
        } finally {
            r.release()
        }
    }

    /** Evenly spaced frames across from..to (defaults to full source), for the clip strip and trim bar. */
    suspend fun thumbnails(source: ClipSource, from: Double = 0.0, to: Double = source.duration, count: Int = 10, height: Int = 160): List<Bitmap> = withContext(Dispatchers.IO) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(source.file.absolutePath)
            val width = height * 9 / 16
            val span = (to - from).coerceAtLeast(0.01)
            (0 until count).mapNotNull { i ->
                val us = ((from + (i + 0.5) * span / count) * 1_000_000).toLong()
                val frame = r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@mapNotNull null
                centerCrop(frame, width, height)
            }
        } catch (_: Exception) {
            emptyList()
        } finally {
            r.release()
        }
    }

    /** A single frame from a video file, used for thumbnails and freeze frames. */
    fun frameAt(file: File, seconds: Double, maxHeight: Int = 720): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.absolutePath)
            val frame = r.getFrameAtTime((seconds * 1_000_000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            if (frame.height <= maxHeight) frame
            else Bitmap.createScaledBitmap(frame, frame.width * maxHeight / frame.height, maxHeight, true)
        } catch (_: Exception) {
            null
        } finally {
            r.release()
        }
    }

    /** Encodes a single still frame at [atSeconds] into a short H.264 MP4 for the Freeze Frame tool. */
    suspend fun stillClip(context: Context, source: ClipSource, atSeconds: Double, durationSeconds: Double = FREEZE_SECONDS): File = withContext(Dispatchers.IO) {
        val raw = frameAt(source.file, atSeconds, 1280) ?: error("No frame")
        val w = (raw.width / 2) * 2
        val h = (raw.height / 2) * 2
        val bmp = if (raw.width == w && raw.height == h) raw else Bitmap.createScaledBitmap(raw, w, h, true)
        val out = File(cacheDir(context), "freeze-${System.nanoTime()}.mp4")
        val fps = 15
        val totalFrames = max(2, (durationSeconds * fps).toInt())
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIndex = -1
        var muxerStarted = false
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            codec.start()
            val info = MediaCodec.BufferInfo()
            for (i in 0 until totalFrames) {
                val canvas = surface.lockCanvas(null)
                canvas.drawBitmap(bmp, 0f, 0f, null)
                surface.unlockCanvasAndPost(canvas)
                drainEncoder(codec, muxer, info, false, { trackIndex }, { trackIndex = it }, { muxerStarted }, { muxerStarted = it })
            }
            codec.signalEndOfInputStream()
            drainEncoder(codec, muxer, info, true, { trackIndex }, { trackIndex = it }, { muxerStarted }, { muxerStarted = it })
            surface.release()
        } catch (e: Exception) {
            out.delete()
            throw e
        } finally {
            ignoringErrors { codec.stop() }
            ignoringErrors { codec.release() }
            if (muxerStarted) ignoringErrors { muxer.stop() }
            ignoringErrors { muxer.release() }
        }
        out
    }

    private fun drainEncoder(
        codec: MediaCodec,
        muxer: MediaMuxer,
        info: MediaCodec.BufferInfo,
        eos: Boolean,
        getTrack: () -> Int,
        setTrack: (Int) -> Unit,
        isStarted: () -> Boolean,
        setStarted: (Boolean) -> Unit,
    ) {
        while (true) {
            val idx = codec.dequeueOutputBuffer(info, if (eos) 10_000 else 1_000)
            when {
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!eos) break
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    setTrack(muxer.addTrack(codec.outputFormat))
                    muxer.start()
                    setStarted(true)
                }
                idx >= 0 -> {
                    val buf = codec.getOutputBuffer(idx)
                    if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && isStarted()) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        muxer.writeSampleData(getTrack(), buf, info)
                    }
                    codec.releaseOutputBuffer(idx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
    }

    private fun centerCrop(src: Bitmap, w: Int, h: Int): Bitmap {
        val scale = max(w / src.width.toFloat(), h / src.height.toFloat())
        val sw = (w / scale).toInt().coerceAtMost(src.width)
        val sh = (h / scale).toInt().coerceAtMost(src.height)
        val cropped = Bitmap.createBitmap(src, (src.width - sw) / 2, (src.height - sh) / 2, sw, sh)
        return Bitmap.createScaledBitmap(cropped, w, h, true)
    }

    /** Duration, coarse waveform (0–1 peaks), and detected beat timestamps for the music picker. */
    suspend fun readMusic(id: String, file: File, name: String, bars: Int = 96): MusicTrack = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        extractor.setDataSource(file.absolutePath)
        try {
            val index = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("No audio track")
            val format = extractor.getTrackFormat(index)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            require(durationUs > 0) { "No duration" }
            val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            // Downsample mono samples (~11 kHz) for fast beat detection without high memory usage.
            val decimate = max(1, sampleRate / 11025)
            val beatRate = sampleRate / decimate
            val maxBeatSamples = beatRate * 180 // cap at 3 minutes
            val mono = FloatArray(min(maxBeatSamples, ((durationUs / 1_000_000.0) * beatRate).toInt() + beatRate))
            var monoPos = 0

            extractor.selectTrack(index)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            val peaks = FloatArray(bars)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var frameCounter = 0
            try {
                while (!outputDone) {
                    if (!inputDone) {
                        val inIndex = codec.dequeueInputBuffer(5_000)
                        if (inIndex >= 0) {
                            val buf = codec.getInputBuffer(inIndex)!!
                            val size = extractor.readSampleData(buf, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val outIndex = codec.dequeueOutputBuffer(info, 5_000)
                    if (outIndex >= 0) {
                        val out = codec.getOutputBuffer(outIndex)
                        if (out != null && info.size > 0) {
                            val shorts = out.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                            val count = shorts.remaining()
                            val bar = min(bars - 1, (info.presentationTimeUs.toDouble() / durationUs * bars).toInt().coerceAtLeast(0))
                            var peak = peaks[bar]
                            var i = 0
                            while (i < count) {
                                val sample = shorts.get(i) / 32768f
                                peak = max(peak, abs(sample))
                                if (frameCounter % decimate == 0 && monoPos < mono.size) {
                                    mono[monoPos++] = sample
                                }
                                frameCounter++
                                i += channels
                            }
                            peaks[bar] = peak
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            } finally {
                codec.stop()
                codec.release()
            }
            val top = peaks.max().takeIf { it > 0f } ?: 1f
            val beats = if (monoPos > beatRate * 2) ClipBeats.detectBeats(mono.copyOf(monoPos), beatRate) else emptyList()
            MusicTrack(id, file, name, durationUs / 1_000_000.0, peaks.map { it / top }, beats)
        } finally {
            extractor.release()
        }
    }
}
