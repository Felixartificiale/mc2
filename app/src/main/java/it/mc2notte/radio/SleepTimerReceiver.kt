package it.mc2notte.radio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class SleepTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TIMER_EXPIRED) return
        // Call the running service directly so we never hit Android 12+ background FGS restrictions.
        val service = RadioService.activeInstance
        if (service != null) {
            service.onSleepTimerExpired()
        } else {
            RadioState.update {
                it.copy(
                    wantPlaying = false,
                    status = PlaybackStatus.TIMER_STOPPED,
                    statusText = "Spento dal timer",
                    timerEndAt = 0L,
                    activePresetMin = 0,
                    fading = false
                )
            }
        }
    }

    companion object {
        const val ACTION_TIMER_EXPIRED = "it.mc2notte.radio.ACTION_TIMER_EXPIRED"
    }
}
