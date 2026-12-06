package com.truckcontroller.pro.volume

import android.app.Activity
import android.media.AudioManager
import android.os.Bundle

/**
 * Translucent helper activity launched by [VolumeTileService] via `startActivityAndCollapse`
 * so the Quick Settings panel closes before Android's native volume slider is shown.
 */
class VolumeSliderActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        getSystemService(AudioManager::class.java)
            .adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
