package com.truckcontroller.pro.volume

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import androidx.core.content.ContextCompat

/**
 * Volume Panel: on-screen volume controls in the notification panel, for phones whose
 * hardware volume buttons are broken. Started and stopped by [VolumePanelService].
 */
object VolumePanel {

    /** The streams shown in the notification, in display order. */
    enum class Stream(val label: String, val type: Int) {
        MEDIA("Media", AudioManager.STREAM_MUSIC),
        RING("Ring", AudioManager.STREAM_RING),
        NOTIFICATION("Notification", AudioManager.STREAM_NOTIFICATION),
        CALL("Call", AudioManager.STREAM_VOICE_CALL),
        ALARM("Alarm", AudioManager.STREAM_ALARM),
    }

    @Volatile var isRunning = false
        internal set

    fun start(context: Context) {
        ContextCompat.startForegroundService(
            context, Intent(context, VolumePanelService::class.java).setAction(VolumePanelService.ACTION_START)
        )
    }

    fun stop(context: Context) {
        context.startService(Intent(context, VolumePanelService::class.java).setAction(VolumePanelService.ACTION_STOP))
    }
}
