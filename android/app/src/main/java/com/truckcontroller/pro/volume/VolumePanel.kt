package com.truckcontroller.pro.volume

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.widget.RemoteViews
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.truckcontroller.pro.R
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Volume Panel: on-screen volume controls in the notification panel, for phones whose
 * hardware volume buttons are broken.
 *
 * Posted as a regular ongoing notification on an [NotificationManager.IMPORTANCE_MIN] channel
 * with [Notification.VISIBILITY_SECRET] (not a foreground service), so it stays quietly in
 * the notification panel without showing a status bar icon or appearing on the lock screen.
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

    const val ACTION_STOP = "com.truckcontroller.pro.volume.STOP"
    const val ACTION_UP = "com.truckcontroller.pro.volume.UP"
    const val ACTION_DOWN = "com.truckcontroller.pro.volume.DOWN"
    /** Tapping the notification body: opens Android's own volume slider. */
    const val ACTION_SHOW_SYSTEM = "com.truckcontroller.pro.volume.SHOW_SYSTEM"
    const val EXTRA_STREAM = "stream"

    private const val CHANNEL_ID = "volume_panel_silent"
    private const val LEGACY_CHANNEL_ID = "volume_panel"
    private const val NOTIFICATION_ID = 43
    private const val PREFS_NAME = "volume_panel"
    private const val KEY_ENABLED = "enabled"

    /** Broadcast Android sends when a stream volume changes (not part of the public SDK, but stable). */
    private const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"

    private class Row(val stream: Stream, val label: Int, val down: Int, val up: Int)

    private val rows = listOf(
        Row(Stream.MEDIA, R.id.tvVolMedia, R.id.btnVolMediaDown, R.id.btnVolMediaUp),
        Row(Stream.RING, R.id.tvVolRing, R.id.btnVolRingDown, R.id.btnVolRingUp),
        Row(Stream.NOTIFICATION, R.id.tvVolNotif, R.id.btnVolNotifDown, R.id.btnVolNotifUp),
        Row(Stream.CALL, R.id.tvVolCall, R.id.btnVolCallDown, R.id.btnVolCallUp),
        Row(Stream.ALARM, R.id.tvVolAlarm, R.id.btnVolAlarmDown, R.id.btnVolAlarmUp),
    )

    private val observerRegistered = AtomicBoolean(false)

    private val volumeObserver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (isRunning(context)) show(context)
        }
    }

    fun isRunning(context: Context): Boolean = runCatching {
        context.getSystemService(NotificationManager::class.java)
            .activeNotifications
            .any { it.id == NOTIFICATION_ID }
    }.getOrDefault(false)

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    private fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }

    fun start(context: Context) {
        val app = context.applicationContext
        setEnabled(app, true)
        ensureVolumeObserver(app)
        show(app)
    }

    fun stop(context: Context) {
        val app = context.applicationContext
        setEnabled(app, false)
        unregisterVolumeObserver(app)
        app.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }

    internal fun adjust(context: Context, stream: Stream, direction: Int) {
        val app = context.applicationContext
        val audio = app.getSystemService(AudioManager::class.java)
        try {
            audio.adjustStreamVolume(stream.type, direction, 0)
        } catch (e: SecurityException) {
            // Lowering ring / notification volume to silent is blocked while Do Not Disturb is on
            Toast.makeText(app, "${stream.label} volume is locked by Do Not Disturb", Toast.LENGTH_SHORT).show()
        }
        ensureVolumeObserver(app)
        show(app)
    }

    internal fun showSystemVolumePanel(context: Context) {
        val app = context.applicationContext
        app.getSystemService(AudioManager::class.java)
            .adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
        ensureVolumeObserver(app)
        show(app)
    }

    internal fun show(context: Context) {
        val app = context.applicationContext
        val notifications = app.getSystemService(NotificationManager::class.java)
        createChannel(notifications)
        notifications.notify(NOTIFICATION_ID, buildNotification(app))
    }

    internal fun ensureVolumeObserver(context: Context) {
        val app = context.applicationContext
        if (observerRegistered.compareAndSet(false, true)) {
            ContextCompat.registerReceiver(
                app, volumeObserver, IntentFilter(VOLUME_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
    }

    private fun unregisterVolumeObserver(context: Context) {
        val app = context.applicationContext
        if (observerRegistered.compareAndSet(true, false)) {
            runCatching { app.unregisterReceiver(volumeObserver) }
        }
    }

    private fun createChannel(notifications: NotificationManager) {
        // Remove the older IMPORTANCE_LOW channel so existing installs switch cleanly to silent/min
        notifications.deleteNotificationChannel(LEGACY_CHANNEL_ID)
        val channel = NotificationChannel(CHANNEL_ID, "Volume Panel", NotificationManager.IMPORTANCE_MIN).apply {
            description = "Silent volume controls in the notification panel"
            lockscreenVisibility = Notification.VISIBILITY_SECRET
            setShowBadge(false)
            setSound(null, null)
            enableLights(false)
            enableVibration(false)
        }
        notifications.createNotificationChannel(channel)
    }

    private fun action(context: Context, action: String, stream: Stream): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            stream.ordinal * 2 + if (action == ACTION_UP) 1 else 0,
            Intent(context, VolumePanelReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_STREAM, stream.ordinal),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun levelText(audio: AudioManager, stream: Stream): String {
        val max = audio.getStreamMaxVolume(stream.type)
        return "${stream.label}  ${audio.getStreamVolume(stream.type)} / $max"
    }

    private fun buildNotification(context: Context): Notification {
        val audio = context.getSystemService(AudioManager::class.java)
        val full = RemoteViews(context.packageName, R.layout.notification_volume).apply {
            rows.forEach { row ->
                setTextViewText(row.label, levelText(audio, row.stream))
                setOnClickPendingIntent(row.down, action(context, ACTION_DOWN, row.stream))
                setOnClickPendingIntent(row.up, action(context, ACTION_UP, row.stream))
            }
            setOnClickPendingIntent(
                R.id.btnVolOff,
                PendingIntent.getBroadcast(
                    context,
                    100,
                    Intent(context, VolumePanelReceiver::class.java).setAction(ACTION_STOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        }
        val media = Stream.MEDIA
        val compact = RemoteViews(context.packageName, R.layout.notification_volume_compact).apply {
            setTextViewText(R.id.tvVolMedia, levelText(audio, media))
            setOnClickPendingIntent(R.id.btnVolMediaDown, action(context, ACTION_DOWN, media))
            setOnClickPendingIntent(R.id.btnVolMediaUp, action(context, ACTION_UP, media))
        }
        val showSystemPanel = PendingIntent.getBroadcast(
            context,
            101,
            Intent(context, VolumePanelReceiver::class.java).setAction(ACTION_SHOW_SYSTEM),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_volume)
            .setContentTitle("Volume Panel")
            .setContentText(levelText(audio, media))
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(compact)
            .setCustomBigContentView(full)
            .setContentIntent(showSystemPanel)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }
}
