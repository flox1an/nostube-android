package be.nostu.android.clip

import android.media.MediaPlayer
import android.media.PlaybackParams
import be.nostu.android.util.ignoringErrors
import java.io.File

/**
 * Plays a section of the chosen song: while recording (continuing where the last take stopped, slowed for fast
 * takes so it matches after the speed-up) and when auditioning in the music panel.
 */
class MusicPlayer(private val file: File) {
    private var player: MediaPlayer? = MediaPlayer().apply {
        setDataSource(file.absolutePath)
        prepare()
    }

    val isPlaying: Boolean get() = runCatching { player?.isPlaying == true }.getOrDefault(false)

    fun play(fromSeconds: Double, rate: Float = 1f) {
        val p = player ?: return
        ignoringErrors {
            if (fromSeconds * 1000 >= p.duration) return
            p.seekTo((fromSeconds * 1000).toInt())
            p.playbackParams = PlaybackParams().setSpeed(rate).setPitch(1f)
            p.start()
        }
    }

    fun pause() { ignoringErrors { if (player?.isPlaying == true) player?.pause() } }

    fun release() {
        ignoringErrors { player?.release() }
        player = null
    }
}
