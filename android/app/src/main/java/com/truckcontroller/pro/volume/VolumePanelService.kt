package com.truckcontroller.pro.volume

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.widget.RemoteViews
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.truckcontroller.pro.HomeActivity
import com.truckcontroller.pro.R

/**
 * Foreground service that keeps an ongoing notification with volume up / down buttons for
 * media, ring, notification, call and alarm volume. The notification is redrawn whenever a
 * volume changes, whoever changed it.
 */
class VolumePanelService : Service() {

    companion object {
        const val ACTION_START = "com.truckcontroller.pro.volume.START"
        const val ACTION_STOP = "com.truckcontroller.pro.volume.STOP"
        const val ACTION_UP = "com.truckcontroller.pro.volume.UP"
        const val ACTION_DOWN = "com.truckcontroller.pro.volume.DOWN"
        private const val EXTRA_STREAM = "stream"

        private const val CHANNEL_ID = "volume_panel"
        private const val NOTIFICATION_ID = 43

        /** Broadcast Android sends when a stream volume changes (not part of the public SDK, but stable). */
        private const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
    }

    private class Row(val stream: VolumePanel.Stream, val label: Int, val down: Int, val up: Int)

    private val rows = listOf(
        Row(VolumePanel.Stream.MEDIA, R.id.tvVolMedia, R.id.btnVolMediaDown, R.id.btnVolMediaUp),
        Row(VolumePanel.Stream.RING, R.id.tvVolRing, R.id.btnVolRingDown, R.id.btnVolRingUp),
        Row(VolumePanel.Stream.NOTIFICATION, R.id.tvVolNotif, R.id.btnVolNotifDown, R.id.btnVolNotifUp),
        Row(VolumePanel.Stream.CALL, R.id.tvVolCall, R.id.btnVolCallDown, R.id.btnVolCallUp),
        Row(VolumePanel.Stream.ALARM, R.id.tvVolAlarm, R.id.btnVolAlarmDown, R.id.btnVolAlarmUp),
    )

    private lateinit var audio: AudioManager
    private lateinit var notifications: NotificationManager

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = refresh()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AudioManager::class.java)
        notifications = getSystemService(NotificationManager::class.java)
        createChannel()
        ContextCompat.registerReceiver(
            this, volumeReceiver, IntentFilter(VOLUME_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val stream = intent?.getIntExtra(EXTRA_STREAM, -1)?.let { VolumePanel.Stream.entries.getOrNull(it) }
        if (stream != null) {
            when (intent.action) {
                ACTION_UP -> adjust(stream, AudioManager.ADJUST_RAISE)
                ACTION_DOWN -> adjust(stream, AudioManager.ADJUST_LOWER)
            }
        }
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, buildNotification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
        )
        VolumePanel.isRunning = true
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { unregisterReceiver(volumeReceiver) }
        VolumePanel.isRunning = false
    }

    private fun adjust(stream: VolumePanel.Stream, direction: Int) {
        try {
            audio.adjustStreamVolume(stream.type, direction, 0)
        } catch (e: SecurityException) {
            // Lowering ring / notification volume to silent is blocked while Do Not Disturb is on
            Toast.makeText(this, "${stream.label} volume is locked by Do Not Disturb", Toast.LENGTH_SHORT).show()
        }
    }

    private fun refresh() {
        notifications.notify(NOTIFICATION_ID, buildNotification())
    }

    // ------------------------------------------------------------------
    // Notification
    // ------------------------------------------------------------------

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Volume Panel", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Volume controls in the notification panel"
            setShowBadge(false)
        }
        notifications.createNotificationChannel(channel)
    }

    private fun action(action: String, stream: VolumePanel.Stream): PendingIntent = PendingIntent.getService(
        this, stream.ordinal * 2 + if (action == ACTION_UP) 1 else 0,
        Intent(this, VolumePanelService::class.java).setAction(action).putExtra(EXTRA_STREAM, stream.ordinal),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun levelText(stream: VolumePanel.Stream): String {
        val max = audio.getStreamMaxVolume(stream.type)
        return "${stream.label}  ${audio.getStreamVolume(stream.type)} / $max"
    }

    private fun buildNotification(): Notification {
        val full = RemoteViews(packageName, R.layout.notification_volume).apply {
            rows.forEach { row ->
                setTextViewText(row.label, levelText(row.stream))
                setOnClickPendingIntent(row.down, action(ACTION_DOWN, row.stream))
                setOnClickPendingIntent(row.up, action(ACTION_UP, row.stream))
            }
            setOnClickPendingIntent(R.id.btnVolOff, PendingIntent.getService(
                this@VolumePanelService, 100,
                Intent(this@VolumePanelService, VolumePanelService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            ))
        }
        val media = VolumePanel.Stream.MEDIA
        val compact = RemoteViews(packageName, R.layout.notification_volume_compact).apply {
            setTextViewText(R.id.tvVolMedia, levelText(media))
            setOnClickPendingIntent(R.id.btnVolMediaDown, action(ACTION_DOWN, media))
            setOnClickPendingIntent(R.id.btnVolMediaUp, action(ACTION_UP, media))
        }
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_volume)
            .setContentTitle("Volume Panel")
            .setContentText(levelText(media))
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(compact)
            .setCustomBigContentView(full)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }
}
