package it.mc2notte.radio

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

enum class PlaybackStatus {
    IDLE,
    CONNECTING,
    PLAYING,
    RECONNECTING,
    ERROR,
    TIMER_STOPPED
}

data class RadioSnapshot(
    val wantPlaying: Boolean = false,
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val statusText: String = "In pausa",
    val timerEndAt: Long = 0L,
    val activePresetMin: Int = 0,
    val effectiveVolume: Float = 0.015f,
    val fading: Boolean = false
)

object RadioState {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<(RadioSnapshot) -> Unit>()

    @Volatile
    var current: RadioSnapshot = RadioSnapshot()
        private set

    fun addListener(listener: (RadioSnapshot) -> Unit) {
        listeners.add(listener)
        val snap = current
        mainHandler.post { listener(snap) }
    }

    fun removeListener(listener: (RadioSnapshot) -> Unit) {
        listeners.remove(listener)
    }

    fun update(transform: (RadioSnapshot) -> RadioSnapshot) {
        val next = transform(current)
        current = next
        mainHandler.post {
            for (l in listeners) {
                l(next)
            }
        }
    }
}
