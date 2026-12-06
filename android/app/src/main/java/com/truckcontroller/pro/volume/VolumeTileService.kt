package com.truckcontroller.pro.volume

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.truckcontroller.pro.R

/** Quick Settings tile: tap to collapse Quick Settings and open Android's system volume slider. */
class VolumeTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        render()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        if (isLocked) {
            // Works on the lock screen without forcing an unlock
            getSystemService(AudioManager::class.java)
                .adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
            return
        }
        val intent = Intent(this, VolumeSliderActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun render() {
        val tile = qsTile ?: return
        val audio = getSystemService(AudioManager::class.java)
        val vol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        tile.state = Tile.STATE_INACTIVE
        tile.label = "Volume"
        tile.icon = Icon.createWithResource(this, R.drawable.ic_volume)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pct = if (max > 0) (vol * 100) / max else 0
            tile.subtitle = if (vol == 0) "Muted" else "$pct %"
        }
        tile.updateTile()
    }
}
