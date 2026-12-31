package com.morsen.ts3xclient

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.core.app.NotificationCompat

@DrawableRes
private fun VoiceAction.icon(): Int = when (this) {
    VoiceAction.MUTE -> R.drawable.voice_mic_off
    VoiceAction.UNMUTE -> R.drawable.voice_mic
    VoiceAction.SILENCE -> R.drawable.voice_sound_off
    VoiceAction.LISTEN -> R.drawable.voice_sound
    VoiceAction.TALK -> R.drawable.voice_talk
    VoiceAction.RELEASE -> R.drawable.voice_stop
    VoiceAction.LEAVE -> R.drawable.voice_leave
}

/** The supplied card is already safe for a public lock screen. No media session is needed. */
internal fun Context.voiceNotification(
    card: VoiceCard,
    since: Long,
    command: (VoiceAction) -> PendingIntent
): Notification {
    val launch = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        ),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    fun body(@androidx.annotation.LayoutRes layout: Int) = RemoteViews(packageName, layout).apply {
        setTextViewText(R.id.voice_title, card.title)
        setTextViewText(R.id.voice_detail, card.detail)
        setOnClickPendingIntent(R.id.voice_body, launch)
    }
    val compact = body(R.layout.voice_notification)
    val expanded = body(R.layout.voice_notification_expanded)
    val showDuration = !card.connecting && since > 0L
    expanded.setViewVisibility(R.id.voice_duration, if (showDuration) View.VISIBLE else View.GONE)
    if (showDuration) {
        // Chronometer uses elapsed time. Let System UI tick it without reposting every second.
        val now = SystemClock.elapsedRealtime()
        val duration = (System.currentTimeMillis() - since).coerceIn(0L, now)
        expanded.setChronometer(R.id.voice_duration, now - duration, null, true)
    }
    val builder = NotificationCompat.Builder(this, "ts3x_connected_voice")
        .setSmallIcon(R.drawable.voice_talk)
        .setColor(getColor(R.color.voice_control))
        .setContentTitle(card.title)
        .setContentText(card.detail)
        .setContentIntent(launch)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setCategory(NotificationCompat.CATEGORY_CALL)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setShowWhen(false)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setStyle(NotificationCompat.DecoratedCustomViewStyle())
        .setCustomContentView(compact)
        .setCustomBigContentView(expanded)
    // Reuse the exact same commands in the compact row and the expanded system action strip.
    val slots = intArrayOf(R.id.voice_first, R.id.voice_second, R.id.voice_third)
    slots.forEachIndexed { index, viewId ->
        val action = card.actions.getOrNull(index)
        compact.setViewVisibility(viewId, if (action != null) View.VISIBLE else View.GONE)
        if (action != null) {
            val pending = command(action)
            compact.setImageViewResource(viewId,
                if (action == VoiceAction.LEAVE) R.drawable.voice_leave_button else action.icon())
            compact.setContentDescription(viewId, action.label)
            compact.setOnClickPendingIntent(viewId, pending)
            builder.addAction(NotificationCompat.Action.Builder(action.icon(), action.label, pending)
                .setAuthenticationRequired(action.opensMicrophone).build())
            if (action == VoiceAction.RELEASE) builder.setDeleteIntent(pending)
        }
    }
    return builder.build()
}
