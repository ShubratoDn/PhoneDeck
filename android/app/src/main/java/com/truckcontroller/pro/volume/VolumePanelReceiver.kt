package com.truckcontroller.pro.volume

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager

/**
 * Handles button taps from the Volume Panel notification and restores the notification
 * after a reboot or app update if the user left Volume Panel enabled.
 */
class VolumePanelReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            VolumePanel.ACTION_STOP -> VolumePanel.stop(context)
            VolumePanel.ACTION_SHOW_SYSTEM -> VolumePanel.showSystemVolumePanel(context)
            VolumePanel.ACTION_UP, VolumePanel.ACTION_DOWN -> {
                val stream = intent.getIntExtra(VolumePanel.EXTRA_STREAM, -1)
                    .let { VolumePanel.Stream.entries.getOrNull(it) }
                    ?: return
                val direction = if (intent.action == VolumePanel.ACTION_UP) {
                    AudioManager.ADJUST_RAISE
                } else {
                    AudioManager.ADJUST_LOWER
                }
                VolumePanel.adjust(context, stream, direction)
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (VolumePanel.isEnabled(context)) {
                    VolumePanel.start(context)
                }
            }
        }
    }
}
