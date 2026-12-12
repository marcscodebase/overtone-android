package io.saier.overtone.wear.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import io.saier.overtone.wear.R
import io.saier.overtone.wear.WearMainActivity
import io.saier.overtone.wear.protocol.WearPlaybackState

/**
 * Publishes and maintains a native Wear OS `OngoingActivity` while Overtone is playing on the
 * paired phone so the user sees the active music indicator on their Pixel Watch 4 watchface and
 * can jump straight back into Overtone with one tap.
 */
object WearOngoingActivityController {

    private const val CHANNEL_ID = "overtone_wear_ongoing"
    private const val NOTIFICATION_ID = 7001

    fun updateForPlayback(context: Context, state: WearPlaybackState) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        if (!state.hasActiveTrack || !state.isPlaying) {
            manager.cancel(NOTIFICATION_ID)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureChannel(manager)

        val launchIntent = Intent(context, WearMainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val statusText = buildString {
            append(state.title.ifBlank { "Overtone" })
            if (state.artistName.isNotBlank()) {
                append(" · ")
                append(state.artistName)
            }
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(state.title.ifBlank { "Overtone" })
            .setContentText(state.artistName)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(pendingIntent)

        val ongoingStatus = Status.Builder()
            .addTemplate(statusText)
            .build()

        val ongoingActivity = OngoingActivity.Builder(context, NOTIFICATION_ID, builder)
            .setStaticIcon(R.drawable.ic_launcher_monochrome)
            .setTouchIntent(pendingIntent)
            .setStatus(ongoingStatus)
            .build()
        ongoingActivity.apply(context)

        manager.notify(NOTIFICATION_ID, builder.build())
    }

    fun clear(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.cancel(NOTIFICATION_ID)
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Aktive Wiedergabe",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }
}
